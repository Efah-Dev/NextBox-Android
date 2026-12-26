package nbcore

// Where the traffic of the connected node leaves, for the home page: the
// exit IP, its country and network, and the latency, as on the desktop.
//
// The requests go through a local inbound of their own (random port and
// password, made by BuildConfig): with "only the selected apps" NextBox itself
// may not be in the VPN, and a check outside it would see the phone's own IP.

import (
	"context"
	"crypto/rand"
	"encoding/hex"
	"encoding/json"
	"errors"
	"net"
	"net/url"
	"strconv"
	"sync"
	"time"

	"nextbox/internal/config"
	"nextbox/internal/geo"
	"nextbox/internal/i18n"
	"nextbox/internal/store"
)

const probeUser = "nextbox"

var probe struct {
	sync.Mutex
	port   int
	secret string
}

// newProbe picks a free loopback port and a new password for the exit
// check's inbound (config.TagProbe), each time the config is built.
func newProbe() *config.Probe {
	port := 0
	if l, err := net.Listen("tcp", "127.0.0.1:0"); err == nil {
		port = l.Addr().(*net.TCPAddr).Port
		l.Close()
	}
	b := make([]byte, 16)
	rand.Read(b)
	probe.Lock()
	probe.port, probe.secret = port, hex.EncodeToString(b)
	secret := probe.secret
	probe.Unlock()
	return &config.Probe{Port: port, User: probeUser, Password: secret}
}

// directProxy is the way a request of NextBox itself leaves directly while a
// core runs: the direct account of the exit check's inbound
// (config.ProbeDirectUser), "http://user:password@127.0.0.1:port". "" when no
// core is running (nothing answers at the port), and then a request without
// a proxy is direct already.
func directProxy() string {
	probe.Lock()
	port, secret := probe.port, probe.secret
	probe.Unlock()
	if port == 0 {
		return ""
	}
	addr := "127.0.0.1:" + strconv.Itoa(port)
	c, err := net.DialTimeout("tcp", addr, 500*time.Millisecond)
	if err != nil {
		return ""
	}
	c.Close()
	u := url.URL{Scheme: "http", User: url.UserPassword(config.ProbeDirectUser, secret), Host: addr}
	return u.String()
}

// nodeProxy is the way a request of NextBox itself goes straight to the node
// (or policy group) in use, past the routing rules: the first account of the
// same inbound. "" when no core is running.
func nodeProxy() string {
	probe.Lock()
	port, secret := probe.port, probe.secret
	probe.Unlock()
	if port == 0 {
		return ""
	}
	addr := "127.0.0.1:" + strconv.Itoa(port)
	c, err := net.DialTimeout("tcp", addr, 500*time.Millisecond)
	if err != nil {
		return ""
	}
	c.Close()
	u := url.URL{Scheme: "http", User: url.UserPassword(probeUser, secret), Host: addr}
	return u.String()
}

// testable leaves the nodes out that a core of their own must not connect
// with while the app's core is running (store.OneSession: an OpenVPN node's
// second session throws the first one off).
func testable(nodes []store.Profile) []store.Profile {
	if nodeProxy() == "" {
		return nodes
	}
	return store.WithoutOneSession(nodes)
}

type exitInfo struct {
	IP      string `json:"ip"`
	Country string `json:"country"`
	ASN     int    `json:"asn,omitempty"`
	Org     string `json:"org,omitempty"`
	Latency int    `json:"latency"` // ms; -1 failed
	Error   string `json:"error,omitempty"`
	// Failed is the request that failed: geo.ProbeStepTest (no test URL
	// answered: the node is down) or geo.ProbeStepTrace (where it leaves).
	Failed string `json:"failed,omitempty"`
	// TestError is set when the test URL did not answer through the node
	// but the fallback test URL did: the node works, the test URL does not.
	TestError string `json:"testError,omitempty"`
	// Log tells what was asked and how it went, for the debug log.
	Log string `json:"log,omitempty"`
}

// FallbackTestURL is the test URL asked before a node counts as down when
// testURL does not answer through it (see geo.FallbackTestURL).
func FallbackTestURL(testURL string) string { return geo.FallbackTestURL(testURL) }

// CheckExit measures a request through the running core and asks where it
// leaves (JSON exitInfo). It takes a few seconds; call it off the main thread.
func CheckExit() (string, error) {
	s, err := current()
	if err != nil {
		return "", err
	}
	probe.Lock()
	port, secret := probe.port, probe.secret
	probe.Unlock()
	if port == 0 {
		return "", errors.New(i18n.T("未连接"))
	}
	set := s.Settings()
	proxy := &url.URL{Scheme: "http", User: url.UserPassword(probeUser, secret), Host: "127.0.0.1:" + strconv.Itoa(port)}
	timeout := time.Duration(max(set.TestTimeout, 3000)) * time.Millisecond
	// the test URL and its fallback (two requests each), the location (up
	// to three services), then the ASN
	ctx, cancel := context.WithTimeout(context.Background(), 8*timeout+5*time.Second)
	defer cancel()
	r, err := geo.ProbeExit(ctx, proxy, set.TestURL, timeout)
	e := exitInfo{Latency: r.MS, IP: r.IP, Country: r.Country, Log: r.Log}
	if r.TestErr != nil {
		e.TestError = r.TestErr.Error()
	}
	if err != nil {
		e.Latency, e.Error, e.Failed = -1, err.Error(), geo.ProbeStepTest
		var pe *geo.ProbeError
		if errors.As(err, &pe) {
			e.Failed = pe.Step
			if pe.Step == geo.ProbeStepTrace {
				e.Latency = r.MS // the node works, only the location is unknown
			}
		}
	} else if n, err := cachedNetwork(ctx, proxy, r.IP, timeout); err == nil {
		e.ASN, e.Org = n.ASN, n.Org
	}
	b, err := json.Marshal(e)
	return string(b), err
}

// The network of an exit IP rarely changes: kept for a day.
var asnCache = struct {
	sync.Mutex
	m map[string]asnEntry
}{m: map[string]asnEntry{}}

type asnEntry struct {
	n  geo.Network
	at time.Time
}

func cachedNetwork(ctx context.Context, proxy *url.URL, ip string, timeout time.Duration) (geo.Network, error) {
	asnCache.Lock()
	c, ok := asnCache.m[ip]
	asnCache.Unlock()
	if ok && time.Since(c.at) < 24*time.Hour {
		return c.n, nil
	}
	n, err := geo.ExitNetwork(ctx, proxy, ip, timeout)
	if err != nil {
		return n, err
	}
	asnCache.Lock()
	if len(asnCache.m) > 200 {
		asnCache.m = map[string]asnEntry{}
	}
	asnCache.m[ip] = asnEntry{n, time.Now()}
	asnCache.Unlock()
	return n, nil
}
