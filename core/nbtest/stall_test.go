package nbtest

import (
	"testing"

	"github.com/sagernet/sing-box/adapter"
)

// A reset that could not be made says so: with no core there is nothing to
// reset, and a tag no outbound has would close nothing.
func TestProbeResetTellsWhenNothingWasDone(t *testing.T) {
	if running.Load() != nil {
		t.Skip("a core is running")
	}
	for _, tag := range []string{"", "node"} {
		if err := (stallProbe{}).Reset(tag); err == nil {
			t.Errorf("Reset(%q) without a core reported success", tag)
		}
	}
	outbounds := []adapter.Outbound{tagOutbound{tag: "proxy"}, tagOutbound{tag: "tokyo"}}
	if !hasTag("tokyo", outbounds, nil) {
		t.Error("the outbound tokyo was not found")
	}
	if hasTag("renamed", outbounds, nil) {
		t.Error("a tag nothing has was found")
	}
}
