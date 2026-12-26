package nbcore

import (
	"testing"

	"nextbox/internal/store"
)

// ConfigPrint is what an update is compared by: the same while nothing the
// core goes by changed, another once a node did. BuildConfig cannot serve for
// that (each has its own port and password for the exit check), and a
// comparison must leave the running core's own port alone.
func TestConfigPrint(t *testing.T) {
	s := openTemp(t)
	g, _ := s.AddGroup(store.Group{Name: "g"})
	added, err := s.AddProfiles(g.ID, []store.Profile{{Name: "JP", Type: "trojan", Outbound: map[string]any{"type": "trojan", "server": "jp.example", "server_port": 443, "password": "p"}}})
	if err != nil {
		t.Fatal(err)
	}
	if err := s.SetSelected(added[0].ID); err != nil {
		t.Fatal(err)
	}
	dir := t.TempDir()
	live, err := BuildConfig(dir, "")
	if err != nil {
		t.Fatal(err)
	}
	probe.Lock()
	port, secret := probe.port, probe.secret
	probe.Unlock()

	a, err := ConfigPrint(dir, "")
	if err != nil {
		t.Fatal(err)
	}
	b, _ := ConfigPrint(dir, "")
	if a != b {
		t.Error("two prints of the same data differ")
	}
	probe.Lock()
	if probe.port != port || probe.secret != secret {
		t.Error("a print changed the port or password the running core was given")
	}
	probe.Unlock()
	if again, _ := BuildConfig(dir, ""); again == live {
		t.Error("two configurations to start with are the same: is the exit check's password still new each time?")
	}

	// an update that failed notes why and changes nothing the core goes by
	s.SetUpdateError(g.ID, "连接超时")
	if c, _ := ConfigPrint(dir, ""); c != a {
		t.Error("the note of a failed update changed the print")
	}
	// a node's address did change
	p, _ := s.Profile(added[0].ID)
	p.Outbound["server"] = "jp2.example"
	if _, err := s.SaveProfile(p); err != nil {
		t.Fatal(err)
	}
	if c, _ := ConfigPrint(dir, ""); c == a {
		t.Error("the print is the same after a node's server changed")
	}
}
