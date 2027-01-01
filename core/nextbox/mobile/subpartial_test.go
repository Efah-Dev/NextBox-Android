package nbcore

import (
	"strings"
	"testing"

	"nextbox/internal/link"
	"nextbox/internal/store"
	"nextbox/internal/sub"
)

// An update that read only part of a subscription (a source of nodes its
// configuration names could not be downloaded) removes nothing: the nodes it
// did not bring stay, the group and the message say that it was read in part,
// and the next update that reads all of it clears that.
func TestApplySubscriptionReadInPart(t *testing.T) {
	s := openTemp(t)
	g, _ := s.AddGroup(store.Group{Name: "g", URL: "http://127.0.0.1:1/sub"})
	parse := func(body string) []*link.Node {
		nodes, _, err := link.ParseContent(body)
		if err != nil {
			t.Fatal(err)
		}
		return nodes
	}
	whole := "trojan://pw@192.0.2.1:443#A\ntrojan://pw@192.0.2.2:443#B\ntrojan://pw@192.0.2.3:443#C\n"
	if _, err := applySubscription(s, g.ID, &sub.Result{Nodes: parse(whole)}, nil); err != nil {
		t.Fatal(err)
	}
	names := func() string {
		var out []string
		for _, p := range s.Profiles(g.ID) {
			out = append(out, p.Name)
		}
		return strings.Join(out, ",")
	}
	if names() != "A,B,C" {
		t.Fatalf("nodes = %s", names())
	}

	// the source that lists B and C did not answer
	part := &sub.Result{Nodes: parse("trojan://pw@192.0.2.1:443#A\n"), Partial: &store.PartialRead{Sources: 2, Failed: 1}}
	msg, err := applySubscription(s, g.ID, part, nil)
	if err != nil {
		t.Fatal(err)
	}
	if names() != "A,B,C" {
		t.Errorf("nodes after an update read in part = %s, want A,B,C", names())
	}
	got, _ := s.Group(g.ID)
	if got.Partial == nil || got.Partial.Sources != 2 || got.Partial.Failed != 1 {
		t.Errorf("group.Partial = %+v, want 2 sources, 1 failed", got.Partial)
	}
	if !strings.Contains(msg, "只读到一部分：2 个来源里有 1 个没下载到") {
		t.Errorf("the message does not say so: %s", msg)
	}

	// read whole again, B gone from it for good
	if _, err := applySubscription(s, g.ID, &sub.Result{Nodes: parse("trojan://pw@192.0.2.1:443#A\ntrojan://pw@192.0.2.3:443#C\n")}, nil); err != nil {
		t.Fatal(err)
	}
	if names() != "A,C" {
		t.Errorf("nodes after the whole update = %s, want A,C", names())
	}
	if got, _ := s.Group(g.ID); got.Partial != nil {
		t.Errorf("group.Partial stays after a whole update: %+v", got.Partial)
	}
}
