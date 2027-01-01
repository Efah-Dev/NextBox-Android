package nbcore

import (
	"encoding/json"
	"testing"
)

// The tester has a name, not a connection: a step that matches by port, by
// TCP or UDP or by the source address cannot be judged, and is named in the
// result when the test went past it (a real connection may leave there).
// Steps after the one that took the name are not its business.
func TestTestRouteNamesWhatItCannotJudge(t *testing.T) {
	openTemp(t)
	SetRouteMode("rule")
	if err := SaveRules(`[
{"kind":"port","values":["443"],"target":"direct"},
{"kind":"suffix","values":["other.example.org"],"target":"direct"},
{"kind":"set","name":"quic","target":"block","items":[{"kind":"network","values":["udp"]},{"kind":"srcip","values":["192.0.2.0/24"]}],"values":[]},
{"kind":"suffix","values":["example.com"],"target":"proxy"},
{"kind":"port","values":["8080"],"target":"direct"}]`, ""); err != nil {
		t.Fatal(err)
	}
	s, _ := current()
	place := map[string]int{} // a rule's place in Settings.Rules, by what tells it apart
	for i, r := range s.Settings().Rules {
		if len(r.Values) > 0 {
			place[r.Kind+":"+r.Values[0]] = i
		}
		if r.Name != "" {
			place[r.Name] = i
		}
	}
	test := func(host string) routeMatch {
		t.Helper()
		out, err := TestRoute(t.TempDir(), host, "")
		if err != nil {
			t.Fatal(err)
		}
		var res routeMatch
		if err := json.Unmarshal([]byte(out), &res); err != nil {
			t.Fatal(err)
		}
		return res
	}
	res := test("www.example.com")
	if res.Step != "rule" || res.Rule != place["suffix:example.com"] {
		t.Fatalf("www.example.com left at %s %d, want the rule at %d", res.Step, res.Rule, place["suffix:example.com"])
	}
	got, _ := json.Marshal(res.Unsure)
	want, _ := json.Marshal([]routeUnsure{
		{Rule: place["port:443"], Kinds: []string{"port"}},
		{Rule: place["quic"], Kinds: []string{"network", "srcip"}},
	})
	if string(got) != string(want) {
		t.Errorf("unsure = %s, want %s", got, want)
	}
	// nothing takes it: every such step was gone past
	if res := test("example.net"); res.Step != "final" || len(res.Unsure) != 3 {
		t.Errorf("example.net: step %s, unsure %+v, want final and three steps", res.Step, res.Unsure)
	}
	// a LAN address leaves before any of them
	if res := test("192.168.1.1"); len(res.Unsure) != 0 {
		t.Errorf("a LAN address: unsure %+v", res.Unsure)
	}
}
