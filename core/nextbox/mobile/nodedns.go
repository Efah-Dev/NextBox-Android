package nbcore

import (
	"encoding/json"
	"strconv"
	"strings"

	"nextbox/internal/config"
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
// server name could not be looked up with the direct DNS (the first time for
// its subscription in this connection), JSON {groupId, host}; "" otherwise.
func NodeLookupFailed(line string) string {
	gid, host, ok := lookups.Failed(line)
	if !ok {
		return ""
	}
	out, _ := marshal(map[string]any{"groupId": gid, "host": host})
	return out
}
