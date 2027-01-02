package nbcore

import (
	"context"
	"encoding/json"
	"fmt"
	"net"
	"slices"
	"sort"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"

	"nextbox/internal/store"
)

// the tokens of the tests in this package: they only grow, as the app's do
var tokens atomic.Int64

func nextToken() int64 { return tokens.Add(1) }

// A test nobody asked for never takes the place of a test that runs; a test
// the user starts takes the place of either kind.
func TestBeginTestPriority(t *testing.T) {
	user, endUser, ok := BeginTest(nextToken(), false)
	if !ok {
		t.Fatal("the user's test did not start")
	}
	if _, _, ok := BeginTest(nextToken(), true); ok {
		t.Fatal("a background test started while the user's test ran")
	}
	if user.Err() != nil {
		t.Fatal("the background test stopped the user's test")
	}
	endUser()

	bg, endBg, ok := BeginTest(nextToken(), true)
	if !ok {
		t.Fatal("a background test did not start with nothing running")
	}
	if _, _, ok := BeginTest(nextToken(), true); ok {
		t.Fatal("a background test started while another one ran")
	}
	if bg.Err() != nil {
		t.Fatal("a background test stopped another one")
	}
	next, endNext, ok := BeginTest(nextToken(), false)
	if !ok {
		t.Fatal("the user's test did not start while a background test ran")
	}
	if bg.Err() == nil {
		t.Error("the background test goes on beside the user's test")
	}
	// the one that was replaced ends later: the turn stays with the new test
	endBg()
	if next.Err() != nil {
		t.Error("the end of the replaced test stopped the new one")
	}
	if _, _, ok := BeginTest(nextToken(), true); ok {
		t.Error("a background test started after the replaced test ended, while the user's still ran")
	}
	endNext()
	if _, end, ok := BeginTest(nextToken(), true); !ok {
		t.Error("a background test did not start after everything ended")
	} else {
		end()
	}
}

// The order is the one the tests were asked for in, not the one they arrive
// in: a test overtaken before it began does not start, and its late call does
// not stop the newer test.
func TestBeginTestOrder(t *testing.T) {
	older, newer := nextToken(), nextToken()
	ctx, end, ok := BeginTest(newer, false)
	if !ok {
		t.Fatal("the newer test did not start")
	}
	defer end()
	if _, _, ok := BeginTest(older, false); ok {
		t.Error("a test that was overtaken started")
	}
	if ctx.Err() != nil {
		t.Error("a test that was overtaken stopped the newer one")
	}
}

// The two calls of one latency test (by TCP, by URL) run side by side, and
// the turn is free when both have ended.
func TestBeginTestSharedByTheCallsOfOneTest(t *testing.T) {
	token := nextToken()
	a, endA, ok := BeginTest(token, false)
	if !ok {
		t.Fatal("the first call did not start")
	}
	b, endB, ok := BeginTest(token, false)
	if !ok {
		t.Fatal("the second call of the same test did not start")
	}
	if a.Err() != nil {
		t.Fatal("the second call stopped the first")
	}
	endA()
	if b.Err() != nil {
		t.Error("the end of one call stopped the other")
	}
	if _, _, ok := BeginTest(nextToken(), true); ok {
		t.Error("a background test started while a call of the test still ran")
	}
	endB()
	if _, end, ok := BeginTest(nextToken(), true); !ok {
		t.Error("the turn was not free after both calls ended")
	} else {
		end()
	}
}

// Stopping reaches the test that runs, and its calls still to come: the half
// of a latency test that arrives after the stop does not start.
func TestCancelTestStopsTheWholeTest(t *testing.T) {
	token := nextToken()
	ctx, end, ok := BeginTest(token, false)
	if !ok {
		t.Fatal("the test did not start")
	}
	CancelTest()
	if ctx.Err() == nil {
		t.Fatal("CancelTest did not stop the test")
	}
	end()
	if _, _, ok := BeginTest(token, false); ok {
		t.Error("another call of the stopped test started")
	}
	if _, end, ok := BeginTest(nextToken(), false); !ok {
		t.Error("a new test did not start after a stop")
	} else {
		end()
	}
	// with nothing running, a stop changes nothing for the test that comes next
	CancelTest()
	if _, end, ok := BeginTest(nextToken(), true); !ok {
		t.Error("a stop with nothing running kept the next test from starting")
	} else {
		end()
	}
}

// latencyLog collects what a latency test reports.
type latencyLog struct {
	sync.Mutex
	started []int64
	results map[int64]int32
	onStart func(id int64)
}

func (l *latencyLog) OnStart(id int64) {
	l.Lock()
	l.started = append(l.started, id)
	l.Unlock()
	if l.onStart != nil {
		l.onStart(id)
	}
}

func (l *latencyLog) OnResult(id int64, latency int32, message string) {
	l.Lock()
	defer l.Unlock()
	if l.results == nil {
		l.results = map[int64]int32{}
	}
	l.results[id] = latency
}

func (l *latencyLog) count() (started, results int) {
	l.Lock()
	defer l.Unlock()
	return len(l.started), len(l.results)
}

func waitFor(t *testing.T, what string, cond func() bool) {
	t.Helper()
	for deadline := time.Now().Add(20 * time.Second); !cond(); time.Sleep(5 * time.Millisecond) {
		if time.Now().After(deadline) {
			t.Fatalf("timed out waiting for %s", what)
		}
	}
}

func idList(nodes []store.Profile) string {
	out := make([]string, len(nodes))
	for i, n := range nodes {
		out[i] = fmt.Sprint(n.ID)
	}
	return strings.Join(out, ",")
}

// NB-68: stopping a TCP test half way records no node as failed. The nodes
// that answered keep their result; the ones in flight and the ones still
// waiting keep what they had before, and 删除失效节点 counts none of them.
func TestTCPPingStoppedLeavesNoFailures(t *testing.T) {
	for _, concurrency := range []int{1, 16} {
		t.Run(fmt.Sprint("concurrency ", concurrency), func(t *testing.T) {
			s := openTemp(t)
			set := s.Settings()
			set.TestConcurrency = concurrency
			if err := s.SaveSettings(set); err != nil {
				t.Fatal(err)
			}
			const fast, slow = 3, 40
			var nodes []store.Profile
			for i := range fast {
				nodes = append(nodes, saveNode(t, s, fmt.Sprint("fast ", i), vless(fmt.Sprintf("fast%d.example.com", i))))
			}
			for i := range slow {
				n := saveNode(t, s, fmt.Sprint("slow ", i), vless(fmt.Sprintf("slow%d.example.com", i)))
				// what it showed before the test
				s.SetLatency(n.ID, 77, "", 1, "tcp")
				nodes = append(nodes, n)
			}
			old := tcpDial
			defer func() { tcpDial = old }()
			tcpDial = func(ctx context.Context, addr string, timeout time.Duration) (net.Conn, error) {
				if strings.HasPrefix(addr, "fast") {
					a, b := net.Pipe()
					b.Close()
					return a, nil
				}
				<-ctx.Done() // a server that does not answer before the test is stopped
				return nil, ctx.Err()
			}
			log := &latencyLog{}
			type outcome struct {
				done bool
				err  error
			}
			ended := make(chan outcome, 1)
			go func() {
				done, err := TCPPing(idList(nodes), nextToken(), false, log)
				ended <- outcome{done, err}
			}()
			// every fast node has answered and the places are full of slow ones
			waitFor(t, "the slow nodes to start", func() bool {
				started, results := log.count()
				return results == fast && started == fast+concurrency
			})
			CancelTest()
			var out outcome
			select {
			case out = <-ended:
			case <-time.After(20 * time.Second):
				t.Fatal("the test did not end after it was stopped")
			}
			if out.err != nil {
				t.Fatal(out.err)
			}
			if out.done {
				t.Error("a stopped test says it ran to its end")
			}
			if started, _ := log.count(); started != fast+concurrency {
				t.Errorf("%d nodes were started, want %d: a node waiting for its turn was started after the stop", started, fast+concurrency)
			}
			for id, ms := range log.results {
				if ms <= 0 {
					t.Errorf("node %d was reported with %d", id, ms)
				}
			}
			if len(log.results) != fast {
				t.Errorf("%d results, want the %d of the nodes that answered", len(log.results), fast)
			}
			if dead, _ := s.Dead(s.CurrentGroupID()); len(dead) != 0 {
				t.Errorf("%d nodes count as dead after the stop", len(dead))
			}
			for _, n := range nodes[fast:] {
				if p, _ := s.Profile(n.ID); p.Latency != 77 {
					t.Errorf("%s: latency %d, want the 77 it had before", p.Name, p.Latency)
				}
			}
			for _, n := range nodes[:fast] {
				if p, _ := s.Profile(n.ID); p.Latency <= 0 {
					t.Errorf("%s: the result it got was lost (%d)", p.Name, p.Latency)
				}
			}
		})
	}
}

// NB-69: a download test nobody asked for (a policy group's own) leaves
// without touching anything while the user's test runs.
func TestBackgroundSpeedTestGivesWay(t *testing.T) {
	s := openTemp(t)
	n := saveNode(t, s, "node", vless("node.example.com"))
	_, end, ok := BeginTest(nextToken(), false)
	if !ok {
		t.Fatal("the user's test did not start")
	}
	defer end()
	proxy := &countingProxy{}
	done, err := SpeedTest(fmt.Sprint(n.ID), nextToken(), true, proxy, speedLog{t})
	if err != nil {
		t.Fatal(err)
	}
	if done {
		t.Error("a test that did not run says it ran to its end")
	}
	if proxy.starts != 0 {
		t.Error("a core was started for the background test")
	}
	if p, _ := s.Profile(n.ID); p.SpeedAt != 0 || p.SpeedError != "" {
		t.Errorf("the node got a result: %+v", p)
	}
}

type countingProxy struct{ starts int }

func (p *countingProxy) Start(ids string, port int32, secret string) error {
	p.starts++
	return nil
}
func (p *countingProxy) Stop() {}

// speedLog fails the test when the speed test reports anything.
type speedLog struct{ t *testing.T }

func (l speedLog) OnStart(id int64)             { l.t.Errorf("node %d was started", id) }
func (l speedLog) OnTick(id int64, speed int64) {}
func (l speedLog) OnResult(id int64, speed int64, message string, reason string) {
	l.t.Errorf("node %d got a result", id)
}

// NB-74: a node whose group gives it a front or landing proxy is measured by
// URL, like a chain: the handshake would dial its server past the front
// proxy. Nodes are looked up among all groups, not the one on the page.
func TestURLOnly(t *testing.T) {
	s := openTemp(t)
	plain := saveNode(t, s, "plain", vless("plain.example.com"))
	udp := saveNode(t, s, "udp", map[string]any{"type": "hysteria2", "server": "udp.example.com", "server_port": 443, "password": "p"})
	other, err := s.AddGroup(store.Group{Name: "behind a front proxy"})
	if err != nil {
		t.Fatal(err)
	}
	save := func(name, server string) store.Profile {
		p, err := s.SaveProfile(store.Profile{Name: name, Type: "vless", GroupID: other.ID, Outbound: vless(server)})
		if err != nil {
			t.Fatal(err)
		}
		return p
	}
	front, behind := save("front", "front.example.com"), save("behind", "behind.example.com")
	if err := SetGroupThrough(other.ID, front.ID, 0); err != nil {
		t.Fatal(err)
	}
	landed, err := s.AddGroup(store.Group{Name: "with a landing proxy"})
	if err != nil {
		t.Fatal(err)
	}
	leaving, err := s.SaveProfile(store.Profile{Name: "leaving", Type: "vless", GroupID: landed.ID, Outbound: vless("leaving.example.com")})
	if err != nil {
		t.Fatal(err)
	}
	if err := SetGroupThrough(landed.ID, 0, plain.ID); err != nil {
		t.Fatal(err)
	}
	var chain store.Profile
	if js, err := SaveChain(fmt.Sprintf(`{"groupId":%d,"name":"chain","chain":[%d,%d]}`, s.CurrentGroupID(), plain.ID, front.ID)); err != nil {
		t.Fatal(err)
	} else if err := json.Unmarshal([]byte(js), &chain); err != nil {
		t.Fatal(err)
	}

	all := []store.Profile{plain, udp, front, behind, leaving, chain}
	want := []string{fmt.Sprint(udp.ID), fmt.Sprint(behind.ID), fmt.Sprint(leaving.ID), fmt.Sprint(chain.ID)}
	got := strings.Split(URLOnly(idList(all)), ",")
	sort.Strings(got)
	sort.Strings(want)
	if !slices.Equal(got, want) {
		t.Errorf("URLOnly = %v, want %v (udp, behind the front proxy, with the landing proxy, the chain)", got, want)
	}

	// and the TCP test itself dials none of them, whatever it is handed
	var mu sync.Mutex
	var dialed []string
	old := tcpDial
	defer func() { tcpDial = old }()
	tcpDial = func(ctx context.Context, addr string, timeout time.Duration) (net.Conn, error) {
		mu.Lock()
		dialed = append(dialed, addr)
		mu.Unlock()
		a, b := net.Pipe()
		b.Close()
		return a, nil
	}
	log := &latencyLog{}
	done, err := TCPPing(idList(all), nextToken(), false, log)
	if err != nil || !done {
		t.Fatalf("TCPPing: done %v, %v", done, err)
	}
	sort.Strings(dialed)
	if want := []string{"front.example.com:443", "plain.example.com:443"}; !slices.Equal(dialed, want) {
		t.Errorf("dialed %v, want %v", dialed, want)
	}
	for _, n := range []store.Profile{udp, behind, leaving, chain} {
		if _, reported := log.results[n.ID]; reported {
			t.Errorf("%s got a result from the TCP test", n.Name)
		}
		if p, _ := s.Profile(n.ID); p.Latency != 0 {
			t.Errorf("%s: latency %d saved by the TCP test", n.Name, p.Latency)
		}
	}
}
