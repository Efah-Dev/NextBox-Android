package nbcore

// The download speed test of the Android app: the same measurement as NextBox
// for Windows (internal/speedtest: one node after another, at most a time and
// an amount each), through a temporary core that nbtest starts in-process
// (TestProxy). Results are saved on the nodes (store.Profile.Speed).

import (
	"context"
	"crypto/rand"
	"encoding/hex"
	"net"
	"net/url"
	"strconv"
	"strings"
	"time"

	"nextbox/internal/geo"
	"nextbox/internal/speedtest"
	"nextbox/internal/store"
)

// SpeedHandler receives the progress of a download speed test.
type SpeedHandler interface {
	OnStart(id int64)
	// OnTick reports the speed so far (bytes per second) a few times a second.
	OnTick(id int64, speed int64)
	// OnResult reports the speed (bytes per second), or 0 with a message and
	// the reason in a word (speedtest.Reason*, "http:403"): the node lists
	// show that word where the speed would be, also while the test goes on.
	OnResult(id int64, speed int64, message string, reason string)
}

// TestProxy starts a temporary core that exposes the given nodes on
// 127.0.0.1:port, one proxy user "n<id>" with the password secret each
// (BuildTestConfig). nbtest implements it with an in-process instance.
type TestProxy interface {
	Start(ids string, port int32, secret string) error
	Stop()
}

// SpeedLimits is the time (seconds) and amount (MB) per node, as "10,50"
// (for the confirmation and the menu hint).
func SpeedLimits() string {
	s, err := current()
	if err != nil {
		return "10,50"
	}
	d, b, _ := speedtest.Limits(s.Settings())
	return strconv.Itoa(int(d/time.Second)) + "," + strconv.FormatInt(b>>20, 10)
}

// SpeedTest downloads through each node in turn (ids comma separated). It
// blocks until done or stopped (CancelTest, or a newer test of the user's)
// and says whether it ran to its end: a round that did not is no ground for
// choosing a node. Results are saved. token and background: see BeginTest.
func SpeedTest(ids string, token int64, background bool, proxy TestProxy, h SpeedHandler) (bool, error) {
	s, err := current()
	if err != nil {
		return false, err
	}
	ctx, end, ok := BeginTest(token, background)
	if !ok {
		return false, nil
	}
	defer end()

	var usable []store.Profile
	// (while a core runs, not the nodes whose server takes one session a login: store.OneSession)
	for _, n := range testable(store.WithoutInfo(s.ProfilesByIDs(parseIDs(ids)))) {
		if err := chainError(s, n); err != nil {
			recordSpeed(s, h, n.ID, 0, err.Error(), speedtest.ReasonConnect)
			continue
		}
		usable = append(usable, n)
	}
	speedBatches(ctx, s, usable, proxy, h)
	return ctx.Err() == nil, s.Flush()
}

// speedBatches tests the nodes with one core; when the core refuses a node,
// the batch is split until the broken node is found (as the URL test does).
func speedBatches(ctx context.Context, s *store.Store, nodes []store.Profile, proxy TestProxy, h SpeedHandler) {
	if len(nodes) == 0 || ctx.Err() != nil {
		return
	}
	err := speedBatch(ctx, s, nodes, proxy, h)
	if err == nil || ctx.Err() != nil {
		return
	}
	if len(nodes) == 1 {
		h.OnStart(nodes[0].ID)
		recordSpeed(s, h, nodes[0].ID, 0, speedtest.FirstLine(err.Error()), speedtest.ReasonConnect)
		return
	}
	mid := len(nodes) / 2
	speedBatches(ctx, s, nodes[:mid], proxy, h)
	speedBatches(ctx, s, nodes[mid:], proxy, h)
}

func speedBatch(ctx context.Context, s *store.Store, nodes []store.Profile, proxy TestProxy, h SpeedHandler) error {
	port, err := freeLocalPort()
	if err != nil {
		return err
	}
	secret := randomHex()
	ids := make([]string, len(nodes))
	for i, n := range nodes {
		ids[i] = strconv.FormatInt(n.ID, 10)
	}
	if err := proxy.Start(strings.Join(ids, ","), int32(port), secret); err != nil {
		return err
	}
	defer proxy.Stop()
	set := s.Settings()
	limit, maxBytes, file := speedtest.Limits(set)
	for _, n := range nodes {
		if ctx.Err() != nil {
			return nil
		}
		h.OnStart(n.ID)
		via := &url.URL{Scheme: "http", User: url.UserPassword("n"+strconv.FormatInt(n.ID, 10), secret), Host: net.JoinHostPort("127.0.0.1", strconv.Itoa(port))}
		r := speedtest.Run(ctx, via, file, speedtest.Fallback(set), limit, maxBytes, func(r speedtest.Result) { h.OnTick(n.ID, r.Speed) })
		if ctx.Err() != nil {
			return nil // stopped: the node half done is not reported
		}
		recordSpeed(s, h, n.ID, r.Speed, r.Error, r.Reason)
	}
	return nil
}

// recordSpeed saves a result; reason is the word for a failure
// (speedtest.Reason*), which the node lists show in the speed's place.
func recordSpeed(s *store.Store, h SpeedHandler, id, speed int64, message, reason string) {
	s.SetSpeed(id, speed, message, reason, time.Now().Unix())
	h.OnResult(id, speed, message, reason)
}

// PlaceWords is, as JSON, the words naming each country code (geo.PlaceWords):
// the node search finds a region by its name.
func PlaceWords() (string, error) { return marshal(geo.PlaceWords()) }

// ClearResults forgets the latency and / or download speed results of the
// given nodes (comma separated) and returns how many had one.
func ClearResults(ids string, latency, speed bool) (int32, error) {
	s, err := current()
	if err != nil {
		return 0, err
	}
	n, err := s.ClearResults(parseIDs(ids), latency, speed)
	return int32(n), err
}

func freeLocalPort() (int, error) {
	l, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		return 0, err
	}
	defer l.Close()
	return l.Addr().(*net.TCPAddr).Port, nil
}

func randomHex() string {
	b := make([]byte, 16)
	rand.Read(b)
	return hex.EncodeToString(b)
}
