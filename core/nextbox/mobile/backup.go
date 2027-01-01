package nbcore

// Backups, in the format NextBox for Windows (2.0+) reads and writes:
// {"app":"NextBox","version":2,"platform":"android","profiles":<profiles.json>,
// "settings":<settings.json>,"android":{…}}, sealed with a password in the
// envelope of internal/vault. It mirrors the desktop app's backup.go: the
// same three parts (nodes, routing rules, other settings), the same keys,
// and the same rules for a backup from the other system: only the settings
// that mean the same everywhere come along, the home page's routing choice
// stays, and rules the other system cannot use (programs there, apps here)
// are kept as they are so that nothing is lost on the way back.
// Android-only preferences (selected apps and the like) travel under
// "android", which the desktop app keeps without reading.

import (
	"encoding/json"
	"errors"
	"fmt"
	"slices"
	"strings"

	"nextbox/internal/config"
	"nextbox/internal/i18n"
	"nextbox/internal/store"
	"nextbox/internal/vault"
)

const backupPlatform = "android"

type backupDoc struct {
	App      string          `json:"app"`
	Version  int             `json:"version"`
	Platform string          `json:"platform,omitempty"`
	Profiles json.RawMessage `json:"profiles,omitempty"`
	Settings json.RawMessage `json:"settings,omitempty"`
	Android  json.RawMessage `json:"android,omitempty"`
	// Route is 3 from Android 2.0 on, whose rules are checked in their stored
	// order (as on the desktop). Android 1.x routed by a fixed path instead,
	// so rules from its backups are put in that path's order on import.
	Route int `json:"route,omitempty"`
}

// The look of the app (外观), a part of its own (as in the desktop app): a
// backup takes it along by default, also to and from the other system.
var appearanceSettings = []string{
	"theme", "accentColor", "themeStyle", "accentColor2", "language", "lightLevel", "darkLevel", "themeScale", "recentColors",
	"nodeView", "trayItems", "trayScheme", "mica", "solidUI", // the desktop app's, kept for its backups
	"glassLevel", "background", "backgroundOpacity", "backgroundBlur", // the desktop app's too
	"hideServer", "hideRisk",
}

// Other settings that mean the same on every platform (as in the desktop app).
var portableSettings = []string{
	"remoteDns", "remoteDnsBackup", "directDns", "dnsOverrides", "fakeOverSubDns", "enableIpv6", "sniff",
	"stallMonitorOff", "stallQuiet", "stallNoRecover",
	"testUrl", "testTimeout", "testConcurrency", "testMode",
	"subUserAgent", "subUpdateByProxy", "subAutoUpdate", "subUpdateHours", "keepDuplicates",
	"countrySource", "autoCheckUpdate", "updateMode", "sortAfterTest",
	"speedTestUrl", "speedTestSeconds", "speedTestMb",
}

// Settings that make up the routing rules (分流规则), as in the desktop app.
var ruleSettings = []string{
	"routeMode", "blockAds", "adBlockSource", "rules", "scenes", "finalTarget", "schemes", "schemeId", "ruleSetMirror", "bypassResolve", "bypassDns",
	"routeView", "routeHideOff", // how the desktop page looks
	"directRules", "proxyRules", "blockRules", // v1.2 and Android 1.0
}

// backupOptions says what goes into a backup or is taken from one.
type backupOptions struct {
	Nodes      bool   `json:"nodes"`      // groups, nodes, chain proxies, policy groups
	Rules      bool   `json:"rules"`      // routing rules
	Appearance bool   `json:"appearance"` // theme, colours, language, with the Android ones
	Settings   bool   `json:"settings"`   // the other settings, with the Android preferences
	Password   string `json:"password"`   // "" = not encrypted (export) / not given yet (import)
	// Import only: replace the node list instead of adding to it.
	Replace bool `json:"replace"`
}

// ExportBackup makes a backup of the parts options (a backupOptions JSON)
// asks for; android is a JSON object of the Android-only preferences, saved
// with the other settings. It is sealed with the password unless that is
// empty.
func ExportBackup(options, android string) (string, error) {
	var o backupOptions
	if err := json.Unmarshal([]byte(options), &o); err != nil {
		return "", err
	}
	if !o.Nodes && !o.Rules && !o.Appearance && !o.Settings {
		return "", errors.New(i18n.T("请至少选择一项内容"))
	}
	s, err := current()
	if err != nil {
		return "", err
	}
	if err := s.Flush(); err != nil {
		return "", err
	}
	doc := backupDoc{App: "NextBox", Version: 2, Platform: backupPlatform, Route: routeOrdered}
	if o.Nodes {
		if doc.Profiles, err = s.ExportData(); err != nil {
			return "", err
		}
	}
	if o.Rules || o.Appearance || o.Settings {
		raw, err := json.Marshal(s.Settings())
		if err != nil {
			return "", err
		}
		raw, err = keepParts(raw, o)
		if err != nil {
			return "", err
		}
		doc.Settings = raw
	}
	// the Android preferences of the chosen parts (see Prefs.exportJson)
	if (o.Appearance || o.Settings) && json.Valid([]byte(android)) {
		doc.Android = json.RawMessage(android)
	}
	plain, err := json.MarshalIndent(doc, "", "  ")
	if err != nil {
		return "", err
	}
	if o.Password == "" {
		return string(plain), nil
	}
	out, err := vault.Encrypt(plain, o.Password)
	return string(out), err
}

// readBackup opens a backup (or a plain profiles.json). encrypted is true for
// a sealed file; with no password given the document stays empty.
func readBackup(content, password string) (doc backupDoc, encrypted bool, err error) {
	b := []byte(strings.TrimSpace(strings.TrimPrefix(content, string(rune(0xFEFF)))))
	if env, ok := vault.Parse(b); ok {
		encrypted = true
		if env.KDF == vault.KDFWindows {
			return doc, true, errors.New(i18n.T("这是 Windows 版本机加密保存的 profiles.json，不是备份文件：请在电脑上用「导出配置」生成备份"))
		}
		if password == "" {
			return doc, true, nil
		}
		plain, _, err := vault.Decrypt(env, password)
		if errors.Is(err, vault.ErrPassword) {
			return doc, true, errors.New(i18n.T("密码不对，或者文件已损坏"))
		}
		if err != nil {
			return doc, true, err
		}
		b = plain
	}
	if err := json.Unmarshal(b, &doc); err != nil {
		return doc, encrypted, errors.New(i18n.T("不是有效的备份文件"))
	}
	if len(doc.Profiles) == 0 && len(doc.Settings) == 0 {
		// a bare profiles.json
		var probe struct {
			Profiles []json.RawMessage `json:"profiles"`
		}
		if json.Unmarshal(b, &probe) != nil || probe.Profiles == nil {
			return doc, encrypted, errors.New(i18n.T("不是有效的备份文件"))
		}
		doc = backupDoc{App: "NextBox", Profiles: b}
	}
	if doc.Platform == "" && doc.Version == 1 {
		doc.Platform = backupPlatform // only the Android version wrote version 1
	}
	return doc, encrypted, nil
}

type backupInfo struct {
	Encrypted    bool   `json:"encrypted"`
	NeedPassword bool   `json:"needPassword"`
	Platform     string `json:"platform"` // "windows", "android" or ""
	Version      int    `json:"version"`
	HasNodes     bool   `json:"hasNodes"`
	HasRules     bool   `json:"hasRules"`
	HasSettings  bool   `json:"hasSettings"` // settings other than the rules and the look
	// HasAppearance: the backup has the look of the app (backups made before
	// it was a part of its own have it with the other settings).
	HasAppearance bool              `json:"hasAppearance"`
	Summary       store.DataSummary `json:"summary"`
	Rules         int               `json:"rules"` // of every scheme
	Schemes       int               `json:"schemes"`
	// DesktopRules counts the rules by program ("chrome.exe"), which only
	// the desktop app can use; they are kept anyway.
	DesktopRules int `json:"desktopRules"`
	// Scenes lists the scenes that are on and become rule sets here ("ai",
	// "media", see foldScenes).
	Scenes []string `json:"scenes"`
}

// InspectBackup describes a backup before it is imported. An encrypted one
// without password comes back with needPassword set.
func InspectBackup(content, password string) (string, error) {
	doc, encrypted, err := readBackup(content, password)
	if err != nil {
		return "", err
	}
	info := backupInfo{Encrypted: encrypted, Scenes: []string{}}
	if encrypted && password == "" {
		info.NeedPassword = true
		return marshal(info)
	}
	info.Platform, info.Version = doc.Platform, doc.Version
	if len(doc.Profiles) > 0 {
		sum, err := store.SummarizeData(doc.Profiles)
		if err != nil {
			return "", errors.New(i18n.T("备份里的节点数据已损坏"))
		}
		info.HasNodes, info.Summary = true, sum
	}
	if len(doc.Settings) > 0 {
		var keys map[string]json.RawMessage
		if json.Unmarshal(doc.Settings, &keys) != nil {
			return "", errors.New(i18n.T("备份里的设置已损坏"))
		}
		for k := range keys {
			switch settingsPart(k) {
			case "rules":
				info.HasRules = true
			case "appearance":
				info.HasAppearance = true
			default:
				info.HasSettings = true
			}
		}
		set := store.DefaultSettings()
		set.Rules = nil
		if json.Unmarshal(doc.Settings, &set) == nil {
			set.Normalize()
			info.Schemes = set.SchemeCount()
			for _, r := range set.AllRules() {
				switch {
				case r.IsStep():
				case r.Kind == "process":
					info.DesktopRules++
					info.Rules++
				default:
					info.Rules++
				}
			}
			if _, ok := keys["scenes"]; ok {
				for _, sc := range set.Scenes {
					if sc.Enabled && isFolded(sc.ID) {
						info.Scenes = append(info.Scenes, sc.ID)
					}
				}
			}
		}
	}
	return marshal(info)
}

type importResult struct {
	Message string          `json:"message"`
	Android json.RawMessage `json:"android,omitempty"` // Android preferences to apply
}

// ImportBackup imports the parts of a backup that options (a backupOptions
// JSON) asks for. Nodes are added to the list or replace it; the rules of
// the backup replace the current ones, as in the desktop app.
func ImportBackup(content, options string) (string, error) {
	var o backupOptions
	if err := json.Unmarshal([]byte(options), &o); err != nil {
		return "", err
	}
	s, err := current()
	if err != nil {
		return "", err
	}
	doc, encrypted, err := readBackup(content, o.Password)
	if err != nil {
		return "", err
	}
	if encrypted && o.Password == "" {
		return "", errors.New(i18n.T("请输入备份密码"))
	}
	if (o.Rules || o.Appearance || o.Settings) && len(doc.Settings) > 0 {
		// only the parts the backup has: a backup of the other settings must
		// not clear the rules here (nor turn ad blocking off)
		var in map[string]json.RawMessage
		if json.Unmarshal(doc.Settings, &in) != nil {
			return "", unchanged(errors.New(i18n.T("备份里的设置已损坏")))
		}
		has := map[string]bool{}
		for k := range in {
			has[settingsPart(k)] = true
		}
		o.Rules = o.Rules && has["rules"]
		o.Appearance = o.Appearance && has["appearance"]
		o.Settings = o.Settings && has["settings"]
	}
	takeNodes := o.Nodes && len(doc.Profiles) > 0
	takeSettings := (o.Rules || o.Appearance || o.Settings) && len(doc.Settings) > 0
	if !takeNodes && !takeSettings {
		return "", errors.New(i18n.T("备份里没有选中的内容"))
	}
	// Everything that can be wrong with the backup is found before anything
	// of it is taken (3.1.1). Before, the node list went in first: a backup
	// whose settings could not be read answered "the settings are damaged"
	// with the list already replaced by the backup's, and the rules here
	// pointing at nodes that were gone.
	var sum store.DataSummary
	if takeNodes {
		if sum, err = store.SummarizeData(doc.Profiles); err != nil {
			return "", unchanged(errors.New(i18n.T("备份里的节点数据已损坏")))
		}
	}
	var keys []string
	var next store.Settings
	if takeSettings {
		cur := s.Settings()
		keys = importKeys(doc, o)
		if next, err = mergeSettings(cur, doc.Settings, keys, o.Rules); err != nil {
			return "", unchanged(err)
		}
		if next.RemoteDNSBackup != cur.RemoteDNSBackup {
			if err := config.CheckBackupDNS(next.RemoteDNSBackup); err != nil {
				return "", unchanged(err)
			}
		}
	}
	// And what is here is kept until all of it is in: a step that fails
	// after the first (a file that cannot be written) puts it back.
	snap, err := s.Snapshot()
	if err != nil {
		return "", unchanged(err)
	}
	undo := func(err error) (string, error) {
		if rerr := s.Restore(snap); rerr != nil {
			// (then "nothing changed" would not be true)
			return "", fmt.Errorf("%w (%v)", err, rerr)
		}
		return "", unchanged(err)
	}
	var done []string // the parts taken besides the node list
	nodes := ""       // what happened to the node list
	var res importResult
	var ids store.IDMap
	imported := false
	if takeNodes {
		m, err := s.ImportData(doc.Profiles, o.Replace)
		if err != nil {
			return undo(fmt.Errorf(i18n.T("导入节点失败: %w"), err))
		}
		ids, imported = m, true
		nodes = ids.Stats.Told(sum.Nodes + sum.Chains)
	}
	if takeSettings {
		if o.Rules && doc.Platform == backupPlatform && doc.Route < routeOrdered {
			next = migrateRules(next, legacyDirectOnly(doc.Android))
		}
		// the rules of the backup are in its IDs: what those are here comes
		// from the import of its node list, or, when that was not imported,
		// from finding its policy groups and nodes here (none for a backup
		// without a node list: its rules then go to the selected node, as
		// they always did). Rules that stayed are right as they are, unless
		// the list under them was replaced.
		theirs := ids
		if !imported && len(doc.Profiles) > 0 {
			theirs, _ = s.MatchData(doc.Profiles)
		}
		store.RemapImported(&next, theirs, ids, o.Rules, slices.Contains(keys, "trayHiddenGroups"), slices.Contains(keys, "dnsOverrides"))
		if o.Rules {
			foldScenes(&next)
		}
		if o.Settings {
			legacyTestMode(&next, doc)
		}
		next.TunEnabled = true // the phone always runs as a VPN (3.0), whatever a backup of 2.x says
		if err := s.SaveSettings(next); err != nil {
			return undo(err)
		}
		if o.Rules {
			done = append(done, i18n.T("分流规则"))
		}
		if o.Appearance {
			done = append(done, i18n.T("外观"))
		}
		if o.Settings {
			done = append(done, i18n.T("设置"))
		}
		// the app applies the Android preferences of the chosen parts: only
		// now that the rest is in
		if (o.Appearance || o.Settings) && len(doc.Android) > 0 && json.Valid(doc.Android) {
			res.Android = doc.Android
		}
	} else if imported {
		// only the node list: the routing here stays, and has to find its
		// policy groups and nodes again when the list under it was replaced
		if set := s.Settings(); store.RemapImported(&set, ids, ids, false, false, false) {
			if err := s.SaveSettings(set); err != nil {
				return undo(err)
			}
		}
	}
	s.Flush()
	res.Message = store.ImportMessage(nodes, done, ids.Stats)
	return marshal(res)
}

// unchanged is the error of an import that took nothing: it says so, since
// "failed" alone leaves the user wondering what of the backup is in now.
func unchanged(err error) error {
	return fmt.Errorf(i18n.T("没有导入，原来的节点和设置都没有改动: %w"), err)
}

// legacyTestMode takes the speed test method of a backup made before it was
// a shared setting (the "latencyMode" of the Android preferences).
func legacyTestMode(s *store.Settings, doc backupDoc) {
	var in map[string]json.RawMessage
	json.Unmarshal(doc.Settings, &in)
	if _, ok := in["testMode"]; ok {
		return
	}
	var prefs struct {
		LatencyMode string `json:"latencyMode"`
	}
	if json.Unmarshal(doc.Android, &prefs) == nil && (prefs.LatencyMode == store.TestTCP || prefs.LatencyMode == store.TestURL) {
		s.TestMode = prefs.LatencyMode
	}
}

// mergeSettings applies the given keys of an imported settings document (all
// of them for keys == nil, except the rules unless withRules). It is the
// desktop app's mergeSettings.
func mergeSettings(cur store.Settings, imported json.RawMessage, keys []string, withRules bool) (store.Settings, error) {
	var in map[string]json.RawMessage
	if err := json.Unmarshal(imported, &in); err != nil {
		return cur, errors.New(i18n.T("备份里的设置已损坏"))
	}
	b, _ := json.Marshal(cur)
	var out map[string]json.RawMessage
	json.Unmarshal(b, &out)
	for k, v := range in {
		if keys != nil && !slices.Contains(keys, k) {
			continue
		}
		if keys == nil && !withRules && slices.Contains(ruleSettings, k) {
			continue
		}
		out[k] = v
	}
	// a backup from before 2.6 has the resolve choice under its old key
	if _, old := out["bypassDns"]; old {
		if _, cur := in["bypassResolve"]; !cur {
			if _, took := in["bypassDns"]; took {
				delete(out, "bypassResolve")
			}
		}
	}
	// levels of a backup made before the v2.1 scales are converted (see
	// store.Settings.ThemeScale)
	_, light := in["lightLevel"]
	_, dark := in["darkLevel"]
	if _, scale := in["themeScale"]; (light || dark) && !scale && (keys == nil || slices.Contains(keys, "lightLevel")) {
		out["themeScale"] = json.RawMessage("0")
	}
	if withRules {
		// rules from the backup replace the current ones
		if _, ok := in["rules"]; !ok {
			out["rules"] = json.RawMessage("[]")
		}
		// so does its last step (a backup without one: the selected node)
		if _, ok := in["finalTarget"]; !ok {
			out["finalTarget"] = json.RawMessage(`""`)
		}
		// and its schemes (a backup made before there were any has one)
		if _, ok := in["schemes"]; !ok {
			delete(out, "schemes")
			delete(out, "schemeId")
		}
	}
	b, _ = json.Marshal(out)
	next := store.DefaultSettings()
	if err := json.Unmarshal(b, &next); err != nil {
		return cur, errors.New(i18n.T("备份里的设置已损坏"))
	}
	next.Normalize()
	return next, nil
}

// routeOrdered marks backups whose rules are checked in their stored order.
const routeOrdered = 3

// legacyDirectOnly reports whether the Android preferences of a 1.x backup
// chose "everything direct" (a scope then, a routing mode since 2.0).
func legacyDirectOnly(android json.RawMessage) bool {
	var p struct {
		RouteScope string `json:"routeScope"`
	}
	return json.Unmarshal(android, &p) == nil && p.RouteScope == "direct"
}

// settingsPart names the part of a backup a settings key belongs to:
// "rules", "appearance" or "settings" (the other settings).
func settingsPart(key string) string {
	switch {
	case slices.Contains(ruleSettings, key):
		return "rules"
	case slices.Contains(appearanceSettings, key):
		return "appearance"
	}
	return "settings"
}

// keepParts keeps the settings keys of the parts o asks for.
func keepParts(raw []byte, o backupOptions) ([]byte, error) {
	var m map[string]json.RawMessage
	if err := json.Unmarshal(raw, &m); err != nil {
		return nil, err
	}
	want := map[string]bool{"rules": o.Rules, "appearance": o.Appearance, "settings": o.Settings}
	for k := range m {
		if !want[settingsPart(k)] {
			delete(m, k)
		}
	}
	return json.Marshal(m)
}

// importKeys lists the settings keys of a backup to apply for the parts o
// asks for. From the other system only what means the same here is taken:
// the routing mode stays the home page's choice, and how the rules page
// looks there (its view, steps that are off hidden) is not this page's look.
// The path here shows fewer steps than the desktop's: with "hidden when off"
// brought over, a step that is off could not be found to be turned on.
func importKeys(doc backupDoc, o backupOptions) []string {
	var in map[string]json.RawMessage
	json.Unmarshal(doc.Settings, &in)
	same := doc.Platform == backupPlatform
	keys := []string{} // not nil: mergeSettings takes nil for "everything"
	for k := range in {
		switch settingsPart(k) {
		case "rules":
			if o.Rules && (same || (k != "routeMode" && k != "routeView" && k != "routeHideOff")) {
				keys = append(keys, k)
			}
		case "appearance":
			if o.Appearance {
				keys = append(keys, k)
			}
		default:
			if o.Settings && (same || slices.Contains(portableSettings, k)) {
				keys = append(keys, k)
			}
		}
	}
	return keys
}
