package libbox

import (
	"errors"

	box "github.com/sagernet/sing-box/experimental/libbox"
)

// PlatformInterface is what the core asks of Android. What NextBox does not
// offer (root shells, bridges, redirecting with the system's own rules, Wi-Fi
// names, notifications of the core's own) is answered here as unavailable and
// never reaches the app.
type PlatformInterface interface {
	LocalDNSTransport() LocalDNSTransport
	UsePlatformAutoDetectInterfaceControl() bool
	AutoDetectInterfaceControl(fd int32) error
	OpenTun(options TunOptions) (int32, error)
	FindConnectionOwner(ipProtocol int32, sourceAddress string, sourcePort int32, destinationAddress string, destinationPort int32) (*ConnectionOwner, error)
	StartDefaultInterfaceMonitor(listener InterfaceUpdateListener) error
	CloseDefaultInterfaceMonitor(listener InterfaceUpdateListener) error
	GetInterfaces() (NetworkInterfaceIterator, error)
}

// ConnectionOwner is the app a connection belongs to.
type ConnectionOwner struct {
	UserId      int32
	UserName    string
	ProcessPath string

	androidPackageNames []string
}

func (c *ConnectionOwner) SetAndroidPackageNames(names StringIterator) {
	c.androidPackageNames = stringsOf(names)
}

func (c *ConnectionOwner) AndroidPackageNames() StringIterator {
	return newIterator(c.androidPackageNames)
}

// InterfaceUpdateListener is the core's ear for the default network: the app
// calls it when that network changes.
type InterfaceUpdateListener interface {
	UpdateDefaultInterface(interfaceName string, interfaceIndex int32, isExpensive bool, isConstrained bool)
	UpdateNetworkPath(networkPath string)
}

// NetworkInterface is one network of the phone.
type NetworkInterface struct {
	Index           int32
	MTU             int32
	Name            string
	Addresses       StringIterator
	Flags           int32
	Type            int32
	DNSServer       StringIterator
	DNSSearchDomain StringIterator
	Gateway         StringIterator
	Metered         bool
}

type NetworkInterfaceIterator interface {
	Next() *NetworkInterface
	HasNext() bool
}

var errNotOffered = errors.New("not offered by NextBox")

// platform is the app's answers in the shape the core asks for.
type platform struct {
	app PlatformInterface
	dns *dnsTransport
}

func newPlatform(app PlatformInterface) *platform {
	return &platform{app: app, dns: &dnsTransport{app: app.LocalDNSTransport()}}
}

func (p *platform) LocalDNSTransport() box.LocalDNSTransport { return p.dns }

func (p *platform) UsePlatformAutoDetectInterfaceControl() bool {
	return p.app.UsePlatformAutoDetectInterfaceControl()
}

func (p *platform) AutoDetectInterfaceControl(fd int32) error {
	return p.app.AutoDetectInterfaceControl(fd)
}

func (p *platform) OpenTun(options box.TunOptions) (int32, error) {
	return p.app.OpenTun(&tunOptions{options})
}

func (p *platform) FindConnectionOwner(ipProtocol int32, sourceAddress string, sourcePort int32, destinationAddress string, destinationPort int32) (box.ConnectionOwner, error) {
	owner, err := p.app.FindConnectionOwner(ipProtocol, sourceAddress, sourcePort, destinationAddress, destinationPort)
	if err != nil {
		return box.ConnectionOwner{}, err
	}
	if owner == nil {
		return box.ConnectionOwner{}, errors.New("connection owner not found")
	}
	return box.ConnectionOwner{
		UserId:              owner.UserId,
		UserName:            owner.UserName,
		ProcessPath:         owner.ProcessPath,
		AndroidPackageNames: owner.androidPackageNames,
	}, nil
}

func (p *platform) StartDefaultInterfaceMonitor(listener box.InterfaceUpdateListener) error {
	return p.app.StartDefaultInterfaceMonitor(listener)
}

func (p *platform) CloseDefaultInterfaceMonitor(listener box.InterfaceUpdateListener) error {
	return p.app.CloseDefaultInterfaceMonitor(listener)
}

func (p *platform) GetInterfaces() ([]box.NetworkInterface, error) {
	it, err := p.app.GetInterfaces()
	if err != nil {
		return nil, err
	}
	var list []box.NetworkInterface
	for it != nil && it.HasNext() {
		n := it.Next()
		if n == nil {
			continue
		}
		list = append(list, box.NetworkInterface{
			Index:           n.Index,
			MTU:             n.MTU,
			Name:            n.Name,
			Addresses:       stringsOf(n.Addresses),
			Flags:           n.Flags,
			Type:            n.Type,
			DNSServer:       stringsOf(n.DNSServer),
			DNSSearchDomain: stringsOf(n.DNSSearchDomain),
			Gateway:         stringsOf(n.Gateway),
			Metered:         n.Metered,
		})
	}
	return list, nil
}

func (p *platform) UnderNetworkExtension() bool   { return false }
func (p *platform) UnderAppStore() bool           { return false }
func (p *platform) IncludeAllNetworks() bool      { return false }
func (p *platform) ReadWIFIState() box.WIFIState  { return box.WIFIState{} }
func (p *platform) ClearDNSCache()                {}
func (p *platform) RegisterMyInterface(string)    {}
func (p *platform) UsePlatformShell() bool        { return false }
func (p *platform) CheckPlatformShell() error     { return errNotOffered }
func (p *platform) TailscaleHostname() string     { return "" }
func (p *platform) UsePlatformBridge() bool       { return false }
func (p *platform) UsePlatformAutoRedirect() bool { return false }

func (p *platform) SendNotification(box.Notification) error               { return nil }
func (p *platform) CancelNotification(string, int32) error                { return nil }
func (p *platform) StartNeighborMonitor(box.NeighborUpdateListener) error { return nil }
func (p *platform) CloseNeighborMonitor(box.NeighborUpdateListener) error { return nil }
func (p *platform) LookupSFTPServer() (string, error)                     { return "", errNotOffered }
func (p *platform) ReadSystemSSHHostKey() (string, error)                 { return "", errNotOffered }
func (p *platform) LookupUser(string) (box.PlatformUser, error) {
	return box.PlatformUser{}, errNotOffered
}
func (p *platform) CreateBridge(box.BridgeOptions) (box.BridgeSession, error) {
	return nil, errNotOffered
}

func (p *platform) OpenShellSession(box.PlatformUser, string, []string, string, int32, int32) (box.ShellSession, error) {
	return nil, errNotOffered
}

func (p *platform) CreateAutoRedirect([]byte, box.AutoRedirectHandler) (box.AutoRedirectSession, error) {
	return nil, errNotOffered
}

var _ box.PlatformInterface = (*platform)(nil)
