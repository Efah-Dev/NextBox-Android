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
