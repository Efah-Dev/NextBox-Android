package libbox

import (
	"fmt"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"net/url"
	"os"
	"runtime"
	"strings"
	"sync"
	"testing"
	"time"
)

// A real core behind this package, on the machine the test runs on: the
// service starts with a config, a client takes the status, the log and the
// connection events of one request through the proxy, and a selector is
// moved. What only a phone has (the VPN interface, Android's resolver) is not
// part of it.

type liveServerHandler struct{}

func (liveServerHandler) ServiceStop() error   { return nil }
func (liveServerHandler) ServiceReload() error { return nil }
func (liveServerHandler) GetSystemProxyStatus() (*SystemProxyStatus, error) {
	return &SystemProxyStatus{}, nil
}
func (liveServerHandler) SetSystemProxyEnabled(bool) error { return nil }
func (liveServerHandler) TriggerNativeCrash() error        { return nil }
func (liveServerHandler) WriteDebugMessage(string)         {}
func (liveServerHandler) ConnectSSHAgent() (int32, error)  { return -1, nil }

type livePlatform struct{}

func (livePlatform) LocalDNSTransport() LocalDNSTransport                       { return nil }
func (livePlatform) UsePlatformAutoDetectInterfaceControl() bool                { return false }
func (livePlatform) AutoDetectInterfaceControl(int32) error                     { return nil }
func (livePlatform) OpenTun(TunOptions) (int32, error)                          { return 0, fmt.Errorf("no TUN in a test") }
func (livePlatform) CloseDefaultInterfaceMonitor(InterfaceUpdateListener) error { return nil }
func (livePlatform) FindConnectionOwner(int32, string, int32, string, int32) (*ConnectionOwner, error) {
	return &ConnectionOwner{UserId: -1}, nil
}

func (livePlatform) StartDefaultInterfaceMonitor(listener InterfaceUpdateListener) error {
	if runtime.GOOS == "windows" {
		// the core reads interface flags its own way, which it has not for Windows: no default network there
		return nil
	}
	// the first interface that is up and has an address, as the app reports its default network
	if list, err := net.Interfaces(); err == nil {
		for _, i := range list {
			if i.Flags&net.FlagUp != 0 && i.Flags&net.FlagLoopback == 0 {
				listener.UpdateDefaultInterface(i.Name, int32(i.Index), false, false)
				return nil
			}
		}
	}
	listener.UpdateDefaultInterface("", -1, false, false)
	return nil
}

func (livePlatform) GetInterfaces() (NetworkInterfaceIterator, error) {
	var out []*NetworkInterface
	list, err := net.Interfaces()
	if err != nil {
		return nil, err
	}
	for _, i := range list {
		var addresses []string
		if addrs, err := i.Addrs(); err == nil {
			for _, a := range addrs {
				addresses = append(addresses, a.String())
			}
		}
		out = append(out, &NetworkInterface{
			Index: int32(i.Index), MTU: int32(i.MTU), Name: i.Name, Flags: int32(i.Flags),
			Addresses: newIterator(addresses), Type: InterfaceTypeOther,
		})
	}
	return newIterator(out), nil
}

type liveClient struct {
	mu        sync.Mutex
	connected bool
	status    int
	logs      []string
	groups    map[string]string
	conns     map[string]*Connection
	closed    int
	resets    int
}

func (c *liveClient) Connected() {
	c.mu.Lock()
	c.connected = true
	c.mu.Unlock()
}
func (c *liveClient) Disconnected(string)      {}
func (c *liveClient) SetDefaultLogLevel(int32) {}
func (c *liveClient) ClearLogs()               {}
func (c *liveClient) WriteLogs(list LogIterator) {
	c.mu.Lock()
	defer c.mu.Unlock()
	for list.HasNext() {
		c.logs = append(c.logs, list.Next().Message)
	}
}
func (c *liveClient) WriteStatus(m *StatusMessage) {
	c.mu.Lock()
	defer c.mu.Unlock()
	if m != nil && m.Goroutines > 0 {
		c.status++
	}
}
func (c *liveClient) WriteGroups(list OutboundGroupIterator) {
	c.mu.Lock()
	defer c.mu.Unlock()
	for list.HasNext() {
		g := list.Next()
		c.groups[g.Tag] = g.Selected
	}
}
func (c *liveClient) WriteOutbounds(OutboundGroupItemIterator)   {}
func (c *liveClient) InitializeClashMode(StringIterator, string) {}
func (c *liveClient) UpdateClashMode(string)                     {}
func (c *liveClient) WriteConnectionEvents(events *ConnectionEvents) {
	c.mu.Lock()
	defer c.mu.Unlock()
	if events.Reset {
		c.resets++
	}
	for it := events.Iterator(); it.HasNext(); {
		e := it.Next()
		switch {
		case int64(e.Type) == ConnectionEventClosed:
			c.closed++
		case e.Connection != nil:
			c.conns[e.ID] = e.Connection
		}
	}
}

func (c *liveClient) wait(t *testing.T, what string, ok func() bool) {
	t.Helper()
	deadline := time.Now().Add(15 * time.Second)
	for time.Now().Before(deadline) {
		c.mu.Lock()
		done := ok()
		c.mu.Unlock()
		if done {
			return
		}
		time.Sleep(100 * time.Millisecond)
	}
	c.mu.Lock()
	defer c.mu.Unlock()
	t.Fatalf("%s: not within 15 s (connected %v, status %d, logs %d, groups %v, connections %d, closed %d)",
		what, c.connected, c.status, len(c.logs), c.groups, len(c.conns), c.closed)
}

func freePort(t *testing.T) int {
	t.Helper()
	l, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	defer l.Close()
	return l.Addr().(*net.TCPAddr).Port
}

func TestLiveCore(t *testing.T) {
	if testing.Short() {
		t.Skip("starts a real core")
	}
	// (not t.TempDir: the core keeps its crash report file open for the life of the process)
	dir, err := os.MkdirTemp("", "nextbox-live")
	if err != nil {
		t.Fatal(err)
	}
	defer os.RemoveAll(dir)
	command := freePort(t)
	if err := Setup(&SetupOptions{
		BasePath: dir, WorkingPath: dir, TempPath: dir, CommandServerListenPort: int32(command),
		LogMaxLines: 200, CrashReportSource: "test",
	}); err != nil {
		t.Fatal("setup: ", err)
	}

	target := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		io.WriteString(w, strings.Repeat("x", 4096))
	}))
	defer target.Close()

	mixed := freePort(t)
	config := fmt.Sprintf(`{
  "log": {"level": "info"},
  "inbounds": [{"type": "mixed", "tag": "in", "listen": "127.0.0.1", "listen_port": %d}],
  "outbounds": [
    {"type": "selector", "tag": "pick", "outbounds": ["one", "two"], "default": "one"},
    {"type": "direct", "tag": "one"},
    {"type": "direct", "tag": "two"}
  ],
  "route": {"final": "pick"}
}`, mixed)

	server, err := NewCommandServer(liveServerHandler{}, livePlatform{})
	if err != nil {
		t.Fatal("new server: ", err)
	}
	if err := server.Start(); err != nil {
		t.Fatal("start server: ", err)
	}
	defer server.Close()
	if err := server.StartOrReloadService(config, &OverrideOptions{}); err != nil {
		t.Fatal("start service: ", err)
	}
	defer server.CloseService()
	if Upstream(server) == nil || Upstream(server).StartedService == nil {
		t.Fatal("the core's own server is not reachable for nbtest")
	}

	handler := &liveClient{groups: map[string]string{}, conns: map[string]*Connection{}}
	options := &CommandClientOptions{StatusInterval: int64(200 * time.Millisecond)}
	for _, c := range []int32{CommandStatus, CommandLog, CommandGroup, CommandConnections} {
		options.AddCommand(c)
	}
	client := NewCommandClient(handler, options)
	if err := client.Connect(); err != nil {
		t.Fatal("connect: ", err)
	}
	defer client.Disconnect()

	handler.wait(t, "status", func() bool { return handler.connected && handler.status > 0 })
	handler.wait(t, "groups", func() bool { return handler.groups["pick"] == "one" })

	proxy, _ := url.Parse(fmt.Sprintf("http://127.0.0.1:%d", mixed))
	hc := &http.Client{Transport: &http.Transport{Proxy: http.ProxyURL(proxy), DisableKeepAlives: true}, Timeout: 10 * time.Second}
	resp, err := hc.Get(target.URL)
	if err != nil {
		t.Fatal("request through the core: ", err)
	}
	body, _ := io.ReadAll(resp.Body)
	resp.Body.Close()
	if len(body) != 4096 {
		t.Fatalf("got %d bytes through the core, want 4096", len(body))
	}

	handler.wait(t, "the connection's event", func() bool { return len(handler.conns) > 0 })
	handler.wait(t, "the log line of the connection", func() bool {
		for _, l := range handler.logs {
			if strings.Contains(l, "inbound") || strings.Contains(l, "outbound") {
				return true
			}
		}
		return false
	})
	handler.mu.Lock()
	for _, c := range handler.conns {
		if c.Network != "tcp" || !strings.Contains(c.Destination, "127.0.0.1") || c.Outbound == "" || c.CreatedAt == 0 {
			t.Errorf("connection = %+v", c)
		}
		if chain := stringsOf(c.Chain()); len(chain) == 0 {
			t.Errorf("connection %s has no chain", c.ID)
		}
	}
	handler.mu.Unlock()

	// the app moves a selector in place (Box.selectOutbound)
	if err := client.SelectOutbound("pick", "two"); err != nil {
		t.Fatal("select: ", err)
	}
	handler.wait(t, "the moved selector", func() bool { return handler.groups["pick"] == "two" })
	if err := client.CloseConnections(); err != nil {
		t.Error("close connections: ", err)
	}

	// a reload, as after every change of settings
	if err := server.StartOrReloadService(config, &OverrideOptions{}); err != nil {
		t.Fatal("reload: ", err)
	}
	server.Pause()
	server.Wake()
	server.ResetNetwork()
}
