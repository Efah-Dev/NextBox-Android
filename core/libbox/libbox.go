// Package libbox is what the app sees of the core.
//
// Up to sing-box 1.15.0-beta.5 the app bound the core's own package
// (experimental/libbox) with gomobile. Since beta.6 that package is written
// for another binding tool: its interfaces take structs and slices by value,
// which gomobile cannot bind. This package stands between the two: it keeps
// the shapes gomobile can bind (iterators, pointers to structs, callbacks)
// under the names the app has always used, and passes every call on to the
// core's package. Only what NextBox uses is here.
package libbox

import (
	box "github.com/sagernet/sing-box/experimental/libbox"
)

// The streams a command client can ask for (CommandClientOptions.AddCommand).
const (
	CommandLog         int32 = box.CommandLog
	CommandStatus      int32 = box.CommandStatus
	CommandGroup       int32 = box.CommandGroup
	CommandClashMode   int32 = box.CommandClashMode
	CommandConnections int32 = box.CommandConnections
	CommandOutbounds   int32 = box.CommandOutbounds
)

// What a network interface is (NetworkInterface.Type).
const (
	InterfaceTypeWIFI     int32 = box.InterfaceTypeWIFI
	InterfaceTypeCellular int32 = box.InterfaceTypeCellular
	InterfaceTypeEthernet int32 = box.InterfaceTypeEthernet
	InterfaceTypeOther    int32 = box.InterfaceTypeOther
)

// How the TUN answers DNS (TunOptions.GetDNSMode).
const (
	DNSModeDisabled = box.DNSModeDisabled
	DNSModeNative   = box.DNSModeNative
	DNSModeHijack   = box.DNSModeHijack
)

// SetupOptions is where the core keeps its files and how much it logs.
type SetupOptions struct {
	BasePath                string
	WorkingPath             string
	TempPath                string
	FixAndroidStack         bool
	CommandServerListenPort int32
	CommandServerSecret     string
	LogMaxLines             int
	Debug                   bool
	CrashReportSource       string
	AppVersion              string
	AppMarketingVersion     string
	OomKillerEnabled        bool
	OomKillerDisabled       bool
	OomMemoryLimit          int64
	PowerReportEnabled      bool
	PlatformMetadata        string
}

// Setup is called once, before anything else.
func Setup(options *SetupOptions) error {
	if options == nil {
		options = &SetupOptions{}
	}
	return box.Setup(box.SetupOptions{
		BasePath:                options.BasePath,
		WorkingPath:             options.WorkingPath,
		TempPath:                options.TempPath,
		FixAndroidStack:         options.FixAndroidStack,
		CommandServerListenPort: options.CommandServerListenPort,
		CommandServerSecret:     options.CommandServerSecret,
		LogMaxLines:             options.LogMaxLines,
		Debug:                   options.Debug,
		CrashReportSource:       options.CrashReportSource,
		AppVersion:              options.AppVersion,
		AppMarketingVersion:     options.AppMarketingVersion,
		OomKillerEnabled:        options.OomKillerEnabled,
		OomKillerDisabled:       options.OomKillerDisabled,
		OomMemoryLimit:          options.OomMemoryLimit,
		PowerReportEnabled:      options.PowerReportEnabled,
		PlatformMetadata:        options.PlatformMetadata,
	})
}

// SetLocale picks the language of the core's own messages.
func SetLocale(localeID string) error { return box.SetLocale(localeID) }

// Version is the core's version.
func Version() string { return box.Version() }
