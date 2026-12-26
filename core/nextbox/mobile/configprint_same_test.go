package nbcore

import (
	"fmt"
	"strings"
	"testing"

	"nextbox/internal/link"
	"nextbox/internal/store"
	"nextbox/internal/sub"
)

// An update that brings the same nodes again leaves the print as it was.
func TestConfigPrintSameAfterUpdate(t *testing.T) {
	// what a subscription answers, the same both times
	body := "socks://127.0.0.1:12080#Relay\ntrojan://pw@198.51.100.20:443?security=tls&sni=a.example.org&allowInsecure=1#T1\nss://YWVzLTI1Ni1nY206cHc@198.51.100.101:8388#S1\nss://YWVzLTI1Ni1nY206cHc@s2.example.org:8388#S2\n"
	s := openTemp(t)
	g, _ := s.AddGroup(store.Group{Name: "g", URL: "http://127.0.0.1:1/sub"})
	nodes, _, err := link.ParseContent(body)
	if err != nil {
		t.Fatal(err)
	}
	res := &sub.Result{Nodes: nodes}
	if _, err := applySubscription(s, g.ID, res, nil); err != nil {
		t.Fatal(err)
	}
	// as on a phone: other subscriptions whose nodes have names for servers,
	// the node in use among them, and a group that chooses by itself
	g2, _ := s.AddGroup(store.Group{Name: "named", URL: "http://127.0.0.1:1/b"})
	var named []store.Profile
	for i := 0; i < 60; i++ {
		named = append(named, store.Profile{Name: fmt.Sprintf("N%02d", i), Type: "trojan", Outbound: map[string]any{"type": "trojan", "server": fmt.Sprintf("n%02d.example.org", i), "server_port": 443, "password": "p", "tls": map[string]any{"enabled": true}}})
	}
	added, err := s.AddProfiles(g2.ID, named)
	if err != nil {
		t.Fatal(err)
	}
	s.SavePolicy(store.Policy{Name: "auto", Match: store.PolicyAll, GroupID: g2.ID, Mode: store.PolicyAuto})
	s.SetSelected(added[3].ID)
	s.SaveSettings(func() store.Settings { x := s.Settings(); x.RouteMode = "rule"; x.TunEnabled = true; return x }())
	dir := t.TempDir()
	a, err := ConfigPrint(dir, "")
	if err != nil {
		t.Fatal(err)
	}
	for i := 0; i < 20; i++ {
		if b, _ := ConfigPrint(dir, ""); b != a {
			t.Fatalf("print %d differs with nothing changed:\n%s", i, firstDiff(a, b))
		}
	}
	nodes2, _, _ := link.ParseContent(body)
	if _, err := applySubscription(s, g.ID, &sub.Result{Nodes: nodes2}, nil); err != nil {
		t.Fatal(err)
	}
	if b, _ := ConfigPrint(dir, ""); b != a {
		t.Fatalf("print differs after an update with the same nodes:\n%s", firstDiff(a, b))
	}
}

func firstDiff(a, b string) string {
	i := 0
	for i < len(a) && i < len(b) && a[i] == b[i] {
		i++
	}
	from := max(0, i-200)
	return "was: " + strings.TrimSpace(a[from:min(len(a), i+200)]) + "\nnow: " + strings.TrimSpace(b[from:min(len(b), i+200)])
}
