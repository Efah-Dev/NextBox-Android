package nbcore

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"maps"
	"net/http"
	"net/netip"
	"net/url"
	"os"
	"path/filepath"
	"slices"
	"strconv"
	"strings"
	"sync"
	"time"

	"nextbox/internal/config"
	"nextbox/internal/i18n"
	"nextbox/internal/link"
	"nextbox/internal/ruleset"
	"nextbox/internal/store"

	"golang.org/x/net/idna"
)

var ruleSetMu sync.Mutex

// BuildConfig generates the sing-box configuration for the selected node and
// the current settings, adapted to the Android client: the TUN inbound is
// opened by VpnService, process rules match package names, and the clash API
// is left out (status comes from the libbox command server).
//
// Rule-sets that are not on disk yet are installed (bundled ones) or
// downloaded; when that fails the affected rules are skipped, so connecting
// never fails because of a missing rule-set. RuleSetsUnused says afterwards
// which were left out.
//
// options is JSON with Android-only switches (see androidOptions).
func BuildConfig(ruleSetDir, options string) (string, error) {
	return buildConfig(ruleSetDir, options, true)
}

// ConfigPrint is the configuration BuildConfig would make now, to tell
// whether a change (a subscription updated, nodes deleted) calls for a reload
// of the running core: the same text for the same nodes, rules and settings.
//
// BuildConfig itself cannot be compared (3.0.6): it gives the exit check's
// inbound a new port and password every time, so two of its configurations
// always differed and every update of a subscription restarted the core,
// changed or not, with the next update of a row failing in that restart. It
// also left the port of a configuration that was never started as the one
// directProxy asks. Here that inbound has fixed values, and nothing the
// running core goes by is touched.
func ConfigPrint(ruleSetDir, options string) (string, error) {
	return buildConfig(ruleSetDir, options, false)
}

// buildConfig makes the configuration: live for a core that is about to be
// started with it, otherwise only to be compared (ConfigPrint).
func buildConfig(ruleSetDir, options string, live bool) (string, error) {
	s, err := current()
	if err != nil {
		return "", err
	}
	opt := androidOptions{FakeIP: true, LogLevel: "warn"}
	if options != "" {
		if err := json.Unmarshal([]byte(options), &opt); err != nil {
			return "", err
		}
	}
	set := phoneSettings(s.Settings())
	ensureRuleSets(ruleSetDir, set, "")
	// The FakeIP of the shared builder answers every proxied domain with a
	// fake address (IPv6 too unless turned off below).
	set.TunFakeIP = opt.FakeIP
	in, err := connectInput(s, set) // the node, or a policy group instead
	if err != nil {
		return "", err
	}
	in.RuleSetDir, in.SkipMissingRuleSets = ruleSetDir, true
	if live {
		in.Probe = newProbe() // the exit check's own way in, straight to the node (exit.go)
		builtDNSOwner.Store(dnsOwner(in))
	} else {
		in.Probe = &config.Probe{Port: 1, User: probeUser, Password: "print"}
	}
	var skipped, unusedSets []string
	in.SkippedDNS, in.UnusedRuleSets = &skipped, &unusedSets
	cfg, err := config.Build(in)
	if err != nil {
		return "", err
	}
	if live {
		setRuleSetsUnused(set, unusedSets)
		dnsSkipMu.Lock()
		dnsSkipped = skipped
		dnsSkipMu.Unlock()
		watchLookups(s, in)
		autoMu.Lock()
		autoGroups = config.AutoTestGroups(in, cfg)
		autoMu.Unlock()
	}
	adaptForAndroid(cfg, set, opt)
	if set.TunEnabled {
		privateDNSViaProxy(cfg, set)
		directNodeServers(cfg, s.Profiles(0))
	}
	return marshal(cfg)
}

// privateDNSViaProxy sends DNS over TLS and DNS over QUIC (port 853) through
// the node in rule mode. With Android's Private DNS set to a provider, every
// app resolves there and never asks the core: no FakeIP, no split DNS. That
// connection is routed like any other, so a provider in mainland China was
// reached directly and answered blocked names with wrong addresses: sites
// abroad did not open in rule mode, while in global mode, where the same
// connection goes through the node, everything worked. LAN addresses keep
// going direct (the rule stands after theirs).
func privateDNSViaProxy(cfg map[string]any, s store.Settings) {
	if s.RouteMode != "rule" {
		return
	}
	route, ok := cfg["route"].(map[string]any)
	if !ok {
		return
	}
	// (a configuration with no node has nothing to send it through)
	hasProxy := false
	if outbounds, ok := cfg["outbounds"].([]any); ok {
		for _, o := range outbounds {
			if m, ok := o.(map[string]any); ok && m["tag"] == config.TagProxy {
				hasProxy = true
			}
		}
	}
	if endpoints, ok := cfg["endpoints"].([]any); ok && !hasProxy {
		for _, o := range endpoints {
			if m, ok := o.(map[string]any); ok && m["tag"] == config.TagProxy {
				hasProxy = true
			}
		}
	}
	if !hasProxy {
		return
	}
	rules, _ := route["rules"].([]any)
	at := -1
	for i, r := range rules {
		if m, ok := r.(map[string]any); ok && m["ip_is_private"] == true {
			at = i + 1
			break
		}
	}
	if at < 0 {
		return
	}
	rule := map[string]any{"port": []any{853}, "outbound": config.TagProxy}
	route["rules"] = append(rules[:at:at], append([]any{rule}, rules[at:]...)...)
}

// directNodeServers routes every node server direct. NextBox stays inside its
// own VPN (the TUN stack needs it), so without these rules latency tests of
// other nodes would be relayed through the current node. Only the ports the
// nodes use go direct: the same address may serve something else that the
// user's rules send elsewhere.
func directNodeServers(cfg map[string]any, profiles []store.Profile) {
	route, ok := cfg["route"].(map[string]any)
	if !ok {
		return
	}
	hosts := map[string]*nodePorts{}
	for _, p := range profiles {
		// each hop of a node reached through another (Clash dialer-proxy)
		for _, h := range link.Hops(p.Outbound) {
			for _, sv := range serversOf(h) {
				at := hosts[sv.host]
				if at == nil {
					at = &nodePorts{ports: map[string]bool{}}
					hosts[sv.host] = at
				}
				at.add(sv)
			}
		}
	}
	// one rule for the hosts that share their ports (the many servers of a
	// subscription on 443, the many ports of one relay), so the pairs stay
	// exact without a rule for each node
	groups := map[string][]string{}
	for host, at := range hosts {
		key := at.key()
		groups[key] = append(groups[key], host)
	}
	// in an order of their own, not the store's: an update puts a
	// subscription's nodes behind the others, and the same servers in another
	// order made the configuration "another one", for which the running core
	// was restarted after every update (3.0.6)
	keys := slices.Sorted(maps.Keys(groups))
	var direct []any
	for _, key := range keys {
		var domains, cidrs []string
		for _, host := range groups[key] {
			if ip, err := netip.ParseAddr(host); err == nil {
				cidrs = append(cidrs, netip.PrefixFrom(ip, ip.BitLen()).String())
			} else {
				domains = append(domains, host)
				// connections carry the ASCII form of an international domain name
				if ascii, err := idna.Lookup.ToASCII(host); err == nil && ascii != host {
					domains = append(domains, ascii)
				}
			}
		}
		slices.Sort(domains)
		slices.Sort(cidrs)
		rule := map[string]any{"outbound": config.TagDirect}
		if len(domains) > 0 {
			rule["domain"] = domains
		}
		if len(cidrs) > 0 {
			rule["ip_cidr"] = cidrs
		}
		ports, ranges := hosts[groups[key][0]].lists()
		if len(ports) > 0 {
			rule["port"] = ports
		}
		if len(ranges) > 0 {
			rule["port_range"] = ranges
		}
		direct = append(direct, rule)
	}
	if len(direct) == 0 {
		return
	}
	rules, _ := route["rules"].([]any)
	// First, before sniffing: a sniffed TLS name (Reality, CDN fronting) often
	// differs from the server address, and once sniffed the rules match that
	// name instead of the destination. Node traffic is never DNS, so going
	// ahead of hijack-dns is harmless.
	route["rules"] = append(direct, rules...)
}

// nodeServer is one address a node connects to, with the ports it uses
// there: single ones, and ranges as route rules write them ("from:to").
// None at all means the ports are not known.
type nodeServer struct {
	host   string
	ports  []int
	ranges []string
}

// serversOf lists where an outbound connects to: its server, each peer of a
// WireGuard node (which has no server of its own), each remote of an OpenVPN
// profile that names several.
func serversOf(ob map[string]any) []nodeServer {
	port := func(v any) int {
		switch n := v.(type) {
		case float64:
			return int(n)
		case int:
			return n
		case int64:
			return int(n)
		}
		return 0
	}
	// a range the core would not take as a rule's must not get into one: the
	// core would refuse the whole configuration
	portRange := func(text, sep string) string {
		from, to, ok := strings.Cut(strings.TrimSpace(text), sep)
		a, errA := strconv.Atoi(strings.TrimSpace(from))
		z, errZ := strconv.Atoi(strings.TrimSpace(to))
		if !ok || errA != nil || errZ != nil || a < 1 || z > 65535 || a > z {
			return ""
		}
		return strconv.Itoa(a) + ":" + strconv.Itoa(z)
	}
	one := func(host, p any) (nodeServer, bool) {
		sv := nodeServer{}
		if sv.host, _ = host.(string); sv.host == "" {
			return sv, false
		}
		if n := port(p); n > 0 && n <= 65535 {
			sv.ports = append(sv.ports, n)
		}
		return sv, true
	}
	var out []nodeServer
	if sv, ok := one(ob["server"], ob["server_port"]); ok {
		// port hopping (Hysteria): the ranges it moves between
		hop, _ := ob["server_ports"].([]any)
		if text, isText := ob["server_ports"].(string); isText {
			hop = []any{text}
		}
		for _, v := range hop {
			text, _ := v.(string)
			if r := portRange(text, ":"); r != "" {
				sv.ranges = append(sv.ranges, r)
			}
		}
		// mieru: several ports, or ranges of them
		bindings, _ := ob["port_bindings"].([]any)
		for _, v := range bindings {
			b, _ := v.(map[string]any)
			if n := port(b["port"]); n > 0 && n <= 65535 {
				sv.ports = append(sv.ports, n)
			}
			text, _ := b["port_range"].(string)
			if r := portRange(text, "-"); r != "" {
				sv.ranges = append(sv.ranges, r)
			}
		}
		out = append(out, sv)
	}
	peers, _ := ob["peers"].([]any)
	for _, v := range peers {
		peer, _ := v.(map[string]any)
		if sv, ok := one(peer["address"], peer["port"]); ok {
			out = append(out, sv)
		}
	}
	remotes, _ := ob["servers"].([]any)
	for _, v := range remotes {
		remote, _ := v.(map[string]any)
		if sv, ok := one(remote["server"], remote["server_port"]); ok {
			out = append(out, sv)
		}
	}
	return out
}

// nodePorts collects the ports the nodes use at one address.
type nodePorts struct {
	// every port: some node at this address does not say which it uses
	all   bool
	ports map[string]bool // "443", and ranges as "2000:3000"
}

func (n *nodePorts) add(sv nodeServer) {
	if len(sv.ports)+len(sv.ranges) == 0 {
		n.all = true
	}
	for _, p := range sv.ports {
		n.ports[strconv.Itoa(p)] = true
	}
	for _, r := range sv.ranges {
		n.ports[r] = true
	}
}

// key is the same for addresses with the same ports ("" = every port).
func (n *nodePorts) key() string {
	if n.all {
		return ""
	}
	return strings.Join(slices.Sorted(maps.Keys(n.ports)), ",")
}

// lists are the single ports and the ranges, each in order; none for every port.
func (n *nodePorts) lists() (ports []int, ranges []string) {
	if n.all {
		return nil, nil
	}
	for p := range n.ports {
		if strings.Contains(p, ":") {
			ranges = append(ranges, p)
		} else if v, err := strconv.Atoi(p); err == nil {
			ports = append(ports, v)
		}
	}
	slices.Sort(ports)
	slices.Sort(ranges)
	return ports, ranges
}

// androidOptions are the Android-only knobs of BuildConfig.
type androidOptions struct {
	// FakeIP answers A/AAAA queries for proxied domains with addresses from
	// 198.18.0.0/15 at once, so apps connect without waiting for a DNS round
	// trip through the proxy; the proxy server resolves the real address.
	FakeIP bool `json:"fakeIP"`
	// FindProcess looks up the app owning every connection (shown on the
	// activity page). Costs a system call per connection, so it is off unless
	// asked for or needed by package rules.
	FindProcess bool `json:"findProcess"`
	// LogLevel of the core. Logging every connection at "info" costs CPU on
	// a phone; "warn" keeps only problems.
	LogLevel string `json:"logLevel"`
	// LogFile, when set, also writes the core log to this file (debug builds).
	LogFile string `json:"logFile"`
}

// BuildTestConfig generates the latency test config for the given nodes (a
// comma separated id list): one outbound per node behind a local mixed
// inbound on port, each reached with username "n<id>" and password secret.
func BuildTestConfig(ids string, port int32, secret string) (string, error) {
	s, err := current()
	if err != nil {
		return "", err
	}
	cfg, err := config.BuildTest(s.Settings(), s.ProfilesByIDs(parseIDs(ids)), s.Profile, s.GroupDNS(), "", secret, int(port))
	if err != nil {
		return "", err
	}
	// No clash API in the Android build, and no interface monitor without
	// the platform interface. While the VPN runs, this instance's traffic
	// goes through it and BuildConfig routes every node server direct.
	delete(cfg, "experimental")
	if route, ok := cfg["route"].(map[string]any); ok {
		delete(route, "auto_detect_interface")
	}
	return marshal(cfg)
}

// SelectedNodeName returns the display name of the selected node ("" if none).
func SelectedNodeName() string {
	s, err := current()
	if err != nil {
		return ""
	}
	if p, ok := s.Profile(s.SelectedID()); ok {
		return p.Name
	}
	return ""
}

func adaptForAndroid(cfg map[string]any, s store.Settings, opt androidOptions) {
	level := opt.LogLevel
	if level == "" {
		level = "warn"
	}
	logCfg := map[string]any{"level": level}
	if opt.LogFile != "" {
		logCfg["output"] = opt.LogFile
		logCfg["timestamp"] = true
	}
	cfg["log"] = logCfg

	if inbounds, ok := cfg["inbounds"].([]any); ok {
		kept := inbounds[:0]
		for _, in := range inbounds {
			m, ok := in.(map[string]any)
			if ok && m["type"] == "mixed" && m["tag"] != config.TagProbe && s.TunEnabled && !s.AllowLAN && !s.LocalPort {
				// In VPN mode most apps need no proxy port, and an open,
				// unauthenticated port lets any app on the phone use or detect
				// it: it is opened when asked for (设置 → 高级 → 开放本机端口, for
				// apps that are given a proxy address by hand; 3.1.1), or for
				// other devices (允许局域网连接).
				continue
			}
			kept = append(kept, in)
			if !ok || m["type"] != "tun" {
				continue
			}
			delete(m, "interface_name")
			delete(m, "strict_route")
			// No "stack": since sing-box 1.15 the TUN has one TCP/IP stack of its own
			// (sing-tun's) and the option is deprecated; up to 2.5 the gVisor
			// stack was asked for here. UDP answers from another address than the
			// one asked (voice calls: WeChat and QQ answer from other relays) are
			// taken by default (udp_mapping and udp_filtering are
			// endpoint_independent unless set), so nothing is written for that.
			delete(m, "stack")
			excludeLAN(m, s.EnableIPv6, fakeRanges(cfg))
		}
		cfg["inbounds"] = kept
	}
	usesPackages := false
	if route, ok := cfg["route"].(map[string]any); ok {
		if rules, ok := route["rules"].([]any); ok {
			kept := rules[:0]
			for _, r := range rules {
				m, ok := r.(map[string]any)
				if !ok {
					kept = append(kept, r)
					continue
				}
				// Program rules from the desktop app ("chrome.exe") mean
				// nothing here; a rule left without a condition goes too.
				if !withoutPrograms(m) {
					continue
				}
				usesPackages = usesPackages || hasPackages(m)
				kept = append(kept, m)
			}
			route["rules"] = kept
		}
		route["find_process"] = s.TunEnabled && (opt.FindProcess || usesPackages)
	}
	if exp, ok := cfg["experimental"].(map[string]any); ok {
		delete(exp, "clash_api")
	}
	if !s.EnableIPv6 {
		ipv4OnlyFakeIP(cfg)
	}
}

// withoutPrograms removes program conditions from a route rule, also from
// the parts of a logical rule (a rule set matching by several kinds); false
// when nothing is left to match on.
func withoutPrograms(m map[string]any) bool {
	if m["type"] == "logical" {
		parts, _ := m["rules"].([]any)
		kept := parts[:0]
		for _, p := range parts {
			if pm, ok := p.(map[string]any); ok && !withoutPrograms(pm) {
				continue
			}
			kept = append(kept, p)
		}
		m["rules"] = kept
		return len(kept) > 0
	}
	if _, ok := m["process_name"]; ok {
		delete(m, "process_name")
		return hasCondition(m)
	}
	return true
}

// hasPackages reports whether a route rule (or a part of it) matches apps.
func hasPackages(m map[string]any) bool {
	if _, ok := m["package_name"]; ok {
		return true
	}
	parts, _ := m["rules"].([]any)
	for _, p := range parts {
		if pm, ok := p.(map[string]any); ok && hasPackages(pm) {
			return true
		}
	}
	return false
}

// hasCondition reports whether a route rule still matches on something.
func hasCondition(rule map[string]any) bool {
	for k := range rule {
		switch k {
		case "outbound", "action", "invert":
		default:
			return true
		}
	}
	return false
}

// ipv4OnlyFakeIP keeps FakeIP to A queries when IPv6 is off: the phone then
// asks for AAAA records too, and a fake IPv6 answer would lead apps to try a
// route the VPN does not carry.
func ipv4OnlyFakeIP(cfg map[string]any) {
	dns, ok := cfg["dns"].(map[string]any)
	if !ok {
		return
	}
	servers, _ := dns["servers"].([]any)
	for _, sv := range servers {
		if m, ok := sv.(map[string]any); ok && m["type"] == "fakeip" {
			delete(m, "inet6_range")
		}
	}
	rules, _ := dns["rules"].([]any)
	for _, r := range rules {
		if m, ok := r.(map[string]any); ok && m["server"] == config.TagFakeIP {
			setQueryType(m, []string{"A"})
		}
	}
}

// setQueryType sets the query types a DNS rule answers. A logical rule (a
// rule set matching by domains and by a site category) takes them in its
// parts only: on the rule itself the core calls the field unknown and does
// not start.
func setQueryType(rule map[string]any, types []string) {
	if rule["type"] != "logical" {
		rule["query_type"] = types
		return
	}
	parts, _ := rule["rules"].([]any)
	for _, p := range parts {
		if pm, ok := p.(map[string]any); ok {
			setQueryType(pm, types)
		}
	}
}

// UpdateRuleSets downloads every rule-set the current settings need again.
// proxy is an optional "http://127.0.0.1:port".
func UpdateRuleSets(ruleSetDir, proxy string) (string, error) {
	s, err := current()
	if err != nil {
		return "", err
	}
	set := phoneSettings(s.Settings())
	names := config.RequiredRuleSets(set)
	if len(names) == 0 {
		return i18n.T("当前设置不需要规则集"), nil
	}
	ruleSetMu.Lock()
	defer ruleSetMu.Unlock()
	if err := fetchRuleSets(ruleSetDir, set, names, proxy); err != nil {
		return "", err
	}
	return fmt.Sprintf(i18n.T("已更新 %d 个规则集"), len(names)), nil
}

func ensureRuleSets(dir string, s store.Settings, proxy string) {
	ruleSetMu.Lock()
	defer ruleSetMu.Unlock()
	// the chosen ad-blocking list is not waited for (RefreshRuleSets, after connecting)
	missing := config.MissingRuleSets(dir, config.WithoutTag(config.RequiredRuleSets(s), config.AdBlockTag(s)))
	if len(missing) > 0 {
		fetchRuleSets(dir, s, missing, proxy)
	}
}

// fetchRuleSets makes the named .srs files available: bundled copies for the
// local mirror, downloads for everything else (falling back to a bundled copy
// when the download fails and no file exists yet), and the rule-sets that
// rule sets name by their address. A bundled copy that only stands in
// (ruleset.StandIn: the ad list, inside the app since 3.1.1 so that ads are
// blocked on a first start without a network) is taken when there is no file
// yet; once there is one the list is downloaded as before it was bundled
// (RefreshRuleSets asks for it after connecting).
func fetchRuleSets(dir string, set store.Settings, names []string, proxy string) error {
	mirror := set.RuleSetMirror
	urls := config.URLRuleSets(set)
	if err := os.MkdirAll(dir, 0o755); err != nil {
		return err
	}
	transport := http.DefaultTransport.(*http.Transport).Clone()
	if proxy != "" {
		if pu, err := url.Parse(proxy); err == nil {
			transport.Proxy = http.ProxyURL(pu)
		}
	}
	client := &http.Client{Transport: transport, Timeout: 20 * time.Second}
	var errs []error
	for _, name := range names {
		dest := filepath.Join(dir, name+".srs")
		if config.IsURLRuleSet(name) {
			if u, ok := urls[name]; ok {
				_, err := fetchURLRuleSet(client, u, dest, false)
				noteRuleSet(name, err)
				if err != nil {
					errs = append(errs, fmt.Errorf("%s: %w", u, err))
				}
			}
			continue
		}
		if _, statErr := os.Stat(dest); mirror == store.LocalRuleSetMirror && ruleset.Has(name) && !(ruleset.StandIn(name) && statErr == nil) {
			if err := ruleset.Install(name, dest); err != nil {
				errs = append(errs, err)
			}
			continue
		}
		m := mirror
		if m == store.LocalRuleSetMirror || m == "" {
			m = store.RemoteRuleSetMirror
		}
		err := download(client, config.RuleSetURL(m, name), dest)
		if err == nil || !ruleset.Known(name) {
			// (a name that does not exist is said as that, not as a failed download)
			noteRuleSet(name, nil)
		} else {
			noteRuleSet(name, fmt.Errorf(i18n.T("下载失败: %w"), err))
		}
		if err != nil {
			if _, statErr := os.Stat(dest); statErr != nil && ruleset.Has(name) {
				ruleset.Install(name, dest)
			}
			errs = append(errs, fmt.Errorf("%s: %w", name, err))
		}
	}
	return errors.Join(errs...)
}

func download(client *http.Client, rawURL, dest string) error {
	resp, err := client.Get(rawURL)
	if err != nil {
		return err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return fmt.Errorf("HTTP %d", resp.StatusCode)
	}
	b, err := io.ReadAll(io.LimitReader(resp.Body, 64<<20))
	if err != nil {
		return err
	}
	// What came is looked at first: a page in its place (a network that wants
	// a login, a mirror's error page) leaves the file that is there alone. The
	// core refuses to start with a file that is no rule-set.
	if !ruleset.IsBinary(b) {
		return errors.New(i18n.T("下载的规则集无效"))
	}
	tmp := dest + ".tmp"
	if err := os.WriteFile(tmp, b, 0o644); err != nil {
		return err
	}
	return os.Rename(tmp, dest)
}

// ---------------------------------------------------------------- rule-sets from an address

// The sing-box side (package nbtest) compiles a source rule-set (JSON) into
// a binary one; nbcore itself does not link sing-box.
var (
	compilerMu        sync.Mutex
	ruleSetCompiler   func(src, dest string) error
	ruleSetDecompiler func(path string) (string, error)
)

func SetRuleSetCompilerFunc(f func(src, dest string) error) {
	compilerMu.Lock()
	ruleSetCompiler = f
	compilerMu.Unlock()
}

// SetRuleSetDecompilerFunc gives the way to read a binary rule-set back into
// its source (JSON), the way `sing-box rule-set decompile` does: with it,
// InspectRuleSetURL counts what a binary rule-set holds (and refuses one
// that cannot be read). Without it those counts are -1.
func SetRuleSetDecompilerFunc(f func(path string) (string, error)) {
	compilerMu.Lock()
	ruleSetDecompiler = f
	compilerMu.Unlock()
}

// fetchURLRuleSet downloads the rule-set that a rule set names by its
// address, looks at what came (ruleset.Read: a web page or any other text is
// refused) and writes it as dest. A binary rule-set (.srs) is kept as it is;
// a source rule-set (.json) is compiled into one, which also checks it; a
// Clash rule provider is converted into a source rule-set first. With count,
// a binary rule-set is read back to say how much is in it, when the sing-box
// side gave a way to (SetRuleSetDecompilerFunc). A file written this way is
// marked as looked at (ruleset.MarkValid).
func fetchURLRuleSet(client *http.Client, u, dest string, count bool) (ruleset.Info, error) {
	body, contentType, err := ruleset.Download(context.Background(), client, u)
	if err != nil {
		return ruleset.Info{URL: u}, err
	}
	info, source, err := ruleset.Read(body, contentType)
	info.URL = u
	if err != nil {
		return info, err
	}
	compilerMu.Lock()
	compile, decompile := ruleSetCompiler, ruleSetDecompiler
	compilerMu.Unlock()
	fresh := dest + ".new"
	defer os.Remove(fresh)
	if info.Format == ruleset.Binary {
		if err := os.WriteFile(fresh, body, 0o644); err != nil {
			return info, err
		}
		if count && decompile != nil {
			decompiled, err := decompile(fresh)
			switch {
			case err == nil:
				info.Count([]byte(decompiled))
			case ruleset.Uncountable(err):
				// a good rule-set that has no source form: its counts stay -1
			default:
				return info, errors.New(i18n.T("这个文件不是规则集") + ": " + err.Error())
			}
		}
	} else {
		if compile == nil {
			return info, errors.New("no rule-set compiler")
		}
		src := dest + ".json"
		defer os.Remove(src)
		if err := os.WriteFile(src, source, 0o644); err != nil {
			return info, err
		}
		if err := compile(src, fresh); err != nil {
			return info, errors.New(i18n.T("这个文件不是规则集") + ": " + err.Error())
		}
	}
	if err := os.Rename(fresh, dest); err != nil {
		return info, err
	}
	tag := strings.TrimSuffix(filepath.Base(dest), ".srs")
	return info, ruleset.MarkValid(filepath.Dir(dest), tag, info)
}

// CheckRuleSetURL downloads the rule-set at u right away, so that the rule
// set editor can say whether it works. proxy is an optional
// "http://127.0.0.1:port" (the VPN covers the app itself otherwise).
// InspectRuleSetURL is the same and also says what it found.
func CheckRuleSetURL(ruleSetDir, u, proxy string) error {
	_, err := InspectRuleSetURL(ruleSetDir, u, proxy)
	return err
}

// InspectRuleSetURL downloads the rule-set at u right away (as
// CheckRuleSetURL) and says what it is, as JSON: {"url": the address really
// used (the page of a file on GitHub becomes the address of the file),
// "rewritten": whether that is another one than was given, "format":
// "binary" | "source" | "clash", "domains", "ips", "other": how many entries
// it matches domains, IP ranges and anything else by, "skipped": lines of a
// Clash rule provider that were left out, "skippedKinds": their rule types
// (["GEOIP","IP-ASN"])}. The three counts are -1 for a binary rule-set while
// the sing-box side gives no way to read one back
// (SetRuleSetDecompilerFunc). An address that answers with a web page, or
// with anything else that is no rule-set, fails with the reason.
func InspectRuleSetURL(ruleSetDir, u, proxy string) (string, error) {
	given := strings.TrimSpace(u)
	u = store.NormalizeValue(store.KindURL, given)
	if u == "" {
		return "", errors.New(i18n.T("请输入以 http:// 或 https:// 开头的规则集地址"))
	}
	transport := http.DefaultTransport.(*http.Transport).Clone()
	if proxy != "" {
		if pu, err := url.Parse(proxy); err == nil {
			transport.Proxy = http.ProxyURL(pu)
		}
	}
	tag := config.URLRuleSetTag(u)
	ruleSetMu.Lock()
	err := os.MkdirAll(ruleSetDir, 0o755)
	var info ruleset.Info
	if err == nil {
		info, err = fetchURLRuleSet(&http.Client{Transport: transport, Timeout: 20 * time.Second}, u, filepath.Join(ruleSetDir, tag+".srs"), true)
	}
	ruleSetMu.Unlock()
	noteRuleSet(tag, err)
	if err != nil {
		return "", err
	}
	info.URL, info.Rewritten = u, u != given
	if info.SkippedKinds == nil {
		info.SkippedKinds = []string{}
	}
	return marshal(info)
}

var (
	dnsSkipMu  sync.Mutex
	dnsSkipped []string // the DNS overrides the last config left out ("domain: reason")
)

// SkippedDNS is, as a JSON array, the DNS overrides the last config left out
// because their server address cannot be used ("domain: reason"): the
// connection works without them, and the app says so.
func SkippedDNS() string {
	dnsSkipMu.Lock()
	defer dnsSkipMu.Unlock()
	if len(dnsSkipped) == 0 {
		return "[]"
	}
	b, _ := json.Marshal(dnsSkipped)
	return string(b)
}

// CheckDNSServer tells why addr cannot be the server of a DNS override ("" when it can).
func CheckDNSServer(addr string) string {
	if strings.TrimSpace(addr) == "" {
		return ""
	}
	if err := config.CheckDNSServer(addr); err != nil {
		return err.Error()
	}
	return ""
}
