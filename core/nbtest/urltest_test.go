package nbtest

import (
	"bufio"
	"encoding/json"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"os"
	"strconv"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"

	nbcore "nextbox/mobile"
)

// The URL test is run for real here: an in-process core, with nodes that are
// HTTP proxies on this machine (one that works, one that accepts a connection
// and never answers) and a web server on this machine as the test address.

func TestMain(m *testing.M) {
	dir, err := os.MkdirTemp("", "nbtest")
	if err != nil {
		panic(err)
	}
	if err := nbcore.Open(dir); err != nil {
		panic(err)
	}
	code := m.Run()
	os.RemoveAll(dir)
	os.Exit(code)
}

// the tokens of the tests in this package: they only grow, as the app's do
var tokens atomic.Int64

func nextToken() int64 { return tokens.Add(1) }

// site is a group of nodes for one test and the address they are tested with.
type site struct {
	t       *testing.T
	group   int64
	url     string
	working int // port of the proxy that works
	silent  int // port of the proxy that never answers
}

func newSite(t *testing.T) *site {
	t.Helper()
	web := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) { w.WriteHeader(http.StatusNoContent) }))
	t.Cleanup(web.Close)
	group, err := nbcore.AddGroup(t.Name())
	if err != nil {
		t.Fatal(err)
	}
	return &site{t: t, group: group, url: web.URL, working: listen(t, connect), silent: listen(t, hold)}
}

func listen(t *testing.T, serve func(net.Conn, <-chan struct{})) int {
	t.Helper()
	l, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	closed := make(chan struct{})
	t.Cleanup(func() { close(closed); l.Close() })
	go func() {
		for {
			c, err := l.Accept()
			if err != nil {
				return
			}
			go serve(c, closed)
		}
	}()
	return l.Addr().(*net.TCPAddr).Port
}

// connect is an HTTP proxy that does what it is asked.
func connect(c net.Conn, _ <-chan struct{}) {
	defer c.Close()
	br := bufio.NewReader(c)
	req, err := http.ReadRequest(br)
	if err != nil || req.Method != http.MethodConnect {
		return
	}
	up, err := net.Dial("tcp", req.Host)
	if err != nil {
		return
	}
	defer up.Close()
	io.WriteString(c, "HTTP/1.1 200 Connection established\r\n\r\n")
	go io.Copy(up, br)
	io.Copy(c, up)
}

// hold is a server that takes the connection and says nothing.
func hold(c net.Conn, closed <-chan struct{}) {
	<-closed
	c.Close()
}

// node adds a node behind one of the two proxies and returns its id.
func (s *site) node(name string, port int) int64 {
	s.t.Helper()
	in, _ := json.Marshal(map[string]any{
		"name": name, "groupId": s.group,
		"outbound": map[string]any{"type": "http", "server": "127.0.0.1", "server_port": port},
	})
	js, err := nbcore.SaveProfile(string(in))
	if err != nil {
		s.t.Fatal(err)
	}
	var p struct {
		ID int64 `json:"id"`
	}
	if err := json.Unmarshal([]byte(js), &p); err != nil || p.ID == 0 {
		s.t.Fatalf("saved node: %s (%v)", js, err)
	}
	return p.ID
}

func (s *site) nodes(name string, port, count int) []int64 {
	out := make([]int64, count)
	for i := range out {
		out[i] = s.node(fmt.Sprint(name, " ", i), port)
	}
	return out
}

// latency is what the store has for a node.
func (s *site) latency(id int64) int {
	s.t.Helper()
	js, err := nbcore.Profile(id)
	if err != nil {
		s.t.Fatal(err)
	}
	var p struct {
		Latency int `json:"latency"`
	}
	json.Unmarshal([]byte(js), &p)
	return p.Latency
}

// dead is how many nodes of the group 删除失效节点 would remove.
func (s *site) dead() int {
	s.t.Helper()
	js, err := nbcore.DeadNodes(s.group)
	if err != nil {
		s.t.Fatal(err)
	}
	var d struct {
		Count int `json:"count"`
	}
	json.Unmarshal([]byte(js), &d)
	return d.Count
}

func join(ids ...[]int64) string {
	var parts []string
	for _, list := range ids {
		for _, id := range list {
			parts = append(parts, strconv.FormatInt(id, 10))
		}
	}
	return strings.Join(parts, ",")
}

// testLog collects what a test reports.
type testLog struct {
	sync.Mutex
	started int
	results map[int64]int32
}

func (l *testLog) OnStart(id int64) {
	l.Lock()
	l.started++
	l.Unlock()
}

func (l *testLog) OnResult(id int64, latency int32, message string) {
	l.Lock()
	defer l.Unlock()
	if l.results == nil {
		l.results = map[int64]int32{}
	}
	l.results[id] = latency
}

func (l *testLog) count() (started, results int) {
	l.Lock()
	defer l.Unlock()
	return l.started, len(l.results)
}

// failed are the nodes reported as not working.
func (l *testLog) failed() []int64 {
	l.Lock()
	defer l.Unlock()
	var out []int64
	for id, ms := range l.results {
		if ms <= 0 {
			out = append(out, id)
		}
	}
	return out
}

type outcome struct {
	done bool
	err  error
}

// start runs a URL test beside the test function.
func (s *site) start(ids string, timeoutMs, concurrency int32, token int64, background bool, log *testLog) <-chan outcome {
	ended := make(chan outcome, 1)
	go func() {
		done, err := URLTest(ids, s.url, timeoutMs, concurrency, token, background, log)
		ended <- outcome{done, err}
	}()
	return ended
}

func (s *site) wait(ended <-chan outcome, what string) outcome {
	s.t.Helper()
	select {
	case out := <-ended:
		if out.err != nil {
			s.t.Fatalf("%s: %v", what, out.err)
		}
		return out
	case <-time.After(30 * time.Second):
		s.t.Fatalf("%s did not end", what)
		return outcome{}
	}
}

func waitFor(t *testing.T, what string, cond func() bool) {
	t.Helper()
	for deadline := time.Now().Add(30 * time.Second); !cond(); time.Sleep(10 * time.Millisecond) {
		if time.Now().After(deadline) {
			t.Fatalf("timed out waiting for %s", what)
		}
	}
}

// NB-68: stopping a test half way records no node as failed. The nodes that
// answered keep their result; the ones being measured and the one waiting for
// a free place keep what they had, and 删除失效节点 counts none of them. (It
// was up to 17 at the default of 16 at a time.)
func TestStoppedURLTestLeavesNoFailures(t *testing.T) {
	for _, concurrency := range []int{1, 16} {
		t.Run(fmt.Sprint("concurrency ", concurrency), func(t *testing.T) {
			s := newSite(t)
			const fast = 3
			quick, slow := s.nodes("quick", s.working, fast), s.nodes("slow", s.silent, 40)
			for _, id := range slow {
				nbcore.SetLatency(id, 77, "") // what it showed before the test
			}
			log := &testLog{}
			ended := s.start(join(quick, slow), 8000, int32(concurrency), nextToken(), false, log)
			// every quick node has answered and the places are full of slow ones
			waitFor(t, "the slow nodes to start", func() bool {
				started, results := log.count()
				return results == fast && started == fast+concurrency
			})
			Cancel()
			if out := s.wait(ended, "the stopped test"); out.done {
				t.Error("a stopped test says it ran to its end")
			}
			if started, _ := log.count(); started != fast+concurrency {
				t.Errorf("%d nodes were started, want %d: a node waiting for its turn was started after the stop", started, fast+concurrency)
			}
			if failed := log.failed(); len(failed) != 0 {
				t.Errorf("%d nodes were reported as failed after the stop", len(failed))
			}
			if _, results := log.count(); results != fast {
				t.Errorf("%d results, want the %d of the nodes that answered", results, fast)
			}
			if n := s.dead(); n != 0 {
				t.Errorf("%d nodes count as dead after the stop", n)
			}
			for _, id := range slow {
				if ms := s.latency(id); ms != 77 {
					t.Errorf("node %d: latency %d, want the 77 it had before", id, ms)
				}
			}
			for _, id := range quick {
				if ms := s.latency(id); ms <= 0 {
					t.Errorf("node %d: the result it got was lost (%d)", id, ms)
				}
			}
		})
	}
}

// NB-69: a test nobody asked for (auto select, a policy group's own) does not
// start while the user's test runs, and the user's test goes on to its end.
func TestBackgroundURLTestGivesWay(t *testing.T) {
	s := newSite(t)
	slow, quick := s.nodes("slow", s.silent, 2), s.nodes("quick", s.working, 1)
	mine := &testLog{}
	ended := s.start(join(slow), 1500, 2, nextToken(), false, mine)
	waitFor(t, "the user's test to start", func() bool { started, _ := mine.count(); return started == 2 })

	other := &testLog{}
	if out := s.wait(s.start(join(quick), 8000, 4, nextToken(), true, other), "the background test"); out.done {
		t.Error("a background test that met a running test says it ran to its end")
	}
	if started, results := other.count(); started != 0 || results != 0 {
		t.Errorf("the background test measured: %d started, %d results", started, results)
	}
	// the user's test was not stopped: its nodes time out by themselves
	if out := s.wait(ended, "the user's test"); !out.done {
		t.Error("the user's test did not run to its end")
	}
	if _, results := mine.count(); results != 2 {
		t.Errorf("the user's test has %d results, want 2", results)
	}
	if ms := s.latency(quick[0]); ms != 0 {
		t.Errorf("the background test's node has a latency of %d", ms)
	}
}

// NB-68 / NB-69: a test the user starts takes the place of the one that runs,
// their own or a background one, and the nodes of the test that gave way are
// not recorded as failed.
func TestNewerURLTestReplacesTheRunningOne(t *testing.T) {
	for _, background := range []bool{false, true} {
		name := "the user's earlier test"
		if background {
			name = "a background test"
		}
		t.Run(name, func(t *testing.T) {
			s := newSite(t)
			slow, quick := s.nodes("slow", s.silent, 5), s.nodes("quick", s.working, 1)
			first := &testLog{}
			ended := s.start(join(slow), 8000, 2, nextToken(), background, first)
			waitFor(t, "the first test to start", func() bool { started, _ := first.count(); return started == 2 })

			second := &testLog{}
			if out := s.wait(s.start(join(quick), 8000, 4, nextToken(), false, second), "the user's test"); !out.done {
				t.Error("the user's test did not run to its end")
			}
			if ms := s.latency(quick[0]); ms <= 0 {
				t.Errorf("the user's test measured %d", ms)
			}
			if out := s.wait(ended, "the first test"); out.done {
				t.Error("the test that gave way says it ran to its end")
			}
			if _, results := first.count(); results != 0 {
				t.Errorf("the test that gave way reported %d results", results)
			}
			if n := s.dead(); n != 0 {
				t.Errorf("%d nodes count as dead", n)
			}
		})
	}
}
