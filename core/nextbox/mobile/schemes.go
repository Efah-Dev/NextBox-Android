package nbcore

// Routing schemes (分流方案, 3.1): see store/schemes.go. The app edits the
// table in use through SaveSettings as before; the list of schemes is only
// changed here.

import (
	"errors"
	"fmt"
	"slices"

	"nextbox/internal/i18n"
	"nextbox/internal/store"
)

// groupNames are the names of the groups by ID (a subscription's scheme is
// called as the subscription is).
func groupNames(s *store.Store) map[int64]string {
	names := map[int64]string{}
	for _, g := range s.Groups() {
		names[g.ID] = g.Name
	}
	return names
}

// schemesInfo is the list of schemes and what the page offers with it.
type schemesInfo struct {
	List []store.SchemeInfo `json:"list"`
	// Mixed: how many subscriptions have rules in a table that is not their
	// own scheme (put there before 3.1); SplitSchemes moves them out.
	Mixed int `json:"mixed"`
}

// Schemes lists the routing schemes, as JSON.
func Schemes() string {
	s, err := current()
	if err != nil {
		return `{"list":[],"mixed":0}`
	}
	set := s.Settings()
	out, _ := marshal(schemesInfo{List: set.SchemeList(groupNames(s)), Mixed: len(set.MixedSubRules())})
	return out
}

// changeSchemes saves what fn did to the settings.
func changeSchemes(fn func(s *store.Store, set *store.Settings) error) error {
	s, err := current()
	if err != nil {
		return err
	}
	set := s.Settings()
	if err := fn(s, &set); err != nil {
		return err
	}
	return s.SaveSettings(set)
}

// UseScheme makes a scheme the one in use (the app reloads a running core).
func UseScheme(id int64) error {
	return changeSchemes(func(_ *store.Store, set *store.Settings) error {
		if !set.UseScheme(id) {
			return errors.New(i18n.T("方案不存在"))
		}
		return nil
	})
}

// AddScheme makes a scheme (a copy of copyOf, or an empty one with copyOf
// below 0), uses it and returns its ID.
func AddScheme(name string, copyOf int64) (int64, error) {
	id := int64(-1)
	err := changeSchemes(func(_ *store.Store, set *store.Settings) error {
		if copyOf >= 0 && !set.HasScheme(copyOf) {
			return errors.New(i18n.T("方案不存在"))
		}
		if id = set.AddScheme(name, copyOf); id < 0 {
			return fmt.Errorf(i18n.T("最多 %d 个方案"), store.MaxSchemes)
		}
		set.UseScheme(id)
		return nil
	})
	return id, err
}

// RenameScheme names a scheme of the user's.
func RenameScheme(id int64, name string) error {
	return changeSchemes(func(_ *store.Store, set *store.Settings) error {
		if !set.RenameScheme(id, name) {
			return errors.New(i18n.T("这个方案不能改名"))
		}
		return nil
	})
}

// DeleteScheme removes a scheme of the user's; the first one stays.
func DeleteScheme(id int64) error {
	return changeSchemes(func(_ *store.Store, set *store.Settings) error {
		if !set.DeleteScheme(id) {
			return errors.New(i18n.T("这个方案不能删除"))
		}
		return nil
	})
}

// SplitSchemes moves the rules of subscriptions that an earlier version put
// into one table into a scheme for each subscription, and says what it did.
func SplitSchemes() (string, error) {
	made := 0
	err := changeSchemes(func(s *store.Store, set *store.Settings) error {
		made = set.SplitSubRules(groupNames(s))
		return nil
	})
	if err != nil {
		return "", err
	}
	if made == 0 {
		return i18n.T("没有需要拆分的订阅规则"), nil
	}
	return fmt.Sprintf(i18n.T("已拆出 %d 个方案，当前方案里不再有订阅的规则"), made), nil
}

// dropSubscription takes what a subscription that is gone brought out of the
// settings and the store: its rules and its scheme, the policy groups and the
// DNS overrides its Clash config made. It says so when the scheme stayed as
// the user's own (for the rules they had added to it).
func dropSubscription(s *store.Store, g store.Group) string {
	for _, p := range s.Policies() {
		if p.From == g.ID {
			deletePolicy(s, p.ID)
		}
	}
	kept := ""
	set := s.Settings()
	name := set.SchemeName(set.SubScheme(g.ID), map[int64]string{g.ID: g.Name})
	if set.DropSubScheme(g.ID, g.Name) {
		kept = fmt.Sprintf(i18n.T("方案「%s」里有你自己加的规则，已保留"), name)
	}
	set.DNSOverrides = slices.DeleteFunc(set.DNSOverrides, func(o store.DNSOverride) bool { return o.From == g.ID })
	s.SaveSettings(set)
	return kept
}

// deletePolicy removes a policy group and sends what went to it to the
// selected node, in every scheme.
func deletePolicy(s *store.Store, id int64) error {
	if err := s.DeletePolicy(id); err != nil {
		return err
	}
	set := s.Settings()
	if set.DropPolicy(id) {
		return s.SaveSettings(set)
	}
	return nil
}

// SetGroupThrough sets the front and the landing proxy of a group (前置代理,
// 落地代理): nodes, by ID, that every node of the group is used with. 0 is
// none; a node that is gone or is a chain proxy counts as none.
func SetGroupThrough(id, front, landing int64) error {
	s, err := current()
	if err != nil {
		return err
	}
	g, ok := s.Group(id)
	if !ok {
		return errors.New(i18n.T("分组不存在"))
	}
	usable := func(n int64) int64 {
		if p, ok := s.Profile(n); !ok || p.IsChain() || p.Info {
			return 0
		}
		return n
	}
	g.Front, g.Landing = usable(front), usable(landing)
	if g.Landing == g.Front {
		g.Landing = 0
	}
	return s.UpdateGroup(g)
}

// ResetThroughNode has the running core close the connections that go
// through a node; the direct ones stay. For the moments a connection is
// likely to be dead without anybody having been told: the phone woke from
// sleep, the screen comes on after a long while (3.1). It reports whether a
// core was there to do it.
func ResetThroughNode() bool {
	stallNow.Lock()
	p := stallNow.probe
	stallNow.Unlock()
	// (every node's: after a sleep nobody knows which node's connections died)
	return p != nil && p.Reset("") == nil
}
