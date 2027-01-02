package nbcore

import (
	"context"
	"sync"
)

// One test at a time. The latency test (TCPPing here, the URL test of
// nbtest), the download speed test and the unlock check each used to stop
// whichever of their kind ran when they began: a check nobody asked for (auto
// select, a policy group's own test) stopped the test the user was watching,
// and that test's nodes were left marked as failed. Every test takes its turn
// here now.
//
// A test carries the token the app gave it when it was asked for (tokens only
// grow). The calls of one test share it (a latency test is two, by TCP and by
// URL), and a test that was overtaken before it got here does not start.

type testRun struct {
	token      int64
	background bool
	ctx        context.Context
	cancel     context.CancelFunc
	calls      int // of this test, still running
}

var (
	testMu      sync.Mutex
	testNow     *testRun // the test that runs
	testLast    int64    // the newest test that began
	testStopped int64    // the newest test CancelTest stopped
)

// BeginTest takes the turn for one call of the test token; the caller tests
// with ctx and calls end when it is done. ok is false when it must leave
// without testing:
//
//   - a newer test began meanwhile, or this one was stopped;
//   - background (a test nobody asked for) and another test runs: it never
//     takes a running test's place, the user's least of all.
//
// A test the user started stops the one that runs and takes its place.
//
// (For nbtest, which runs the URL test; gomobile leaves it out of the app's API.)
func BeginTest(token int64, background bool) (ctx context.Context, end func(), ok bool) {
	testMu.Lock()
	defer testMu.Unlock()
	if token < testLast || token <= testStopped {
		return nil, nil, false
	}
	r := testNow
	switch {
	case r != nil && r.token == token:
		// another call of the test that runs
	case r != nil && background:
		return nil, nil, false
	default:
		if r != nil {
			r.cancel()
		}
		c, cancel := context.WithCancel(context.Background())
		r = &testRun{token: token, background: background, ctx: c, cancel: cancel}
		testNow, testLast = r, token
	}
	r.calls++
	return r.ctx, func() {
		testMu.Lock()
		defer testMu.Unlock()
		if r.calls--; r.calls > 0 {
			return
		}
		r.cancel()
		if testNow == r {
			testNow = nil
		}
	}, true
}

// CancelTest stops the test that runs (of any kind). What its nodes showed
// before stays: a node that was not measured to the end gets no result.
func CancelTest() {
	testMu.Lock()
	defer testMu.Unlock()
	if testNow != nil {
		testNow.cancel()
		// its calls still to come (the other half of a latency test) stay out too
		testStopped = max(testStopped, testNow.token)
	}
}
