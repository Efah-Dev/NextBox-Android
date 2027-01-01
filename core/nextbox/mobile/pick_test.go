package nbcore

import (
	"encoding/json"
	"testing"

	"nextbox/internal/store"
)

// Picking a member says how the running core takes it: in place for a group
// built as a selector, a reload when a latency group turns into one (or
// back), nothing when the connection does not use the group.
func TestPickPolicyNode(t *testing.T) {
	s := openTemp(t)
	g, _ := s.AddGroup(store.Group{Name: "g"})
	node := func(name, host string) store.Profile {
		return store.Profile{Name: name, Type: "trojan", Outbound: map[string]any{"type": "trojan", "server": host, "server_port": 443, "password": "p"}}
	}
	added, err := s.AddProfiles(g.ID, []store.Profile{node("JP", "jp.example"), node("US", "us.example")})
	if err != nil {
		t.Fatal(err)
	}
	a, b := added[0].ID, added[1].ID
	auto, _ := s.SavePolicy(store.Policy{Name: "auto", Match: store.PolicyManual, Members: []int64{a, b}, Mode: store.PolicyAuto, Interval: 3})
	sel, _ := s.SavePolicy(store.Policy{Name: "sel", Match: store.PolicyManual, Members: []int64{a, b}, Mode: store.PolicySelect})
	pick := func(id, n int64) policySwitch {
		t.Helper()
		js, err := PickPolicyNode(id, n)
		if err != nil {
			t.Fatal(err)
		}
		var sw policySwitch
		json.Unmarshal([]byte(js), &sw)
		return sw
	}

	// not used by the connection: stored, nothing to do
	if sw := pick(auto.ID, b); sw != (policySwitch{}) {
		t.Errorf("unused group: %+v", sw)
	}
	if p, _ := s.Policy(auto.ID); p.Pinned != b {
		t.Errorf("pinned %d", p.Pinned)
	}
	pick(auto.ID, 0)

	SetSelectedPolicy(auto.ID)
	// a latency group (a urltest) becomes a selector: reload
	if sw := pick(auto.ID, a); !sw.Reload || sw.Node != "" {
		t.Errorf("first pin: %+v", sw)
	}
	// fixed already: moves in place
	if sw := pick(auto.ID, b); sw.Reload || sw.Group == "" || sw.Node == "" {
		t.Errorf("second pin: %+v", sw)
	}
	// let go: back to a urltest
	if sw := pick(auto.ID, 0); !sw.Reload {
		t.Errorf("let go: %+v", sw)
	}

	SetSelectedPolicy(sel.ID)
	if sw := pick(sel.ID, b); sw.Reload || sw.Node == "" {
		t.Errorf("select group: %+v", sw)
	}
	if p, _ := s.Policy(sel.ID); p.Selected != b {
		t.Errorf("selected %d", p.Selected)
	}
}

// A reload for a pick skips the tests at the start, once.
func TestQuietNextStart(t *testing.T) {
	QuietNextStart()
	autoMu.Lock()
	q := autoQuiet
	autoMu.Unlock()
	if !q {
		t.Fatal("not quiet")
	}
	StopAutoTest()
	if autoQuiet {
		t.Error("StopAutoTest kept it")
	}
}

// A pick moves the running core in place only while its remote DNS is still
// the right one: when the subscription of the group's members got a DNS of
// its own (or lost it) since the core was started, the core is reloaded.
func TestPickPolicyNodeWithAnotherRemoteDNS(t *testing.T) {
	s := openTemp(t)
	g, _ := s.AddGroup(store.Group{Name: "g", URL: "http://127.0.0.1:1/sub"})
	node := func(name, host string) store.Profile {
		return store.Profile{Name: name, Type: "trojan", Outbound: map[string]any{"type": "trojan", "server": host, "server_port": 443, "password": "p"}}
	}
	added, err := s.AddProfiles(g.ID, []store.Profile{node("JP", "jp.example.com"), node("US", "us.example.com")})
	if err != nil {
		t.Fatal(err)
	}
	a, b := added[0].ID, added[1].ID
	sel, _ := s.SavePolicy(store.Policy{Name: "sel", Match: store.PolicyManual, Members: []int64{a, b}, Mode: store.PolicySelect})
	SetSelectedPolicy(sel.ID)
	pick := func(n int64) policySwitch {
		t.Helper()
		js, err := PickPolicyNode(sel.ID, n)
		if err != nil {
			t.Fatal(err)
		}
		var sw policySwitch
		json.Unmarshal([]byte(js), &sw)
		return sw
	}
	t.Cleanup(func() { builtDNSOwner.Store(-1) })
	// the core is started: its remote DNS is the one of the settings
	if _, err := BuildConfig(t.TempDir(), ""); err != nil {
		t.Fatal(err)
	}
	if got := builtDNSOwner.Load(); got != 0 {
		t.Fatalf("remote DNS owner of the built config = %d, want 0", got)
	}
	if sw := pick(b); sw.Reload || sw.Group == "" || sw.Node == "" {
		t.Fatalf("same remote DNS: %+v, want a switch in place", sw)
	}
	// the members' subscription gets a remote DNS of its own
	if err := s.SetGroupDNS(g.ID, &store.GroupDNS{Remote: "https://dns.example.com/dns-query"}); err != nil {
		t.Fatal(err)
	}
	if sw := pick(a); !sw.Reload || sw.Group != "" || sw.Node != "" {
		t.Fatalf("another remote DNS: %+v, want a reload", sw)
	}
	// reloaded: the config has it now, and picks move in place again
	if _, err := BuildConfig(t.TempDir(), ""); err != nil {
		t.Fatal(err)
	}
	if got := builtDNSOwner.Load(); got != g.ID {
		t.Fatalf("remote DNS owner after the reload = %d, want %d", got, g.ID)
	}
	if sw := pick(b); sw.Reload || sw.Node == "" {
		t.Fatalf("after the reload: %+v, want a switch in place", sw)
	}
}

// A fixed member that is never tested (an OpenVPN node: the running core
// holds its one session) stays fixed: no result is not a failed test.
func TestPinnedOneSessionMemberStays(t *testing.T) {
	s := openTemp(t)
	g, _ := s.AddGroup(store.Group{Name: "g"})
	added, err := s.AddProfiles(g.ID, []store.Profile{
		{Name: "vpn", Type: "openvpn-client", Outbound: map[string]any{"type": "openvpn-client", "server": "vpn.example.com", "server_port": 1194}},
		{Name: "JP", Type: "trojan", Outbound: map[string]any{"type": "trojan", "server": "jp.example.com", "server_port": 443, "password": "p"}},
	})
	if err != nil {
		t.Fatal(err)
	}
	vpn, jp := added[0].ID, added[1].ID
	auto, _ := s.SavePolicy(store.Policy{Name: "auto", Match: store.PolicyManual, Members: []int64{vpn, jp}, Mode: store.PolicyAuto, Interval: 3})
	if err := s.SetPolicyPinned(auto.ID, vpn); err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { pinMu.Lock(); delete(pinFails, auto.ID); pinNotice = ""; pinMu.Unlock() })
	// three tests in a row: the other member answers, the fixed one has no
	// result, or is reported as failed
	for i, latency := range []map[int64]int{{jp: 40}, {jp: 40, vpn: -1}, {jp: 40, vpn: -1}} {
		pick, done, _ := choosePinned(auto.ID, latency)
		if !done || pick != vpn {
			t.Fatalf("test %d: pick = %d (done %v), want the fixed member %d", i+1, pick, done, vpn)
		}
	}
	if p, _ := s.Policy(auto.ID); p.Pinned != vpn {
		t.Fatalf("the group let go of its fixed member: pinned = %d", p.Pinned)
	}
	if n := TakePinNotice(); n != "" {
		t.Fatalf("a notice was made: %s", n)
	}
}
