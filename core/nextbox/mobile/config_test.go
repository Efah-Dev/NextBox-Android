package nbcore

import (
	"encoding/json"
	"strings"
	"testing"

	"nextbox/internal/config"
	"nextbox/internal/store"
)

func buildAndroid(t *testing.T, s store.Settings, opt androidOptions) map[string]any {
	t.Helper()
	s.TunFakeIP = opt.FakeIP // as BuildConfig does
	node := &store.Profile{ID: 1, Name: "n", Type: "vless", Outbound: map[string]any{
		"type": "vless", "server": "node.example.com", "server_port": 443, "uuid": "u",
	}}
	cfg, err := config.Build(config.Input{Settings: s, Node: node, RuleSetDir: t.TempDir(), SkipMissingRuleSets: true, Probe: newProbe()})
	if err != nil {
		t.Fatal(err)
	}
	adaptForAndroid(cfg, s, opt)
	return cfg
}

// inboundTypes lists the inbounds apps can use: the exit check's own
// (loopback, with a password, see newProbe) is left out.
func inboundTypes(cfg map[string]any) []string {
	var out []string
	for _, in := range cfg["inbounds"].([]any) {
		m := in.(map[string]any)
		if m["tag"] == "probe-in" {
			continue
		}
		out = append(out, m["type"].(string))
	}
	return out
}

// The exit check's inbound only listens on loopback and needs a password.
func TestProbeInbound(t *testing.T) {
	s := store.DefaultSettings()
	s.TunEnabled = true
	cfg := buildAndroid(t, s, androidOptions{})
	for _, in := range cfg["inbounds"].([]any) {
		m := in.(map[string]any)
		if m["tag"] != "probe-in" {
			continue
		}
		users, _ := m["users"].([]any)
		if m["listen"] != "127.0.0.1" || m["listen_port"] == 0 || len(users) != 2 || users[0].(map[string]any)["password"] == "" || users[1].(map[string]any)["password"] == "" {
			t.Fatalf("probe inbound %v", m)
		}
		// straight to the node in use, ahead of every rule but the node servers'
		for _, r := range cfg["route"].(map[string]any)["rules"].([]any) {
			// (its direct account, for downloads that must not go through the VPN, comes first and leaves directly)
			if r.(map[string]any)["auth_user"] != nil {
				if r.(map[string]any)["inbound"] != config.TagProbe || r.(map[string]any)["outbound"] != config.TagDirect {
					t.Fatalf("direct account rule %v", r)
				}
				continue
			}
			if r.(map[string]any)["inbound"] == config.TagProbe {
				if r.(map[string]any)["outbound"] != config.TagProxy {
					t.Fatalf("probe rule %v", r)
				}
				return
			}
		}
		t.Fatal("no probe route rule")
	}
	t.Fatal("no probe inbound")
}

func TestAndroidVPNMode(t *testing.T) {
	s := store.DefaultSettings()
	s.TunEnabled = true
	s.RouteMode = "global"
	cfg := buildAndroid(t, s, androidOptions{FakeIP: true})

	if got := strings.Join(inboundTypes(cfg), ","); got != "tun" {
		t.Fatalf("VPN mode must not open the local proxy port, inbounds = %s", got)
	}
	tun := cfg["inbounds"].([]any)[0].(map[string]any)
	if tun["stack"] != nil || tun["endpoint_independent_nat"] != nil || tun["interface_name"] != nil || tun["strict_route"] != nil {
		t.Fatalf("tun inbound not adapted: %v", tun)
	}
	if _, ok := cfg["experimental"].(map[string]any)["clash_api"]; ok {
		t.Fatal("clash API must be removed")
	}
	b, _ := json.Marshal(cfg["dns"])
	if !strings.Contains(string(b), `"dns-fakeip"`) || strings.Contains(string(b), `"AAAA"`) {
		t.Fatalf("expected an IPv4-only fake-ip rule, dns = %s", b)
	}
	if cfg["log"].(map[string]any)["level"] != "warn" {
		t.Fatal("default log level should be warn")
	}
}

func TestAndroidLocalPortKept(t *testing.T) {
	s := store.DefaultSettings()
	s.TunEnabled = false // proxy-only mode
	if got := strings.Join(inboundTypes(buildAndroid(t, s, androidOptions{})), ","); got != "mixed" {
		t.Fatalf("proxy-only mode needs the mixed port, inbounds = %s", got)
	}
	s.TunEnabled = true
	s.AllowLAN = true
	if got := strings.Join(inboundTypes(buildAndroid(t, s, androidOptions{})), ","); got != "mixed,tun" {
		t.Fatalf("allow-LAN keeps the mixed port, inbounds = %s", got)
	}
}

func TestNoFakeIPWhenDirect(t *testing.T) {
	s := store.DefaultSettings()
	s.TunEnabled = true
	s.RouteMode = "direct"
	b, _ := json.Marshal(buildAndroid(t, s, androidOptions{FakeIP: true})["dns"])
	if strings.Contains(string(b), "fakeip") {
		t.Fatalf("direct mode must not use fake IPs: %s", b)
	}
}

func TestDirectNodeServers(t *testing.T) {
	cfg := map[string]any{"route": map[string]any{"rules": []any{
		map[string]any{"action": "sniff"},
		map[string]any{"action": "hijack-dns", "protocol": "dns"},
		map[string]any{"ip_is_private": true, "outbound": "direct"},
	}}}
	directNodeServers(cfg, []store.Profile{
		{Outbound: map[string]any{"server": "a.example.com"}},
		{Outbound: map[string]any{"server": "a.example.com"}},
		{Outbound: map[string]any{"server": "1.2.3.4"}},
		{Outbound: map[string]any{"server": "2001:db8::1"}},
	})
	rules := cfg["route"].(map[string]any)["rules"].([]any)
	if len(rules) != 4 {
		t.Fatalf("want 4 rules, got %d", len(rules))
	}
	r := rules[0].(map[string]any)
	b, _ := json.Marshal(r)
	want := `{"domain":["a.example.com"],"ip_cidr":["1.2.3.4/32","2001:db8::1/128"],"outbound":"direct"}`
	if string(b) != want {
		t.Fatalf("rule = %s, want %s", b, want)
	}
}
