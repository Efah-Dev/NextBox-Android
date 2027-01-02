// Package nbtest measures real ("URL test") latency on Android: a temporary
// in-process sing-box instance exposes every node behind one local mixed
// inbound (see nbcore.BuildTestConfig), and an HTTP request is timed through
// each of them, the same way the Windows app does with a sing-box process.
package nbtest

import (
	"context"
	"crypto/rand"
	"encoding/hex"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/url"
	"strconv"
	"strings"
	"sync"
	"time"

	box "github.com/sagernet/sing-box"
	"github.com/sagernet/sing-box/include"
	"github.com/sagernet/sing-box/option"
	"github.com/sagernet/sing/common/json"

	nbcore "nextbox/mobile"
)

// LatencyHandler receives the progress of a test.
type LatencyHandler interface {
	OnStart(id int64)
	// OnResult reports a node's latency in ms, or -1 with a message. A node
	// the test was stopped at gets no result: what it had before stays.
	OnResult(id int64, latency int32, message string)
}

// URLTest tests the given nodes (comma separated ids) against testURL. It
// blocks until done or stopped (Cancel, or a newer test of the user's) and
// says whether it ran to its end; results are stored with nbcore.SetLatency.
//
// token and background (nbcore.BeginTest): one test runs at a time, and a
// test nobody asked for (auto select, a policy group's own test) never takes
// the place of one that runs: it returns false at once, having tested nothing.
func URLTest(ids, testURL string, timeoutMs, concurrency int32, token int64, background bool, h LatencyHandler) (bool, error) {
	ctx, end, ok := nbcore.BeginTest(token, background)
	if !ok {
		return false, nil
	}
	defer end()

	list := splitIDs(ids)
	if len(list) == 0 {
		return true, nil
	}
	timeout := time.Duration(max(1000, timeoutMs)) * time.Millisecond
	testBatches(ctx, list, testURL, timeout, int(max(1, concurrency)), h)
	return ctx.Err() == nil, nbcore.Flush()
}

// Cancel stops the test that runs (nbcore.CancelTest: there is one at a time,
// of whatever kind).
func Cancel() { nbcore.CancelTest() }

// testBatches runs one instance for all nodes; if it refuses to start
// because a node config is invalid, the batch is split until the broken nodes
// are isolated.
func testBatches(ctx context.Context, ids []int64, testURL string, timeout time.Duration, concurrency int, h LatencyHandler) {
	if len(ids) == 0 || ctx.Err() != nil {
		return
	}
	err := testBatch(ctx, ids, testURL, timeout, concurrency, h)
	if err == nil || ctx.Err() != nil {
		return
	}
	if len(ids) == 1 {
		report(h, ids[0], -1, err.Error())
		return
	}
	mid := len(ids) / 2
	testBatches(ctx, ids[:mid], testURL, timeout, concurrency, h)
	testBatches(ctx, ids[mid:], testURL, timeout, concurrency, h)
}

func testBatch(ctx context.Context, ids []int64, testURL string, timeout time.Duration, concurrency int, h LatencyHandler) error {
	port, err := freePort()
	if err != nil {
		return err
	}
	secret := randomSecret()
	stop, err := startTestCore(joinIDs(ids), int32(port), secret)
	if err != nil {
		return err
	}
	defer stop()

	addr := net.JoinHostPort("127.0.0.1", strconv.Itoa(port))
	sem := make(chan struct{}, concurrency)
	var wg sync.WaitGroup
	for _, id := range ids {
		// waiting for a free place ends with the test, and a node whose turn
		// comes after the test was stopped is not started
		select {
		case sem <- struct{}{}:
		case <-ctx.Done():
		}
		if ctx.Err() != nil {
			break
		}
		wg.Add(1)
		go func(id int64) {
			defer func() { <-sem; wg.Done() }()
			h.OnStart(id)
			proxy := &url.URL{Scheme: "http", User: url.UserPassword("n"+strconv.FormatInt(id, 10), secret), Host: addr}
			ms, err := measureRTT(ctx, proxy, testURL, timeout)
			switch {
			case err == nil:
				report(h, id, int32(ms), "")
			case ctx.Err() != nil:
				// stopped while it was measured: that is no failure of the
				// node, and saved as -1 it would count among the dead nodes
				// (删除失效节点). What the node had before stays.
			default:
				report(h, id, -1, err.Error())
			}
		}(id)
	}
	wg.Wait()
	return nil
}

// startTestCore starts an in-process core exposing the nodes (ids comma
// separated) on 127.0.0.1:port, one proxy user "n<id>" each with the password
// secret (nbcore.BuildTestConfig); stop closes it.
func startTestCore(ids string, port int32, secret string) (stop func(), err error) {
	cfg, err := nbcore.BuildTestConfig(ids, port, secret)
	if err != nil {
		return nil, err
	}
	bctx := box.Context(context.Background(), include.InboundRegistry(), include.OutboundRegistry(),
		include.EndpointRegistry(), include.DNSTransportRegistry(), include.ServiceRegistry(), include.CertificateProviderRegistry())
	opts, err := json.UnmarshalExtendedContext[option.Options](bctx, []byte(cfg))
	if err != nil {
		return nil, err
	}
	bctx, bcancel := context.WithCancel(bctx)
	instance, err := box.New(box.Options{Context: bctx, Options: opts})
	if err != nil {
		bcancel()
		return nil, err
	}
	if err := instance.Start(); err != nil {
		instance.Close()
		bcancel()
		return nil, err
	}
	return func() {
		instance.Close()
		bcancel()
	}, nil
}

func report(h LatencyHandler, id int64, ms int32, msg string) {
	nbcore.SetLatency(id, ms, msg)
	h.OnResult(id, ms, msg)
}

// measureRTT sends two requests over one kept-alive connection and times the
// second: the first one pays for the TCP / TLS / QUIC handshakes, the second
// shows the round trip a user feels on an open connection (like NekoBox).
func measureRTT(ctx context.Context, proxy *url.URL, testURL string, timeout time.Duration) (int, error) {
	ms, _, err := measure(ctx, proxy, testURL, timeout)
	return ms, err
}

// measure is measureRTT with the time of the first request (the connecting
// and the handshakes included).
func measure(ctx context.Context, proxy *url.URL, testURL string, timeout time.Duration) (int, time.Duration, error) {
	tr := &http.Transport{
		Proxy:               http.ProxyURL(proxy),
		MaxIdleConnsPerHost: 1,
		ForceAttemptHTTP2:   true,
		TLSHandshakeTimeout: timeout,
	}
	defer tr.CloseIdleConnections()
	client := &http.Client{Transport: tr, Timeout: timeout}
	get := func() error {
		req, err := http.NewRequestWithContext(ctx, http.MethodGet, testURL, nil)
		if err != nil {
			return err
		}
		resp, err := client.Do(req)
		if err != nil {
			return err
		}
		io.Copy(io.Discard, io.LimitReader(resp.Body, 64<<10))
		resp.Body.Close()
		if resp.StatusCode >= 500 {
			return fmt.Errorf("HTTP %d", resp.StatusCode)
		}
		return nil
	}
	// the node works when the first request is answered in time; should only
	// the second one fail, the first one's time stands in for it (as
	// geo.Measure on both systems)
	start := time.Now()
	if err := get(); err != nil {
		return -1, 0, simplify(err)
	}
	first := time.Since(start)
	start = time.Now()
	if err := get(); err != nil {
		return max(1, int(first.Milliseconds())), first, nil
	}
	return max(1, int(time.Since(start).Milliseconds())), first, nil
}

func simplify(err error) error {
	var ue *url.Error
	if errors.As(err, &ue) {
		err = ue.Err
	}
	if errors.Is(err, context.DeadlineExceeded) || strings.Contains(err.Error(), "Client.Timeout") {
		return errors.New("超时")
	}
	return err
}

func freePort() (int, error) {
	l, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		return 0, err
	}
	defer l.Close()
	return l.Addr().(*net.TCPAddr).Port, nil
}

func randomSecret() string {
	b := make([]byte, 16)
	rand.Read(b)
	return hex.EncodeToString(b)
}

func splitIDs(s string) []int64 {
	var out []int64
	for _, part := range strings.Split(s, ",") {
		if id, err := strconv.ParseInt(strings.TrimSpace(part), 10, 64); err == nil {
			out = append(out, id)
		}
	}
	return out
}

func joinIDs(ids []int64) string {
	parts := make([]string, len(ids))
	for i, id := range ids {
		parts[i] = strconv.FormatInt(id, 10)
	}
	return strings.Join(parts, ",")
}
