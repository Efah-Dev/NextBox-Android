package libbox

import (
	box "github.com/sagernet/sing-box/experimental/libbox"
)

// CommandServerHandler is what the core asks of the service that runs it.
type CommandServerHandler interface {
	ServiceStop() error
	ServiceReload() error
	GetSystemProxyStatus() (*SystemProxyStatus, error)
	SetSystemProxyEnabled(enabled bool) error
	TriggerNativeCrash() error
	WriteDebugMessage(message string)
	ConnectSSHAgent() (int32, error)
}

type SystemProxyStatus struct {
	Available bool
	Enabled   bool
}

// OverrideOptions change the config for this run: which apps are in the VPN.
type OverrideOptions struct {
	AutoRedirect   bool
	IncludePackage StringIterator
	ExcludePackage StringIterator
}

type serverHandler struct{ app CommandServerHandler }

func (h *serverHandler) ServiceStop() error   { return h.app.ServiceStop() }
func (h *serverHandler) ServiceReload() error { return h.app.ServiceReload() }
func (h *serverHandler) GetSystemProxyStatus() (box.SystemProxyStatus, error) {
	status, err := h.app.GetSystemProxyStatus()
	if err != nil || status == nil {
		return box.SystemProxyStatus{}, err
	}
	return box.SystemProxyStatus{Available: status.Available, Enabled: status.Enabled}, nil
}
func (h *serverHandler) SetSystemProxyEnabled(enabled bool) error {
	return h.app.SetSystemProxyEnabled(enabled)
}
func (h *serverHandler) TriggerNativeCrash() error        { return h.app.TriggerNativeCrash() }
func (h *serverHandler) WriteDebugMessage(message string) { h.app.WriteDebugMessage(message) }
func (h *serverHandler) ConnectSSHAgent() (int32, error)  { return h.app.ConnectSSHAgent() }

// CommandServer runs the core for one service.
type CommandServer struct {
	server *box.CommandServer
}

func NewCommandServer(handler CommandServerHandler, platformInterface PlatformInterface) (*CommandServer, error) {
	server, err := box.NewCommandServer(&serverHandler{handler}, newPlatform(platformInterface))
	if err != nil {
		return nil, err
	}
	return &CommandServer{server}, nil
}

// Upstream is the core's own server, for the Go code beside this package
// (nbtest); it is not bound for the app.
func Upstream(s *CommandServer) *box.CommandServer {
	if s == nil {
		return nil
	}
	return s.server
}

func (s *CommandServer) Start() error { return s.server.Start() }
func (s *CommandServer) Close()       { s.server.Close() }

func (s *CommandServer) StartOrReloadService(configContent string, options *OverrideOptions) error {
	var o box.OverrideOptions
	if options != nil {
		o.AutoRedirect = options.AutoRedirect
		o.IncludePackage = stringsOf(options.IncludePackage)
		o.ExcludePackage = stringsOf(options.ExcludePackage)
	}
	return s.server.StartOrReloadService(configContent, o)
}

func (s *CommandServer) CloseService() error { return s.server.CloseService() }

func (s *CommandServer) WriteMessage(level int32, message string) {
	s.server.WriteMessage(level, message)
}
func (s *CommandServer) SetError(message string) { s.server.SetError(message) }
func (s *CommandServer) NeedFindProcess() bool   { return s.server.NeedFindProcess() }
func (s *CommandServer) Pause()                  { s.server.Pause() }
func (s *CommandServer) Wake()                   { s.server.Wake() }
func (s *CommandServer) ResetNetwork()           { s.server.ResetNetwork() }
