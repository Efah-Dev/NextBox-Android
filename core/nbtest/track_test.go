package nbtest

import (
	"context"
	"net"
	"testing"

	"github.com/sagernet/sing-box/adapter"
	"github.com/sagernet/sing/common/bufio"
	N "github.com/sagernet/sing/common/network"
)

type tagOutbound struct {
	adapter.Outbound
	tag string
}

func (o tagOutbound) Tag() string { return o.tag }

func chainOf(tags ...string) adapter.InboundContext {
	var md adapter.InboundContext
	for _, tag := range tags {
		md.OutboundChain = append(md.OutboundChain, tagOutbound{tag: tag})
	}
	return md
}

// A rule step names its own selector, and the proxy comes second in the
// chain: that traffic belongs to the node's usage as much as the traffic of
// the final outbound does.
func TestTrackerCountsTheWholeChain(t *testing.T) {
	step := tagOutbound{tag: "nb-step:rule:1"}
	proxy := tagOutbound{tag: proxyTag}
	direct := tagOutbound{tag: "direct"}
	cases := []struct {
		name    string
		md      adapter.InboundContext
		matched adapter.Outbound
		want    bool
	}{
		{"rule step to the proxy", chainOf("nb-step:rule:1", proxyTag, "node"), step, true},
		{"final outbound", chainOf(proxyTag, "node"), proxy, true},
		{"matched proxy without a chain", adapter.InboundContext{}, proxy, true},
		{"rule step to direct", chainOf("nb-step:rule:2", "direct"), tagOutbound{tag: "nb-step:rule:2"}, false},
		{"direct", chainOf("direct"), direct, false},
		{"nothing matched", adapter.InboundContext{}, nil, false},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			var tr proxyTracker
			a, b := net.Pipe()
			defer a.Close()
			defer b.Close()
			if got := tr.RoutedConnection(context.Background(), a, c.md, nil, c.matched) != net.Conn(a); got != c.want {
				t.Errorf("connection counted = %v, want %v", got, c.want)
			}
			var pc N.PacketConn = bufio.NewUnbindPacketConn(a)
			if got := tr.RoutedPacketConnection(context.Background(), pc, c.md, nil, c.matched) != pc; got != c.want {
				t.Errorf("packet connection counted = %v, want %v", got, c.want)
			}
			flow := tr.RoutedFlow(context.Background(), c.md, nil, c.matched)
			if got := flow != nil; got != c.want {
				t.Fatalf("flow counted = %v, want %v", got, c.want)
			}
			if flow == nil {
				return
			}
			flow.CountForward(300)
			flow.CountReverse(5000)
			if up, down := tr.up.Load(), tr.down.Load(); up != 300 || down != 5000 {
				t.Errorf("flow bytes = %d up / %d down, want 300 / 5000", up, down)
			}
		})
	}
}

// The bytes of a counted connection reach the counters.
func TestTrackerCountsBytes(t *testing.T) {
	var tr proxyTracker
	a, b := net.Pipe()
	defer a.Close()
	defer b.Close()
	conn := tr.RoutedConnection(context.Background(), a, chainOf("nb-step:rule:1", proxyTag, "node"), nil, tagOutbound{tag: "nb-step:rule:1"})
	go func() {
		buf := make([]byte, 16)
		n, _ := b.Read(buf)
		b.Write(buf[:n])
	}()
	if _, err := conn.Write([]byte("hello")); err != nil {
		t.Fatal(err)
	}
	if _, err := conn.Read(make([]byte, 16)); err != nil {
		t.Fatal(err)
	}
	// the router reads what the app sends from this connection and writes the
	// answers to it: read = up, written = down
	if up, down := tr.up.Load(), tr.down.Load(); up != 5 || down != 5 {
		t.Errorf("bytes = %d up / %d down, want 5 / 5", up, down)
	}
}
