package nbcore

// Routing as NextBox for Windows has it (2.0): the routing mode (global,
// rule, direct), and in rule mode the steps of the route in the order the
// user gives them — ad blocking, the scenes, rules and rule sets — between
// the fixed first step (LAN addresses) and the fixed last one (everything
// else). The rules, their order and the config built from them are the
// shared ones (internal/store, internal/config), so the two apps route the
// same way and backups move between them unchanged.

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"net"
	"path/filepath"
	"regexp"
	"slices"
	"strings"
	"sync"
	"syscall"
	"time"

	"nextbox/internal/config"
	"nextbox/internal/i18n"
	"nextbox/internal/store"
)

// SetRouteMode sets the routing mode: "global", "rule" or "direct".
func SetRouteMode(mode string) error {
	s, err := current()
	if err != nil {
		return err
	}
	switch mode {
	case "global", "rule", "direct":
	default:
		return fmt.Errorf("unknown routing mode %q", mode)
	}
	set := s.Settings()
	set.RouteMode = mode
	return s.SaveSettings(set)
}

// SaveRules replaces the rules (JSON list of store.Rule as State gives them,
// in the order they are checked, the places of ad blocking and the scenes
// included) and the scenes (JSON list of store.Scene; "" keeps them).
func SaveRules(js, scenes string) error {
	s, err := current()
	if err != nil {
		return err
	}
	var rules []store.Rule
	if err := json.Unmarshal([]byte(js), &rules); err != nil {
		return err
	}
	for i := range rules {
		if rules[i].IsStep() { // a place only: as store.placeSteps writes it
			rules[i].Target, rules[i].Disabled = "", false
		}
	}
	set := s.Settings()
	set.Rules = rules
	if scenes != "" {
		var sc []store.Scene
		if err := json.Unmarshal([]byte(scenes), &sc); err != nil {
			return err
		}
		set.Scenes = sc
	}
	// a site category or an IP region that does not exist is refused, by name
	if err := config.CheckRuleNames(s.Settings(), set); err != nil {
		return err
	}
	return s.SaveSettings(set)
}

// ---------------------------------------------------------------- protected sockets

// SocketProtector keeps a socket out of the VPN (VpnService.protect). The
// app runs inside its own VPN, so the route tester's DNS lookups would
// otherwise be answered by the core (FakeIP addresses for proxied domains).
type SocketProtector interface {
	Protect(fd int32) bool
}

var (
	protectorMu sync.Mutex
	protector   SocketProtector
)

// SetSocketProtector is called by the VPN service when it starts (and with
// nil when it stops).
func SetSocketProtector(p SocketProtector) {
	protectorMu.Lock()
	protector = p
	protectorMu.Unlock()
}

func protectedDialer() *net.Dialer {
	return &net.Dialer{Timeout: 4 * time.Second, Control: func(_, _ string, c syscall.RawConn) error {
		protectorMu.Lock()
		p := protector
		protectorMu.Unlock()
		if p == nil {
			return nil
		}
		return c.Control(func(fd uintptr) { p.Protect(int32(fd)) })
	}}
}

// resolveDirect looks a name up with the direct DNS when that is plain DNS
// (an address, udp:// or tcp://), with 223.5.5.5 otherwise, outside the VPN.
func resolveDirect(directDNS, host string) []net.IP {
	addr := strings.TrimSpace(directDNS)
	network := "udp"
	switch {
	case strings.HasPrefix(addr, "udp://"):
		addr = strings.TrimPrefix(addr, "udp://")
	case strings.HasPrefix(addr, "tcp://"):
		addr, network = strings.TrimPrefix(addr, "tcp://"), "tcp"
	case strings.Contains(addr, "://"), addr == "", strings.EqualFold(addr, "local"), strings.EqualFold(addr, "dhcp"):
		addr = "223.5.5.5"
	}
	if _, _, err := net.SplitHostPort(addr); err != nil {
		addr = net.JoinHostPort(strings.Trim(addr, "[]"), "53")
	}
	r := &net.Resolver{PreferGo: true, Dial: func(ctx context.Context, _, _ string) (net.Conn, error) {
		return protectedDialer().DialContext(ctx, network, addr)
	}}
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	ips, err := r.LookupIP(ctx, "ip4", host)
	if err != nil {
		return nil
	}
	return ips
}

// ---------------------------------------------------------------- tester

// RuleSetMatcher answers whether a rule-set file matches a domain or IP. The
// sing-box side (package nbtest) installs it; without it rule-sets are skipped.
var (
	ruleSetMatcherMu sync.Mutex
	ruleSetMatcher   func(path, host string) (bool, error)
)

func SetRuleSetMatcherFunc(f func(path, host string) (bool, error)) {
	ruleSetMatcherMu.Lock()
	ruleSetMatcher = f
	ruleSetMatcherMu.Unlock()
}

type routeMatch struct {
	Input string `json:"input"`
	// Step is "lan", "ads", "rule" (Rule is its index in Settings.Rules),
	// "scene" (Scene) or "final".
	Step   string `json:"step"`
	Rule   int    `json:"rule"`
	Scene  string `json:"scene,omitempty"`
	Target string `json:"target"` // store.Target*, a policy target, or "final"
	Kind   string `json:"kind,omitempty"`
	Value  string `json:"value,omitempty"` // what matched (a domain, rule-set, package ...)
	// Resolved is the address the domain was resolved to before the steps
	// that match IP addresses, as the core does.
	Resolved string `json:"resolved,omitempty"`
	Note     string `json:"note,omitempty"`
	// Unsure are the steps the test went past that also match by something
	// it cannot judge (unjudged): a real connection may be caught by one of
	// them first. The app says so under the result, with its own numbers of
	// the steps (it leaves out the scenes the phone does not show).
	Unsure []routeUnsure `json:"unsure,omitempty"`
}

// routeUnsure is a step the rule tester could not judge all of: its place in
// Settings.Rules, and the kinds of conditions it could not check (rule kinds:
// "port", "network", "srcip").
type routeUnsure struct {
	Rule  int      `json:"rule"`
	Kinds []string `json:"kinds"`
}

// unjudged names the kinds of conditions of a step that the rule tester
// cannot check: it has a name or an address (and the app, when one is
// picked), not a connection with a port, a protocol and a source behind it.
// (Rules by program are the desktop's, and the phone's config leaves them
// out; rules by app are judged here, with the app picked.)
func unjudged(e config.Entry) []string {
	var kinds []string
	for _, k := range []struct {
		values []string
		kind   string
	}{{e.Ports(), "port"}, {e.Networks(), "network"}, {e.SourceIPs(), "srcip"}} {
		if len(k.values) > 0 {
			kinds = append(kinds, k.kind)
		}
	}
	return kinds
}

var hostOnly = regexp.MustCompile(`^[a-z0-9.\-_:\[\]]+$`)

// TestRoute tells which step of the route a website or IP (and optionally
// the app making the connection, pkg) leaves at.
func TestRoute(ruleSetDir, input, pkg string) (string, error) {
	s, err := current()
	if err != nil {
		return "", err
	}
	host := strings.ToLower(strings.TrimSpace(input))
	host = strings.TrimPrefix(strings.TrimPrefix(host, "https://"), "http://")
	if i := strings.IndexAny(host, "/?#"); i >= 0 {
		host = host[:i]
	}
	if h, _, err := net.SplitHostPort(host); err == nil {
		host = h
	}
	host = strings.Trim(host, "[]")
	// a name in another script is tested in the form it has on the wire
	host = config.ASCIIDomain(host)
	if host == "" || !hostOnly.MatchString(host) {
		return "", errors.New(i18n.T("请输入网址、域名或 IP 地址"))
	}
	res := routeMatch{Input: host, Rule: -1}
	set := phoneSettings(s.Settings())
	ip := net.ParseIP(host)
	if ip != nil && (ip.IsPrivate() || ip.IsLoopback() || ip.IsLinkLocalUnicast()) {
		res.Step, res.Target = stepLAN, store.TargetDirect
		return marshal(res)
	}
	// rule-sets added since the last connection are fetched now; what is still
	// missing cannot be judged and is named in the result
	ensureRuleSets(ruleSetDir, set, "")
	var missing []string
	for _, name := range config.MissingRuleSets(ruleSetDir, config.RequiredRuleSets(set)) {
		missing = append(missing, strings.TrimPrefix(strings.TrimPrefix(name, "geosite-"), "geoip-"))
	}
	isDomain := ip == nil
	var addrs []net.IP
	resolved := !isDomain
	if !isDomain {
		addrs = []net.IP{ip}
	}
	var notes []string
	entries := config.Entries(set)
	china := slices.Contains(config.RuleSets(entries), config.ChinaSites)
	for _, e := range entries {
		if !resolved && e.HasIP() {
			// like the core: the name is resolved before the first step that
			// matches IP addresses, except known foreign sites and the sites of
			// the mainland China list
			resolved = true
			switch {
			case setMatches(filepath.Join(ruleSetDir, config.ForeignSites+".srs"), host):
				notes = append(notes, i18n.T("已知的境外网站不做解析，按域名交给后面的规则，按 IP 判断的规则（IP 段、IP 归属地）不会命中"))
			case china && setMatches(filepath.Join(ruleSetDir, config.ChinaSites+".srs"), host):
				notes = append(notes, i18n.T("国内网站名单里的域名不做解析，按域名判断，按 IP 判断的规则（IP 段、IP 归属地）不会命中"))
			case set.ResolveDNS == store.ResolveSmart && china:
				// the direct DNS first: an address in mainland China is kept
				cn := false
				for _, ip := range resolveDirect(set.DirectDNS, host) {
					if setMatches(filepath.Join(ruleSetDir, config.ChinaIPs+".srs"), ip.String()) {
						addrs, cn = append(addrs, ip), true
					}
				}
				if cn {
					res.Resolved = addrs[0].String()
				} else {
					notes = append(notes, i18n.T("直连 DNS 解析出的不是国内地址，改由远程 DNS 经代理解析，试一试不经过代理查询，按 IP 判断的规则（IP 段、IP 归属地）已跳过"))
				}
			case set.ResolveDNS != store.ResolveDirect:
				// the remote DNS goes through the proxy, which the tester does not use
				notes = append(notes, i18n.T("解析方式是「接管 DNS 解析」，试一试不经过代理查询，按 IP 判断的规则（IP 段、IP 归属地）已跳过"))
			default:
				if addrs = resolveDirect(set.DirectDNS, host); len(addrs) > 0 {
					res.Resolved = addrs[0].String()
				} else {
					notes = append(notes, i18n.T("直连 DNS 没有解析出这个域名的 IP，按 IP 判断的规则（IP 段、IP 归属地）已跳过"))
				}
			}
		}
		value, hit := entryMatches(ruleSetDir, e, host, isDomain, addrs, pkg)
		if !hit {
			if kinds := unjudged(e); len(kinds) > 0 && e.Source == "rule" {
				res.Unsure = append(res.Unsure, routeUnsure{Rule: e.Index, Kinds: kinds})
			}
			continue
		}
		res.Target, res.Value = e.Target, value
		switch e.Source {
		case "ads":
			res.Step = stepAds
		case "scene":
			res.Step, res.Scene = "scene", e.Scene
		default:
			res.Step, res.Rule = "rule", e.Index
			if e.Index >= 0 && e.Index < len(set.Rules) {
				res.Kind = set.Rules[e.Index].Kind
			}
		}
		res.Note = strings.Join(append(notes, missingNote(missing)...), "\n")
		return marshal(res)
	}
	res.Step, res.Target = stepFinal, "final"
	if set.RouteMode == "direct" {
		res.Target = store.TargetDirect
	}
	res.Note = strings.Join(append(notes, missingNote(missing)...), "\n")
	return marshal(res)
}

// missingNote explains that rule-sets which are not downloaded yet were not
// checked (an earlier step might have caught the host otherwise).
func missingNote(missing []string) []string {
	if len(missing) == 0 {
		return nil
	}
	return []string{fmt.Sprintf(i18n.T("这些规则集还没下载，暂时没法判断：%s。连接一次后会自动下载。"), strings.Join(missing, i18n.T("、")))}
}

// entryMatches checks one step against a domain name (when isDomain) and
// its addresses, or an IP address (addrs alone); value is what matched.
func entryMatches(dir string, e config.Entry, host string, isDomain bool, addrs []net.IP, pkg string) (value string, hit bool) {
	for _, p := range e.Packages() {
		if pkg != "" && p == pkg {
			return p, true
		}
	}
	if isDomain {
		domain, suffix, keyword, regex := e.Domains()
		for _, d := range domain {
			if host == d {
				return d, true
			}
		}
		for _, d := range suffix {
			if host == d || strings.HasSuffix(host, "."+d) {
				return d, true
			}
		}
		for _, k := range keyword {
			if strings.Contains(host, k) {
				return k, true
			}
		}
		for _, r := range regex {
			if re, err := regexp.Compile(r); err == nil && re.MatchString(host) {
				return r, true
			}
		}
	}
	for _, ip := range addrs {
		for _, c := range e.CIDRs() {
			if _, n, err := net.ParseCIDR(c); err == nil && n.Contains(ip) {
				return c, true
			}
		}
	}
	ruleSetMatcherMu.Lock()
	match := ruleSetMatcher
	ruleSetMatcherMu.Unlock()
	if match == nil {
		return "", false
	}
	label := func(set string) string {
		if config.IsURLRuleSet(set) {
			return i18n.T("规则集网址")
		}
		return strings.TrimPrefix(strings.TrimPrefix(set, "geosite-"), "geoip-")
	}
	for _, set := range e.RuleSetTags() {
		if !config.HasRuleSet(dir, set) {
			continue // as the core, which is started without it
		}
		path := filepath.Join(dir, set+".srs")
		// a rule-set from an address may hold domains and IP ranges alike
		if isDomain && !strings.HasPrefix(set, "geoip-") {
			if ok, err := match(path, host); err == nil && ok {
				return label(set), true
			}
		}
		if strings.HasPrefix(set, "geosite-") {
			continue
		}
		for _, ip := range addrs {
			if ok, err := match(path, ip.String()); err == nil && ok {
				return label(set), true
			}
		}
	}
	return "", false
}

// hiddenScenes are the ready-made scenes of NextBox for Windows the phone
// does not offer: only bypassing mainland China is a fixed step here, AI
// services and streaming are rule sets the user makes (foldScenes turns the
// ones that were on into such rule sets), and game downloads do nothing
// useful on a phone. They stay in the settings, so a backup carries them
// back to Windows, but the phone neither routes by them nor shows them.
var hiddenScenes = map[string]bool{"ai": true, "media": true, "games": true}

// foldedScenes are the hidden scenes that become a rule set of the same
// sites when they are on (games never applied on a phone).
type foldedScene struct {
	id, name string
	geosite  []string
}

var foldedScenes = []foldedScene{
	{"ai", "AI 服务", []string{"category-ai-!cn"}},
	{"media", "流媒体", []string{"youtube", "netflix", "disney", "spotify", "hbo", "primevideo", "tiktok"}},
}

// sites are the sites the scene stands for: all of them, or only those of
// the services picked in it (store.Scene.Only), as the desktop routes the
// scene (config.SceneDef.SetsFor).
func (f foldedScene) sites(only []string) []string {
	di := slices.IndexFunc(config.SceneDefs, func(d config.SceneDef) bool { return d.ID == f.id })
	if di < 0 {
		return f.geosite
	}
	var out []string
	for _, set := range config.SceneDefs[di].SetsFor(only) {
		out = append(out, strings.TrimPrefix(set, "geosite-"))
	}
	return out
}

func isFolded(id string) bool {
	return slices.ContainsFunc(foldedScenes, func(f foldedScene) bool { return f.id == id })
}

// phoneSettings is set as the phone routes by it: the hidden scenes off.
func phoneSettings(set store.Settings) store.Settings {
	scenes := make([]store.Scene, len(set.Scenes))
	for i, sc := range set.Scenes {
		if hiddenScenes[sc.ID] {
			sc.Enabled = false
		}
		scenes[i] = sc
	}
	set.Scenes = scenes
	return set
}

// foldScenes turns the AI and streaming scenes that are on into rule sets
// with the same sites and target, in the scene's place, and turns the scenes
// off, so that routing stays as it was after they left the route page (also
// for a backup from Windows). The schemes that are not in use are folded
// too: a scene left on in one of them would be hidden, and route nothing,
// from the moment that scheme is used. It reports whether anything changed.
func foldScenes(set *store.Settings) bool {
	changed := foldTable(&set.Rules, &set.Scenes)
	for i := range set.Schemes {
		c := set.Schemes[i]
		if foldTable(&c.Rules, &c.Scenes) {
			if !changed {
				set.Schemes = slices.Clone(set.Schemes) // the list may be the store's own
			}
			set.Schemes[i], changed = c, true
		}
	}
	return changed
}

// foldTable is foldScenes for one table of rules and its scenes. What it
// changes is a copy: the slices it was given may still be the store's.
func foldTable(rules *[]store.Rule, scenes *[]store.Scene) bool {
	changed := false
	for _, f := range foldedScenes {
		si := slices.IndexFunc(*scenes, func(sc store.Scene) bool { return sc.ID == f.id && sc.Enabled })
		if si < 0 {
			continue
		}
		sc := (*scenes)[si]
		target := sc.Target
		if target == "" {
			target = store.TargetProxy
		}
		rs := store.Rule{
			Kind: store.KindSet, Name: i18n.T(f.name), Target: target, Values: []string{},
			Items: []store.RuleItem{{Kind: "geosite", Values: slices.Clone(f.sites(sc.Only))}},
		}
		at := slices.IndexFunc(*rules, func(r store.Rule) bool {
			return r.Kind == store.KindScene && len(r.Values) > 0 && r.Values[0] == f.id
		})
		if at < 0 {
			at = len(*rules)
		}
		*rules = slices.Insert(slices.Clone(*rules), at, rs)
		*scenes = slices.Clone(*scenes)
		(*scenes)[si].Enabled = false
		changed = true
	}
	return changed
}

// setMatches reports whether the rule-set file at path matches host.
func setMatches(path, host string) bool {
	ruleSetMatcherMu.Lock()
	match := ruleSetMatcher
	ruleSetMatcherMu.Unlock()
	if match == nil {
		return false
	}
	ok, err := match(path, host)
	return err == nil && ok
}
