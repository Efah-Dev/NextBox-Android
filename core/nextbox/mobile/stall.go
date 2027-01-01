package nbcore

// The stall monitor (nextbox/internal/stall) on the phone: it notices a
// connection that is up but passes nothing, tells whose fault it is and
// keeps a record. What it has to ask of the running core comes from package
// nbtest (StallProbe), what only Android knows from the app (StallHost).

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"net/url"
	"path/filepath"
	"regexp"
	"strconv"
	"strings"
	"sync"
	"sync/atomic"
	"time"

	"nextbox/internal/config"
	"nextbox/internal/geo"
	"nextbox/internal/i18n"
	"nextbox/internal/link"
	"nextbox/internal/stall"
	"nextbox/internal/store"
)

// StallProbe reaches into the running core. Package nbtest sets it.
type StallProbe interface {
	// Conns lists the connections of the running core as JSON:
	// [{"id","up","down","start" (unix ms),"proxy","probe","tcp","dest" (host:port)}];
	// "" when there is no core to ask.
	Conns() string
	// Node measures the node id through a core of its own: its time in ms as
	// text, or "!" and why it failed, or "?" and why it could not be asked at
	// all (the core of its own did not start: nothing was measured).
	Node(id int64, testURL string, timeoutMs int32) string
	// Snapshot is what every task of the process is doing.
	Snapshot() string
	// Reset makes the running core drop the connections that go through the
	// outbound tag, and has that outbound forget the ones it keeps open to
	// its server; with tag "", the same for every node. A direct connection
	// is never closed and the network is not reset. An error when it was not
	// done: there is no core to tell, or it has no outbound of that tag.
	Reset(tag string) error
}

// StallHost is the Android app.
type StallHost interface {
	// Network names the kind of network the phone is on ("Wi-Fi", "移动网络"), "" when none.
	Network() string
	// Node is the id of the node the connection uses now (0: none).
	Node() int64
	// Direct asks url outside the VPN, on the network under it: its time in
	// ms, -1 when it was asked and did not answer, -2 when it could not be
	// asked (there is no network under the VPN to ask on).
	Direct(url string, timeoutMs int32) int32
	// Changed is called with StallState when what there is to show changed.
	Changed(state string)
}

var stallNow struct {
	sync.Mutex
	probe   StallProbe
	host    StallHost
	monitor *stall.Monitor
	app     string
	core    string
	os      string
	since   time.Time
}

// SetStallProbe is called by package nbtest when it is loaded.
// StallProxyTag is the tag of the node in use in a running configuration:
// the connections that count for the monitor go through it.
const StallProxyTag = config.TagProxy

// StallProbeTag is the tag of the port the monitor's own requests come in
// through: they are not the user's traffic.
const StallProbeTag = config.TagProbe

func SetStallProbe(p StallProbe) {
	stallNow.Lock()
	stallNow.probe = p
	stallNow.Unlock()
}

func stallMonitor() *stall.Monitor {
	stallNow.Lock()
	defer stallNow.Unlock()
	return stallNow.monitor
}

// StallStart starts the monitor, once: its records go into dir; app, core and
// os are the versions a record names ("3.0.0", "NextBox-core 1.0.0", "Android 15").
func StallStart(dir, app, core, os string, host StallHost) {
	stallNow.Lock()
	stallNow.host, stallNow.app, stallNow.core, stallNow.os = host, app, core, os
	if stallNow.monitor != nil {
		stallNow.Unlock()
		return
	}
	m := stall.New(stallEnv{}, filepath.Join(dir, "stalls"), stall.Defaults())
	stallNow.monitor = m
	stallNow.Unlock()
	stallConfigure()
	go m.Run(context.Background())
}

// stallConfigure takes the three switches from the settings.
func stallConfigure() {
	s, err := current()
	if err != nil {
		return
	}
	set := s.Settings()
	stallMonitor().Configure(!set.StallMonitorOff, !set.StallQuiet, !set.StallNoRecover)
}

// StallConnected tells that the VPN is up, or gone.
func StallConnected(up bool) {
	stallNow.Lock()
	if up {
		stallNow.since = time.Now()
	}
	stallNow.Unlock()
	stallMonitor().Connected(up)
}

// StallPause stops the watching while the screen is off: Android puts the
// network to sleep then, and that is no stall.
func StallPause(paused bool) { stallMonitor().Pause(paused) }

// StallLog takes a line of the core's log.
func StallLog(line string) { stallMonitor().Log(time.Now().Format("15:04:05") + " " + line) }

// StallState is, as JSON, the stall going on (now) and the last one whose
// card is not put away (last).
func StallState() string {
	out, _ := marshal(stallMonitor().State())
	return out
}

// StallDismiss puts the card of the last stall away.
func StallDismiss() { stallMonitor().Dismiss() }

// StallRecords lists the stalls kept as JSON, the newest first.
func StallRecords() string {
	m := stallMonitor()
	if m == nil {
		return "[]"
	}
	out, _ := marshal(m.Store().List())
	return out
}

// StallRecord is one of them in full, as JSON. The sites and addresses its
// log lines and its checks' errors name are hidden unless keepHosts is set.
func StallRecord(id string, keepHosts bool) (string, error) {
	m := stallMonitor()
	if m == nil {
		return "", errors.New("nbcore: StallStart has not been called")
	}
	r, err := m.Store().Load(id)
	if err != nil {
		return "", err
	}
	if !keepHosts {
		r.HideHosts()
	}
	return marshal(r)
}

// StallReport words the record id for an issue, as JSON {title, body, url}.
func StallReport(id string, keepHosts bool) (string, error) {
	m := stallMonitor()
	if m == nil {
		return "", errors.New("nbcore: StallStart has not been called")
	}
	r, err := m.Store().Load(id)
	if err != nil {
		return "", err
	}
	title, body := stall.Report(r, keepHosts)
	return marshal(map[string]string{"title": title, "body": body, "url": stall.IssueURL + "?title=" + url.QueryEscape(title)})
}

// StallClear removes every record; the one of a stall that is going on stays
// (stall.Monitor.Clear).
func StallClear() { stallMonitor().Clear() }

// stallEnv is the phone as the monitor sees it.
type stallEnv struct{}

func stallParts() (StallProbe, StallHost) {
	stallNow.Lock()
	defer stallNow.Unlock()
	return stallNow.probe, stallNow.host
}

// The calls into the running core (StallProbe) and into the app (StallHost)
// take no context, and hang with whatever they ask: a core that is stuck, a
// request on a network that is gone. The monitor gives each of them a time,
// and waited for them beyond it (a check that never came back kept a stall
// from ever getting its verdict). So each runs beside its caller, which stops
// waiting when the time is up: the answer that comes late is dropped, and
// while one is still out no second one of its kind is sent after it.
var stallCalls struct {
	conns, snapshot, reset, direct, node, other atomic.Bool
}

// stallCall runs fn as told above. busy is what it answers while the call
// before it is still out.
func stallCall[T any](ctx context.Context, out *atomic.Bool, busy error, fn func() (T, error)) (T, error) {
	var zero T
	if !out.CompareAndSwap(false, true) {
		return zero, busy
	}
	type answer struct {
		v   T
		err error
	}
	done := make(chan answer, 1) // (room for the late one: nobody may be there to take it)
	go func() {
		defer out.Store(false)
		v, err := fn()
		done <- answer{v, err}
	}()
	select {
	case r := <-done:
		return r.v, r.err
	case <-ctx.Done():
		return zero, errors.New(i18n.T("超时"))
	}
}

var (
	errStallNoCore = errors.New("no core to ask")
	errStallOut    = errors.New("the call before this one has not come back")
	// a check that cannot be made now is not a check that failed
	errStallCheckOut = fmt.Errorf("%w: the check before this one has not come back", stall.ErrSkip)
)

func (stallEnv) Conns(ctx context.Context) ([]stall.Conn, error) {
	p, _ := stallParts()
	if p == nil {
		return nil, errStallNoCore
	}
	js, err := stallCall(ctx, &stallCalls.conns, errStallOut, func() (string, error) { return p.Conns(), nil })
	if err != nil {
		return nil, err
	}
	if js == "" {
		return nil, errStallNoCore
	}
	var list []struct {
		ID    string `json:"id"`
		Up    int64  `json:"up"`
		Down  int64  `json:"down"`
		Start int64  `json:"start"`
		Proxy bool   `json:"proxy"`
		Probe bool   `json:"probe"`
		TCP   bool   `json:"tcp"`
		Dest  string `json:"dest"`
	}
	if err := json.Unmarshal([]byte(js), &list); err != nil {
		return nil, err
	}
	out := make([]stall.Conn, len(list))
	for i, c := range list {
		out[i] = stall.Conn{ID: c.ID, Up: c.Up, Down: c.Down, Start: time.UnixMilli(c.Start), Proxy: c.Proxy, Probe: c.Probe, TCP: c.TCP, Dest: c.Dest}
	}
	return out, nil
}

func (stallEnv) Check(ctx context.Context, kind string) (int, error) {
	s, err := current()
	if err != nil {
		return 0, err
	}
	set := s.Settings()
	p, host := stallParts()
	switch kind {
	case stall.CheckPath:
		// through the running core to the node in use, whatever the rules
		// say: the port the exit check has (exit.go)
		probe.Lock()
		port, secret := probe.port, probe.secret
		probe.Unlock()
		if port == 0 {
			return 0, stall.ErrSkip
		}
		via := &url.URL{Scheme: "http", User: url.UserPassword(probeUser, secret), Host: "127.0.0.1:" + strconv.Itoa(port)}
		// (a test address can fail where the way works: the one that stands
		// in for it is asked beside it, and either answering is an answer)
		r, err := geo.MeasureEither(ctx, via, set.TestURL, 3*time.Second)
		return r.MS, err
	case stall.CheckDirect:
		if host == nil {
			return 0, stall.ErrSkip
		}
		return stallCall(ctx, &stallCalls.direct, errStallCheckOut, func() (int, error) {
			asked, why := false, i18n.T("超时")
			for _, u := range stall.DirectURLs {
				// a request gets the time that is left and no more: nobody
				// waits for it any longer than that
				left := 4 * time.Second
				if end, ok := ctx.Deadline(); ok {
					left = min(left, time.Until(end))
				}
				if ctx.Err() != nil || left < 200*time.Millisecond {
					break
				}
				switch ms := host.Direct(u, int32(left.Milliseconds())); {
				case ms >= 0:
					return int(ms), nil
				case ms == -1:
					asked = true
				default:
					why = i18n.T("网络不通") // (none to ask on: the next address has none either)
				}
			}
			if !asked {
				return 0, stallNotStarted(kind, why)
			}
			return 0, errors.New(i18n.T("超时"))
		})
	case stall.CheckNode, stall.CheckOther:
		if p == nil || host == nil {
			return 0, stall.ErrSkip
		}
		out := &stallCalls.node
		if kind == stall.CheckOther {
			out = &stallCalls.other
		}
		return stallCall(ctx, out, errStallCheckOut, func() (int, error) {
			node, ok := s.Profile(host.Node())
			if ok && kind == stall.CheckOther {
				node, ok = stallOther(s, node)
			}
			if !ok {
				return 0, stall.ErrSkip
			}
			// a core of our own connecting with such a node would throw the
			// user's connection off: the ordinary tests leave it out as well
			if stallOneSession(s, node) {
				return 0, stall.ErrOneSession
			}
			res := p.Node(node.ID, set.TestURL, int32(min(max(set.TestTimeout, 3000), 6000)))
			if why, unasked := strings.CutPrefix(res, "?"); unasked {
				return 0, stallNotStarted(kind, why)
			}
			if msg, failed := strings.CutPrefix(res, "!"); failed {
				return 0, errors.New(msg)
			}
			ms, err := strconv.Atoi(res)
			if err != nil {
				return 0, stall.ErrSkip
			}
			return ms, nil
		})
	}
	// the core runs inside this app and has no control port; names are
	// resolved inside the VPN, where this app cannot ask the way others do
	return 0, stall.ErrSkip
}

// stallNotStarted is what a check answers that could not begin: its own core
// did not come up (a port was taken, a file could not be written), there was
// no network to ask on, no time was left. Nothing was asked, so nothing was
// measured, and that is not a way that is dead: it is skipped, and said.
// (Once it counted as one: a direct check that could not start made "the
// device's network is down" of a stall.)
func stallNotStarted(kind, why string) error {
	stallEnv{}.Say(fmt.Sprintf(i18n.T("对照“%s”没能开始，不算数：%s"), stall.CheckName(kind), stallRedact(why)))
	return stall.ErrSkip
}

// StallMeasure asks testURL through proxy ("http://user:password@127.0.0.1:port"),
// and beside it the address that stands in for it, the way the monitor's own
// probe does (geo.MeasureEither): the time in ms as text, or "!" and why it
// failed ("?" and why when it could not ask at all). For package nbtest, which starts the core the node check asks
// through and cannot reach the shared packages itself.
func StallMeasure(proxy, testURL string, timeoutMs int32) string {
	via, err := url.Parse(proxy)
	if err != nil {
		return "?" + err.Error() // (nothing was asked)
	}
	timeout := time.Duration(max(1000, timeoutMs)) * time.Millisecond
	ctx, cancel := context.WithTimeout(context.Background(), 2*timeout+time.Second)
	defer cancel()
	r, err := geo.MeasureEither(ctx, via, testURL, timeout)
	if err != nil {
		return "!" + err.Error()
	}
	// (the first request's time, the connecting and the handshakes included:
	// what a probe has to get done in its three seconds, see stall.SlowMs)
	return strconv.Itoa(max(r.MS, int(r.First.Milliseconds())))
}

// stallOneSession reports whether a core of our own must not connect with the
// node while the connection is up (store.OneSession): the node itself, a
// member of its chain, or a node it is dialed through or leaves through.
func stallOneSession(s *store.Store, p store.Profile) bool {
	if store.OneSession(p) {
		return true
	}
	for _, m := range s.Members(p) {
		if store.OneSession(m) {
			return true
		}
	}
	for _, id := range []int64{p.Front, p.Landing} {
		if m, ok := s.Profile(id); id != 0 && ok && store.OneSession(m) {
			return true
		}
	}
	for via := link.Via(p.Outbound); via != nil; via = link.Via(via) {
		if t, _ := via["type"].(string); store.OneSession(store.Profile{Type: t}) {
			return true
		}
	}
	return false
}

// stallOther is another node of cur's group that worked when last tested and
// sits on another server (a WireGuard node's server is its peer's), and that
// a core of our own may connect with.
func stallOther(s *store.Store, cur store.Profile) (store.Profile, bool) {
	var best store.Profile
	for _, p := range s.Profiles(cur.GroupID) {
		if p.ID == cur.ID || p.Info || p.IsChain() || p.Latency <= 0 || p.Host() == cur.Host() || stallOneSession(s, p) {
			continue
		}
		if best.ID == 0 || p.Latency < best.Latency {
			best = p
		}
	}
	return best, best.ID != 0
}

func (stallEnv) Info() stall.Info {
	stallNow.Lock()
	info := stall.Info{App: stallNow.app, Core: stallNow.core, OS: stallNow.os, Mode: "VPN"}
	host := stallNow.host
	if !stallNow.since.IsZero() {
		info.Since = stallNow.since.Unix()
	}
	stallNow.Unlock()
	s, err := current()
	if err != nil {
		return info
	}
	switch s.Settings().RouteMode {
	case "rule":
		info.Route = i18n.T("规则分流")
	case "direct":
		info.Route = i18n.T("全部直连")
	default:
		info.Route = i18n.T("全局代理")
	}
	if host != nil {
		info.Network = host.Network()
		if p, ok := s.Profile(host.Node()); ok {
			info.NodeName, info.NodeType = p.Name, stall.NodeKind(p.Type, p.Outbound)
			info.UDP = stall.NodeUDP(p.Type, p.Outbound) || link.OverUDP(p.Outbound)
		}
	}
	return info
}

func (stallEnv) Network() string {
	if _, host := stallParts(); host != nil {
		return host.Network()
	}
	return ""
}

func (stallEnv) Snapshot(ctx context.Context) (string, error) {
	p, _ := stallParts()
	if p == nil {
		return "", errStallNoCore
	}
	return stallCall(ctx, &stallCalls.snapshot, errStallOut, func() (string, error) { return stallRedact(p.Snapshot()), nil })
}

// Reset: the core closes connections that go through a node and has the node
// forget the ones it kept open to its server. First only the node in use
// (other nodes the rules send traffic through are fine as far as anybody
// knows), then every node. A direct connection is never closed, and the
// network is not reset: neither had anything to do with the stall.
func (stallEnv) Reset(ctx context.Context, scope stall.ResetScope) error {
	p, host := stallParts()
	if p == nil {
		return errStallNoCore
	}
	var tags []string // with none, every node's
	if scope == stall.ResetNode {
		if host != nil {
			tags = stallNodeTags(host.Node())
		}
		if len(tags) == 0 {
			// rather nothing than everybody's connections
			return errors.New("the node in use has no outbound of its own")
		}
	} else {
		tags = []string{""}
	}
	_, err := stallCall(ctx, &stallCalls.reset, errStallOut, func() (struct{}, error) {
		if err := p.Reset(tags[0]); err != nil {
			return struct{}{}, err
		}
		// A chain, or a node with a front or a landing node, is several
		// outbounds, and the connection that went dead may be the one an
		// earlier hop keeps to its server: each of them is told. (The
		// connections themselves are closed by now; a hop that cannot be
		// told is said, and does not undo the rest.)
		for _, hop := range tags[1:] {
			if err := p.Reset(hop); err != nil {
				stallEnv{}.Say(fmt.Sprintf(i18n.T("重置“%s”没有成功：%s"), hop, err.Error()))
			}
		}
		return struct{}{}, nil
	})
	return err
}

// stallNodeTags are the outbounds of the node id in the configuration the
// core runs with, the one the connections leave through first and then the
// hops before it (a chain's members, a front or a landing node, the node a
// Clash node is dialed through); none when the configuration does not load
// the node. The tags are made from what the connection uses, the same way
// BuildConfig made them (connectInput, config.Expand).
func stallNodeTags(id int64) []string {
	s, err := current()
	if err != nil || id == 0 {
		return nil
	}
	in, err := connectInput(s, phoneSettings(s.Settings()))
	if err != nil {
		return nil
	}
	_, all, _ := in.Tags()
	tag := all[id]
	if tag == "" {
		return nil
	}
	tags := []string{tag}
	if p, ok := s.Profile(id); ok {
		hops, _ := config.Expand(p, tag, s.Profile, nil)
		for _, hop := range hops {
			if t, _ := hop["tag"].(string); t != "" && t != tag {
				tags = append(tags, t)
			}
		}
	}
	return tags
}

func (stallEnv) Redact(text string) string { return stallRedact(text) }

func (stallEnv) Say(line string) { stallLog("[NextBox] " + i18n.T("断流监控：") + line) }

// (a variable: the tests read what was said)
var stallLog = StallLog

func (stallEnv) Changed(stall.State) {
	if _, host := stallParts(); host != nil {
		host.Changed(StallState())
	}
}

var (
	uuidForm = regexp.MustCompile(`(?i)\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\b`)
	// the parts of a node that tell where it is and how to get in
	privateKeys = map[string]bool{
		"server": true, "password": true, "uuid": true, "username": true, "public_key": true, "private_key": true,
		"short_id": true, "pre_shared_key": true, "peer_public_key": true, "auth_str": true, "path": true, "host": true,
		"server_name": true, "local_address": true, "service_name": true,
	}
)

// stallRedact removes what is private from text: the servers, names and
// secrets of the nodes, the subscription addresses, and whatever looks like
// a UUID. (Addresses and sites are hidden by stall.MaskHosts when a report
// is made.)
func stallRedact(text string) string {
	s, err := current()
	if err != nil || text == "" {
		return text
	}
	var pairs []string
	seen := map[string]bool{}
	add := func(v, as string) {
		if len(v) < 4 || seen[v] {
			return
		}
		seen[v] = true
		pairs = append(pairs, v, as)
	}
	var walk func(v any, private bool)
	walk = func(v any, private bool) {
		switch x := v.(type) {
		case map[string]any:
			for k, e := range x {
				walk(e, privateKeys[k])
			}
		case []any:
			for _, e := range x {
				walk(e, private)
			}
		case string:
			if private {
				add(x, "<node>")
			}
		}
	}
	for _, g := range s.Groups() {
		add(g.URL, "<subscription>")
		for _, p := range s.Profiles(g.ID) {
			add(p.Name, "<name>")
			walk(p.Outbound, false)
		}
	}
	// the longest first: a name that holds a server must not be cut in two
	order := make([]int, len(pairs)/2)
	for i := range order {
		order[i] = i
	}
	for i := 1; i < len(order); i++ {
		for j := i; j > 0 && len(pairs[2*order[j]]) > len(pairs[2*order[j-1]]); j-- {
			order[j], order[j-1] = order[j-1], order[j]
		}
	}
	sorted := make([]string, 0, len(pairs))
	for _, i := range order {
		sorted = append(sorted, pairs[2*i], pairs[2*i+1])
	}
	text = strings.NewReplacer(sorted...).Replace(text)
	return uuidForm.ReplaceAllString(text, "<uuid>")
}

// StallReloaded tells that the running core got another config: another
// node, changed settings. A stall that was going on ends there.
func StallReloaded() { stallMonitor().Calm(i18n.T("切换了节点或重新载入了配置")) }

// StallMoved tells that the policy group the connection uses moved to another
// member, by its own test or by the user's pick: what was going on was the
// other node's.
func StallMoved() { stallMonitor().Calm(i18n.T("分组代理换了节点")) }

// StallNetworkChanged tells that the phone moved to another network.
func StallNetworkChanged() { stallMonitor().Calm(i18n.T("网络发生了变化")) }

// StallDebug tells in a line what the monitor is doing (debug builds print it).
func StallDebug() string { return stallMonitor().Debug() }
