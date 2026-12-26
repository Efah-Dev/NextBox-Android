package nbcore

import (
	"context"
	"encoding/base64"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"strconv"
	"strings"
	"sync"
	"testing"

	"nextbox/internal/config"
)

// While a core runs a subscription is downloaded through the node itself
// (the exit check's inbound), whatever the routing rules say about its site,
// and through the core's direct account when the node does not get it.
func TestSubscriptionThroughNode(t *testing.T) {
	web := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		io.WriteString(w, "trojan://pw@example.com:443#node\n")
	}))
	defer web.Close()
	var mu sync.Mutex
	var users []string
	nodeWorks := true
	inbound := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		user := ""
		if h := strings.TrimPrefix(r.Header.Get("Proxy-Authorization"), "Basic "); h != "" {
			if b, err := base64.StdEncoding.DecodeString(h); err == nil {
				user, _, _ = strings.Cut(string(b), ":")
			}
		}
		mu.Lock()
		users = append(users, user)
		works := nodeWorks
		mu.Unlock()
		if user != config.ProbeDirectUser && !works {
			w.WriteHeader(http.StatusBadGateway)
			return
		}
		res, err := http.Get(r.URL.String())
		if err != nil {
			w.WriteHeader(http.StatusBadGateway)
			return
		}
		defer res.Body.Close()
		io.Copy(w, res.Body)
	}))
	defer inbound.Close()
	_, port, _ := net.SplitHostPort(strings.TrimPrefix(inbound.URL, "http://"))
	n, _ := strconv.Atoi(port)
	probe.Lock()
	was, wasSecret := probe.port, probe.secret
	probe.port, probe.secret = n, "pw"
	probe.Unlock()
	defer func() {
		probe.Lock()
		probe.port, probe.secret = was, wasSecret
		probe.Unlock()
	}()
	seen := func() string {
		mu.Lock()
		defer mu.Unlock()
		s := strings.Join(users, "|")
		users = nil
		return s
	}

	if _, err := fetchWithFallback(context.Background(), web.URL, "", ""); err != nil {
		t.Fatal(err)
	}
	if got := seen(); got != probeUser {
		t.Errorf("a core runs: asked as %q, want the node's account once", got)
	}
	mu.Lock()
	nodeWorks = false
	mu.Unlock()
	if _, err := fetchWithFallback(context.Background(), web.URL, "", ""); err != nil {
		t.Fatalf("after the node failed: %v", err)
	}
	if got := seen(); got != probeUser+"|"+config.ProbeDirectUser {
		t.Errorf("node down: asked as %q, want the node's account and then the direct one", got)
	}
}
