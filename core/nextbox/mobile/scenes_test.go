package nbcore

import (
	"encoding/json"
	"slices"
	"strings"
	"testing"

	"nextbox/internal/config"
	"nextbox/internal/store"
)

// The AI and streaming scenes that were on become rule sets in their place,
// with their target; routing stays the same.
func TestFoldScenes(t *testing.T) {
	s := store.DefaultSettings()
	s.RouteMode = "rule"
	for i := range s.Scenes {
		switch s.Scenes[i].ID {
		case "ai":
			s.Scenes[i].Enabled, s.Scenes[i].Target = true, "direct"
		case "media":
			s.Scenes[i].Enabled = true
		case "games":
			s.Scenes[i].Enabled = true
		}
	}
	s.Normalize()
	if !foldScenes(&s) {
		t.Fatal("nothing folded")
	}
	s.Normalize()
	if foldScenes(&s) {
		t.Fatal("folded twice")
	}
	sets := map[string]store.Rule{}
	pos := map[string]int{}
	for i, r := range s.Rules {
		if r.IsSet() {
			sets[r.Name] = r
			pos[r.Name] = i
		}
		if r.Kind == store.KindScene {
			pos["scene:"+r.Values[0]] = i
		}
	}
	ai, media := sets["AI 服务"], sets["流媒体"]
	if ai.Target != "direct" || len(ai.Items) != 1 || ai.Items[0].Values[0] != "category-ai-!cn" {
		t.Fatalf("ai = %+v", ai)
	}
	if media.Target != store.TargetProxy || len(media.Items[0].Values) != 7 {
		t.Fatalf("media = %+v", media)
	}
	if pos["AI 服务"] != pos["scene:ai"]-1 || pos["流媒体"] != pos["scene:media"]-1 {
		t.Fatalf("not in the scenes' places: %v", pos)
	}
	for _, sc := range s.Scenes {
		if (sc.ID == "ai" || sc.ID == "media") && sc.Enabled {
			t.Fatalf("%s still on", sc.ID)
		}
		if sc.ID == "games" && !sc.Enabled {
			t.Fatal("games is kept for Windows")
		}
	}

	// the phone routes the sites by the new rule sets; game downloads not
	need := strings.Join(config.RequiredRuleSets(phoneSettings(s)), ",")
	for _, want := range []string{"geosite-category-ai-!cn", "geosite-netflix"} {
		if !strings.Contains(need, want) {
			t.Errorf("rule-sets %s lack %s", need, want)
		}
	}
	if strings.Contains(need, "games") {
		t.Errorf("game downloads are routed on the phone: %s", need)
	}
}

// A Windows backup with the AI scene on: the inspection says it becomes a
// rule set, and the import makes it one.
func TestFoldScenesOnImport(t *testing.T) {
	s := openTemp(t)
	info, _ := InspectBackup(windowsBackup, "")
	if !strings.Contains(info, `"scenes":["ai"]`) {
		t.Fatalf("inspect: %s", info)
	}
	if _, err := ImportBackup(windowsBackup, opts(false, true, false, "", false)); err != nil {
		t.Fatal(err)
	}
	var b []byte
	b, _ = json.Marshal(s.Settings().Rules)
	if !strings.Contains(string(b), `"name":"AI 服务"`) {
		t.Fatalf("rules: %s", b)
	}
}

// setSites returns the sites of the rule set called name ("" when there is
// none), joined.
func setSites(rules []store.Rule, name string) string {
	for _, r := range rules {
		if r.IsSet() && r.Name == name && len(r.Items) == 1 {
			return strings.Join(r.Items[0].Values, ",")
		}
	}
	return ""
}

// A scene narrowed to some of its services (Only) becomes a rule set of
// those services, not of the whole category.
func TestFoldScenesOnly(t *testing.T) {
	s := store.DefaultSettings()
	s.RouteMode = "rule"
	for i := range s.Scenes {
		switch s.Scenes[i].ID {
		case "ai":
			s.Scenes[i].Enabled, s.Scenes[i].Only = true, []string{"claude", "chatgpt"}
		case "media":
			s.Scenes[i].Enabled, s.Scenes[i].Only = true, []string{"youtube"}
		}
	}
	s.Normalize()
	if !foldScenes(&s) {
		t.Fatal("nothing folded")
	}
	s.Normalize()
	if got := setSites(s.Rules, "流媒体"); got != "youtube" {
		t.Errorf("media = %q, want youtube", got)
	}
	if got := setSites(s.Rules, "AI 服务"); got != "openai,anthropic" {
		t.Errorf("ai = %q, want openai,anthropic", got)
	}
	need := config.RequiredRuleSets(phoneSettings(s))
	if !slices.Contains(need, "geosite-youtube") || slices.Contains(need, "geosite-netflix") || slices.Contains(need, "geosite-category-ai-!cn") {
		t.Errorf("rule-sets = %v", need)
	}

	// every service picked is the whole category again, as on the desktop
	s = store.DefaultSettings()
	s.RouteMode = "rule"
	for i := range s.Scenes {
		if s.Scenes[i].ID == "media" {
			s.Scenes[i].Enabled, s.Scenes[i].Only = true, []string{"youtube", "netflix", "disney", "spotify", "hbo", "primevideo", "tiktok"}
		}
	}
	s.Normalize()
	foldScenes(&s)
	if got := setSites(s.Rules, "流媒体"); strings.Count(got, ",") != 6 {
		t.Errorf("media with every service = %q", got)
	}
}

// A scheme that is not in use is folded too: using it later must not leave
// its scene hidden and without a rule.
func TestFoldScenesOfStoredSchemes(t *testing.T) {
	s := store.DefaultSettings()
	s.RouteMode = "rule"
	s.Normalize()
	id := s.AddScheme("two", -1)
	if id < 0 {
		t.Fatal("no scheme")
	}
	// the scheme as a backup from Windows carries it: YouTube only
	found := false
	for i := range s.Schemes {
		if s.Schemes[i].ID != id {
			continue
		}
		for j := range s.Schemes[i].Scenes {
			if s.Schemes[i].Scenes[j].ID == "media" {
				s.Schemes[i].Scenes[j].Enabled, s.Schemes[i].Scenes[j].Only = true, []string{"youtube"}
				found = true
			}
		}
	}
	if !found {
		t.Fatal("the stored scheme has no media scene")
	}
	if !foldScenes(&s) {
		t.Fatal("the stored scheme was not folded")
	}
	if foldScenes(&s) {
		t.Fatal("folded twice")
	}
	if setSites(s.Rules, "流媒体") != "" {
		t.Fatal("the scheme in use got the other scheme's rule set")
	}
	if !s.UseScheme(id) {
		t.Fatal("use")
	}
	if foldScenes(&s) {
		t.Fatal("something was left to fold after the switch")
	}
	if got := setSites(s.Rules, "流媒体"); got != "youtube" {
		t.Errorf("media after the switch = %q, want youtube", got)
	}
	need := config.RequiredRuleSets(phoneSettings(s))
	if !slices.Contains(need, "geosite-youtube") || slices.Contains(need, "geosite-netflix") {
		t.Errorf("rule-sets after the switch = %v", need)
	}
}
