package nbcore

import (
	"context"
	"net"
	"strconv"
	"strings"
	"sync"
	"time"

	"nextbox/internal/config"
	"nextbox/internal/i18n"
	"nextbox/internal/link"
	"nextbox/internal/store"
)

// LatencyHandler receives the progress of a latency test.
type LatencyHandler interface {
	OnStart(id int64)
	// OnResult reports a node's latency in ms, or -1 with a message. A node
	// the test was stopped at gets no result: what it had before stays.
	OnResult(id int64, latency int32, message string)
}

// URLOnly gives, of ids (comma separated), the nodes that only a URL test can
// measure (urlOnly): the app sends them to the URL test when the TCP
// handshake is the chosen method, and TCPPing leaves them out.
func URLOnly(ids string) string {
	s, err := current()
	if err != nil {
		return ""
	}
	set, groups := s.Settings(), s.GroupDNS()
	var out []string
	for _, n := range s.ProfilesByIDs(parseIDs(ids)) {
		if urlOnly(n, set, groups) {
			out = append(out, strconv.FormatInt(n.ID, 10))
		}
	}
	return strings.Join(out, ",")
}

// urlOnly says whether a TCP handshake with n's server says nothing about n,
// or not the truth (as core.URLOnly of NextBox for Windows): it is reached
// over UDP, or through another node - a chain, a node that dials through one
// (Clash dialer-proxy), a node whose group gives it a front or landing proxy,
// where the handshake would dial past the front proxy - or another DNS than
// the direct one looks its server up, which a plain dial cannot ask.
func urlOnly(n store.Profile, set store.Settings, groups map[int64]store.GroupDNS) bool {
	switch n.Type {
	case "hysteria", "hysteria2", "tuic", "wireguard", "masque-client", "openvpn-client", store.TypeChain:
		return true
	case "naive": // HTTP/3 (QUIC) runs over UDP
		if quic, _ := n.Outbound["quic"].(bool); quic {
			return true
		}
	}
	// Juicity, TrustTunnel over HTTP/3, mieru on UDP ports, XHTTP over HTTP/3
	if link.OverUDP(n.Outbound) || link.Via(n.Outbound) != nil {
		return true
	}
	if n.Front != 0 || n.Landing != 0 {
		return true
	}
	// vmess / vless / trojan over the QUIC transport
	if tr, _ := n.Outbound["transport"].(map[string]any); tr != nil && tr["type"] == "quic" {
		return true
	}
	return config.NodeResolver(set.DNSOverrides, groups, config.ServerName(n), n.GroupID) != ""
}

// TCPPing measures the TCP handshake time to each node server (ids is a comma
// separated list). It blocks until every node is done or the test is stopped
// (CancelTest, or a newer test of the user's), and says whether it ran to its
// end; results are saved to the store. token and background: see BeginTest.
// Nodes that only a URL test can measure (URLOnly) are left out, without a
// result: dialing the server of a node behind a front proxy, or of a chain,
// would show a latency, or a failure, that is not the node's.
func TCPPing(ids string, token int64, background bool, h LatencyHandler) (bool, error) {
	s, err := current()
	if err != nil {
		return false, err
	}
	ctx, end, ok := BeginTest(token, background)
	if !ok {
		return false, nil
	}
	defer end()

	set, groups := s.Settings(), s.GroupDNS()
	sem := make(chan struct{}, max(1, set.TestConcurrency))
	var wg sync.WaitGroup
	for _, n := range s.ProfilesByIDs(parseIDs(ids)) {
		if urlOnly(n, set, groups) {
			continue
		}
		// waiting for a free place ends with the test
		select {
		case sem <- struct{}{}:
		case <-ctx.Done():
		}
		if ctx.Err() != nil {
			break
		}
		wg.Add(1)
		go func(n store.Profile) {
			defer func() { <-sem; wg.Done() }()
			h.OnStart(n.ID)
			latency, msg := tcpPing(ctx, n, time.Duration(set.TestTimeout)*time.Millisecond)
			// stopped while it was measured: that is no failure of the node, and
			// saved as one it would count among the dead nodes
			if latency < 0 && ctx.Err() != nil {
				return
			}
			s.SetLatency(n.ID, latency, msg, time.Now().Unix(), "tcp")
			h.OnResult(n.ID, int32(latency), msg)
		}(n)
	}
	wg.Wait()
	return ctx.Err() == nil, s.Flush()
}

// tcpDial is the handshake itself (a test stands in for it).
var tcpDial = func(ctx context.Context, addr string, timeout time.Duration) (net.Conn, error) {
	d := net.Dialer{Timeout: timeout}
	return d.DialContext(ctx, "tcp", addr)
}

func tcpPing(ctx context.Context, n store.Profile, timeout time.Duration) (int, string) {
	start := time.Now()
	conn, err := tcpDial(ctx, n.Server(), timeout)
	if err != nil {
		if ne, ok := err.(net.Error); ok && ne.Timeout() {
			return -1, i18n.T("超时")
		}
		return -1, err.Error()
	}
	conn.Close()
	return max(1, int(time.Since(start).Milliseconds())), ""
}

// SetLatency records a URL test result (ms, or -1 with a message); call
// Flush afterwards to persist it.
func SetLatency(id int64, latency int32, message string) {
	if s, err := current(); err == nil {
		s.SetLatency(id, int(latency), message, time.Now().Unix(), "url")
	}
}
