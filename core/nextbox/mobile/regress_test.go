package nbcore

import (
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"slices"
	"strings"
	"sync"
	"testing"

	"nextbox/internal/store"
)

func vlessNode(name, server string) store.Profile {
	return store.Profile{Name: name, Type: "vless", Outbound: map[string]any{"type": "vless", "server": server, "server_port": 443, "uuid": "b831381d-6324-4d53-ad4f-8cda48b30811"}}
}

// ownTargets are the targets of the user's rules, then the last step's.
func ownTargets(set store.Settings) string {
	var out []string
	for _, r := range set.Rules {
		if !r.IsStep() {
			out = append(out, r.Target)
		}
	}
	return strings.Join(append(out, set.FinalTarget), " ")
}

// withRules gives the open store a group of its own, a node, a policy group
// and rules that point at both; fill makes its IDs differ from another's.
func withRules(t *testing.T, s *store.Store, fill int) (policy, node int64) {
	t.Helper()
	for i := 0; i < fill; i++ {
		s.AddGroup(store.Group{Name: fmt.Sprintf("filler %d", i)})
	}
	g, _ := s.AddGroup(store.Group{Name: "vps"})
	nodes, _ := s.AddProfiles(g.ID, []store.Profile{vlessNode("home", "home.example.com")})
	p, err := s.SavePolicy(store.Policy{Name: "pick", Match: store.PolicyManual, Members: []int64{nodes[0].ID}, Mode: store.PolicySelect})
	if err != nil {
		t.Fatal(err)
	}
	set := s.Settings()
	set.Rules = []store.Rule{
		{Kind: "suffix", Values: []string{"a.example"}, Target: store.PolicyTarget(p.ID)},
		{Kind: "suffix", Values: []string{"b.example"}, Target: store.NodeTarget(nodes[0].ID)},
	}
	set.FinalTarget = store.PolicyTarget(p.ID)
	if err := s.SaveSettings(set); err != nil {
		t.Fatal(err)
	}
	return p.ID, nodes[0].ID
}

func importOf(o backupOptions) string {
	b, _ := json.Marshal(o)
	return string(b)
}

func importMessage(t *testing.T, content string, o backupOptions) string {
	t.Helper()
	res, err := ImportBackup(content, importOf(o))
	if err != nil {
		t.Fatalf("import %+v: %v", o, err)
	}
	var r importResult
	json.Unmarshal([]byte(res), &r)
	return r.Message
}

var everything = backupOptions{Nodes: true, Rules: true, Appearance: true, Settings: true}

// An import of the look or of the other settings leaves the targets of the
// rules alone, and so does one that only adds the backup's nodes; importing
// the same backup again adds nothing and says so.
func TestImportKeepsRuleTargets(t *testing.T) {
	s := openTemp(t)
	policy, node := withRules(t, s, 0)
	want := fmt.Sprintf("policy:%d node:%d policy:%d", policy, node, policy)
	full, err := ExportBackup(importOf(everything), "{}")
	if err != nil {
		t.Fatal(err)
	}
	count := func() string {
		return fmt.Sprintf("%d groups, %d nodes, %d policy groups", len(s.Groups()), len(s.Profiles(0)), len(s.Policies()))
	}
	before := count()
	for _, c := range []struct {
		name string
		o    backupOptions
		msg  string
	}{
		{"the look alone", backupOptions{Appearance: true}, "已导入：外观"},
		{"the other settings alone", backupOptions{Settings: true}, "已导入：设置"},
		{"the nodes, added", backupOptions{Nodes: true}, "已导入：更新了 1 个分组代理和 1 个分组，没有新增"},
		{"the rules alone", backupOptions{Rules: true}, "已导入：分流规则"},
		{"the nodes and the rules", backupOptions{Nodes: true, Rules: true}, "已导入：分流规则；更新了 1 个分组代理和 1 个分组，没有新增"},
		{"everything", everything, "已导入：分流规则、外观、设置；更新了 1 个分组代理和 1 个分组，没有新增"},
	} {
		msg := importMessage(t, full, c.o)
		if got := ownTargets(s.Settings()); got != want {
			t.Errorf("%s: targets %q, want %q", c.name, got, want)
		}
		if got := count(); got != before {
			t.Errorf("%s: %s, were %s", c.name, got, before)
		}
		if msg != c.msg {
			t.Errorf("%s: message %q, want %q", c.name, msg, c.msg)
		}
	}
}

// Rules taken from the backup of another device point at what is here under
// the same name; the node list replaced under rules that stay, they find
// their policy group and node in the new list.
func TestImportRulesAcrossDevices(t *testing.T) {
	s := openTemp(t)
	withRules(t, s, 0)
	s.SavePolicy(store.Policy{Name: "only there", Match: store.PolicyKeyword, Keyword: "x", Mode: store.PolicyAuto})
	full, _ := ExportBackup(importOf(everything), "{}")
	rulesOnly, _ := ExportBackup(importOf(backupOptions{Rules: true}), "{}")

	s = openTemp(t) // another phone: the same things under other IDs
	policy, node := withRules(t, s, 3)
	set := s.Settings()
	set.Rules, set.FinalTarget = nil, ""
	s.SaveSettings(set)
	importMessage(t, full, backupOptions{Rules: true})
	if got, want := ownTargets(s.Settings()), fmt.Sprintf("policy:%d node:%d policy:%d", policy, node, policy); got != want {
		t.Errorf("rules from a full backup: %q, want %q", got, want)
	}
	if len(s.Policies()) != 1 {
		t.Errorf("an import of rules changed the node list: %+v", s.Policies())
	}
	// a backup of the rules alone says nothing about what its IDs are
	importMessage(t, rulesOnly, backupOptions{Rules: true})
	if got := ownTargets(s.Settings()); got != "proxy proxy " {
		t.Errorf("rules without a node list: %q", got)
	}

	// the node list replaced, with the rules here (pointing at a policy group
	// that is in the backup and at one that is not)
	importMessage(t, full, backupOptions{Rules: true})
	gone, _ := s.SavePolicy(store.Policy{Name: "only here", Match: store.PolicyKeyword, Keyword: "x", Mode: store.PolicyAuto})
	set = s.Settings()
	set.Rules = append(set.Rules, store.Rule{Kind: "suffix", Values: []string{"c.example"}, Target: store.PolicyTarget(gone.ID)})
	s.SaveSettings(set)
	importMessage(t, full, backupOptions{Nodes: true, Replace: true})
	var newPolicy, newNode int64
	for _, p := range s.Policies() {
		if p.Name == "pick" {
			newPolicy = p.ID
		}
	}
	for _, n := range s.Profiles(0) {
		if n.Name == "home" {
			newNode = n.ID
		}
	}
	if newPolicy == policy || newNode == node {
		t.Fatal("the replaced list was meant to have other IDs")
	}
	if got, want := ownTargets(s.Settings()), fmt.Sprintf("policy:%d node:%d proxy policy:%d", newPolicy, newNode, newPolicy); got != want {
		t.Errorf("after the list was replaced: %q, want %q", got, want)
	}
}

// feed serves a subscription; what it sends can be changed.
type feed struct {
	mu     sync.Mutex
	title  string
	body   string
	server *httptest.Server
}

func newFeed(t *testing.T, title, body string) *feed {
	f := &feed{title: title, body: body}
	f.server = httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		f.mu.Lock()
		defer f.mu.Unlock()
		if f.title != "" {
			w.Header().Set("profile-title", f.title)
		}
		io.WriteString(w, f.body)
	}))
	t.Cleanup(f.server.Close)
	return f
}

func (f *feed) set(title, body string) {
	f.mu.Lock()
	f.title, f.body = title, body
	f.mu.Unlock()
}

const twoNodes = "trojan://pw@a.example.com:443#A\ntrojan://pw@b.example.com:443#B\n"

// A subscription added without a name is called what its server calls it,
// else by its host, whichever of the two functions adds it, and keeps
// following the server; a name that was typed stays.
func TestSubscriptionNames(t *testing.T) {
	s := openTemp(t)
	web := newFeed(t, "base64:5py65Zy6", twoNodes) // 机场
	group := func(i int) store.Group { return s.Groups()[i] }

	// the 订阅链接 dialog with its name left empty
	if _, err := AddSubscription("", web.server.URL+"/s?token=1", ""); err != nil {
		t.Fatal(err)
	}
	if g := group(0); g.Name != "机场" || !g.AutoName || len(s.Profiles(g.ID)) != 2 {
		t.Fatalf("named by the server: %+v", g)
	}
	// the clipboard, a scan, a shared link
	res, err := AddSubscriptionAuto(web.server.URL+"/other", "", "")
	if err != nil || !strings.Contains(res, "机场") || strings.Contains(res, "needName") {
		t.Fatalf("AddSubscriptionAuto: %s %v", res, err)
	}
	if g := group(1); g.Name != "机场" || !g.AutoName {
		t.Errorf("named by the server: %+v", g)
	}
	// the provider renames itself: the next update follows
	web.set("New%20Name", twoNodes)
	if msg, err := UpdateSubscription(group(0).ID, ""); err != nil || !strings.Contains(msg, "“New Name”") {
		t.Fatalf("update: %q %v", msg, err)
	}
	// renamed by hand: the user's from now on; editing something else changes nothing
	g := group(0)
	EditGroup(g.ID, "mine", g.URL, g.UserAgent)
	g = group(1)
	EditGroup(g.ID, g.Name, g.URL, "clash.meta")
	web.set("Third Name", twoNodes)
	UpdateSubscription(group(0).ID, "")
	UpdateSubscription(group(1).ID, "")
	if g := group(0); g.Name != "mine" || g.AutoName {
		t.Errorf("a name given by hand was replaced: %+v", g)
	}
	if g := group(1); g.Name != "Third Name" || !g.AutoName || g.UserAgent != "clash.meta" {
		t.Errorf("an automatic name stopped following: %+v", g)
	}
	// no title: the host; and a name that was typed is the name
	plain := newFeed(t, "", twoNodes)
	AddSubscription("", plain.server.URL+"/s", "")
	AddSubscriptionAuto(plain.server.URL+"/typed", "typed", "")
	if g := group(2); g.Name != "127.0.0.1" || !g.AutoName {
		t.Errorf("no title: named by the host, got %+v", g)
	}
	if g := group(3); g.Name != "typed" || g.AutoName {
		t.Errorf("typed name: %+v", g)
	}
	// subscriptions from before names were marked: called 新订阅 or by the host
	for _, name := range []string{"新订阅", "127.0.0.1"} {
		old, _ := s.AddGroup(store.Group{Name: name, URL: web.server.URL + "/old"})
		UpdateSubscription(old.ID, "")
		if g, _ := s.Group(old.ID); g.Name != "Third Name" || !g.AutoName {
			t.Errorf("an older subscription called %q: %+v", name, g)
		}
	}
	// an address that does not answer adds nothing when it has no name yet
	n := len(s.Groups())
	if _, err := AddSubscriptionAuto("http://127.0.0.1:1/s?token=SECRET", "", ""); err == nil || len(s.Groups()) != n || strings.Contains(err.Error(), "SECRET") {
		t.Errorf("a failed download: %d groups (were %d), %v", len(s.Groups()), n, err)
	}
	// what the app reads to know whether a link names its subscription
	if c := Classify("https://sub.example.com/s?token=1#My%20Air"); !strings.Contains(c, `"named":true`) || !strings.Contains(c, `"name":"My Air"`) {
		t.Errorf("a link with a name: %s", c)
	}
	if c := Classify("https://sub.example.com/s?token=1"); strings.Contains(c, `"named"`) || !strings.Contains(c, `"name":"sub.example.com"`) {
		t.Errorf("a link without a name: %s", c)
	}
}

const twins = "trojan://pw@a.example.com:443#A\ntrojan://pw@a.example.com:443#A again\ntrojan://pw@b.example.com:443#B\ntrojan://pw@a.example.com:443#A\n"

// Duplicates within a subscription are left out and the app can ask which;
// with the switch on they stay, and keep their IDs over updates.
func TestSubscriptionDuplicates(t *testing.T) {
	s := openTemp(t)
	web := newFeed(t, "Air", twins)
	msg, err := AddSubscription("", web.server.URL+"/s", "")
	if err != nil || !strings.Contains(msg, "（去掉了 2 个重复节点）") {
		t.Fatalf("add: %q %v", msg, err)
	}
	g := s.Groups()[0]
	want := fmt.Sprintf(`{"group":"Air","groupId":%d,"count":2,"items":[{"name":"A again","same":"A"},{"name":"A","same":"A"}]}`, g.ID)
	if got := Deduped(g.ID); got != want {
		t.Errorf("Deduped of the group:\n got %s\nwant %s", got, want)
	}
	if got := Deduped(0); got != want {
		t.Errorf("Deduped of the last update: %s", got)
	}
	if got := Deduped(9999); got != "" {
		t.Errorf("Deduped of a group that was not updated: %s", got)
	}

	if err := SaveSettings(`{"keepDuplicates":true}`); err != nil {
		t.Fatal(err)
	}
	msg, err = UpdateSubscription(g.ID, "")
	if err != nil || strings.Contains(msg, "重复") || !strings.Contains(msg, "4 个节点") {
		t.Fatalf("update keeping duplicates: %q %v", msg, err)
	}
	if Deduped(g.ID) != "" || Deduped(0) != "" {
		t.Errorf("nothing was left out, but Deduped says %s", Deduped(g.ID))
	}
	ids := func() []int64 {
		var out []int64
		for _, p := range s.Profiles(g.ID) {
			out = append(out, p.ID)
		}
		return out
	}
	first := ids()
	for i := 0; i < 2; i++ {
		UpdateSubscription(g.ID, "")
		if !slices.Equal(ids(), first) {
			t.Fatalf("IDs changed over an update: %v, were %v", ids(), first)
		}
	}
	SaveSettings(`{"keepDuplicates":false}`)
	if msg, _ := UpdateSubscription(g.ID, ""); !strings.Contains(msg, "（去掉了 2 个重复节点）") || Deduped(g.ID) == "" {
		t.Errorf("update: %q, Deduped %q", msg, Deduped(g.ID))
	}
}

// The whole of a group as a policy group, the keyword condition, and the
// modes the editor offers.
func TestPolicyKinds(t *testing.T) {
	s := openTemp(t)
	sub1, _ := s.AddGroup(store.Group{Name: "机场", URL: "https://a.example/s"})
	var list []store.Profile
	for i := 0; i < store.MaxPolicyMembers+20; i++ {
		list = append(list, vlessNode(fmt.Sprintf("node %03d", i), fmt.Sprintf("n%d.example.com", i)))
	}
	list = append(list, vlessNode("剩余流量：10 GB", "info.example.com"))
	s.ReplaceGroupProfiles(sub1.ID, list, true)

	js, err := PolicyForGroup(sub1.ID)
	var p store.Policy
	json.Unmarshal([]byte(js), &p)
	if err != nil || p.ID == 0 || p.Match != store.PolicyAll || p.Name != "机场" || p.GroupID != sub1.ID || p.Mode != store.PolicyAuto {
		t.Fatalf("policy group of the subscription: %s %v", js, err)
	}
	if !strings.Contains(js, `"match":"all"`) {
		t.Errorf("as the app gets it: %s", js)
	}
	if again, _ := PolicyForGroup(sub1.ID); again != js {
		t.Errorf("asked again: %s", again)
	}
	if n := len(policyMembers(s, p)); n != store.MaxPolicyMembers+20 {
		t.Errorf("%d members, want every node (%d)", n, store.MaxPolicyMembers+20)
	}
	// saved by the editor with 故障转移: it keeps the mode
	p.Mode = store.PolicyFallback
	b, _ := json.Marshal(p)
	saved, err := SavePolicy(string(b))
	if err != nil || !strings.Contains(saved, `"mode":"fallback"`) || !strings.Contains(saved, `"match":"all"`) {
		t.Errorf("saved %s %v", saved, err)
	}
	if _, err := SavePolicy(`{"name":"x","match":"all","mode":"auto"}`); err == nil {
		t.Error("a policy group of a whole group was saved without a group")
	}
	if _, err := PolicyForGroup(9999); err == nil {
		t.Error("a group that is not there got a policy group")
	}

	// the keyword condition: commas for any, spaces for all, a region by its code
	own, _ := s.AddGroup(store.Group{Name: "own"})
	s.AddProfiles(own.ID, []store.Profile{vlessNode("香港 IEPL 01", "a.example.com"), vlessNode("香港 BGP 02", "b.example.com"), vlessNode("东京 IEPL 03", "c.example.com"), vlessNode("US 04", "d.example.com")})
	for keyword, want := range map[string]string{
		"香港 iepl":     "香港 IEPL 01",
		"香港 iepl, us": "香港 IEPL 01,US 04",
		"JP,HK":       "香港 IEPL 01,香港 BGP 02,东京 IEPL 03",
		"jp iepl；04":  "东京 IEPL 03,US 04",
	} {
		q, _ := json.Marshal(store.Policy{Match: store.PolicyKeyword, Keyword: keyword, GroupID: own.ID})
		out, err := PreviewPolicy(string(q))
		if err != nil {
			t.Fatal(err)
		}
		var members []policyMember
		json.Unmarshal([]byte(out), &members)
		var names []string
		for _, m := range members {
			names = append(names, m.Name)
		}
		if got := strings.Join(names, ","); got != want {
			t.Errorf("keyword %q finds %q, want %q", keyword, got, want)
		}
	}
	if _, err := SavePolicy(`{"name":"x","match":"keyword","keyword":" ，; ","mode":"auto"}`); err == nil {
		t.Error("an empty keyword condition was saved")
	}
}

// Copies of a policy group: listed with the one that stays, merged, and the
// flag the app sets once it has asked.
func TestMergeDuplicatePolicies(t *testing.T) {
	s := openTemp(t)
	first, _ := s.SavePolicy(store.Policy{Name: "日本", Match: store.PolicyCountry, Country: "JP", Mode: store.PolicyAuto})
	second, _ := s.SavePolicy(store.Policy{Name: "日本", Match: store.PolicyCountry, Country: "JP", Mode: store.PolicyAuto})
	third, _ := s.SavePolicy(store.Policy{Name: "日本", Match: store.PolicyCountry, Country: "JP", Mode: store.PolicyAuto})
	set := s.Settings()
	set.Rules = []store.Rule{{Kind: "suffix", Values: []string{"a.example"}, Target: store.PolicyTarget(second.ID)}, {Kind: "suffix", Values: []string{"b.example"}, Target: store.PolicyTarget(third.ID)}}
	s.SaveSettings(set)
	s.SetSelectedPolicy(third.ID)

	dups, err := DuplicatePolicies()
	if want := fmt.Sprintf(`[{"name":"日本","count":3,"keep":%d,"drop":[%d,%d],"used":true}]`, second.ID, first.ID, third.ID); err != nil || dups != want {
		t.Fatalf("duplicates: %s %v\nwant %s", dups, err, want)
	}
	res, err := MergeDuplicatePolicies()
	if err != nil || res != `{"removed":2,"rerouted":true}` {
		t.Fatalf("merge: %s %v", res, err)
	}
	if got, want := ownTargets(s.Settings()), fmt.Sprintf("policy:%d policy:%d ", second.ID, second.ID); got != want || s.SelectedPolicy() != second.ID || len(s.Policies()) != 1 {
		t.Errorf("after the merge: targets %q (want %q), connection %d, %d policy groups", got, want, s.SelectedPolicy(), len(s.Policies()))
	}
	if dups, _ := DuplicatePolicies(); dups != "[]" {
		t.Errorf("none left: %s", dups)
	}
	if res, _ := MergeDuplicatePolicies(); res != `{"removed":0,"rerouted":false}` {
		t.Errorf("a second merge: %s", res)
	}
	if err := SaveSettings(`{"dupPoliciesAsked":true}`); err != nil {
		t.Fatal(err)
	}
	if st, _ := State(); !strings.Contains(st, `"dupPoliciesAsked":true`) || !strings.Contains(st, `"keepDuplicates":false`) {
		t.Errorf("the settings as the app gets them: %s", st)
	}
}
