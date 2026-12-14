package nbcore

// v2.5 (as NextBox for Windows 2.7): members fixed in automatic policy
// groups, backups kept for the user (daily on the phone, WebDAV), and
// 局域网分享 between NextBox apps. The parts both apps share are in
// internal/backups, internal/webdav and internal/lanshare.

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"strings"
	"sync"
	"time"

	"nextbox/internal/autotest"
	"nextbox/internal/backups"
	"nextbox/internal/i18n"
	"nextbox/internal/lanshare"
	"nextbox/internal/store"
	"nextbox/internal/webdav"
)

// ---------------------------------------------------------------- pinned members

var (
	pinMu     sync.Mutex
	pinFails  = map[int64]int{}
	pinNotice string
)

// PinPolicyNode fixes a member of an automatic policy group (0 lets go):
// the group keeps it while its tests go on. A select group picks it instead.
// The app reloads a running core that uses the group.
func PinPolicyNode(id, node int64) error {
	s, err := current()
	if err != nil {
		return err
	}
	p, ok := s.Policy(id)
	if !ok {
		return errors.New(i18n.T("分组代理不存在"))
	}
	if !p.Automatic() {
		return s.SetPolicySelected(id, node)
	}
	pinMu.Lock()
	delete(pinFails, id)
	pinMu.Unlock()
	return s.SetPolicyPinned(id, node)
}

// policySwitch is how a running core takes a member picked in a policy
// group (PickPolicyNode): Group and Node to move the selector in place, or
// Reload when the group has to be built again; neither when the running
// connection does not use the group.
type policySwitch struct {
	Group  string `json:"group,omitempty"`
	Node   string `json:"node,omitempty"`
	Reload bool   `json:"reload,omitempty"`
}

// PickPolicyNode picks the member of a select group, or fixes one of an
// automatic group (0 lets go), as NextBox for Windows does, and says how a
// running core takes it (policySwitch, JSON). A group the running core built
// as a selector (a select group, one NextBox picks for, one with a fixed
// member) moves in place, with no reload and no test; a latency group turns
// into a selector (or back) only with a reload.
func PickPolicyNode(id, node int64) (string, error) {
	s, err := current()
	if err != nil {
		return "", err
	}
	p, ok := s.Policy(id)
	if !ok {
		return "", errors.New(i18n.T("分组代理不存在"))
	}
	wasSelector := p.Mode == store.PolicySelect || p.Picked() || p.IsPinned()
	target := node
	if p.Automatic() {
		pinMu.Lock()
		delete(pinFails, id)
		pinMu.Unlock()
		if err := s.SetPolicyPinned(id, node); err != nil {
			return "", err
		}
		if node == 0 {
			// let go: a group NextBox picks for goes back to its last pick; a
			// latency group back to the core's own test (a urltest)
			target = 0
			if p.Picked() {
				target = p.Selected
			}
		}
	} else if err := s.SetPolicySelected(id, node); err != nil {
		return "", err
	}
	sw := policySwitch{}
	if PolicyUsed(id) {
		sw.Reload = true
		if wasSelector && target != 0 {
			if in, err := connectInput(s, phoneSettings(s.Settings())); err == nil {
				_, ntags, ptags := in.Tags()
				if g, n := ptags[id], ntags[target]; g != "" && n != "" {
					sw = policySwitch{Group: g, Node: n}
				}
			}
		}
	}
	b, _ := json.Marshal(sw)
	return string(b), nil
}

// TakePinNotice is the message of a group that let go of its fixed member
// (two failed tests in a row), once; "" when there is none.
func TakePinNotice() string {
	pinMu.Lock()
	defer pinMu.Unlock()
	n := pinNotice
	pinNotice = ""
	return n
}

// choosePinned handles a test of a group with a fixed member: it stays while
// it answers; after two failed tests in a row the group picks by itself
// again. done: the member to use; otherwise the group picks as usual (a
// latency group then takes the lowest latency).
func choosePinned(policy int64, latency map[int64]int) (pick int64, done bool, auto bool) {
	s, err := current()
	if err != nil {
		return 0, false, false
	}
	p, ok := s.Policy(policy)
	if !ok || !p.IsPinned() {
		return 0, false, ok && p.Mode == store.PolicyAuto
	}
	ms, tested := latency[p.Pinned]
	if !tested {
		return 0, false, p.Mode == store.PolicyAuto
	}
	pinMu.Lock()
	defer pinMu.Unlock()
	if ms > 0 {
		delete(pinFails, policy)
		return p.Pinned, true, false
	}
	pinFails[policy]++
	if pinFails[policy] < 2 {
		return p.Pinned, true, false
	}
	delete(pinFails, policy)
	s.SetPolicyPinned(policy, 0)
	name := ""
	if n, ok := s.Profile(p.Pinned); ok {
		name = n.Name
	}
	pinNotice = fmt.Sprintf(i18n.T("固定的节点 %s 连续两次测试失败，分组代理“%s”已恢复自动选择"), name, p.Name)
	return 0, false, p.Mode == store.PolicyAuto
}

// lowestLatency is the member with the lowest latency, 0 when none answered.
func lowestLatency(latency map[int64]int) int64 {
	return autotest.Choose(0, latency, nil)
}

// ---------------------------------------------------------------- daily backups

var allParts = `{"nodes":true,"rules":true,"appearance":true,"settings":true}`

// LocalBackupDaily makes today's backup on the phone when there is none yet
// (android: the Android preferences, as for ExportBackup). It returns the
// file name, "" when nothing was due.
func LocalBackupDaily(android string) (string, error) {
	s, err := current()
	if err != nil {
		return "", err
	}
	if s.Settings().NoLocalBackup || !backups.HasData(s) || !backups.Due(s.Dir) {
		return "", nil
	}
	plain, err := ExportBackup(allParts, android)
	if err != nil {
		return "", err
	}
	if err := backups.WriteDaily(s, s.Dir, []byte(plain)); err != nil {
		return "", err
	}
	return backups.TodayName(), nil
}

// LocalBackups lists the daily backups (JSON), newest first.
func LocalBackups() (string, error) {
	s, err := current()
	if err != nil {
		return "", err
	}
	return marshal(backups.List(s.Dir))
}

// ReadLocalBackup gives a daily backup's document, for InspectBackup and
// ImportBackup.
func ReadLocalBackup(name string) (string, error) {
	s, err := current()
	if err != nil {
		return "", err
	}
	b, err := backups.Read(s, s.Dir, name)
	return string(b), err
}

// ---------------------------------------------------------------- WebDAV

var webdavMu sync.Mutex

// GetWebDAV returns the WebDAV settings (JSON).
func GetWebDAV() (string, error) {
	s, err := current()
	if err != nil {
		return "", err
	}
	return marshal(backups.WebDAV(s, s.Dir))
}

// SaveWebDAV keeps the WebDAV settings (JSON), after checking the server.
func SaveWebDAV(config string) error {
	s, err := current()
	if err != nil {
		return err
	}
	var c webdav.Config
	if err := json.Unmarshal([]byte(config), &c); err != nil {
		return err
	}
	if err := TestWebDAV(config); err != nil {
		return err
	}
	return backups.SaveWebDAV(s, s.Dir, c)
}

// TestWebDAV checks a server (JSON settings) and makes its folder.
func TestWebDAV(config string) error {
	var c webdav.Config
	if err := json.Unmarshal([]byte(config), &c); err != nil {
		return err
	}
	if strings.TrimSpace(c.URL) == "" {
		return errors.New(i18n.T("请先填写 WebDAV 地址"))
	}
	ctx, cancel := context.WithTimeout(context.Background(), 20*time.Second)
	defer cancel()
	return webdav.New(c, nil).Check(ctx)
}

// WebDAVState says how the last upload went (JSON).
func WebDAVState() (string, error) {
	s, err := current()
	if err != nil {
		return "", err
	}
	return marshal(backups.LoadState(s.Dir))
}

// WebDAVBackup uploads a backup: at once (now), or when the automatic
// setting says one is due. device names the phone in the file name. It
// returns the file name, "" when nothing was uploaded.
func WebDAVBackup(android, device string, now bool) (string, error) {
	webdavMu.Lock()
	defer webdavMu.Unlock()
	s, err := current()
	if err != nil {
		return "", err
	}
	c := backups.WebDAV(s, s.Dir)
	if !c.Ready() {
		if now {
			return "", errors.New(i18n.T("请先填写 WebDAV 地址"))
		}
		return "", nil
	}
	st := backups.LoadState(s.Dir)
	hash := backups.Hash(s)
	if !now {
		due, _ := backups.AutoDue(c, st, hash)
		if !due || !backups.HasData(s) {
			return "", nil
		}
	}
	opts := map[string]any{"nodes": true, "rules": true, "appearance": true, "settings": true, "password": c.BackupPassword}
	ob, _ := json.Marshal(opts)
	doc, err := ExportBackup(string(ob), android)
	if err != nil {
		return "", err
	}
	ctx, cancel := context.WithTimeout(context.Background(), time.Minute)
	defer cancel()
	cl := webdav.New(c, nil)
	name := webdav.FileName(device, time.Now())
	if err := cl.Upload(ctx, name, []byte(doc)); err != nil {
		st.Error = err.Error()
		backups.SaveState(s.Dir, st)
		return "", err
	}
	cl.Prune(ctx, device, webdav.Keep)
	backups.SaveState(s.Dir, backups.State{Last: time.Now().Unix(), Hash: hash})
	return name, nil
}

// WebDAVList lists the backups on the server (JSON), newest first.
func WebDAVList() (string, error) {
	s, err := current()
	if err != nil {
		return "", err
	}
	ctx, cancel := context.WithTimeout(context.Background(), 30*time.Second)
	defer cancel()
	files, err := webdav.New(backups.WebDAV(s, s.Dir), nil).List(ctx)
	if err != nil {
		return "", err
	}
	return marshal(files)
}

// WebDAVDownload fetches a backup's document from the server.
func WebDAVDownload(name string) (string, error) {
	s, err := current()
	if err != nil {
		return "", err
	}
	ctx, cancel := context.WithTimeout(context.Background(), time.Minute)
	defer cancel()
	b, err := webdav.New(backups.WebDAV(s, s.Dir), nil).Download(ctx, name)
	return string(b), err
}

// ---------------------------------------------------------------- 局域网分享

var (
	shareMu sync.Mutex
	share   *lanshare.Share
)

type shareView struct {
	Code    string   `json:"code"`
	URI     string   `json:"uri"`
	Addrs   []string `json:"addrs"`
	Port    int      `json:"port"`
	Expires int64    `json:"expires"`
}

// addrsOf splits the LAN addresses the app found (comma separated): Go
// cannot list the interfaces on Android 10 and later.
func addrsOf(s string) []string {
	var out []string
	for _, a := range strings.Split(s, ",") {
		if a = strings.TrimSpace(a); a != "" {
			out = append(out, a)
		}
	}
	return out
}

// StartShare shares this phone's configuration for five minutes: all of it
// or only the subscriptions and nodes. The code alone opens it (a computer
// types it); the QR code holds it too, for another phone. addrs are the
// phone's LAN addresses (comma separated). JSON shareView.
func StartShare(all bool, android, device, addrs string) (string, error) {
	s, err := current()
	if err != nil {
		return "", err
	}
	opts := `{"nodes":true}`
	if all {
		opts = allParts
	}
	doc, err := ExportBackup(opts, android)
	if err != nil {
		return "", err
	}
	sum := lanshare.Summary{Settings: all}
	if raw, err := s.ExportData(); err == nil {
		if d, err := store.SummarizeData(raw); err == nil {
			sum.Groups, sum.Nodes, sum.Policies = d.Subscriptions, d.Nodes+d.Chains, d.Policies
		}
	}
	if all {
		for _, r := range s.Settings().Rules {
			if !r.IsStep() {
				sum.Rules++
			}
		}
	}
	StopShare()
	sh, err := lanshare.StartWith([]byte(doc), sum, device, backupPlatform, false, addrsOf(addrs))
	if err != nil {
		return "", err
	}
	shareMu.Lock()
	share = sh
	shareMu.Unlock()
	return marshal(shareView{Code: sh.Code, URI: sh.URI(), Addrs: sh.Addrs, Port: sh.Port, Expires: sh.Expires.Unix()})
}

// StartReceive waits for a computer to send its configuration (局域网分享,
// the computer connects out): JSON shareView with the code to type there.
func StartReceive(device, addrs string) (string, error) {
	StopShare()
	sh, err := lanshare.Receive(device, backupPlatform, addrsOf(addrs))
	if err != nil {
		return "", err
	}
	shareMu.Lock()
	share = sh
	shareMu.Unlock()
	return marshal(shareView{Code: sh.Code, URI: sh.URI(), Addrs: sh.Addrs, Port: sh.Port, Expires: sh.Expires.Unix()})
}

// TakeReceived is the backup document a computer sent ("" before).
func TakeReceived() string {
	shareMu.Lock()
	sh := share
	shareMu.Unlock()
	if sh == nil {
		return ""
	}
	return string(sh.Received())
}

// ShareStatus is the open share's state (lanshare.Waiting, Done, …; "" for
// none) and who took it, JSON.
func ShareStatus() string {
	shareMu.Lock()
	sh := share
	shareMu.Unlock()
	if sh == nil {
		return `{"status":""}`
	}
	st, peer := sh.Status()
	b, _ := json.Marshal(map[string]string{"status": st, "peer": peer})
	return string(b)
}

// StopShare ends the open share.
func StopShare() {
	shareMu.Lock()
	sh := share
	share = nil
	shareMu.Unlock()
	if sh != nil {
		sh.Stop()
	}
}

// IsShareCode reports whether a scanned text is a NextBox share.
func IsShareCode(text string) bool {
	_, _, _, ok := lanshare.ParseURI(text)
	return ok
}

// InspectShare asks the share a scanned QR code points to what it holds
// (JSON lanshare.Meta).
func InspectShare(text string) (string, error) {
	hosts, _, _, ok := lanshare.ParseURIHosts(text)
	if !ok {
		hosts = []string{strings.TrimSpace(text)}
	}
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()
	m, err := lanshare.Reach(ctx, hosts)
	if err != nil {
		return "", err
	}
	return marshal(m)
}

// ReceiveShare takes a share: text is a scanned QR code (code and secret in
// it) or an address with code typed. It returns the backup document for
// InspectBackup and ImportBackup.
func ReceiveShare(text, code string) (string, error) {
	hosts, secret := []string{strings.TrimSpace(text)}, ""
	if hs, c, k, ok := lanshare.ParseURIHosts(text); ok {
		hosts, code, secret = hs, c, k
	}
	ctx, cancel := context.WithTimeout(context.Background(), time.Minute)
	defer cancel()
	b, _, err := lanshare.FetchAny(ctx, hosts, code, secret)
	if errors.Is(err, lanshare.ErrWrongCode) {
		return "", errors.New(i18n.T("配对码不对"))
	}
	return string(b), err
}

// DeleteLocalBackup removes a daily backup ("" removes all of them).
func DeleteLocalBackup(name string) error {
	s, err := current()
	if err != nil {
		return err
	}
	return backups.Delete(s.Dir, name)
}

// ---------------------------------------------------------------- dead nodes

type deadInfo struct {
	Count    int      `json:"count"`
	Names    []string `json:"names"`
	Untested int      `json:"untested"`
}

// DeadNodes says what deleting the dead nodes of a group would remove: the
// nodes whose last test failed (the first names) and how many were never
// tested. JSON deadInfo.
func DeadNodes(group int64) (string, error) {
	s, err := current()
	if err != nil {
		return "", err
	}
	dead, untested := s.Dead(group)
	info := deadInfo{Count: len(dead), Names: []string{}, Untested: untested}
	for i, p := range dead {
		if i == 5 {
			break
		}
		info.Names = append(info.Names, p.Name)
	}
	return marshal(info)
}

// DeleteDeadNodes deletes the nodes of a group whose last test failed;
// exclude keeps them out of later updates of the subscription. It returns
// how many.
func DeleteDeadNodes(group int64, exclude bool) (int32, error) {
	s, err := current()
	if err != nil {
		return 0, err
	}
	n, err := s.DeleteDead(group, exclude)
	return int32(n), err
}
