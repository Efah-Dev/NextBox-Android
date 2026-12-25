package libbox

import (
	box "github.com/sagernet/sing-box/experimental/libbox"
)

// CommandClientOptions say which streams a client wants.
type CommandClientOptions struct {
	commands       []int32
	StatusInterval int64
}

func (o *CommandClientOptions) AddCommand(command int32) {
	o.commands = append(o.commands, command)
}

// CommandClientHandler takes what the running core streams.
type CommandClientHandler interface {
	Connected()
	Disconnected(message string)
	SetDefaultLogLevel(level int32)
	ClearLogs()
	WriteLogs(messageList LogIterator)
	WriteStatus(message *StatusMessage)
	WriteGroups(message OutboundGroupIterator)
	WriteOutbounds(message OutboundGroupItemIterator)
	InitializeClashMode(modeList StringIterator, currentMode string)
	UpdateClashMode(newMode string)
	WriteConnectionEvents(events *ConnectionEvents)
}

type LogEntry struct {
	Level   int32
	Message string
}

type LogIterator interface {
	Len() int32
	HasNext() bool
	Next() *LogEntry
}

type StatusMessage struct {
	Memory           int64
	Goroutines       int32
	ConnectionsIn    int32
	ConnectionsOut   int32
	TrafficAvailable bool
	Uplink           int64
	Downlink         int64
	UplinkTotal      int64
	DownlinkTotal    int64
}

type OutboundGroup struct {
	Tag        string
	Type       string
	Selectable bool
	Selected   string
	IsExpand   bool

	items []OutboundGroupItem
}

func (g *OutboundGroup) GetItems() OutboundGroupItemIterator { return newPtrIterator(g.items) }

type OutboundGroupIterator interface {
	Next() *OutboundGroup
	HasNext() bool
}

type OutboundGroupItem struct {
	Tag          string
	Type         string
	URLTestTime  int64
	URLTestDelay int32
}

type OutboundGroupItemIterator interface {
	Next() *OutboundGroupItem
	HasNext() bool
}

func groupItems(list []box.OutboundGroupItem) []OutboundGroupItem {
	out := make([]OutboundGroupItem, len(list))
	for i, it := range list {
		out[i] = OutboundGroupItem{Tag: it.Tag, Type: it.Type, URLTestTime: it.URLTestTime, URLTestDelay: it.URLTestDelay}
	}
	return out
}

type clientHandler struct{ app CommandClientHandler }

func (h *clientHandler) Connected()                     { h.app.Connected() }
func (h *clientHandler) Disconnected(message string)    { h.app.Disconnected(message) }
func (h *clientHandler) SetDefaultLogLevel(level int32) { h.app.SetDefaultLogLevel(level) }
func (h *clientHandler) ClearLogs()                     { h.app.ClearLogs() }

func (h *clientHandler) WriteLogs(messageList []box.LogEntry) {
	out := make([]*LogEntry, len(messageList))
	for i, e := range messageList {
		out[i] = &LogEntry{Level: e.Level, Message: e.Message}
	}
	h.app.WriteLogs(newIterator(out))
}

func (h *clientHandler) WriteStatus(m box.StatusMessage) {
	h.app.WriteStatus(&StatusMessage{
		Memory: m.Memory, Goroutines: m.Goroutines, ConnectionsIn: m.ConnectionsIn, ConnectionsOut: m.ConnectionsOut,
		TrafficAvailable: m.TrafficAvailable, Uplink: m.Uplink, Downlink: m.Downlink,
		UplinkTotal: m.UplinkTotal, DownlinkTotal: m.DownlinkTotal,
	})
}

func (h *clientHandler) WriteGroups(message []box.OutboundGroup) {
	out := make([]*OutboundGroup, len(message))
	for i, g := range message {
		out[i] = &OutboundGroup{
			Tag: g.Tag, Type: g.Type, Selectable: g.Selectable, Selected: g.Selected, IsExpand: g.IsExpand,
			items: groupItems(g.Items),
		}
	}
	h.app.WriteGroups(newIterator(out))
}

func (h *clientHandler) WriteOutbounds(message []box.OutboundGroupItem) {
	h.app.WriteOutbounds(newPtrIterator(groupItems(message)))
}

func (h *clientHandler) InitializeClashMode(modeList []string, currentMode string) {
	h.app.InitializeClashMode(newIterator(modeList), currentMode)
}

func (h *clientHandler) UpdateClashMode(newMode string) { h.app.UpdateClashMode(newMode) }

func (h *clientHandler) WriteConnectionEvents(events *box.ConnectionEvents) {
	if out := connectionEvents(events); out != nil {
		h.app.WriteConnectionEvents(out)
	}
}

var _ box.CommandClientHandler = (*clientHandler)(nil)

// CommandClient talks to the running core.
type CommandClient struct {
	client *box.CommandClient
}

func NewCommandClient(handler CommandClientHandler, options *CommandClientOptions) *CommandClient {
	var o box.CommandClientOptions
	if options != nil {
		o.Commands = append([]int32(nil), options.commands...)
		o.StatusInterval = options.StatusInterval
	}
	return &CommandClient{box.NewCommandClient(&clientHandler{handler}, o)}
}

func (c *CommandClient) Connect() error    { return c.client.Connect() }
func (c *CommandClient) Disconnect() error { return c.client.Disconnect() }

func (c *CommandClient) SelectOutbound(groupTag string, outboundTag string) error {
	return c.client.SelectOutbound(groupTag, outboundTag)
}
func (c *CommandClient) URLTest(outboundTag string) error    { return c.client.URLTest(outboundTag) }
func (c *CommandClient) SetClashMode(newMode string) error   { return c.client.SetClashMode(newMode) }
func (c *CommandClient) CloseConnection(connId string) error { return c.client.CloseConnection(connId) }
func (c *CommandClient) CloseConnections() error             { return c.client.CloseConnections() }
func (c *CommandClient) ServiceReload() error                { return c.client.ServiceReload() }
func (c *CommandClient) ServiceClose() error                 { return c.client.ServiceClose() }
func (c *CommandClient) ClearLogs() error                    { return c.client.ClearLogs() }
