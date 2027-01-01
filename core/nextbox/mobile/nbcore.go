// Package nbcore exposes NextBox's data store, share-link parser, subscription
// fetcher and config builder to the Android app through gomobile.
//
// Only gomobile-friendly types cross the boundary (string, bool, int32/int64,
// error, small interfaces); structured values travel as JSON in the same shape
// as the Windows data files, so backups are interchangeable.
package nbcore

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"nextbox/internal/clash"
	"nextbox/internal/config"
	"nextbox/internal/errtext"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"sync"
	"time"

	"nextbox/internal/i18n"
	"nextbox/internal/link"
	"nextbox/internal/store"
	"nextbox/internal/sub"
)

var (
	mu sync.Mutex
	st *store.Store
)

func current() (*store.Store, error) {
	mu.Lock()
	defer mu.Unlock()
	if st == nil {
		return nil, errors.New("nbcore: Open has not been called")
	}
	return st, nil
}

// Open loads (or creates) the data files in dir. A fresh install starts in
// VPN mode with every connection proxied: global mode, with no scene on
// (bypassing mainland China is opt-in on Android).
func Open(dir string) error {
	mu.Lock()
	defer mu.Unlock()
	if st != nil {
		return nil
	}
	_, statErr := os.Stat(filepath.Join(dir, "settings.json"))
	s, err := store.Open(dir)
	if err != nil {
		return err
	}
	s.SetRegionFunc(regionOf) // sorting by region
	if errors.Is(statErr, os.ErrNotExist) {
		set := s.Settings()
		set.RouteMode = "global"
		for i := range set.Scenes {
			set.Scenes[i].Enabled = false
		}
		set.TunEnabled = true
		set.ThemeStyle = "" // the phone keeps its one-colour start (the two colours are the desktop's new default)
		set.SystemProxy = false
		set.CloseToTray = false
		set.MixedPort = 2080
		if err := s.SaveSettings(set); err != nil {
			return err
		}
	} else if set := s.Settings(); foldScenes(&set) || !set.TunEnabled {
		// 3.0: the phone always runs as a VPN (the "proxy only" mode is gone):
		// an installation that had chosen it is a VPN from now on
		set.TunEnabled = true
		if err := s.SaveSettings(set); err != nil {
			return err
		}
	}
	st = s
	usageBook = loadUsage(filepath.Join(dir, "usage.json"))
	return nil
}

// SetTimeZone makes day boundaries of the usage statistics follow the phone's
// time zone (Go on Android otherwise runs in UTC).
func SetTimeZone(name string, offsetSeconds int32) {
	if loc, err := time.LoadLocation(name); err == nil {
		time.Local = loc
		return
	}
	time.Local = time.FixedZone(name, int(offsetSeconds))
}

// ---------------------------------------------------------------- state

type state struct {
	Groups         []store.Group  `json:"groups"`
	CurrentGroupID int64          `json:"currentGroupId"`
	SelectedID     int64          `json:"selectedId"`
	SelectedPolicy int64          `json:"selectedPolicy"` // used instead of the node (0 = none)
	Settings       store.Settings `json:"settings"`
}

// State returns groups, the current group, the selected node and settings.
func State() (string, error) {
	s, err := current()
	if err != nil {
		return "", err
	}
	return marshal(state{
		Groups:         s.Groups(),
		CurrentGroupID: s.CurrentGroupID(),
		SelectedID:     s.SelectedID(),
		SelectedPolicy: s.SelectedPolicy(),
		Settings:       s.Settings(),
	})
}

func SaveSettings(js string) error {
	s, err := current()
	if err != nil {
		return err
	}
	// The changes are read into a copy that shares nothing with the settings
	// in use: read straight into those, a list (the rules) would be written
	// over in place, before anything was checked.
	old := s.Settings()
	var set store.Settings
	if b, err := json.Marshal(old); err != nil {
		return err
	} else if err := json.Unmarshal(b, &set); err != nil {
		return err
	}
	backupBefore := set.RemoteDNSBackup
	if err := json.Unmarshal([]byte(js), &set); err != nil {
		return err
	}
	if set.RemoteDNSBackup != backupBefore {
		if err := config.CheckBackupDNS(set.RemoteDNSBackup); err != nil {
			return err
		}
	}
	set.TunEnabled = true // the phone always runs as a VPN (3.0)
	// The app edits the table in use and never the list of schemes
	// (schemes.go). Settings it kept from before another scheme came into use
	// hold that scheme's table: its rules must not land in this one.
	var told struct {
		SchemeID *int64 `json:"schemeId"`
	}
	json.Unmarshal([]byte(js), &told)
	if told.SchemeID != nil && *told.SchemeID != old.SchemeID {
		set.Rules, set.Scenes, set.FinalTarget = old.Rules, old.Scenes, old.FinalTarget
	}
	set.Schemes, set.SchemeID = old.Schemes, old.SchemeID
	// a site category or an IP region that does not exist is refused, by name
	if err := config.CheckRuleNames(old, set); err != nil {
		return err
	}
	if err := s.SaveSettings(set); err != nil {
		return err
	}
	stallConfigure()
	return nil
}

// ---------------------------------------------------------------- groups

func SetCurrentGroup(id int64) error {
	s, err := current()
	if err != nil {
		return err
	}
	return s.SetCurrentGroup(id)
}

// AddGroup creates a manual group and makes it current.
func AddGroup(name string) (int64, error) {
	s, err := current()
	if err != nil {
		return 0, err
	}
	name = strings.TrimSpace(name)
	if name == "" {
		return 0, errors.New(i18n.T("请输入分组名称"))
	}
	g, err := s.AddGroup(store.Group{Name: name})
	if err != nil {
		return 0, err
	}
	return g.ID, s.SetCurrentGroup(g.ID)
}

// EditGroup updates the name, subscription URL and user agent of a group.
func EditGroup(id int64, name, url, userAgent string) error {
	s, err := current()
	if err != nil {
		return err
	}
	g, ok := s.Group(id)
	if !ok {
		return errors.New(i18n.T("分组不存在"))
	}
	if name = strings.TrimSpace(name); name != g.Name {
		// a name of the user's own: updates leave it alone from now on
		g.Name, g.AutoName = name, false
	}
	g.URL = strings.TrimSpace(url)
	g.UserAgent = strings.TrimSpace(userAgent)
	return s.UpdateGroup(g)
}

// EditSubscription is EditGroup for a subscription as 3.0.6 has it: links is
// every link of it, one a line (the first is its address), and keepWorking
// whether an update keeps the nodes it no longer lists while they still work.
func EditSubscription(id int64, name, links, userAgent string, keepWorking bool) error {
	s, err := current()
	if err != nil {
		return err
	}
	g, ok := s.Group(id)
	if !ok {
		return errors.New(i18n.T("分组不存在"))
	}
	if name = strings.TrimSpace(name); name != g.Name {
		g.Name, g.AutoName = name, false
	}
	if err := g.SetLinks(strings.Split(strings.ReplaceAll(links, "\r", ""), "\n")); err != nil {
		return err
	}
	g.KeepWorking = keepWorking && g.URL != ""
	g.UserAgent = strings.TrimSpace(userAgent)
	return s.UpdateGroup(g)
}

// LinkToday is the address a link is read from today: the link with its
// dates filled in (sub.ExpandDates), "" for a link without any.
func LinkToday(link string) string {
	link = strings.TrimSpace(link)
	if today := sub.ExpandDates(link, time.Now()); today != link {
		return today
	}
	return ""
}

// SetFavorite gives the nodes (a JSON array of ids) their star or takes it away.
func SetFavorite(ids string, on bool) error {
	s, err := current()
	if err != nil {
		return err
	}
	var list []int64
	if err := json.Unmarshal([]byte(ids), &list); err != nil {
		return err
	}
	return s.SetFavorite(list, on)
}

// Favorites are the nodes with a star, of every group (JSON, as Profiles).
func Favorites() (string, error) {
	s, err := current()
	if err != nil {
		return "", err
	}
	return marshal(s.Favorites())
}

// SetGroupDNS sets the subscription's own DNS by hand (Settings → DNS →
// 订阅专属 DNS); empty values use the global DNS. Updates of the
// subscription no longer replace it.
func SetGroupDNS(id int64, remote, resolver string) error {
	s, err := current()
	if err != nil {
		return err
	}
	return s.SetGroupDNS(id, &store.GroupDNS{Remote: remote, Resolver: resolver})
}

// UseSubscriptionDNS switches a subscription between the DNS it names and
// the global one.
func UseSubscriptionDNS(id int64, on bool) error {
	s, err := current()
	if err != nil {
		return err
	}
	return s.UseSubscriptionDNS(id, on)
}

func DeleteGroup(id int64) error {
	s, err := current()
	if err != nil {
		return err
	}
	g, had := s.Group(id)
	if err := s.DeleteGroup(id); err != nil {
		return err
	}
	// what it brought goes with it (its scheme, rule sets, policy groups, DNS overrides)
	if had {
		dropSubscription(s, g)
	}
	return nil
}

// AddSubscription adds a subscription group and downloads it. proxy is an
// optional "http://127.0.0.1:port" used when the core is running. name is
// the name the user typed or the link itself carries (Classify's "named");
// with none, the subscription is called what its server calls it, else by
// the host of its address, and that name follows the server from then on
// (store.Group.AutoName). A download that fails leaves the group, which can
// then be updated again.
func AddSubscription(name, rawURL, proxy string) (string, error) {
	return addSubscription(name, rawURL, "", proxy)
}

func addSubscription(name, rawURL, userAgent, proxy string) (string, error) {
	s, err := current()
	if err != nil {
		return "", err
	}
	rawURL = strings.TrimSpace(rawURL)
	if !strings.HasPrefix(rawURL, "http://") && !strings.HasPrefix(rawURL, "https://") {
		return "", errors.New(i18n.T("订阅地址必须以 http:// 或 https:// 开头"))
	}
	g := store.Group{Name: strings.TrimSpace(name), URL: rawURL, UserAgent: strings.TrimSpace(userAgent)}
	if g.Name == "" {
		// the host for now: the update below renames it when the server sends a title
		g.Name, g.AutoName = hostName(rawURL), true
	}
	g, err = s.AddGroup(g)
	if err != nil {
		return "", err
	}
	s.SetCurrentGroup(g.ID)
	return UpdateSubscription(g.ID, proxy)
}

// hostName is the name of a subscription nothing names: its host, or the
// placeholder when the address has none to show.
func hostName(rawURL string) string {
	if h := store.HostName(rawURL); h != "" {
		return h
	}
	return i18n.T("新订阅")
}

type subscriptionAdd struct {
	Message string `json:"message,omitempty"`
}

// AddSubscriptionAuto adds a subscription found in the clipboard (or
// scanned, or shared). Its name is the one given (typed, or the link's own),
// else the one its server sends, else the host of its address: nobody is
// asked. Without a name it is downloaded first, so that an address that does
// not answer adds nothing. The answer is JSON ({"message"}).
func AddSubscriptionAuto(rawURL, name, proxy string) (string, error) {
	return AddSubscriptionUA(rawURL, name, "", proxy)
}

// AddSubscriptionUA is AddSubscriptionAuto for a subscription that is to be
// downloaded with a User-Agent of its own from the start (3.1: some servers
// only answer the client they expect); "" is the one of the settings.
func AddSubscriptionUA(rawURL, name, userAgent, proxy string) (string, error) {
	rawURL, userAgent = strings.TrimSpace(rawURL), strings.TrimSpace(userAgent)
	if strings.TrimSpace(name) != "" {
		msg, err := addSubscription(name, rawURL, userAgent, proxy)
		if err != nil {
			return "", err
		}
		return marshal(subscriptionAdd{Message: msg})
	}
	s, err := current()
	if err != nil {
		return "", err
	}
	if !strings.HasPrefix(rawURL, "http://") && !strings.HasPrefix(rawURL, "https://") {
		return "", errors.New(i18n.T("订阅地址必须以 http:// 或 https:// 开头"))
	}
	ua := userAgent
	if ua == "" {
		ua = s.Settings().SubUserAgent
	}
	res, err := fetchSubscription(rawURL, ua, proxy)
	if err != nil {
		return "", err
	}
	g, err := s.AddGroup(store.Group{Name: hostName(rawURL), AutoName: true, URL: rawURL, UserAgent: userAgent})
	if err != nil {
		return "", err
	}
	s.SetCurrentGroup(g.ID)
	msg, err := applySubscription(s, g.ID, res, nil)
	if err != nil {
		return "", err
	}
	return marshal(subscriptionAdd{Message: msg})
}

// DefaultSubUserAgent is the User-Agent subscriptions are downloaded with
// when the settings give none, for the app to show.
func DefaultSubUserAgent() string { return store.DefaultSubUserAgent }

// fetchSubscription downloads a subscription, through proxy when given and
// once more directly when that fails (the node may be the problem, or the
// site may refuse the node's address).
func fetchSubscription(rawURL, ua, proxy string) (*sub.Result, error) {
	ctx, cancel := context.WithTimeout(context.Background(), 60*time.Second)
	defer cancel()
	return fetchWithFallback(ctx, rawURL, ua, proxy)
}

// subNodeWait is how long the download through the node may take before the
// direct one is tried: not the half minute of a download with no second way.
const subNodeWait = 15 * time.Second

// fetchWithFallback is the download of fetchSubscription. While a core runs
// it goes to the node itself first (nodeProxy, since 3.0.6), whatever the
// routing rules say about the site: left to the rules, as before, the
// download of a site that counts as mainland went out directly in rule mode,
// which from many networks is the slow way or no way at all. "Directly", the
// second try, has to mean the running core's direct account (directProxy):
// with the VPN up a request of NextBox itself is inside the VPN like any
// other app's.
func fetchWithFallback(ctx context.Context, rawURL, ua, proxy string) (*sub.Result, error) {
	if ua = strings.TrimSpace(ua); ua == "" {
		// never without one: some sites answer 403, others choose the format by it
		ua = store.DefaultSubUserAgent
	}
	if node := nodeProxy(); node != "" {
		first, cancel := context.WithTimeout(ctx, subNodeWait)
		res, err := sub.Fetch(first, rawURL, ua, node)
		cancel()
		if err == nil {
			return res, nil
		}
		return sub.Fetch(ctx, rawURL, ua, directProxy())
	}
	res, err := sub.Fetch(ctx, rawURL, ua, proxy)
	if err == nil {
		return res, nil
	}
	if direct := directProxy(); direct != "" {
		return sub.Fetch(ctx, rawURL, ua, direct)
	}
	if proxy != "" {
		return sub.Fetch(ctx, rawURL, ua, "")
	}
	return res, err
}

// UpdateSubscription downloads a subscription group again. Nodes that keep
// their name and type keep their ID, selection and traffic statistics.
func UpdateSubscription(groupID int64, proxy string) (string, error) {
	s, err := current()
	if err != nil {
		return "", err
	}
	g, ok := s.Group(groupID)
	if !ok {
		return "", errors.New(i18n.T("分组不存在"))
	}
	if g.URL == "" {
		return "", errors.New(i18n.T("这个分组不是订阅"))
	}
	ua := g.UserAgent
	if ua == "" {
		ua = s.Settings().SubUserAgent
	}
	// every link of it, into the one list; a link that cannot be read keeps
	// the nodes it had
	res, how, err := sub.FetchLinks(g.Links(), func(u string) (*sub.Result, error) { return fetchSubscription(u, ua, proxy) })
	if err == nil {
		var msg string
		if msg, err = applySubscription(s, groupID, res, how); err == nil {
			return msg, nil
		}
	}
	// why it failed stays with the subscription until an update gets through
	s.SetUpdateError(groupID, errtext.Short(err.Error()))
	return "", err
}

// subUpdateWorkers is how many subscriptions are downloaded at a time when
// several are updated (3.1; one after another before, where one that did not
// answer held up all the others for its whole timeout).
const subUpdateWorkers = 8

// subUpdate is how the update of one subscription went.
type subUpdate struct {
	ID      int64  `json:"id"`
	Message string `json:"message,omitempty"`
	Error   string `json:"error,omitempty"`
}

// SubProgress hears of each subscription the moment its update has ended.
type SubProgress interface {
	Done(id int64, failed bool)
}

// UpdateSubscriptions updates the subscriptions ids names (a JSON array):
// downloaded several at a time, each put into its group as soon as it is
// there. It returns how each went, as a JSON array in the order of ids.
func UpdateSubscriptions(ids, proxy string) (string, error) {
	return UpdateSubscriptionsEach(ids, proxy, nil)
}

// UpdateSubscriptionsEach is UpdateSubscriptions that tells each of every
// subscription as it ends (one that does not answer keeps only itself
// waiting, and the page shows the others done).
func UpdateSubscriptionsEach(ids, proxy string, each SubProgress) (string, error) {
	s, err := current()
	if err != nil {
		return "", err
	}
	var list []int64
	if err := json.Unmarshal([]byte(ids), &list); err != nil {
		return "", err
	}
	out := make([]subUpdate, len(list))
	sem := make(chan struct{}, subUpdateWorkers)
	var wg sync.WaitGroup
	var apply sync.Mutex // one group is changed at a time
	for i, id := range list {
		out[i].ID = id
		g, ok := s.Group(id)
		if !ok || g.URL == "" {
			out[i].Error = i18n.T("这个分组不是订阅")
			if each != nil {
				each.Done(id, true)
			}
			continue
		}
		wg.Add(1)
		go func() {
			defer wg.Done()
			sem <- struct{}{}
			defer func() { <-sem }()
			ua := g.UserAgent
			if ua == "" {
				ua = s.Settings().SubUserAgent
			}
			res, how, err := sub.FetchLinks(g.Links(), func(u string) (*sub.Result, error) { return fetchSubscription(u, ua, proxy) })
			apply.Lock()
			if err == nil {
				out[i].Message, err = applySubscription(s, g.ID, res, how)
			}
			if err != nil {
				// why it failed stays with the subscription until an update gets through
				s.SetUpdateError(g.ID, errtext.Short(err.Error()))
				out[i].Error = err.Error()
			}
			apply.Unlock()
			if each != nil {
				each.Done(id, err != nil)
			}
		}()
	}
	wg.Wait()
	return marshal(out)
}

// applySubscription puts a downloaded subscription into its group. how is
// how each of its links went (nil: it has one, and that one was read).
func applySubscription(s *store.Store, groupID int64, res *sub.Result, how []sub.LinkResult) (string, error) {
	profiles := make([]store.Profile, 0, len(res.Nodes))
	for i, n := range res.Nodes {
		p := store.Profile{Name: n.Name, Type: n.Type(), Outbound: n.Outbound}
		if i < len(res.Links) {
			p.Link = res.Links[i]
		}
		profiles = append(profiles, p)
	}
	// failed: the links that could not be read; partial: the ones read only
	// in part (a proxy-provider of theirs did not download). The nodes either
	// kind had stay, since the update cannot tell which of them are gone.
	failed, partial := map[int]bool{}, map[int]bool{}
	var states []store.LinkState
	for i, h := range how {
		st := store.LinkState{Nodes: h.Nodes, Usage: h.Usage, Partial: h.Partial}
		if h.Err != nil {
			failed[i] = true
			st.Error = errtext.Short(h.Err.Error())
		}
		if h.Partial != nil {
			partial[i] = true
		}
		states = append(states, st)
	}
	if len(how) < 2 {
		states = nil
	}
	// (a subscription that was downloaded before it was added comes without how)
	if how == nil && res.Partial != nil {
		partial[0] = true
	}
	// copies within one subscription are left out, as on Windows, unless the
	// user keeps them
	var gone *store.Deduped
	if !s.Settings().KeepDuplicates {
		profiles, gone = store.Dedupe(profiles)
	}
	// the nodes keep their order; new ones are added at the end
	if err := s.ReplaceGroupProfilesPartly(groupID, profiles, true, failed, partial); err != nil {
		return "", err
	}
	g, _ := s.Group(groupID)
	g.UpdatedAt = time.Now().Unix()
	// a name nobody typed follows what the server calls the subscription
	g.FollowTitle(res.Title)
	if res.Usage != nil {
		g.Usage, g.UsageAt = res.Usage, g.UpdatedAt
	}
	// the DNS the subscription names, offered in Settings → DNS
	g.SuggestedDNS = nil
	if res.Clash != nil {
		g.SuggestedDNS = res.Clash.SubDNS
	}
	// the addresses its hosts give its own nodes, always used for them
	g.NodeHosts = res.NodeHosts()
	// what this update left out, kept with the subscription (shown on its card)
	g.Skipped = store.SummariseSkipped(res.Skipped)
	g.LinkState = states
	// (some of its links read, others not: the row says so until all are)
	g.UpdateError = ""
	if len(failed) > 0 {
		g.UpdateError = fmt.Sprintf(i18n.T("%d 条链接读取失败"), len(failed))
	}
	// read only in part: the row says so until an update reads all of it
	g.Partial = res.Partial
	if err := s.UpdateGroup(g); err != nil {
		return "", err
	}
	msg := fmt.Sprintf(i18n.T("“%s”更新完成：%d 个节点"), g.Name, len(profiles))
	if len(failed) > 0 {
		msg += "，" + g.UpdateError
	}
	if p := g.Partial; p != nil {
		msg += "，" + fmt.Sprintf(i18n.T("只读到一部分：%d 个来源里有 %d 个没下载到，它原来的节点先留着"), p.Sources, p.Failed)
	}
	msg += dedupeNote(g, gone)
	msg += skipNote(res.Skipped)
	if res.Clash != nil {
		setClashExtras(groupID, res.Clash)
		if g.Clash != nil {
			if sum, err := clash.Apply(s, res.Clash, g, *g.Clash, false); err == nil {
				msg += "；" + sum.String()
			}
		}
	}
	return msg, nil
}

// What the last update of each subscription left out as duplicates, by group
// ID; 0 is the last of any group.
var (
	dedupedMu sync.Mutex
	deduped   = map[int64]*store.Deduped{}
)

// dedupeNote keeps what an update left out as duplicates (nil: nothing) for
// Deduped, and returns the suffix for the result message.
func dedupeNote(g store.Group, gone *store.Deduped) string {
	dedupedMu.Lock()
	defer dedupedMu.Unlock()
	// what an earlier update of the group left out is no longer true
	delete(deduped, g.ID)
	if last := deduped[0]; last != nil && last.GroupID == g.ID {
		delete(deduped, 0)
	}
	if gone == nil {
		return ""
	}
	gone.Group, gone.GroupID = g.Name, g.ID
	deduped[g.ID], deduped[0] = gone, gone
	return fmt.Sprintf(i18n.T("（去掉了 %d 个重复节点）"), gone.Count)
}

// Deduped returns the duplicate nodes the last update of a subscription left
// out (groupID 0: the last update of any that left some out), as JSON
// {"group", "groupId", "count", "items": [{"name", "same"}]}: each node that
// went with the node it is a copy of, the first 200. "" when there are none:
// the update left nothing out, duplicates are kept (the keepDuplicates
// setting), or the group has not been updated since the app started.
func Deduped(groupID int64) string {
	dedupedMu.Lock()
	defer dedupedMu.Unlock()
	d := deduped[groupID]
	if d == nil {
		return ""
	}
	b, _ := json.Marshal(d)
	return string(b)
}

// FindDuplicates lists the nodes of all groups that connect the same way as
// another one (JSON list of store.DupSet): which one is kept (the node in
// use, else one in a manual group, else the first) and which go.
func FindDuplicates() (string, error) {
	s, err := current()
	if err != nil {
		return "", err
	}
	sets := s.FindDuplicates(0) // 0: the selected node counts as in use
	if sets == nil {
		sets = []store.DupSet{}
	}
	return marshal(sets)
}

// DeleteDuplicates removes the copies FindDuplicates lists; chain proxies and
// policy groups that used one use the kept node. It returns how many went.
func DeleteDuplicates() (int, error) {
	s, err := current()
	if err != nil {
		return 0, err
	}
	return s.DeleteDuplicates(0)
}

// ---------------------------------------------------------------- profiles

// Profiles lists the nodes of a group (0 = all groups); chain proxies carry
// their members (see profileView).
func Profiles(groupID int64) (string, error) {
	s, err := current()
	if err != nil {
		return "", err
	}
	list := s.Profiles(groupID)
	out := make([]profileView, 0, len(list))
	for _, p := range list {
		out = append(out, viewOf(s, p))
	}
	return marshal(out)
}

func Profile(id int64) (string, error) {
	s, err := current()
	if err != nil {
		return "", err
	}
	p, ok := s.Profile(id)
	if !ok {
		return "", errors.New(i18n.T("节点不存在"))
	}
	return marshal(viewOf(s, p))
}

func SetSelected(id int64) error {
	s, err := current()
	if err != nil {
		return err
	}
	return s.SetSelected(id)
}

// ImportText imports share links or subscription content into a group.
func ImportText(text string, groupID int64) (string, error) {
	s, err := current()
	if err != nil {
		return "", err
	}
	nodes, skipped, err := link.ParseContent(text)
	if err != nil {
		return "", err
	}
	list := make([]store.Profile, 0, len(nodes))
	for _, n := range nodes {
		list = append(list, store.Profile{Name: n.Name, Type: n.Type(), Outbound: n.Outbound})
	}
	added, err := s.AddProfiles(groupID, list)
	if err != nil {
		return "", err
	}
	if len(added) > 0 && s.SelectedID() == 0 {
		s.SetSelected(added[0].ID)
	}
	// (an OpenVPN profile: that it needs a login, or that settings of it were left out)
	return fmt.Sprintf(i18n.T("已导入 %d 个节点"), len(list)) + skipNote(skipped) + link.OVPNNote(text), nil
}

// SaveProfile inserts (id 0) or replaces a node and returns the saved JSON.
// Latency and traffic statistics of an existing node are kept.
func SaveProfile(js string) (string, error) {
	s, err := current()
	if err != nil {
		return "", err
	}
	var p store.Profile
	if err := json.Unmarshal([]byte(js), &p); err != nil {
		return "", err
	}
	typ, _ := p.Outbound["type"].(string)
	if typ == "" {
		return "", errors.New(i18n.T("出站配置缺少 type 字段"))
	}
	delete(p.Outbound, "tag")
	// (AmneziaWG settings the core refuses would keep the whole core from starting)
	if err := link.CheckWireGuard(p.Outbound); err != nil {
		return "", err
	}
	p.Type = typ
	p.Name = strings.TrimSpace(p.Name)
	if p.Name == "" {
		p.Name = typ
	}
	if p.ID != 0 {
		if old, ok := s.Profile(p.ID); ok {
			if old.IsChain() {
				return "", errors.New(i18n.T("链式代理请在链式代理编辑页修改"))
			}
			p.GroupID = old.GroupID
			p.Upload, p.Download = old.Upload, old.Download
			if sameOutbound(old.Outbound, p.Outbound) {
				p.Latency, p.LatencyError, p.LatencyKind, p.TestedAt = old.Latency, old.LatencyError, old.LatencyKind, old.TestedAt
				p.Country, p.CountryIP, p.CountrySource, p.CountryAt = old.Country, old.CountryIP, old.CountrySource, old.CountryAt
			}
		}
	}
	p.Chain = nil
	saved, err := s.SaveProfile(p)
	if err != nil {
		return "", err
	}
	return marshal(saved)
}

// DeleteProfiles deletes nodes; ids is a comma separated list.
func DeleteProfiles(ids string) error {
	s, err := current()
	if err != nil {
		return err
	}
	return s.DeleteProfiles(parseIDs(ids))
}

// SortGroup sorts a group by "name", "type", "latency" or "region" (nodes of
// one region together, regions by code, unknown last).
func SortGroup(groupID int64, by, dir string) error {
	s, err := current()
	if err != nil {
		return err
	}
	return s.SortGroup(groupID, by, dir)
}

// SortAfterTest orders a group as Settings.SortAfterTest says ("latency" or
// "default") once a test of the whole group is done.
func SortAfterTest(groupID int64, choice string) error {
	s, err := current()
	if err != nil {
		return err
	}
	return s.SortAfterTest(groupID, choice)
}

// ReorderProfiles puts the nodes of a group in the given order (comma
// separated ids), as dragged by the user.
func ReorderProfiles(groupID int64, ids string) error {
	s, err := current()
	if err != nil {
		return err
	}
	return s.ReorderProfiles(groupID, parseIDs(ids))
}

// ReorderGroups puts the groups in the given order (comma separated ids), as
// their chips were dragged by the user.
func ReorderGroups(ids string) error {
	s, err := current()
	if err != nil {
		return err
	}
	return s.ReorderGroups(parseIDs(ids))
}

// ExportOVPN returns an OpenVPN node as a profile (.ovpn) that other OpenVPN
// clients read; the app writes it where the user says.
func ExportOVPN(id int64) (string, error) {
	s, err := current()
	if err != nil {
		return "", err
	}
	list := s.ProfilesByIDs([]int64{id})
	if len(list) == 0 {
		return "", errors.New(i18n.T("节点不存在"))
	}
	text, _, err := link.ExportOVPN(list[0].Outbound)
	return text, err
}

// ExportLinks returns the share links of the given nodes, one per line. As
// in the Windows app, a node that has no share link fails a single export;
// among several it is left out (the app counts the lines), so the others
// are still copied. Chain proxies have no share link.
func ExportLinks(ids string) (string, error) {
	s, err := current()
	if err != nil {
		return "", err
	}
	var lines []string
	var firstErr error
	for _, p := range s.ProfilesByIDs(parseIDs(ids)) {
		if p.IsChain() {
			if firstErr == nil {
				firstErr = fmt.Errorf("%s: %s", p.Name, i18n.T("链式代理没有分享链接"))
			}
			continue
		}
		l, err := link.Export(p.Name, p.Outbound)
		if err != nil {
			if firstErr == nil {
				firstErr = fmt.Errorf("%s: %w", p.Name, err)
			}
			continue
		}
		lines = append(lines, l)
	}
	if len(lines) == 0 && firstErr != nil {
		return "", firstErr
	}
	return strings.Join(lines, "\n"), nil
}

// ---------------------------------------------------------------- helpers

func marshal(v any) (string, error) {
	b, err := json.Marshal(v)
	return string(b), err
}

func parseIDs(s string) []int64 {
	var out []int64
	for _, part := range strings.Split(s, ",") {
		if id, err := strconv.ParseInt(strings.TrimSpace(part), 10, 64); err == nil {
			out = append(out, id)
		}
	}
	return out
}

func skipNote(skipped []string) string {
	if len(skipped) == 0 {
		return ""
	}
	skippedMu.Lock()
	lastSkipped = store.SummariseSkipped(skipped)
	skippedMu.Unlock()
	return fmt.Sprintf(i18n.T("，%d 个未导入"), len(skipped))
}

// What the last import or subscription update left out, for the message
// that reports it (its 查看 button).
var (
	skippedMu   sync.Mutex
	lastSkipped *store.SkipSummary
)

// TakeSkipped returns, once, what the last import left out and why, as JSON
// (store.SkipSummary); "" when it took everything.
func TakeSkipped() string {
	skippedMu.Lock()
	s := lastSkipped
	lastSkipped = nil
	skippedMu.Unlock()
	if s == nil {
		return ""
	}
	b, _ := json.Marshal(s)
	return string(b)
}
