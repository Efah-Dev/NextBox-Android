package nbcore

// Rule-sets, in words for the app: the catalogue of the site categories and
// IP regions there are, which rule-sets the settings ask for and cannot be
// used, and which of them the config that was last built went without.

import (
	_ "embed"
	"maps"
	"os"
	"path/filepath"
	"sync"

	"nextbox/internal/config"
	"nextbox/internal/ruleset"
	"nextbox/internal/store"
)

// The catalogue the desktop app has too (shared/rule-sets.json there;
// scripts/sync-android.ps1 copies it).
//
//go:embed rule-sets.json
var ruleSetsJSON []byte

func init() { ruleset.LoadCatalog(ruleSetsJSON) }

// RuleSetCatalog is, as JSON, the site categories and IP regions there are:
// {"version": the day the lists were taken, "geosite": [every site category],
// "geoip": [every IP region], "bundled": [the rule-sets inside the app, as
// tags], "common": [the site categories to offer first, in order], "hints":
// {category: what it is, in a few words of Simplified Chinese or a name}}.
// A rule that names a category or a region outside these lists is refused
// when it is saved (SaveRules, SaveSettings).
func RuleSetCatalog() string { return string(ruleSetsJSON) }

var (
	ruleSetNoteMu  sync.Mutex
	ruleSetWhy     = map[string]string{}   // why the last download of a rule-set failed, by tag
	ruleSetsUnused []config.MissingRuleSet // what the config last built went without
)

// noteRuleSet remembers why the last download of a rule-set failed (nil: it
// did not), for the lists that say which rule-sets are missing.
func noteRuleSet(tag string, err error) {
	ruleSetNoteMu.Lock()
	defer ruleSetNoteMu.Unlock()
	if err == nil {
		delete(ruleSetWhy, tag)
		return
	}
	ruleSetWhy[tag] = err.Error()
}

// missingRuleSets names the rule-sets of tags with the reason each is not
// there.
func missingRuleSets(set store.Settings, tags []string) []config.MissingRuleSet {
	ruleSetNoteMu.Lock()
	why := maps.Clone(ruleSetWhy)
	ruleSetNoteMu.Unlock()
	return config.NameRuleSets(set, tags, why)
}

func setRuleSetsUnused(set store.Settings, tags []string) {
	list := missingRuleSets(set, tags)
	ruleSetNoteMu.Lock()
	ruleSetsUnused = list
	ruleSetNoteMu.Unlock()
}

// RuleSetsUnused is, as a JSON array, the rule-sets the config last built
// (BuildConfig) went without, because their files are missing or are no
// rule-sets: [{"name": what the user knows it by (the name of the rule set
// or rule that uses it, else the category, or the file an address names),
// "tag": "geosite-netflix" | "url-…", "reason": why, in a few words}]. The
// rules that use them match less than the user thinks, or nothing, and the
// app says so after it started the core. "[]" after a clean build.
func RuleSetsUnused() string {
	ruleSetNoteMu.Lock()
	defer ruleSetNoteMu.Unlock()
	if len(ruleSetsUnused) == 0 {
		return "[]"
	}
	b, _ := marshal(ruleSetsUnused)
	return b
}

type ruleSetStatus struct {
	Needed    int                     `json:"needed"`
	Present   int                     `json:"present"`
	UpdatedAt int64                   `json:"updatedAt"`
	Missing   []config.MissingRuleSet `json:"missing"`
}

// RuleSetStatus looks at the rule-sets the current settings use, as the
// desktop app's method of that name does. JSON: {"needed": how many the
// settings need, "present": how many of those are there, "updatedAt": when
// the newest of them was written (unix seconds, 0 for none), "missing":
// [{"name", "tag", "reason"}] the ones that are not there (as RuleSetsUnused
// names them)}.
func RuleSetStatus(ruleSetDir string) (string, error) {
	s, err := current()
	if err != nil {
		return "", err
	}
	set := phoneSettings(s.Settings())
	names := config.RequiredRuleSets(set)
	missing := config.MissingRuleSets(ruleSetDir, names)
	st := ruleSetStatus{Needed: len(names), Present: len(names) - len(missing), Missing: missingRuleSets(set, missing)}
	for _, n := range names {
		if fi, err := os.Stat(filepath.Join(ruleSetDir, n+".srs")); err == nil && config.HasRuleSet(ruleSetDir, n) {
			if t := fi.ModTime().Unix(); t > st.UpdatedAt {
				st.UpdatedAt = t
			}
		}
	}
	return marshal(st)
}
