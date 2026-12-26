package nbtest

// What the stall monitor (nextbox/mobile/stall.go) asks of the running core:
// this package can reach into it.

import (
	"bytes"
	"context"
	"encoding/json"
	"net"
	"net/url"
	"runtime/pprof"
	"strconv"
	"sync/atomic"
	"time"

	"github.com/sagernet/sing-box/adapter"
	box "github.com/sagernet/sing-box/experimental/libbox"

	nbcore "nextbox/mobile"
)

// running is the command server whose core runs now (TrackProxy sets it).
var running atomic.Pointer[box.CommandServer]

type stallProbe struct{}

func init() { nbcore.SetStallProbe(stallProbe{}) }

// Conns reads the core's own table of open connections.
func (stallProbe) Conns() string {
	server := running.Load()
	if server == nil || server.StartedService == nil {
		return ""
	}
	instance := server.StartedService.Instance()
	if instance == nil || instance.TrafficManager() == nil {
		return ""
	}
	type conn struct {
		ID    string `json:"id"`
		Up    int64  `json:"up"`
		Down  int64  `json:"down"`
		Start int64  `json:"start"`
		Proxy bool   `json:"proxy"`
		TCP   bool   `json:"tcp"`
	}
	list := instance.TrafficManager().Connections()
	out := make([]conn, 0, len(list))
	for _, c := range list {
		if c == nil {
			continue
		}
		direct := c.OutboundType == "" || c.OutboundType == "direct" || c.OutboundType == "block" || c.OutboundType == "dns"
		out = append(out, conn{
			ID: c.ID.String(), Up: c.Upload.Load(), Down: c.Download.Load(), Start: c.CreatedAt.UnixMilli(),
			Proxy: !direct, TCP: c.Metadata.Network == "tcp",
		})
	}
	b, err := json.Marshal(out)
	if err != nil {
		return ""
	}
	return string(b)
}

// Reset closes the connections of the running core that go through a node
// and has every node forget the connections it keeps open to its server
// (what a node does when the phone moves to another network); the direct
// connections stay. With all, everything is closed and the network reset.
func (stallProbe) Reset(all bool) bool {
	server := running.Load()
	if server == nil || server.StartedService == nil {
		return false
	}
	instance := server.StartedService.Instance()
	if instance == nil {
		return false
	}
	manager := instance.TrafficManager()
	if all {
		if manager != nil {
			manager.CloseAllConnections()
		}
		server.ResetNetwork()
		return true
	}
	core := instance.Box()
	if core == nil {
		return false
	}
	direct := func(kind string) bool { return kind == "" || kind == "direct" || kind == "block" || kind == "dns" }
	if manager != nil {
		for _, c := range manager.Connections() {
			if c == nil || direct(c.OutboundType) {
				continue
			}
			if tracked := manager.Connection(c.ID); tracked != nil {
				tracked.Close()
			}
		}
	}
	ctx := context.Background()
	for _, outbound := range core.Outbound().Outbounds() {
		if direct(outbound.Type()) {
			continue
		}
		if listener, ok := outbound.(adapter.InterfaceUpdateListener); ok {
			listener.InterfaceUpdated(ctx)
		}
	}
	for _, endpoint := range core.Endpoint().Endpoints() {
		if listener, ok := endpoint.(adapter.InterfaceUpdateListener); ok {
			listener.InterfaceUpdated(ctx)
		}
	}
	return true
}

// Node measures one node through a core of its own, as the nodes page does.
func (stallProbe) Node(id int64, testURL string, timeoutMs int32) string {
	port, err := freePort()
	if err != nil {
		return "!" + err.Error()
	}
	secret := randomSecret()
	stop, err := startTestCore(strconv.FormatInt(id, 10), int32(port), secret)
	if err != nil {
		return "!" + err.Error()
	}
	defer stop()
	timeout := time.Duration(max(1000, timeoutMs)) * time.Millisecond
	ctx, cancel := context.WithTimeout(context.Background(), 2*timeout+time.Second)
	defer cancel()
	via := &url.URL{Scheme: "http", User: url.UserPassword("n"+strconv.FormatInt(id, 10), secret), Host: net.JoinHostPort("127.0.0.1", strconv.Itoa(port))}
	ms, err := measureRTT(ctx, via, testURL, timeout)
	if err != nil {
		return "!" + err.Error()
	}
	return strconv.Itoa(ms)
}

// Snapshot is what every task of this process is doing: the core runs in it.
func (stallProbe) Snapshot() string {
	var buf bytes.Buffer
	if p := pprof.Lookup("goroutine"); p != nil {
		p.WriteTo(&buf, 2)
	}
	if buf.Len() > 2<<20 {
		buf.Truncate(2 << 20)
	}
	return buf.String()
}
