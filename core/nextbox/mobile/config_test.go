package nbcore

import (
	"encoding/json"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"testing"

	"nextbox/internal/config"
	"nextbox/internal/ruleset"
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
	// 3.1.1: in VPN mode the port is closed unless it is asked for, and then
	// open to this phone only (an app that is given 127.0.0.1:7890 by hand
	// got "connection refused" with 允许局域网连接 off, and nothing said why)
	listen := func(s store.Settings) string {
		for _, in := range buildAndroid(t, s, androidOptions{})["inbounds"].([]any) {
			if m := in.(map[string]any); m["type"] == "mixed" && m["tag"] != config.TagProbe {
				return m["listen"].(string)
			}
		}
		return ""
	}
	s.AllowLAN = false
	if got := listen(s); got != "" {
		t.Fatalf("VPN mode with nothing asked for opens the port on %s", got)
	}
	s.LocalPort = true
	if got := listen(s); got != "127.0.0.1" {
		t.Fatalf("开放本机端口: the port listens on %q, want 127.0.0.1", got)
	}
	s.AllowLAN = true
	if got := listen(s); got == "127.0.0.1" || got == "" {
		t.Fatalf("允许局域网连接: the port listens on %q", got)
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

// A rule set that matches by domains and by a site category at once has a
// logical DNS rule. With FakeIP on and IPv6 off its query type belongs in the
// parts: on the logical rule itself the core refused to start in rule mode
// ("dns.rules[4].query_type: json: unknown field").
func TestFakeIPv4OnMixedRuleSet(t *testing.T) {
	dir := t.TempDir()
	for _, name := range []string{"geosite-cn", "geoip-cn", config.ForeignSites} {
		if err := ruleset.Install(name, filepath.Join(dir, name+".srs")); err != nil {
			t.Fatal(err)
		}
	}
	node := &store.Profile{ID: 1, Name: "n", Type: "vless", Outbound: map[string]any{
		"type": "vless", "server": "node.example.com", "server_port": 443, "uuid": "b831381d-6324-4d53-ad4f-8cda48b30811",
	}}
	for _, ipv6 := range []bool{false, true} {
		s := store.DefaultSettings()
		s.TunEnabled, s.TunFakeIP, s.RouteMode, s.EnableIPv6 = true, true, "rule", ipv6
		s.Rules = append([]store.Rule{{Kind: store.KindSet, Name: "mixed", Target: "proxy", Items: []store.RuleItem{
			{Kind: "suffix", Values: []string{"example.com"}},
			{Kind: "geosite", Values: []string{"cn"}},
		}}}, s.Rules...)
		cfg, err := config.Build(config.Input{Settings: s, Node: node, RuleSetDir: dir, SkipMissingRuleSets: true, Probe: newProbe()})
		if err != nil {
			t.Fatal(err)
		}
		adaptForAndroid(cfg, s, androidOptions{FakeIP: true})
		logical := 0
		for i, r := range cfg["dns"].(map[string]any)["rules"].([]any) {
			m := r.(map[string]any)
			if m["server"] != config.TagFakeIP {
				continue
			}
			want := "A"
			if ipv6 {
				want = "A,AAAA"
			}
			parts := []any{m}
			if m["type"] == "logical" {
				logical++
				if _, bad := m["query_type"]; bad {
					t.Errorf("ipv6 %v: dns.rules[%d] is a logical rule with a query type of its own", ipv6, i)
				}
				parts = m["rules"].([]any)
			}
			for _, p := range parts {
				if got := strings.Join(p.(map[string]any)["query_type"].([]string), ","); got != want {
					t.Errorf("ipv6 %v: dns.rules[%d] asks for %s, want %s", ipv6, i, got, want)
				}
			}
		}
		if logical != 1 {
			t.Fatalf("ipv6 %v: %d logical FakeIP rules, the test needs one", ipv6, logical)
		}
		// with a core at hand (NEXTBOX_CORE: a NextBoxCore binary), it has the last word
		if bin := os.Getenv("NEXTBOX_CORE"); bin != "" {
			b, _ := json.MarshalIndent(cfg, "", "  ")
			path := filepath.Join(t.TempDir(), "config.json")
			os.WriteFile(path, b, 0o644)
			if out, err := exec.Command(bin, "check", "-c", path).CombinedOutput(); err != nil {
				t.Errorf("ipv6 %v: the core refuses the configuration: %v\n%s", ipv6, err, out)
			}
		}
	}
}

// Android's Private DNS set to a provider: the apps resolve by DNS over TLS
// straight to it, on port 853. In rule mode that connection goes through the
// node (after the rule that keeps LAN addresses direct), so that a provider
// in mainland China is not reached directly; in global and direct mode there
// is nothing to add. The core takes the configuration.
func TestPrivateDNSGoesThroughTheNode(t *testing.T) {
	dir := t.TempDir()
	for _, name := range []string{"geosite-cn", "geoip-cn", config.ForeignSites} {
		if err := ruleset.Install(name, filepath.Join(dir, name+".srs")); err != nil {
			t.Fatal(err)
		}
	}
	node := &store.Profile{ID: 1, Name: "n", Type: "vless", Outbound: map[string]any{
		"type": "vless", "server": "node.example.com", "server_port": 443, "uuid": "b831381d-6324-4d53-ad4f-8cda48b30811",
	}}
	for _, mode := range []string{"rule", "global", "direct"} {
		s := store.DefaultSettings()
		s.TunEnabled, s.TunFakeIP, s.RouteMode = true, true, mode
		cfg, err := config.Build(config.Input{Settings: s, Node: node, RuleSetDir: dir, SkipMissingRuleSets: true, Probe: newProbe()})
		if err != nil {
			t.Fatal(err)
		}
		adaptForAndroid(cfg, s, androidOptions{FakeIP: true})
		privateDNSViaProxy(cfg, s)
		rules := cfg["route"].(map[string]any)["rules"].([]any)
		lan, dot := -1, -1
		for i, r := range rules {
			m := r.(map[string]any)
			if m["ip_is_private"] == true {
				lan = i
			}
			if ports, ok := m["port"].([]any); ok && len(ports) == 1 && ports[0] == 853 {
				dot = i
				if m["outbound"] != config.TagProxy {
					t.Errorf("%s: port 853 goes to %v", mode, m["outbound"])
				}
			}
		}
		if mode == "rule" && (dot < 0 || dot != lan+1) {
			t.Errorf("rule mode: the rule for port 853 is at %d, the LAN rule at %d", dot, lan)
		}
		if mode != "rule" && dot >= 0 {
			t.Errorf("%s mode: a rule for port 853", mode)
		}
		if bin := os.Getenv("NEXTBOX_CORE"); bin != "" {
			b, _ := json.MarshalIndent(cfg, "", "  ")
			path := filepath.Join(t.TempDir(), "config.json")
			os.WriteFile(path, b, 0o644)
			if out, err := exec.Command(bin, "check", "-c", path).CombinedOutput(); err != nil {
				t.Errorf("%s mode: the core refuses the configuration: %v\n%s", mode, err, out)
			}
		}
	}
}
