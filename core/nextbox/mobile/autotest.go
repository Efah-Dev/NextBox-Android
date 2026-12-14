package nbcore

import (
	"encoding/json"
	"slices"
	"strconv"
	"strings"
	"sync"

	"nextbox/internal/autotest"
)

// GroupTester tests the policy groups of the running core for the clock.
type GroupTester interface {
	// TestGroup asks the core to test a latency group now (the app does it
	// through the libbox command client).
	TestGroup(tag string)
	// PickBySpeed tests a download-speed group (下载最快) and moves it to the
	// member SpeedCandidates and ChooseMember pick: members are its
	// outbounds by node ID (JSON), current the member it uses, top how many
	// to test the download speed of; latencyOnly after a network change.
	PickBySpeed(policy int64, tag string, members string, current int64, top int32, latencyOnly bool)
}

var (
	autoMu     sync.Mutex
	autoGroups []autotest.Group // the automatic policy groups of the config BuildConfig made last
	autoClock  *autotest.Clock
	// autoQuiet: the next StartAutoTest skips the tests at the start (QuietNextStart)
	autoQuiet bool
)

// StartAutoTest tests the automatic policy groups of the config built last
// on NextBox's own clock (see autotest): every interval or at their daily
// times, and after a network change. It replaces a clock started before. It returns how many groups it
// tests.
func StartAutoTest(t GroupTester) int32 {
	autoMu.Lock()
	defer autoMu.Unlock()
	autoClock.Stop()
	groups := autoGroups
	if autoQuiet {
		groups = slices.Clone(groups)
		for i := range groups {
			groups[i].Now = false
		}
		autoQuiet = false
	}
	autoClock = autotest.Start(groups, func(g autotest.Group, why autotest.Why) {
		if !g.Picked() {
			t.TestGroup(g.Tag)
			return
		}
		var cur int64
		top := int32(0)
		latencyOnly := g.StartLatencyOnly(why)
		if s, err := current(); err == nil {
			if p, ok := s.Policy(g.Policy); ok {
				cur, top = p.Selected, int32(p.Top())
				// a member the user fixed: only its latency is checked
				if p.IsPinned() {
					cur, latencyOnly = p.Pinned, true
				}
			}
		}
		members := map[string]string{}
		for id, tag := range g.Members {
			members[strconv.FormatInt(id, 10)] = tag
		}
		b, _ := json.Marshal(members)
		// a fallback group only needs the latency
		t.PickBySpeed(g.Policy, g.Tag, string(b), cur, top, latencyOnly)
	})
	return int32(autoClock.Len())
}

// SpeedCandidates are the members (comma separated IDs) whose download speed
// a download-speed group tests, from the latency results (JSON: ID → ms).
func SpeedCandidates(latency string, current int64, top int32) string {
	ids := autotest.Candidates(intMap[int](latency), current, int(top))
	out := make([]string, len(ids))
	for i, id := range ids {
		out[i] = strconv.FormatInt(id, 10)
	}
	return strings.Join(out, ",")
}

// ChooseMember is the member a download-speed group uses after a test (0:
// none works), from the results (JSON: ID → ms, ID → bytes per second).
func ChooseMember(current int64, latency, speed string) int64 {
	return autotest.Choose(current, intMap[int](latency), intMap[int64](speed))
}

// ChoosePolicyMember is ChooseMember for the policy group policy: a fallback
// group takes the first member, in their order, that works.
func ChoosePolicyMember(policy, current int64, latency, speed string) int64 {
	lat := intMap[int](latency)
	if pick, done, auto := choosePinned(policy, lat); done {
		return pick
	} else if auto {
		// a latency group that let go of its member (a selector until the
		// next connection): the lowest latency, as its urltest would
		return lowestLatency(lat)
	}
	autoMu.Lock()
	var order []int64
	fallback := false
	for _, g := range autoGroups {
		if g.Policy == policy && g.Fallback {
			fallback, order = true, g.Order
		}
	}
	autoMu.Unlock()
	if fallback {
		return autotest.ChooseFirst(order, intMap[int](latency))
	}
	return ChooseMember(current, latency, speed)
}

func intMap[V int | int64](s string) map[int64]V {
	var raw map[string]V
	json.Unmarshal([]byte(s), &raw)
	out := make(map[int64]V, len(raw))
	for k, v := range raw {
		if id, err := strconv.ParseInt(k, 10, 64); err == nil {
			out[id] = v
		}
	}
	return out
}

// StopAutoTest ends the clock (the core stopped).
func StopAutoTest() {
	autoMu.Lock()
	defer autoMu.Unlock()
	autoClock.Stop()
	autoClock = nil
	autoQuiet = false
}

// NetworkChanged tells the clock that the phone moved to another network:
// the groups are tested once it has settled, and their intervals start again.
func NetworkChanged() {
	autoMu.Lock()
	c := autoClock
	autoMu.Unlock()
	c.NetworkChanged()
}

// QuietNextStart makes the next StartAutoTest skip the tests every
// automatic group has right after connecting: a reload for a member the user
// picked keeps the last results (StopAutoTest forgets it).
func QuietNextStart() {
	autoMu.Lock()
	autoQuiet = true
	autoMu.Unlock()
}
