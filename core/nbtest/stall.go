package nbtest

// What the stall monitor (nextbox/mobile/stall.go) asks of the running core:
// this package can reach into it.

import (
	"bytes"
	"cmp"
	"context"
	"encoding/json"
	"errors"
	"net"
	"net/url"
	"runtime/pprof"
	"slices"
	"strconv"
	"sync/atomic"

	"github.com/sagernet/sing-box/adapter"
	"github.com/sagernet/sing-box/common/trafficcontrol"
	box "github.com/sagernet/sing-box/experimental/libbox"

	nbcore "nextbox/mobile"
)

// running is the command server whose core runs now (TrackProxy sets it).
var running atomic.Pointer[box.CommandServer]

type stallProbe struct{}

func init() { nbcore.SetStallProbe(stallProbe{}) }

// Conns reads the core's own table of open connections.
func (stallProbe) Conns() string {
	server := running.Load()
	if server == nil || server.StartedService == nil {
		return ""
	}
	instance := server.StartedService.Instance()
	if instance == nil || instance.TrafficManager() == nil {
		return ""
	}
	type conn struct {
		ID    string `json:"id"`
		Up    int64  `json:"up"`
		Down  int64  `json:"down"`
		Start int64  `json:"start"`
		Proxy bool   `json:"proxy"`
		Probe bool   `json:"probe"`
		TCP   bool   `json:"tcp"`
		Dest  string `json:"dest"`
	}
	list := instance.TrafficManager().Connections()
	out := make([]conn, 0, len(list))
	for _, c := range list {
		if c == nil {
			continue
		}
		out = append(out, conn{
			ID: c.ID.String(), Up: c.Upload.Load(), Down: c.Download.Load(), Start: c.CreatedAt.UnixMilli(),
			// through the node in use, which is what the probe asks; a
			// connection the rules send through another node says nothing
			// about this one
			Proxy: trafficcontrol.IsProxyType(c.OutboundType) && (c.Outbound == nbcore.StallProxyTag || slices.Contains(c.Chain, nbcore.StallProxyTag)),
			// (the monitor's own requests come in through the probe's port)
			Probe: c.Metadata.Inbound == nbcore.StallProbeTag,
			TCP:   c.Metadata.Network == "tcp",
			Dest:  connDest(c),
		})
	}
	b, err := json.Marshal(out)
	if err != nil {
		return ""
	}
	return string(b)
}

// connDest is where a connection goes, as host:port: the name when the core
// knows one (sniffed, or behind a fake address), else the address.
func connDest(c *trafficcontrol.TrackerMetadata) string {
	host := cmp.Or(c.Metadata.Domain, c.Metadata.Destination.Fqdn)
	if host == "" && c.Metadata.Destination.Addr.IsValid() {
		host = c.Metadata.Destination.Addr.String()
	}
	if host == "" {
		return ""
	}
	return net.JoinHostPort(host, strconv.Itoa(int(c.Metadata.Destination.Port)))
}

// Reset closes the connections of the running core that go through the
// outbound tag and has that outbound forget the connections it keeps open to
// its server (what a node does when the phone moves to another network): the
// core's own ResetOutbound. With tag "", the same for every node
// (ResetProxied). Both are what NextBox for Windows reaches through the
// core's API. The direct connections stay, and the network is not reset:
// neither has anything to do with a node that went silent.
func (stallProbe) Reset(tag string) error {
	server := running.Load()
	if server == nil || server.StartedService == nil {
		return errNoCore
	}
	instance := server.StartedService.Instance()
	if instance == nil {
		return errNoCore
	}
	manager, core := instance.TrafficManager(), instance.Box()
	if core == nil || manager == nil {
		return errNoCore
	}
	outbounds, endpoints := core.Outbound().Outbounds(), core.Endpoint().Endpoints()
	if tag == "" {
		manager.ResetProxied(context.Background(), outbounds, endpoints)
		return nil
	}
	// (a tag nothing has closes nothing, and that must not pass for a reset:
	// the node was renamed since the core was started, or is not loaded)
	if !hasTag(tag, outbounds, endpoints) {
		return errors.New("the running core has no outbound " + strconv.Quote(tag))
	}
	manager.ResetOutbound(context.Background(), tag, outbounds, endpoints)
	return nil
}

var errNoCore = errors.New("no core to tell")

func hasTag(tag string, outbounds []adapter.Outbound, endpoints []adapter.Endpoint) bool {
	return slices.ContainsFunc(outbounds, func(o adapter.Outbound) bool { return o.Tag() == tag }) ||
		slices.ContainsFunc(endpoints, func(e adapter.Endpoint) bool { return e.Tag() == tag })
}

// Node measures one node through a core of its own, as the nodes page does.
// When that core does not come up (no port to be had, a configuration it does
// not take), nothing was asked of the node: "?" and why, which the monitor
// takes for "not measured", not for a node that is down.
func (stallProbe) Node(id int64, testURL string, timeoutMs int32) string {
	port, err := freePort()
	if err != nil {
		return "?" + err.Error()
	}
	secret := randomSecret()
	stop, err := startTestCore(strconv.FormatInt(id, 10), int32(port), secret)
	if err != nil {
		return "?" + err.Error()
	}
	defer stop()
	via := &url.URL{Scheme: "http", User: url.UserPassword("n"+strconv.FormatInt(id, 10), secret), Host: net.JoinHostPort("127.0.0.1", strconv.Itoa(port))}
	// whether the node works is the question, not whether the test address
	// does: the address that stands in for it is asked beside it
	return nbcore.StallMeasure(via.String(), testURL, timeoutMs)
}

// Snapshot is what every task of this process is doing: the core runs in it.
func (stallProbe) Snapshot() string {
	var buf bytes.Buffer
	if p := pprof.Lookup("goroutine"); p != nil {
		p.WriteTo(&buf, 2)
	}
	if buf.Len() > 2<<20 {
		buf.Truncate(2 << 20)
	}
	return buf.String()
}
