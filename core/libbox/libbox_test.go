package libbox

import (
	"context"
	"errors"
	"reflect"
	"testing"
	"time"
	"unsafe"

	"github.com/sagernet/sing-box/daemon"
	box "github.com/sagernet/sing-box/experimental/libbox"
)

// The batch of connection events is read from the core's struct directly: a
// core that lays the struct out otherwise must fail here, not in the app.
func TestConnectionEventsAreRead(t *testing.T) {
	if !batchReadable {
		t.Fatal("the core's ConnectionEvents no longer is one field named batch of type *daemon.ConnectionEvents: read it another way")
	}
	batch := &daemon.ConnectionEvents{
		Reset_: true,
		Events: []*daemon.ConnectionEvent{
			{Type: daemon.ConnectionEventType_CONNECTION_EVENT_NEW, Id: "a", Connection: &daemon.Connection{
				Id: "a", Network: "tcp", Destination: "203.0.113.7:443", Domain: "example.org", Outbound: "proxy",
				Uplink: 10, Downlink: 20, ChainList: []string{"nb-step:3", "proxy"},
				ProcessInfo: &daemon.ProcessInfo{UserId: 10123, PackageNames: []string{"org.example.app"}},
			}},
			{Type: daemon.ConnectionEventType_CONNECTION_EVENT_UPDATE, Id: "a", UplinkDelta: 5, DownlinkDelta: 7},
			nil,
			{Type: daemon.ConnectionEventType_CONNECTION_EVENT_CLOSED, Id: "a", ClosedAt: 99},
		},
	}
	// as the core's client hands them over: a struct with the batch inside
	var events box.ConnectionEvents
	*(**daemon.ConnectionEvents)(unsafe.Pointer(&events)) = batch

	got := connectionEvents(&events)
	if got == nil || !got.Reset {
		t.Fatalf("events = %+v, want a reset batch", got)
	}
	it := got.Iterator()
	first := it.Next()
	if first.Type != ConnectionEventNew || first.ID != "a" || first.Connection == nil {
		t.Fatalf("first = %+v", first)
	}
	c := first.Connection
	if c.DisplayDestination() != "example.org:443" || c.Uplink != 10 || c.Downlink != 20 {
		t.Errorf("connection = %+v, destination %q", c, c.DisplayDestination())
	}
	if chain := stringsOf(c.Chain()); !reflect.DeepEqual(chain, []string{"nb-step:3", "proxy"}) {
		t.Errorf("chain = %v", chain)
	}
	if pkgs := stringsOf(c.ProcessInfo.PackageNames()); !reflect.DeepEqual(pkgs, []string{"org.example.app"}) {
		t.Errorf("packages = %v", pkgs)
	}
	second := it.Next()
	if second.Type != ConnectionEventUpdate || second.Connection != nil || second.UplinkDelta != 5 || second.DownlinkDelta != 7 {
		t.Errorf("second = %+v", second)
	}
	third := it.Next()
	if int64(third.Type) != ConnectionEventClosed || third.ClosedAt != 99 {
		t.Errorf("third = %+v", third)
	}
	if it.HasNext() {
		t.Error("a nil event was passed on")
	}
	if connectionEvents(nil) != nil {
		t.Error("no events must stay no events")
	}
}

type fakeDNS struct {
	raw    bool
	answer func(c *ExchangeContext) error
}

func (f fakeDNS) Raw() bool                                               { return f.raw }
func (f fakeDNS) Lookup(c *ExchangeContext, network, domain string) error { return f.answer(c) }
func (f fakeDNS) Exchange(c *ExchangeContext, message []byte) error       { return f.answer(c) }

type funcOf func()

func (f funcOf) Invoke() error { f(); return nil }

func TestLocalDNSAnswers(t *testing.T) {
	ctx := context.Background()

	tr := &dnsTransport{app: fakeDNS{answer: func(c *ExchangeContext) error {
		c.Success("192.0.2.1\n\n2001:db8::1\n")
		return nil
	}}}
	got, err := tr.Lookup(ctx, "ip", "example.org.")
	if err != nil || !reflect.DeepEqual(got.Addresses, []string{"192.0.2.1", "2001:db8::1"}) || got.Rcode != 0 || got.Errno != 0 {
		t.Errorf("lookup = %+v, %v", got, err)
	}

	tr = &dnsTransport{app: fakeDNS{raw: true, answer: func(c *ExchangeContext) error {
		c.RawSuccess([]byte{1, 2, 3})
		return nil
	}}}
	raw, err := tr.Exchange(ctx, []byte{9})
	if err != nil || !reflect.DeepEqual(raw.Message, []byte{1, 2, 3}) || !tr.Raw() {
		t.Errorf("exchange = %+v, %v", raw, err)
	}

	tr = &dnsTransport{app: fakeDNS{answer: func(c *ExchangeContext) error { c.ErrorCode(3); return nil }}}
	if got, err := tr.Lookup(ctx, "ip", "nx.example."); err != nil || got.Rcode != 3 {
		t.Errorf("answer code: %+v, %v", got, err)
	}

	tr = &dnsTransport{app: fakeDNS{answer: func(c *ExchangeContext) error { c.ErrnoCode(101); return nil }}}
	if got, err := tr.Exchange(ctx, nil); err != nil || got.Errno != 101 {
		t.Errorf("errno: %+v, %v", got, err)
	}

	boom := errors.New("boom")
	tr = &dnsTransport{app: fakeDNS{answer: func(c *ExchangeContext) error { return boom }}}
	if _, err := tr.Exchange(ctx, nil); !errors.Is(err, boom) {
		t.Errorf("the app's error was lost: %v", err)
	}

	// the app answers nothing and returns: an error, never an empty answer
	tr = &dnsTransport{app: fakeDNS{answer: func(c *ExchangeContext) error { return nil }}}
	if _, err := tr.Lookup(ctx, "ip", "example.org."); err == nil {
		t.Error("no answer was passed on as an answer")
	}
}

// The core gives a question up: the app hears of it and returns, and the
// core gets the reason; after an answer the app is not called back.
func TestLocalDNSCancel(t *testing.T) {
	ctx, cancel := context.WithCancel(context.Background())
	called := make(chan struct{})
	tr := &dnsTransport{app: fakeDNS{answer: func(c *ExchangeContext) error {
		c.OnCancel(funcOf(func() { close(called) }))
		cancel()
		select {
		case <-called:
		case <-time.After(3 * time.Second):
			t.Error("the app was not told of the cancel")
		}
		return nil
	}}}
	if _, err := tr.Exchange(ctx, nil); !errors.Is(err, context.Canceled) {
		t.Errorf("err = %v, want the cancel", err)
	}

	late := make(chan struct{}, 1)
	ctx2, cancel2 := context.WithCancel(context.Background())
	tr = &dnsTransport{app: fakeDNS{answer: func(c *ExchangeContext) error {
		c.OnCancel(funcOf(func() { late <- struct{}{} }))
		c.Success("192.0.2.1")
		return nil
	}}}
	if _, err := tr.Lookup(ctx2, "ip", "example.org."); err != nil {
		t.Fatal(err)
	}
	cancel2()
	select {
	case <-late:
		t.Error("called back after the answer was in")
	case <-time.After(150 * time.Millisecond):
	}
}

func TestTunOptions(t *testing.T) {
	o := &tunOptions{box.TunOptions{
		Inet4Address:     []box.RoutePrefix{{Address: "172.19.0.1", Prefix: 30, Mask: "255.255.255.252"}},
		DNSMode:          box.DNSModeHijack,
		DNSServerAddress: []string{"172.19.0.2"},
		MTU:              9000,
		AutoRoute:        true,
		Inet4RouteRange:  []box.RoutePrefix{{Address: "0.0.0.0", Prefix: 1}, {Address: "128.0.0.0", Prefix: 1}},
		IncludePackage:   []string{"a", "b"},
	}}
	var opts TunOptions = o
	p := opts.GetInet4Address().Next()
	if p.Address() != "172.19.0.1" || p.Prefix() != 30 || p.Mask() != "255.255.255.252" {
		t.Errorf("address = %+v", p)
	}
	if opts.GetDNSMode().Value != DNSModeHijack || opts.GetMTU() != 9000 || !opts.GetAutoRoute() {
		t.Error("plain values are off")
	}
	dns, err := opts.GetDNSServerAddress()
	if err != nil || !reflect.DeepEqual(stringsOf(dns), []string{"172.19.0.2"}) {
		t.Errorf("dns = %v, %v", dns, err)
	}
	// the app walks a list twice (has it any? then each): every call starts anew
	if !opts.GetInet4RouteRange().HasNext() || len(toSlice[*RoutePrefix](opts.GetInet4RouteRange())) != 2 {
		t.Error("a list was used up by looking at it")
	}
	if got := stringsOf(opts.GetIncludePackage()); !reflect.DeepEqual(got, []string{"a", "b"}) {
		t.Errorf("packages = %v", got)
	}
	if opts.GetInet6Address().HasNext() || opts.GetExcludePackage().HasNext() {
		t.Error("an empty list has entries")
	}
}

type fakePlatform struct{ PlatformInterface }

type listOf struct{ items []*NetworkInterface }

func (l *listOf) HasNext() bool { return len(l.items) > 0 }
func (l *listOf) Next() *NetworkInterface {
	n := l.items[0]
	l.items = l.items[1:]
	return n
}

func (fakePlatform) LocalDNSTransport() LocalDNSTransport { return nil }
func (fakePlatform) GetInterfaces() (NetworkInterfaceIterator, error) {
	return &listOf{[]*NetworkInterface{{
		Index: 7, MTU: 1500, Name: "wlan0", Type: InterfaceTypeWIFI, Flags: 0x43, Metered: true,
		Addresses: newIterator([]string{"192.0.2.9/24"}), DNSServer: newIterator([]string{"192.0.2.1"}),
		Gateway: newIterator([]string{"192.0.2.1"}),
	}}}, nil
}
func (fakePlatform) FindConnectionOwner(int32, string, int32, string, int32) (*ConnectionOwner, error) {
	o := &ConnectionOwner{UserId: 10123, UserName: "org.example.app"}
	o.SetAndroidPackageNames(newIterator([]string{"org.example.app"}))
	return o, nil
}

func TestPlatformAnswers(t *testing.T) {
	p := newPlatform(fakePlatform{})
	list, err := p.GetInterfaces()
	if err != nil || len(list) != 1 {
		t.Fatalf("interfaces = %+v, %v", list, err)
	}
	n := list[0]
	if n.Name != "wlan0" || n.Index != 7 || n.MTU != 1500 || n.Type != box.InterfaceTypeWIFI || !n.Metered ||
		!reflect.DeepEqual(n.Addresses, []string{"192.0.2.9/24"}) || !reflect.DeepEqual(n.DNSServer, []string{"192.0.2.1"}) ||
		!reflect.DeepEqual(n.Gateway, []string{"192.0.2.1"}) || n.DNSSearchDomain != nil {
		t.Errorf("interface = %+v", n)
	}
	owner, err := p.FindConnectionOwner(6, "10.0.0.2", 4000, "203.0.113.7", 443)
	if err != nil || owner.UserId != 10123 || !reflect.DeepEqual(owner.AndroidPackageNames, []string{"org.example.app"}) {
		t.Errorf("owner = %+v, %v", owner, err)
	}
	// without a resolver of the app's the core is told so, not crashed
	if p.LocalDNSTransport().Raw() {
		t.Error("no transport cannot be raw")
	}
	if _, err := p.LocalDNSTransport().Lookup(context.Background(), "ip", "example.org."); err == nil {
		t.Error("a lookup without a transport must fail")
	}
	if p.UsePlatformShell() || p.UsePlatformBridge() || p.UsePlatformAutoRedirect() {
		t.Error("something NextBox does not offer is offered")
	}
}
