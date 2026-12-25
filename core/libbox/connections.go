package libbox

import (
	"reflect"
	"unsafe"

	"github.com/sagernet/sing-box/daemon"
	box "github.com/sagernet/sing-box/experimental/libbox"
	M "github.com/sagernet/sing/common/metadata"
)

// What happened to a connection (ConnectionEvent.Type).
const (
	ConnectionEventNew = iota
	ConnectionEventUpdate
	ConnectionEventClosed
)

// ConnectionEvent is one change in the core's table of connections.
type ConnectionEvent struct {
	Type          int32
	ID            string
	Connection    *Connection
	UplinkDelta   int64
	DownlinkDelta int64
	ClosedAt      int64
}

// ConnectionEvents is one batch of the stream; Reset: the table starts anew.
type ConnectionEvents struct {
	Reset  bool
	events []*ConnectionEvent
}

func (c *ConnectionEvents) Iterator() ConnectionEventIterator { return newIterator(c.events) }

type ConnectionEventIterator interface {
	Next() *ConnectionEvent
	HasNext() bool
}

type ProcessInfo struct {
	ProcessID   int64
	UserID      int32
	UserName    string
	ProcessPath string

	packageNames []string
}

func (p *ProcessInfo) PackageNames() StringIterator { return newIterator(p.packageNames) }

type Connection struct {
	ID            string
	Inbound       string
	InboundType   string
	IPVersion     int32
	Network       string
	Source        string
	Destination   string
	Domain        string
	Protocol      string
	User          string
	FromOutbound  string
	CreatedAt     int64
	ClosedAt      int64
	Uplink        int64
	Downlink      int64
	UplinkTotal   int64
	DownlinkTotal int64
	Rule          string
	Outbound      string
	OutboundType  string
	ProcessInfo   *ProcessInfo

	chainList []string
}

func (c *Connection) Chain() StringIterator { return newIterator(c.chainList) }

// DisplayDestination shows the name the app asked for in place of the address it resolved to.
func (c *Connection) DisplayDestination() string {
	destination := M.ParseSocksaddr(c.Destination)
	if destination.IsIP() && c.Domain != "" {
		return M.Socksaddr{Fqdn: c.Domain, Port: destination.Port}.String()
	}
	return c.Destination
}

// The core's ConnectionEvents keeps its batch to itself (the core's own apps
// feed it to a table and ask that table). NextBox counts traffic per app from
// the events themselves, so the batch is read where it lies: the struct's one
// field. batchReadable says the struct still looks as this code expects; when
// a later core changes it, events stop (and the test of this package fails)
// instead of reading something else.
var batchReadable = func() bool {
	t := reflect.TypeOf(box.ConnectionEvents{})
	return t.NumField() == 1 && t.Field(0).Name == "batch" && t.Field(0).Type == reflect.TypeOf((*daemon.ConnectionEvents)(nil))
}()

func batchOf(events *box.ConnectionEvents) *daemon.ConnectionEvents {
	if events == nil || !batchReadable {
		return nil
	}
	return *(**daemon.ConnectionEvents)(unsafe.Pointer(events))
}

func connectionEvents(events *box.ConnectionEvents) *ConnectionEvents {
	batch := batchOf(events)
	if batch == nil {
		return nil
	}
	out := &ConnectionEvents{Reset: batch.Reset_, events: make([]*ConnectionEvent, 0, len(batch.Events))}
	for _, e := range batch.Events {
		if e == nil {
			continue
		}
		ev := &ConnectionEvent{
			Type: int32(e.Type), ID: e.Id,
			UplinkDelta: e.UplinkDelta, DownlinkDelta: e.DownlinkDelta, ClosedAt: e.ClosedAt,
		}
		if e.Connection != nil {
			ev.Connection = connection(e.Connection)
		}
		out.events = append(out.events, ev)
	}
	return out
}

func connection(c *daemon.Connection) *Connection {
	out := &Connection{
		ID: c.Id, Inbound: c.Inbound, InboundType: c.InboundType, IPVersion: c.IpVersion,
		Network: c.Network, Source: c.Source, Destination: c.Destination, Domain: c.Domain,
		Protocol: c.Protocol, User: c.User, FromOutbound: c.FromOutbound,
		CreatedAt: c.CreatedAt, ClosedAt: c.ClosedAt,
		Uplink: c.Uplink, Downlink: c.Downlink, UplinkTotal: c.UplinkTotal, DownlinkTotal: c.DownlinkTotal,
		Rule: c.Rule, Outbound: c.Outbound, OutboundType: c.OutboundType,
		chainList: c.ChainList,
	}
	if p := c.ProcessInfo; p != nil {
		out.ProcessInfo = &ProcessInfo{
			ProcessID: int64(p.ProcessId), UserID: p.UserId, UserName: p.UserName, ProcessPath: p.ProcessPath,
			packageNames: p.PackageNames,
		}
	}
	return out
}
