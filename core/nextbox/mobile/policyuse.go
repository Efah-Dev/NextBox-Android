package nbcore

// Connecting through a policy group (分组代理) instead of one node, as in
// NextBox for Windows: the main selector of the config ("proxy") points at
// the group. The app follows which member the group uses through the
// command server's group status (BoxRunner), with the tags PolicyRuntime
// gives.

import (
	"fmt"
	"slices"
	"sync/atomic"

	"nextbox/internal/config"
	"nextbox/internal/i18n"
	"nextbox/internal/store"
)

// SetSelectedPolicy makes the connection use a policy group; 0 goes back to
// the selected node. The caller reloads a running core.
func SetSelectedPolicy(id int64) error {
	s, err := current()
	if err != nil {
		return err
	}
	return s.SetSelectedPolicy(id)
}

// connectInput is the part of config.Input that says what the connection
// uses: the node, and the policy groups with the one used instead of the
// node (Main). BuildConfig and PolicyRuntime both use it, so that the tags
// PolicyRuntime reports are the ones in the config.
func connectInput(s *store.Store, set store.Settings) (config.Input, error) {
	in := config.Input{Settings: set, Member: s.Profile, Policies: policyInputs(s, set), GroupDNS: s.GroupDNS()}
	in.Pinned = config.PinnedNodes(set, s.Profile) // rules sent to one node
	if p, ok := s.Profile(s.SelectedID()); ok {
		in.Node = &p
	}
	id := s.SelectedPolicy()
	if id == 0 {
		return in, nil
	}
	p, _ := s.Policy(id)
	members := policyMembers(s, p)
	if len(members) == 0 {
		return in, fmt.Errorf(i18n.T("分组代理“%s”没有可用节点，请换一个分组代理或节点"), p.Name)
	}
	if in.Node == nil {
		in.Node = &members[0] // never chose a node: the first member stands in
	}
	in.Main = id
	if !slices.ContainsFunc(in.Policies, func(pi config.PolicyInput) bool { return pi.Policy.ID == id }) {
		in.Policies = append(in.Policies, config.PolicyInput{Policy: p, Members: members})
	}
	return in, nil
}

// The remote DNS is part of the config: the subscription's own when what the
// connection uses comes from one that has it (config.Input.RemoteDNSGroup),
// else the one of the settings. A running core cannot go over to another by
// moving a selector, so whose it was built with is kept (-1: none was built
// yet), and a switch in place is only offered while that still holds.
var builtDNSOwner atomic.Int64

func init() { builtDNSOwner.Store(-1) }

// dnsOwner is whose remote DNS a config built from in has.
func dnsOwner(in config.Input) int64 {
	if in.Node == nil {
		return 0
	}
	return in.RemoteDNSGroup(in.Main, in.Node.GroupID)
}

// dnsOwnerChanged reports whether a config built from in now would have
// another remote DNS than the one the core runs with: the core is then
// restarted instead of switched in place.
func dnsOwnerChanged(in config.Input) bool {
	built := builtDNSOwner.Load()
	return built >= 0 && built != dnsOwner(in)
}

type policyRuntime struct {
	ID    int64            `json:"id"`
	Name  string           `json:"name"`
	Auto  bool             `json:"auto"`
	Tag   string           `json:"tag"`   // the group's outbound
	Nodes map[string]int64 `json:"nodes"` // member outbound → node ID
}

// PolicyRuntime describes the policy group the connection uses, as JSON;
// "" when it uses a node.
func PolicyRuntime() string {
	s, err := current()
	if err != nil {
		return ""
	}
	id := s.SelectedPolicy()
	if id == 0 {
		return ""
	}
	in, err := connectInput(s, phoneSettings(s.Settings()))
	if err != nil {
		return ""
	}
	_, nodeTags, policyTags := in.Tags()
	p, _ := s.Policy(id)
	r := policyRuntime{ID: id, Name: p.Name, Auto: p.Automatic(), Tag: policyTags[id], Nodes: map[string]int64{}}
	for _, pi := range in.Policies {
		if pi.Policy.ID != id {
			continue
		}
		for _, m := range pi.Members {
			r.Nodes[nodeTags[m.ID]] = m.ID
		}
	}
	b, _ := marshal(r)
	return b
}
