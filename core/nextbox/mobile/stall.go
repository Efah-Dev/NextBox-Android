package nbcore

// The stall monitor (nextbox/internal/stall) on the phone: it notices a
// connection that is up but passes nothing, tells whose fault it is and
// keeps a record. What it has to ask of the running core comes from package
// nbtest (StallProbe), what only Android knows from the app (StallHost).

import (
	"context"
	"encoding/json"
	"errors"
	"net/url"
	"path/filepath"
	"regexp"
	"strconv"
	"strings"
	"sync"
	"time"

	"nextbox/internal/config"
	"nextbox/internal/geo"
	"nextbox/internal/i18n"
	"nextbox/internal/stall"
	"nextbox/internal/store"
)

// StallProbe reaches into the running core. Package nbtest sets it.
type StallProbe interface {
	// Conns lists the connections of the running core as JSON:
	// [{"id","up","down","start" (unix ms),"proxy","tcp"}]; "" when there is no core to ask.
	Conns() string
	// Node measures the node id through a core of its own: its time in ms as
	// text, or "!" and why it failed.
	Node(id int64, testURL string, timeoutMs int32) string
	// Snapshot is what every task of the process is doing.
	Snapshot() string
	// Reset makes the running core drop the connections that go through a
	// node, also the ones it keeps open to its nodes; with all, the direct
	// ones as well. false when there is no core to tell.
	Reset(all bool) bool
}

// StallHost is the Android app.
type StallHost interface {
	// Network names the kind of network the phone is on ("Wi-Fi", "移动网络"), "" when none.
	Network() string
	// Node is the id of the node the connection uses now (0: none).
	Node() int64
	// Direct asks url outside the VPN, on the network under it: its time in
	// ms, or -1.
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

// stallConfigure takes the two switches from the settings.
func stallConfigure() {
	s, err := current()
	if err != nil {
		return
	}
	set := s.Settings()
	stallMonitor().Configure(!set.StallMonitorOff, !set.StallQuiet)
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

// StallRecord is one of them in full, as JSON. The sites its log lines name
// are hidden unless keepHosts is set.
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
		for i, l := range r.Logs {
			r.Logs[i] = stall.MaskHosts(l)
		}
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

// StallClear removes every record.
func StallClear() {
	m := stallMonitor()
	if m == nil {
		return
	}
	m.Dismiss()
	m.Store().Clear()
}

// stallEnv is the phone as the monitor sees it.
type stallEnv struct{}

func stallParts() (StallProbe, StallHost) {
	stallNow.Lock()
	defer stallNow.Unlock()
	return stallNow.probe, stallNow.host
}

func (stallEnv) Conns(context.Context) ([]stall.Conn, error) {
	p, _ := stallParts()
	if p == nil {
		return nil, errors.New("no core to ask")
	}
	js := p.Conns()
	if js == "" {
		return nil, errors.New("no core to ask")
	}
	var list []struct {
		ID    string `json:"id"`
		Up    int64  `json:"up"`
		Down  int64  `json:"down"`
		Start int64  `json:"start"`
		Proxy bool   `json:"proxy"`
		Probe bool   `json:"probe"`
		TCP   bool   `json:"tcp"`
	}
	if err := json.Unmarshal([]byte(js), &list); err != nil {
		return nil, err
	}
	out := make([]stall.Conn, len(list))
	for i, c := range list {
		out[i] = stall.Conn{ID: c.ID, Up: c.Up, Down: c.Down, Start: time.UnixMilli(c.Start), Proxy: c.Proxy, Probe: c.Probe, TCP: c.TCP}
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
		return geo.MeasureRTT(ctx, via, set.TestURL, 3*time.Second)
	case stall.CheckDirect:
		if host == nil {
			return 0, stall.ErrSkip
		}
		for _, u := range stall.DirectURLs {
			if ms := host.Direct(u, 4000); ms >= 0 {
				return int(ms), nil
			}
		}
		return 0, errors.New(i18n.T("超时"))
	case stall.CheckNode, stall.CheckOther:
		if p == nil || host == nil {
			return 0, stall.ErrSkip
		}
		id := host.Node()
		if kind == stall.CheckOther {
			id = stallOther(s, id)
		}
		if id == 0 {
			return 0, stall.ErrSkip
		}
		res := p.Node(id, set.TestURL, int32(min(max(set.TestTimeout, 3000), 6000)))
		if msg, failed := strings.CutPrefix(res, "!"); failed {
			return 0, errors.New(msg)
		}
		ms, err := strconv.Atoi(res)
		if err != nil {
			return 0, stall.ErrSkip
		}
		return ms, nil
	}
	// the core runs inside this app and has no control port; names are
	// resolved inside the VPN, where this app cannot ask the way others do
	return 0, stall.ErrSkip
}

// stallOther is another node of the group of the node id that worked when
// last tested and sits on another server (0: none).
func stallOther(s *store.Store, id int64) int64 {
	cur, ok := s.Profile(id)
	if !ok {
		return 0
	}
	server := func(p store.Profile) string { v, _ := p.Outbound["server"].(string); return v }
	var best store.Profile
	for _, p := range s.Profiles(cur.GroupID) {
		if p.ID == cur.ID || p.Info || p.IsChain() || p.Latency <= 0 || server(p) == server(cur) {
			continue
		}
		if best.ID == 0 || p.Latency < best.Latency {
			best = p
		}
	}
	return best.ID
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

func (stallEnv) Snapshot(context.Context) (string, error) {
	p, _ := stallParts()
	if p == nil {
		return "", errors.New("no core to ask")
	}
	return stallRedact(p.Snapshot()), nil
}

func (stallEnv) Reset(_ context.Context, all bool) error {
	p, _ := stallParts()
	if p == nil || !p.Reset(all) {
		return errors.New("no core to ask")
	}
	return nil
}

func (stallEnv) Redact(text string) string { return stallRedact(text) }

func (stallEnv) Say(line string) { StallLog("[NextBox] " + i18n.T("断流监控：") + line) }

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
// node, changed settings.
func StallReloaded() { stallMonitor().Calm(i18n.T("切换了节点或重新载入了配置")) }

// StallNetworkChanged tells that the phone moved to another network.
func StallNetworkChanged() { stallMonitor().Calm(i18n.T("网络发生了变化")) }

// StallDebug tells in a line what the monitor is doing (debug builds print it).
func StallDebug() string { return stallMonitor().Debug() }
