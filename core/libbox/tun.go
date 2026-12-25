package libbox

import (
	box "github.com/sagernet/sing-box/experimental/libbox"
)

// TunOptions is what the core wants of the VPN interface the app opens.
type TunOptions interface {
	GetInet4Address() RoutePrefixIterator
	GetInet6Address() RoutePrefixIterator
	GetDNSMode() *StringBox
	GetDNSServerAddress() (StringIterator, error)
	GetMTU() int32
	GetAutoRoute() bool
	GetStrictRoute() bool
	GetInet4RouteAddress() RoutePrefixIterator
	GetInet6RouteAddress() RoutePrefixIterator
	GetInet4RouteExcludeAddress() RoutePrefixIterator
	GetInet6RouteExcludeAddress() RoutePrefixIterator
	GetInet4RouteRange() RoutePrefixIterator
	GetInet6RouteRange() RoutePrefixIterator
	GetIncludePackage() StringIterator
	GetExcludePackage() StringIterator
	IsHTTPProxyEnabled() bool
	GetHTTPProxyServer() string
	GetHTTPProxyServerPort() int32
	GetHTTPProxyBypassDomain() StringIterator
	GetHTTPProxyMatchDomain() StringIterator
}

// RoutePrefix is an address with its prefix length.
type RoutePrefix struct {
	address string
	prefix  int32
	mask    string
}

func (p *RoutePrefix) Address() string { return p.address }
func (p *RoutePrefix) Prefix() int32   { return p.prefix }
func (p *RoutePrefix) Mask() string    { return p.mask }

type RoutePrefixIterator interface {
	Next() *RoutePrefix
	HasNext() bool
}

func prefixes(list []box.RoutePrefix) RoutePrefixIterator {
	out := make([]*RoutePrefix, len(list))
	for i, p := range list {
		out[i] = &RoutePrefix{address: p.Address, prefix: p.Prefix, mask: p.Mask}
	}
	return newIterator(out)
}

// tunOptions reads the core's options; every getter hands out a new iterator.
type tunOptions struct{ o box.TunOptions }

func (t *tunOptions) GetInet4Address() RoutePrefixIterator { return prefixes(t.o.Inet4Address) }
func (t *tunOptions) GetInet6Address() RoutePrefixIterator { return prefixes(t.o.Inet6Address) }
func (t *tunOptions) GetDNSMode() *StringBox               { return &StringBox{Value: t.o.DNSMode} }
func (t *tunOptions) GetDNSServerAddress() (StringIterator, error) {
	return newIterator(t.o.DNSServerAddress), nil
}
func (t *tunOptions) GetMTU() int32        { return t.o.MTU }
func (t *tunOptions) GetAutoRoute() bool   { return t.o.AutoRoute }
func (t *tunOptions) GetStrictRoute() bool { return t.o.StrictRoute }
func (t *tunOptions) GetInet4RouteAddress() RoutePrefixIterator {
	return prefixes(t.o.Inet4RouteAddress)
}
func (t *tunOptions) GetInet6RouteAddress() RoutePrefixIterator {
	return prefixes(t.o.Inet6RouteAddress)
}
func (t *tunOptions) GetInet4RouteExcludeAddress() RoutePrefixIterator {
	return prefixes(t.o.Inet4RouteExcludeAddress)
}
func (t *tunOptions) GetInet6RouteExcludeAddress() RoutePrefixIterator {
	return prefixes(t.o.Inet6RouteExcludeAddress)
}
func (t *tunOptions) GetInet4RouteRange() RoutePrefixIterator { return prefixes(t.o.Inet4RouteRange) }
func (t *tunOptions) GetInet6RouteRange() RoutePrefixIterator { return prefixes(t.o.Inet6RouteRange) }
func (t *tunOptions) GetIncludePackage() StringIterator       { return newIterator(t.o.IncludePackage) }
func (t *tunOptions) GetExcludePackage() StringIterator       { return newIterator(t.o.ExcludePackage) }
func (t *tunOptions) IsHTTPProxyEnabled() bool                { return t.o.HTTPProxyEnabled }
func (t *tunOptions) GetHTTPProxyServer() string              { return t.o.HTTPProxyServer }
func (t *tunOptions) GetHTTPProxyServerPort() int32           { return t.o.HTTPProxyServerPort }
func (t *tunOptions) GetHTTPProxyBypassDomain() StringIterator {
	return newIterator(t.o.HTTPProxyBypassDomain)
}
func (t *tunOptions) GetHTTPProxyMatchDomain() StringIterator {
	return newIterator(t.o.HTTPProxyMatchDomain)
}
