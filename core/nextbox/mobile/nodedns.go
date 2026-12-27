package nbcore

import (
	"encoding/json"
	"strconv"
	"strings"
	"sync"
	"sync/atomic"
	"time"

	"nextbox/internal/config"
	"nextbox/internal/i18n"
	"nextbox/internal/store"
)

// How the nodes' server names are looked up (config/nodedns.go, shared with
// NextBox for Windows): the counts of the DNS override list, the hint when a
// name cannot be looked up, and the TCP test, which cannot ask another DNS
// than the system's.

// DNSOverrideHits gives, for each override in list (JSON, saved or being
// edited), how many nodes it looks up the server of: JSON [{count, names}].
func DNSOverrideHits(list string) (string, error) {
	s, err := current()
	if err != nil {
		return "", err
	}
	var overrides []store.DNSOverride
	if err := json.Unmarshal([]byte(list), &overrides); err != nil {
		return "", err
	}
	return marshal(config.NodeOverrideCounts(overrides, s.Profiles(0)))
}

// OwnNodeDNS gives, of ids (comma separated), those whose server name another
// DNS than the direct one looks up (an override, their subscription's): they
// get a URL test, as a TCP test dials with the system's DNS.
func OwnNodeDNS(ids string) string {
	s, err := current()
	if err != nil {
		return ""
	}
	set, groups := s.Settings(), s.GroupDNS()
	var out []string
	for _, n := range s.ProfilesByIDs(parseIDs(ids)) {
		if config.NodeResolver(set.DNSOverrides, groups, config.ServerName(n), n.GroupID) != "" {
			out = append(out, strconv.FormatInt(n.ID, 10))
		}
	}
	return strings.Join(out, ",")
}

var lookups config.LookupWatch

// watchLookups starts watching for the nodes of the connection just built.
func watchLookups(s *store.Store, in config.Input) {
	subs := map[int64]bool{}
	for _, g := range s.Groups() {
		subs[g.ID] = g.URL != ""
	}
	lookups.Reset(in, subs)
}

// NodeLookupFailed takes a line of the core's log: when it says a node's
// server name could not be looked up, JSON {groupId, host, nodes, warn}:
// nodes are marked 解析失败 (saved here; the app shows them so too), warn
// asks the app to offer the subscription's own DNS (the node in use failed
// twice, see config.LookupWatch); "" for other lines.
func NodeLookupFailed(line string) string {
	f, ok := lookups.Failed(line)
	if !ok {
		return ""
	}
	if s, err := current(); err == nil {
		now := time.Now().Unix()
		for _, id := range f.Nodes {
			s.SetLatency(id, -1, i18n.T("解析失败"), now, "url")
		}
	}
	nodes := f.Nodes
	if nodes == nil {
		nodes = []int64{}
	}
	out, _ := marshal(map[string]any{"groupId": f.Group, "host": f.Host, "nodes": nodes, "warn": f.Warn})
	return out
}

// dnsDownTold is when RemoteDNSDown last gave its text (unix seconds).
var dnsDownTold atomic.Int64

// ovDownTold is the same for the server of each DNS override.
var ovDownTold sync.Map

// RemoteDNSDown takes a line of the core's log: when it says that neither the
// remote DNS nor its backup answered through the node in use (config.RemoteDNSDown), the
// text to show the user, at most once in ten minutes; "" otherwise. The
// connections go on by their names meanwhile.
func RemoteDNSDown(line string) string {
	if n, down := config.OverrideDNSDown(line); down {
		// the server of a DNS override is silent and the default DNS answers
		// in its place: told once in a while, with the server it is about
		s, err := current()
		if err != nil {
			return ""
		}
		list := s.Settings().DNSOverrides
		if n >= len(list) {
			return ""
		}
		server, now := strings.TrimSpace(list[n].Server), time.Now().Unix()
		if last, told := ovDownTold.Load(server); told && now-last.(int64) <= 600 {
			return ""
		}
		ovDownTold.Store(server, now)
		return config.OverrideDNSDownText(server)
	}
	if !config.RemoteDNSDown(line) {
		return ""
	}
	now := time.Now().Unix()
	if last := dnsDownTold.Load(); now-last <= 600 || !dnsDownTold.CompareAndSwap(last, now) {
		return ""
	}
	return config.RemoteDNSDownText()
}

// AutoBackupDNS is the backup of the remote DNS that NextBox picks when the
// setting is empty (config.AutoBackupDNS), for the settings page to show.
func AutoBackupDNS(remote string) string { return config.AutoBackupDNS(remote) }
