package nbcore

import (
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"

	"nextbox/internal/config"
	"nextbox/internal/ruleset"
	"nextbox/internal/store"
)

// fakeCompiler stands in for the sing-box side (package nbtest, which the
// tests of this package do not link): compiling writes a binary of the
// source.
func fakeCompiler(t *testing.T) {
	t.Helper()
	compilerMu.Lock()
	compile, decompile := ruleSetCompiler, ruleSetDecompiler
	compilerMu.Unlock()
	t.Cleanup(func() { SetRuleSetCompilerFunc(compile); SetRuleSetDecompilerFunc(decompile) })
	SetRuleSetCompilerFunc(func(src, dest string) error {
		b, err := os.ReadFile(src)
		if err != nil {
			return err
		}
		var doc struct {
			Rules []json.RawMessage `json:"rules"`
		}
		if json.Unmarshal(b, &doc) != nil || doc.Rules == nil {
			return fmt.Errorf("not a rule-set")
		}
		return os.WriteFile(dest, append([]byte("SRS\x03"), b...), 0o644)
	})
	SetRuleSetDecompilerFunc(nil)
}

func ruleSetSite(t *testing.T) *httptest.Server {
	source := `{"version":2,"rules":[{"domain_suffix":["a.example","b.example"],"ip_cidr":["10.0.0.0/8"]}]}`
	web := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/owner/repo/blob/main/ads.list": // the page that shows a file
			w.Header().Set("Content-Type", "text/html; charset=utf-8")
			io.WriteString(w, "<!DOCTYPE html>\n<html><body><table><tr><td>ads.example.com</td></tr></table></body></html>")
		case "/owner/repo/main/ads.list":
			w.Header().Set("Content-Type", "text/plain; charset=utf-8")
			io.WriteString(w, "# ads\n+.ads.example.com\ntrack.example.org\nDOMAIN-KEYWORD,adserver\n192.0.2.0/24\nGEOIP,CN\nIP-ASN,13335\n")
		case "/binary.srs":
			io.WriteString(w, "SRS\x03"+source)
		default:
			http.NotFound(w, r)
		}
	}))
	t.Cleanup(web.Close)
	return web
}

// The check of a rule-set address looks at what the address answers with
// and says what it found.
func TestInspectRuleSetURL(t *testing.T) {
	openTemp(t)
	fakeCompiler(t)
	web := ruleSetSite(t)
	dir := t.TempDir()
	for path, want := range map[string]string{"/owner/repo/blob/main/ads.list": "这个地址返回的是网页，不是规则文件", "/nowhere": "HTTP 404"} {
		res, err := InspectRuleSetURL(dir, web.URL+path, "")
		if err == nil || !strings.Contains(err.Error(), want) || res != "" {
			t.Errorf("%s: want it refused (%s), got %s %v", path, want, res, err)
		}
		if config.HasRuleSet(dir, config.URLRuleSetTag(web.URL+path)) || CheckRuleSetURL(dir, web.URL+path, "") == nil {
			t.Errorf("%s: refused, and it counts as there", path)
		}
	}
	list := web.URL + "/owner/repo/main/ads.list"
	res, err := InspectRuleSetURL(dir, " "+list+" ", "")
	if want := `{"url":"` + list + `","rewritten":false,"format":"clash","domains":3,"ips":1,"other":0,"skipped":2,"skippedKinds":["GEOIP","IP-ASN"]}`; err != nil || res != want {
		t.Errorf("a Clash list: %v\n got %s\nwant %s", err, res, want)
	}
	if !config.HasRuleSet(dir, config.URLRuleSetTag(list)) || CheckRuleSetURL(dir, list, "") != nil {
		t.Error("looked at and found good, but it does not count as there")
	}
	// a binary rule-set cannot be counted without the sing-box side's help…
	binary := web.URL + "/binary.srs"
	res, err = InspectRuleSetURL(dir, binary, "")
	if want := `{"url":"` + binary + `","rewritten":false,"format":"binary","domains":-1,"ips":-1,"other":-1,"skipped":0,"skippedKinds":[]}`; err != nil || res != want {
		t.Errorf("a binary rule-set: %v\n got %s\nwant %s", err, res, want)
	}
	// …and is counted with it
	SetRuleSetDecompilerFunc(func(path string) (string, error) {
		b, err := os.ReadFile(path)
		return string(b[4:]), err
	})
	if res, err = InspectRuleSetURL(dir, binary, ""); err != nil || !strings.Contains(res, `"format":"binary","domains":2,"ips":1,"other":0`) {
		t.Errorf("a binary rule-set, read back: %s %v", res, err)
	}
	// the address of a page on GitHub is the address of its file when it is saved
	if got := store.NormalizeValue(store.KindURL, "https://github.com/owner/repo/blob/main/ads.list"); got != "https://raw.githubusercontent.com/owner/repo/main/ads.list" {
		t.Errorf("page address: %s", got)
	}
}

// A file an earlier version wrote from whatever its address answered with is
// not there; the config that is built says which rule-sets it went without,
// and the status names them with the reason.
func TestRuleSetsUnused(t *testing.T) {
	s := openTemp(t)
	fakeCompiler(t)
	web := ruleSetSite(t)
	dir := t.TempDir()
	good, page := web.URL+"/owner/repo/main/ads.list", web.URL+"/owner/repo/blob/main/ads.list"
	g, _ := s.AddGroup(store.Group{Name: "g"})
	nodes, _ := s.AddProfiles(g.ID, []store.Profile{vlessNode("n", "node.example.com")})
	s.SetSelected(nodes[0].ID)
	rules, _ := json.Marshal([]store.Rule{
		{Kind: store.KindSet, Name: "我的广告", Target: store.TargetBlock, Items: []store.RuleItem{{Kind: store.KindURL, Values: []string{good}}}},
		{Kind: store.KindSet, Name: "另一个", Target: store.TargetBlock, Items: []store.RuleItem{{Kind: store.KindURL, Values: []string{page}}}},
	})
	if err := SaveRules(string(rules), ""); err != nil {
		t.Fatal(err)
	}
	if err := SetRouteMode("rule"); err != nil {
		t.Fatal(err)
	}
	goodTag, pageTag := config.URLRuleSetTag(good), config.URLRuleSetTag(page)
	for _, tag := range []string{goodTag, pageTag} { // as the version before left them
		os.WriteFile(filepath.Join(dir, tag+".srs"), []byte("SRS\x03old"), 0o644)
	}
	if RuleSetsUnused() != "[]" {
		t.Fatalf("before any config: %s", RuleSetsUnused())
	}
	var st ruleSetStatus
	js, err := RuleSetStatus(dir)
	json.Unmarshal([]byte(js), &st)
	// (the third rule-set needed is the bundled list of foreign sites)
	if err != nil || st.Needed != 3 || st.Present != 0 || len(st.Missing) != 3 {
		t.Fatalf("status before: %s %v", js, err)
	}

	cfg, err := BuildConfig(dir, "")
	if err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(cfg, goodTag) || strings.Contains(cfg, pageTag) {
		t.Errorf("the config uses the wrong rule-sets (good %s, page %s)", goodTag, pageTag)
	}
	if b, _ := os.ReadFile(filepath.Join(dir, goodTag+".srs")); strings.Contains(string(b), "old") {
		t.Error("the old file was kept instead of the new download")
	}
	unused := RuleSetsUnused()
	if !strings.HasPrefix(unused, `[{"name":"另一个","tag":"`+pageTag+`","reason":"这个地址返回的是网页`) || strings.Count(unused, `"tag"`) != 1 {
		t.Errorf("unused: %s", unused)
	}
	js, _ = RuleSetStatus(dir)
	if !strings.Contains(js, `"needed":3,"present":2,`) || !strings.Contains(js, `"missing":[{"name":"另一个","tag":"`+pageTag+`","reason":"这个地址返回的是网页`) || strings.Contains(js, `"updatedAt":0`) {
		t.Errorf("status after: %s", js)
	}
	// nothing new to get: the refresh has nothing to report
	if n, _ := RefreshRuleSets(dir, ""); n != 0 {
		t.Errorf("the refresh says %d rule-sets came", n)
	}
	// the address is put right: the next config is clean
	rules, _ = json.Marshal([]store.Rule{{Kind: store.KindSet, Name: "我的广告", Target: store.TargetBlock, Items: []store.RuleItem{{Kind: store.KindURL, Values: []string{good}}}}})
	SaveRules(string(rules), "")
	if _, err := BuildConfig(dir, ""); err != nil || RuleSetsUnused() != "[]" {
		t.Errorf("a clean config: %s %v", RuleSetsUnused(), err)
	}
}

// The catalogue the app offers names from, and the names it refuses.
func TestRuleSetCatalog(t *testing.T) {
	s := openTemp(t)
	var c ruleset.Catalog
	if err := json.Unmarshal([]byte(RuleSetCatalog()), &c); err != nil {
		t.Fatal(err)
	}
	if len(c.Geosite) < 1500 || len(c.GeoIP) < 200 || len(c.Common) < 30 || c.Hints["netflix"] != "Netflix" || c.Version == "" {
		t.Fatalf("catalogue: %d site categories, %d IP regions, %d common, version %q", len(c.Geosite), len(c.GeoIP), len(c.Common), c.Version)
	}
	if err := ruleset.CheckCatalog(c); err != nil {
		t.Error(err)
	}
	rule := func(kind, value string) string {
		b, _ := json.Marshal([]store.Rule{{Kind: kind, Values: []string{value}, Target: store.TargetProxy}})
		return string(b)
	}
	if err := SaveRules(rule("geosite", "netfilx"), ""); err == nil || err.Error() != "没有「netfilx」这个网站分类" {
		t.Errorf("a site category that does not exist: %v", err)
	}
	if err := SaveRules(rule("geoip", "zz"), ""); err == nil || err.Error() != "没有「zz」这个 IP 归属地" {
		t.Errorf("an IP region that does not exist: %v", err)
	}
	if err := SaveSettings(`{"rules":` + rule("geosite", "yuotube") + `}`); err == nil || !strings.Contains(err.Error(), "yuotube") {
		t.Errorf("through the settings: %v", err)
	}
	for _, ok := range [][2]string{{"geosite", "netflix"}, {"geosite", "category-games@cn"}, {"geoip", "jp"}} {
		if err := SaveRules(rule(ok[0], ok[1]), ""); err != nil {
			t.Errorf("%s %s: %v", ok[0], ok[1], err)
		}
	}
	// a name that is in the settings already (from a backup, or from before
	// there was a catalogue) does not stand in the way of saving
	set := s.Settings()
	set.Rules = []store.Rule{{Kind: "geosite", Values: []string{"netfilx"}, Target: store.TargetProxy}}
	if err := s.SaveSettings(set); err != nil {
		t.Fatal(err)
	}
	if err := SaveSettings(`{"theme":"dark"}`); err != nil {
		t.Errorf("settings that had the name already: %v", err)
	}
	both, _ := json.Marshal([]store.Rule{{Kind: "geosite", Values: []string{"netfilx"}, Target: store.TargetProxy}, {Kind: "geosite", Values: []string{"netflix"}, Target: store.TargetProxy}})
	if err := SaveRules(string(both), ""); err != nil {
		t.Errorf("rules that keep the old name: %v", err)
	}
}
