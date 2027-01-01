package nbcore

// 2.4.0: the unlock check, WARP nodes and the ad-blocking lists, on the shared
// code of NextBox for Windows (packages unlock, warp, config).

import (
	"context"
	"net"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"slices"
	"strconv"
	"strings"
	"sync"
	"time"

	"nextbox/internal/config"
	"nextbox/internal/ruleset"
	"nextbox/internal/store"
	"nextbox/internal/unlock"
	"nextbox/internal/warp"
)

// client is an HTTP client through proxy ("http://127.0.0.1:port", or "" for
// none).
func client(proxy string, timeout time.Duration) *http.Client {
	tr := http.DefaultTransport.(*http.Transport).Clone()
	if proxy != "" {
		if u, err := url.Parse(proxy); err == nil {
			tr.Proxy = http.ProxyURL(u)
		}
	}
	return &http.Client{Transport: tr, Timeout: timeout}
}

// ---------------------------------------------------------------- unlock check

// UnlockHandler receives the progress of an unlock check.
type UnlockHandler interface {
	OnStart(id int64)
	// OnResult gives a node's results as JSON [{service, status, region, note}],
	// or "" with a message.
	OnResult(id int64, results string, message string)
}

// UnlockServices is, as JSON, the services checked: [{id, name}], in order.
func UnlockServices() (string, error) {
	var out []map[string]string
	for _, s := range unlock.Services {
		out = append(out, map[string]string{"id": s.ID, "name": s.Name})
	}
	return marshal(out)
}

// UnlockCheck asks the streaming and AI services through each node (ids
// comma separated), three nodes at a time, through a temporary core. It
// blocks until done or CancelTest; results are saved on the nodes.
func UnlockCheck(ids string, proxy TestProxy, h UnlockHandler) error {
	s, err := current()
	if err != nil {
		return err
	}
	ctx, cancel := context.WithCancel(context.Background())
	testMu.Lock()
	if testCancel != nil {
		testCancel()
	}
	testCancel = cancel
	testRun++
	run := testRun
	testMu.Unlock()
	defer func() {
		testMu.Lock()
		cancel()
		if testRun == run {
			testCancel = nil
		}
		testMu.Unlock()
	}()
	var nodes []store.Profile
	// (while a core runs, not the nodes whose server takes one session a login: store.OneSession)
	for _, n := range testable(store.WithoutInfo(s.ProfilesByIDs(parseIDs(ids)))) {
		if err := chainError(s, n); err != nil {
			h.OnResult(n.ID, "", err.Error())
			continue
		}
		nodes = append(nodes, n)
	}
	if len(nodes) == 0 {
		return nil
	}
	port, err := freeLocalPort()
	if err != nil {
		return err
	}
	secret := randomHex()
	list := make([]string, len(nodes))
	for i, n := range nodes {
		list[i] = strconv.FormatInt(n.ID, 10)
	}
	if err := proxy.Start(strings.Join(list, ","), int32(port), secret); err != nil {
		return err
	}
	defer proxy.Stop()
	timeout := max(time.Duration(s.Settings().TestTimeout)*time.Millisecond*2, 8*time.Second)
	sem := make(chan struct{}, 3)
	var wg sync.WaitGroup
	for _, n := range nodes {
		if ctx.Err() != nil {
			break
		}
		sem <- struct{}{}
		wg.Add(1)
		go func(n store.Profile) {
			defer func() { <-sem; wg.Done() }()
			h.OnStart(n.ID)
			via := &url.URL{Scheme: "http", User: url.UserPassword("n"+strconv.FormatInt(n.ID, 10), secret), Host: net.JoinHostPort("127.0.0.1", strconv.Itoa(port))}
			res := unlock.Check(ctx, via, timeout)
			if ctx.Err() != nil {
				return
			}
			s.SetUnlock(n.ID, res, time.Now().Unix())
			js, _ := marshal(res)
			h.OnResult(n.ID, js, "")
		}(n)
	}
	wg.Wait()
	return s.Flush()
}

// ---------------------------------------------------------------- WARP

// warpGroup is the group a WARP node goes to: groupID when it names a group
// the user can add nodes to (not a subscription, whose nodes an update
// replaces), else the "WARP" group, made when missing.
func warpGroup(s *store.Store, groupID int64) (int64, error) {
	var gid int64
	for _, g := range s.Groups() {
		if groupID != 0 && g.ID == groupID && g.URL == "" {
			return g.ID, nil
		}
		if g.Name == "WARP" && g.URL == "" {
			gid = g.ID
		}
	}
	if gid == 0 {
		g, err := s.AddGroup(store.Group{Name: "WARP"})
		if err != nil {
			return 0, err
		}
		gid = g.ID
	}
	return gid, nil
}

// AddWarpTo creates a Cloudflare WARP device and adds it as a WireGuard node
// to the group the page that makes it asked for (0 = the "WARP" group, made
// when missing); proxy carries the request while connected. It returns the
// node as JSON.
func AddWarpTo(proxy string, groupID int64) (string, error) {
	s, err := current()
	if err != nil {
		return "", err
	}
	ctx, cancel := context.WithTimeout(context.Background(), 30*time.Second)
	defer cancel()
	name, ob, err := warp.Register(ctx, client(proxy, 30*time.Second))
	if err != nil {
		return "", err
	}
	gid, err := warpGroup(s, groupID)
	if err != nil {
		return "", err
	}
	added, err := s.AddProfiles(gid, []store.Profile{{Name: name, Type: "wireguard", Outbound: ob}})
	if err != nil || len(added) == 0 {
		return "", err
	}
	return marshal(added[0])
}

// AddWarpMASQUETo creates a Cloudflare WARP device for MASQUE and adds it to
// the group asked for (0 = the "WARP" group, made when missing) as two nodes,
// the same device both: over HTTP/3 (QUIC), and over HTTP/2 for networks that
// let no UDP through. proxy carries the requests while connected. It returns
// the first node as JSON.
func AddWarpMASQUETo(proxy string, groupID int64) (string, error) {
	s, err := current()
	if err != nil {
		return "", err
	}
	ctx, cancel := context.WithTimeout(context.Background(), 45*time.Second)
	defer cancel()
	names, obs, err := warp.RegisterMASQUE(ctx, client(proxy, 45*time.Second))
	if err != nil {
		return "", err
	}
	gid, err := warpGroup(s, groupID)
	if err != nil {
		return "", err
	}
	nodes := make([]store.Profile, 0, len(obs))
	for i, ob := range obs {
		nodes = append(nodes, store.Profile{Name: names[i], Type: "masque-client", Outbound: ob})
	}
	added, err := s.AddProfiles(gid, nodes)
	if err != nil || len(added) == 0 {
		return "", err
	}
	return marshal(added[0])
}

// ---------------------------------------------------------------- ad-blocking lists

// AdBlockSources is, as JSON, the lists the "block ads" step can use
// ([{id, name, url, note}], id "" the built-in one).
func AdBlockSources() (string, error) { return marshal(config.AdBlockSources) }

// RefreshRuleSets downloads again the rule-sets given by address (the chosen
// ad-blocking list among them) that are a day old or missing, asks again
// for the rule-sets the config last built went without (RuleSetsUnused), and
// for the built-in ad list while it is still the copy from inside the app,
// through proxy when given. The core reloads a rule-set file when it changes,
// but a rule-set that was missing was left out of the config (for the ad
// list, the built-in one stood in): it returns how many of those are there
// now, for the caller to reload.
func RefreshRuleSets(ruleSetDir, proxy string) (int32, error) {
	s, err := current()
	if err != nil {
		return 0, err
	}
	set := s.Settings()
	var stale, missing []string
	for tag := range config.URLRuleSets(set) {
		// (a file an earlier version wrote without looking at it is not there)
		info, err := os.Stat(filepath.Join(ruleSetDir, tag+".srs"))
		if err != nil || !config.HasRuleSet(ruleSetDir, tag) {
			missing = append(missing, tag)
			stale = append(stale, tag)
		} else if time.Since(info.ModTime()) > 24*time.Hour {
			stale = append(stale, tag)
		}
	}
	// what the config last built went without is asked for again (not names
	// that do not exist)
	ruleSetNoteMu.Lock()
	unused := ruleSetsUnused
	ruleSetNoteMu.Unlock()
	for _, m := range unused {
		if !slices.Contains(stale, m.Tag) && ruleset.Known(m.Tag) && !config.HasRuleSet(ruleSetDir, m.Tag) {
			missing = append(missing, m.Tag)
			stale = append(stale, m.Tag)
		}
	}
	// a list that is still the copy from inside the app though a newer one is
	// to be had (the ad list): downloaded now that the connection is up. The
	// core takes up a rule-set file that changed by itself; a download that
	// fails leaves the copy in use.
	for _, name := range config.RequiredRuleSets(phoneSettings(set)) {
		if ruleset.StandIn(name) && !slices.Contains(stale, name) && ruleset.IsBundledCopy(name, filepath.Join(ruleSetDir, name+".srs")) {
			stale = append(stale, name)
		}
	}
	if len(stale) == 0 {
		return 0, nil
	}
	ruleSetMu.Lock()
	defer ruleSetMu.Unlock()
	err = fetchRuleSets(ruleSetDir, phoneSettings(set), stale, proxy)
	var added int32
	for _, tag := range missing {
		if config.HasRuleSet(ruleSetDir, tag) {
			added++
		}
	}
	return added, err
}
