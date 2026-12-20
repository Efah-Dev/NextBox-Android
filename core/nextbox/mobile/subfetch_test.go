package nbcore

import (
	"context"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"net/url"
	"strconv"
	"strings"
	"sync"
	"testing"

	"nextbox/internal/config"
	"nextbox/internal/store"
)

// A subscription is never requested without a User-Agent, and when the first
// request fails while a core runs, the second one goes through the core's
// direct account instead of straight out (which, inside the VPN, would be
// the node again).
func TestSubscriptionFetchFallback(t *testing.T) {
	var mu sync.Mutex
	var agents []string
	fail := true
	web := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		mu.Lock()
		agents = append(agents, r.Header.Get("User-Agent"))
		refuse := fail
		mu.Unlock()
		if refuse && r.Header.Get("X-Direct") == "" {
			w.WriteHeader(http.StatusForbidden)
			return
		}
		io.WriteString(w, "trojan://pw@example.com:443#node\n")
	}))
	defer web.Close()

	// no core: nothing listens at the probe port, the failure is the first one
	probe.Lock()
	probe.port, probe.secret = 1, "pw"
	probe.Unlock()
	if d := directProxy(); d != "" {
		t.Fatalf("no core running: %q", d)
	}
	if _, err := fetchWithFallback(context.Background(), web.URL, "  ", ""); err == nil || !strings.Contains(err.Error(), "403") {
		t.Fatalf("want the 403, got %v", err)
	}

	// a core: a proxy at the probe port that marks what comes with the direct account
	var asked []string
	core := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		user, pass, _ := proxyAuth(r)
		mu.Lock()
		asked = append(asked, user+":"+pass)
		mu.Unlock()
		out, _ := http.NewRequest(r.Method, r.URL.String(), nil)
		out.Header = r.Header.Clone()
		out.Header.Del("Proxy-Authorization")
		out.Header.Set("X-Direct", "1")
		resp, err := http.DefaultTransport.RoundTrip(out)
		if err != nil {
			w.WriteHeader(http.StatusBadGateway)
			return
		}
		defer resp.Body.Close()
		w.WriteHeader(resp.StatusCode)
		io.Copy(w, resp.Body)
	}))
	defer core.Close()
	cu, _ := url.Parse(core.URL)
	_, portText, _ := net.SplitHostPort(cu.Host)
	port, _ := strconv.Atoi(portText)
	probe.Lock()
	probe.port = port
	probe.Unlock()
	res, err := fetchWithFallback(context.Background(), web.URL, "", "")
	if err != nil || len(res.Nodes) != 1 {
		t.Fatalf("with a core: %v", err)
	}
	if len(asked) != 1 || asked[0] != config.ProbeDirectUser+":pw" {
		t.Errorf("the direct account was not used: %q", asked)
	}
	for _, a := range agents {
		if a != store.DefaultSubUserAgent {
			t.Errorf("User-Agent sent: %q", a)
		}
	}
	// a first request that works is not repeated
	mu.Lock()
	fail, asked = false, nil
	mu.Unlock()
	if _, err := fetchWithFallback(context.Background(), web.URL, "clash.meta", ""); err != nil || len(asked) != 0 {
		t.Errorf("working request: %v, direct account asked %d times", err, len(asked))
	}
	if agents[len(agents)-1] != "clash.meta" {
		t.Errorf("own User-Agent: %q", agents[len(agents)-1])
	}
}

func proxyAuth(r *http.Request) (string, string, bool) {
	h := r.Header.Get("Proxy-Authorization")
	if h == "" {
		return "", "", false
	}
	r2 := &http.Request{Header: http.Header{"Authorization": {h}}}
	return r2.BasicAuth()
}
