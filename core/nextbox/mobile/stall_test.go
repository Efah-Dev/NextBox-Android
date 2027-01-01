package nbcore

import (
	"context"
	"errors"
	"fmt"
	"path/filepath"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"

	"nextbox/internal/stall"
	"nextbox/internal/store"
)

// fakeProbe is the running core as the tests need it.
type fakeProbe struct {
	mu     sync.Mutex
	resets []string      // the tags Reset was called with
	fail   error         // what Reset answers
	refuse string        // the one tag Reset refuses
	hang   chan struct{} // Conns waits for it when set
	asked  atomic.Int32  // Node calls
	node   string        // what Node answers ("": 42 ms)
}

func (p *fakeProbe) Conns() string {
	if p.hang != nil {
		<-p.hang
	}
	return `[{"id":"a","up":1,"down":2,"start":1000,"proxy":true,"tcp":true,"dest":"example.com:443"}]`
}
func (p *fakeProbe) Node(int64, string, int32) string {
	p.asked.Add(1)
	if p.node != "" {
		return p.node
	}
	return "42"
}
func (p *fakeProbe) Snapshot() string { return "tasks" }
func (p *fakeProbe) Reset(tag string) error {
	p.mu.Lock()
	defer p.mu.Unlock()
	p.resets = append(p.resets, tag)
	if p.refuse != "" && tag == p.refuse {
		return errors.New("the running core has no outbound of that tag")
	}
	return p.fail
}

// stallSaid collects what the bridge says for one test.
func stallSaid(t *testing.T) func() string {
	t.Helper()
	var mu sync.Mutex
	var lines []string
	old := stallLog
	stallLog = func(line string) { mu.Lock(); lines = append(lines, line); mu.Unlock() }
	t.Cleanup(func() { stallLog = old })
	return func() string {
		mu.Lock()
		defer mu.Unlock()
		return strings.Join(lines, "\n")
	}
}

// fakeHost is the app.
type fakeHost struct {
	node   atomic.Int64
	direct func(url string, timeoutMs int32) int32
}

func (h *fakeHost) Network() string { return "Wi-Fi" }
func (h *fakeHost) Node() int64     { return h.node.Load() }
func (h *fakeHost) Direct(u string, ms int32) int32 {
	if h.direct != nil {
		return h.direct(u, ms)
	}
	return -1
}
func (h *fakeHost) Changed(string) {}

// stallParties puts a probe and a host in place for one test.
func stallParties(t *testing.T) (*fakeProbe, *fakeHost) {
	t.Helper()
	p, h := &fakeProbe{}, &fakeHost{}
	stallNow.Lock()
	oldProbe, oldHost := stallNow.probe, stallNow.host
	stallNow.probe, stallNow.host = p, h
	stallNow.Unlock()
	t.Cleanup(func() {
		stallNow.Lock()
		stallNow.probe, stallNow.host = oldProbe, oldHost
		stallNow.Unlock()
	})
	return p, h
}

func saveNode(t *testing.T, s *store.Store, name string, ob map[string]any) store.Profile {
	t.Helper()
	typ, _ := ob["type"].(string)
	p, err := s.SaveProfile(store.Profile{Name: name, Type: typ, GroupID: s.CurrentGroupID(), Outbound: ob})
	if err != nil {
		t.Fatal(err)
	}
	return p
}

func vless(server string) map[string]any {
	return map[string]any{"type": "vless", "server": server, "server_port": 443, "uuid": "b831381d-6324-4d53-ad4f-8cda48b30811"}
}

// The first reset names the node in use by its outbound, the second names
// none (every node's); a node that has no outbound is not answered with
// everybody's connections, and what the core answers comes back.
func TestStallResetScopes(t *testing.T) {
	s := openTemp(t)
	probe, host := stallParties(t)
	node := saveNode(t, s, "tokyo", vless("a.example.com"))
	if err := s.SetSelected(node.ID); err != nil {
		t.Fatal(err)
	}
	host.node.Store(node.ID)
	ctx := context.Background()
	if err := (stallEnv{}).Reset(ctx, stall.ResetNode); err != nil {
		t.Fatalf("reset of the node: %v", err)
	}
	if err := (stallEnv{}).Reset(ctx, stall.ResetProxied); err != nil {
		t.Fatalf("reset of every node: %v", err)
	}
	if len(probe.resets) != 2 || probe.resets[0] != "tokyo" || probe.resets[1] != "" {
		t.Fatalf("resets = %q, want [tokyo, \"\"]", probe.resets)
	}

	// a node the configuration does not load
	host.node.Store(node.ID + 100)
	if err := (stallEnv{}).Reset(ctx, stall.ResetNode); err == nil {
		t.Fatal("a node without an outbound was reset")
	}
	if len(probe.resets) != 2 {
		t.Fatalf("the core was told to reset %q for a node it does not have", probe.resets[2:])
	}

	// the core could not do it
	host.node.Store(node.ID)
	probe.fail = errors.New("no outbound of that tag")
	if err := (stallEnv{}).Reset(ctx, stall.ResetNode); err == nil || err.Error() != "no outbound of that tag" {
		t.Fatalf("a reset that failed came back as %v", err)
	}
}

// A call into a core that does not answer ends with its time; while it is
// still out no second one is sent, and once it is back the next one works.
func TestStallCallsEndWithTheirTime(t *testing.T) {
	openTemp(t)
	probe, _ := stallParties(t)
	probe.hang = make(chan struct{})
	ctx, cancel := context.WithTimeout(context.Background(), 100*time.Millisecond)
	defer cancel()
	t0 := time.Now()
	if _, err := (stallEnv{}).Conns(ctx); err == nil {
		t.Fatal("a core that hangs answered")
	}
	if d := time.Since(t0); d > 2*time.Second {
		t.Fatalf("waited %v for a call with 100 ms", d)
	}
	if _, err := (stallEnv{}).Conns(context.Background()); !errors.Is(err, errStallOut) {
		t.Fatalf("a second call went after the one that is out: %v", err)
	}
	close(probe.hang) // the late answer: dropped (and from now on the core answers at once)
	deadline := time.Now().Add(5 * time.Second)
	for stallCalls.conns.Load() {
		if time.Now().After(deadline) {
			t.Fatal("the call never came back")
		}
		time.Sleep(5 * time.Millisecond)
	}
	conns, err := (stallEnv{}).Conns(context.Background())
	if err != nil || len(conns) != 1 || conns[0].Dest != "example.com:443" || !conns[0].Proxy {
		t.Fatalf("conns = %+v, %v", conns, err)
	}
}

// The direct check asks no further address once its time is over, gives each
// request no more than the time left, and comes back with that time.
func TestStallDirectStopsWithItsTime(t *testing.T) {
	openTemp(t)
	_, host := stallParties(t)
	var calls atomic.Int32
	var longest atomic.Int32
	host.direct = func(_ string, ms int32) int32 {
		calls.Add(1)
		if ms > longest.Load() {
			longest.Store(ms)
		}
		time.Sleep(time.Duration(ms) * time.Millisecond) // a network that answers nothing
		return -1
	}
	ctx, cancel := context.WithTimeout(context.Background(), 600*time.Millisecond)
	defer cancel()
	t0 := time.Now()
	if _, err := (stallEnv{}).Check(ctx, stall.CheckDirect); err == nil || errors.Is(err, stall.ErrSkip) {
		t.Fatalf("direct check = %v, want a failure", err)
	}
	if d := time.Since(t0); d > 3*time.Second {
		t.Fatalf("the direct check took %v with 600 ms", d)
	}
	deadline := time.Now().Add(5 * time.Second)
	for stallCalls.direct.Load() {
		if time.Now().After(deadline) {
			t.Fatal("the direct check never came back")
		}
		time.Sleep(5 * time.Millisecond)
	}
	if n := calls.Load(); n != 1 {
		t.Errorf("%d addresses asked, want 1: the time was over after the first", n)
	}
	if ms := longest.Load(); ms > 600 {
		t.Errorf("a request got %d ms of 600", ms)
	}
}

// A node whose server takes one session is not asked by a core of our own,
// and is not the "other node" either; the other node sits on another server,
// which for a WireGuard node is its peer's.
func TestStallNodeChecks(t *testing.T) {
	s := openTemp(t)
	probe, host := stallParties(t)
	ovpn := saveNode(t, s, "vpn", map[string]any{"type": "openvpn-client", "server": "vpn.example.com", "server_port": 1194})
	host.node.Store(ovpn.ID)
	ctx := context.Background()
	if _, err := (stallEnv{}).Check(ctx, stall.CheckNode); !errors.Is(err, stall.ErrOneSession) {
		t.Fatalf("check of an OpenVPN node = %v, want ErrOneSession", err)
	}
	if n := probe.asked.Load(); n != 0 {
		t.Fatalf("a core of our own was started for the OpenVPN node (%d)", n)
	}

	wg := func(addr string) map[string]any {
		return map[string]any{"type": "wireguard", "peers": []any{map[string]any{"address": addr, "port": 51820}}}
	}
	cur := saveNode(t, s, "wg-a", wg("192.0.2.1"))
	same := saveNode(t, s, "wg-same-server", wg("192.0.2.1"))
	other := saveNode(t, s, "wg-b", wg("192.0.2.2"))
	for _, p := range []store.Profile{ovpn, same, other} {
		s.SetLatency(p.ID, 50, "", time.Now().Unix(), "url")
	}
	s.SetLatency(ovpn.ID, 10, "", time.Now().Unix(), "url") // the fastest, and still not taken
	cur, _ = s.Profile(cur.ID)
	got, ok := stallOther(s, cur)
	if !ok || got.ID != other.ID {
		t.Fatalf("other node = %q (%v), want wg-b", got.Name, ok)
	}
	host.node.Store(cur.ID)
	if ms, err := (stallEnv{}).Check(ctx, stall.CheckOther); err != nil || ms != 42 {
		t.Fatalf("check of the other node = %d, %v", ms, err)
	}
	if info := (stallEnv{}).Info(); !info.UDP || info.NodeName != "wg-a" {
		t.Fatalf("info = %+v, want a UDP node", info)
	}
}

// A chain (and likewise a node with a front or a landing node) is several
// outbounds: the first reset tells each of them, the one the connections
// leave through first. A hop the core cannot be told of is said, and does
// not undo the reset.
func TestStallResetEveryHop(t *testing.T) {
	s := openTemp(t)
	probe, host := stallParties(t)
	said := stallSaid(t)
	a, b, c := saveNode(t, s, "a", vless("192.0.2.1")), saveNode(t, s, "b", vless("192.0.2.2")), saveNode(t, s, "c", vless("192.0.2.3"))
	chain, err := s.SaveProfile(store.Profile{GroupID: s.CurrentGroupID(), Name: "chain", Type: store.TypeChain, Chain: []int64{a.ID, b.ID, c.ID}})
	if err != nil {
		t.Fatal(err)
	}
	if err := s.SetSelected(chain.ID); err != nil {
		t.Fatal(err)
	}
	host.node.Store(chain.ID)
	if err := (stallEnv{}).Reset(context.Background(), stall.ResetNode); err != nil {
		t.Fatal(err)
	}
	want := []string{"chain", "chain / 1", "chain / 2"}
	if fmt.Sprint(probe.resets) != fmt.Sprint(want) {
		t.Fatalf("outbounds reset: %q, want %q", probe.resets, want)
	}
	// a hop the core does not know of
	probe.mu.Lock()
	probe.resets, probe.refuse = nil, "chain / 2"
	probe.mu.Unlock()
	if err := (stallEnv{}).Reset(context.Background(), stall.ResetNode); err != nil {
		t.Errorf("the exit was reset, one hop was not: %v", err)
	}
	if len(probe.resets) != 3 {
		t.Errorf("outbounds asked after a hop failed: %q", probe.resets)
	}
	if log := said(); !strings.Contains(log, "chain / 2") {
		t.Errorf("the hop that failed was not said:\n%s", log)
	}
	// the exit itself refused: that is a reset that was not made
	probe.mu.Lock()
	probe.resets, probe.refuse = nil, "chain"
	probe.mu.Unlock()
	if err := (stallEnv{}).Reset(context.Background(), stall.ResetNode); err == nil {
		t.Error("a reset the core refused for the node itself came back as done")
	}
	if len(probe.resets) != 1 {
		t.Errorf("the hops were told though the node was not: %q", probe.resets)
	}
}

// A check that could not begin has measured nothing: the core of its own did
// not start, there was no network to ask on, no time was left. It is skipped
// and said, and never counts as a way that is dead. A direct check fails only
// when an address was really asked and did not answer.
func TestStallCheckThatCannotStart(t *testing.T) {
	s := openTemp(t)
	probe, host := stallParties(t)
	said := stallSaid(t)
	cur := saveNode(t, s, "a", vless("192.0.2.1"))
	other := saveNode(t, s, "b", vless("192.0.2.2"))
	s.SetLatency(other.ID, 90, "", 1, store.TestURL)
	host.node.Store(cur.ID)
	probe.node = "?listen tcp 127.0.0.1:0: bind: no port"
	host.direct = func(string, int32) int32 { return -2 } // no network under the VPN
	ctx := context.Background()
	for _, kind := range []string{stall.CheckDirect, stall.CheckNode, stall.CheckOther} {
		if _, err := (stallEnv{}).Check(ctx, kind); !errors.Is(err, stall.ErrSkip) || errors.Is(err, stall.ErrOneSession) {
			t.Errorf("%s: a check that could not start answered %v, want a skip", kind, err)
		}
	}
	if n := strings.Count(said(), "没能开始，不算数"); n != 3 {
		t.Errorf("said %d times, want 3:\n%s", n, said())
	}

	// asked, and no answer: that is a failure
	host.direct = func(string, int32) int32 { return -1 }
	if _, err := (stallEnv{}).Check(ctx, stall.CheckDirect); err == nil || errors.Is(err, stall.ErrSkip) {
		t.Errorf("a direct check nothing answered = %v, want a failure", err)
	}
	probe.node = "!timeout"
	if _, err := (stallEnv{}).Check(ctx, stall.CheckNode); err == nil || errors.Is(err, stall.ErrSkip) {
		t.Errorf("a node that did not answer = %v, want a failure", err)
	}
	// one address could not be asked, the next was and answered
	n := 0
	host.direct = func(string, int32) int32 {
		if n++; n == 1 {
			return -2
		}
		return 30
	}
	if ms, err := (stallEnv{}).Check(ctx, stall.CheckDirect); err != nil || ms != 30 {
		t.Errorf("direct check = %d, %v, want 30 ms", ms, err)
	}
}

// Clearing the records goes through the monitor, which keeps the record of
// a stall that is going on; without a monitor there is nothing to clear.
func TestStallClear(t *testing.T) {
	openTemp(t)
	stallParties(t)
	stallNow.Lock()
	old := stallNow.monitor
	stallNow.monitor = nil
	stallNow.Unlock()
	t.Cleanup(func() { stallNow.Lock(); stallNow.monitor = old; stallNow.Unlock() })
	StallClear() // (no monitor yet: nothing happens)

	dir := t.TempDir()
	m := stall.New(stallEnv{}, filepath.Join(dir, "stalls"), stall.Defaults())
	t.Cleanup(m.Wait)
	stallNow.Lock()
	stallNow.monitor = m
	stallNow.Unlock()
	rec := &stall.Record{ID: "20270101-000000", Start: 1, End: 2}
	if err := m.Store().Save(rec, &sync.Mutex{}); err != nil {
		t.Fatal(err)
	}
	if got := StallRecords(); !strings.Contains(got, rec.ID) {
		t.Fatalf("records before clearing: %s", got)
	}
	StallClear()
	if got := StallRecords(); strings.Contains(got, rec.ID) {
		t.Fatalf("records after clearing: %s", got)
	}
}
