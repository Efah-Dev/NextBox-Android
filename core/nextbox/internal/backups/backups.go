// Package backups keeps backups for the user (v2.7), the same way in both
// apps: a daily copy on the device, and the state of the WebDAV backups.
// The backup documents themselves are made by each app (its own options
// and preferences); this package stores, lists and compares them.
package backups

import (
	"bytes"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"sort"
	"strings"
	"sync"
	"time"

	"nextbox/internal/i18n"
	"nextbox/internal/store"
	"nextbox/internal/webdav"
)

// Keep is how many daily backups stay on the device.
const Keep = 7

// Local is a daily backup on the device.
type Local struct {
	Name string `json:"name"`
	Time int64  `json:"time"` // unix seconds
	Size int64  `json:"size"`
}

// Dir is where the daily backups of the data in dataDir go.
func Dir(dataDir string) string { return filepath.Join(dataDir, "backups") }

// TodayName is the name of today's backup.
func TodayName() string { return "auto-" + time.Now().Format("2006-01-02") + ".json" }

// HasData reports whether the store holds anything worth keeping: a backup
// of an empty list (a fresh or wiped config) must not push out good ones.
func HasData(s *store.Store) bool {
	for _, g := range s.Groups() {
		if len(s.Profiles(g.ID)) > 0 {
			return true
		}
	}
	return false
}

// Due reports whether today's backup is still to be made.
func Due(dataDir string) bool {
	_, err := os.Stat(filepath.Join(Dir(dataDir), TodayName()))
	return err != nil
}

// WriteDaily keeps plain (a backup document) as today's backup, sealed the
// way the node list is kept, and drops the oldest beyond Keep.
func WriteDaily(s *store.Store, dataDir string, plain []byte) error {
	atRest.Lock()
	defer atRest.Unlock()
	sealed, err := s.SealAtRest(plain)
	if err != nil {
		return err
	}
	dir := Dir(dataDir)
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return err
	}
	today := filepath.Join(dir, TodayName())
	if err := os.WriteFile(today, sealed, 0o600); err != nil {
		return err
	}
	settle(s, today)
	list := List(dataDir)
	for _, b := range list[min(len(list), Keep):] {
		remove(filepath.Join(dir, b.Name))
	}
	return nil
}

// List gives the daily backups, newest first.
func List(dataDir string) []Local {
	entries, _ := os.ReadDir(Dir(dataDir))
	var out []Local
	for _, e := range entries {
		if e.IsDir() || !strings.HasPrefix(e.Name(), "auto-") || !strings.HasSuffix(e.Name(), ".json") {
			continue
		}
		info, err := e.Info()
		if err != nil {
			continue
		}
		out = append(out, Local{Name: e.Name(), Time: info.ModTime().Unix(), Size: info.Size()})
	}
	sort.Slice(out, func(i, j int) bool { return out[i].Name > out[j].Name })
	return out
}

// Read opens a daily backup: the backup document.
func Read(s *store.Store, dataDir, name string) ([]byte, error) {
	if name != filepath.Base(name) || !strings.HasPrefix(name, "auto-") {
		return nil, errors.New(i18n.T("不是有效的备份文件"))
	}
	atRest.Lock()
	defer atRest.Unlock()
	return open(s, filepath.Join(Dir(dataDir), name))
}

// ---- WebDAV ----

func webdavPath(dataDir string) string { return filepath.Join(dataDir, "webdav.json") }
func statePath(dataDir string) string  { return filepath.Join(dataDir, "webdav-state.json") }

// State is what the last WebDAV upload did.
type State struct {
	Last  int64  `json:"last"`  // unix seconds of the last upload
	Hash  string `json:"hash"`  // of what was uploaded, without test results
	Error string `json:"error"` // the last failure, "" after a success
}

// WebDAV reads the WebDAV settings (kept like the node list: they hold a password).
func WebDAV(s *store.Store, dataDir string) webdav.Config {
	atRest.Lock()
	defer atRest.Unlock()
	return readWebDAV(s, dataDir)
}

func readWebDAV(s *store.Store, dataDir string) webdav.Config {
	c := webdav.Config{Dir: webdav.DefaultDir}
	plain, err := open(s, webdavPath(dataDir))
	if err != nil || json.Unmarshal(plain, &c) != nil {
		return webdav.Config{Dir: webdav.DefaultDir}
	}
	return c
}

// SaveWebDAV keeps the WebDAV settings. With another server, account or
// folder than before, what is known of the last upload is forgotten (State):
// it went somewhere else, and the new place has no backup yet. (Before, the
// first backup to a new place waited for the next change of the data, or,
// backing up daily, for the next day.)
func SaveWebDAV(s *store.Store, dataDir string, c webdav.Config) error {
	c.URL, c.User, c.Dir = strings.TrimSpace(c.URL), strings.TrimSpace(c.User), strings.Trim(strings.TrimSpace(c.Dir), "/")
	if c.Dir == "" {
		c.Dir = webdav.DefaultDir
	}
	atRest.Lock()
	defer atRest.Unlock()
	old := readWebDAV(s, dataDir)
	plain, _ := json.Marshal(c)
	sealed, err := s.SealAtRest(plain)
	if err != nil {
		return err
	}
	if err := os.WriteFile(webdavPath(dataDir), sealed, 0o600); err != nil {
		return err
	}
	settle(s, webdavPath(dataDir))
	if old.URL != c.URL || old.User != c.User || old.Dir != c.Dir {
		SaveState(dataDir, State{})
	}
	return nil
}

// ---- at rest ----
//
// The WebDAV settings and the daily backups are kept sealed the way the node
// list is. When that way changes (a new start-up password, or none) they go
// over with the list (Rekey), in steps that can stop anywhere, by a failure,
// a crash or a power cut, and leave every file readable with whatever key
// the list ends on:
//
//  1. each is written beside its file ("<file>.tmp"), sealed the new way,
//     and read back;
//  2. the list changes (store.UseSealing: one file, replaced in one step);
//  3. the new files take the old ones' places.
//
// Stopped before 2, list and files are as they were, and what is beside the
// files is of no use. Stopped after it, what is beside a file is the one the
// list's key opens. settle tells the two apart by which of the two is kept
// the way the list is now, whenever a file is read and at the start
// (Settle), and finishes or clears up.
//
// (3.1.1 changed the list first and sealed the files again from memory: one
// that could not be written stayed sealed with the old key, which nothing
// had any more, and the change was reported as done. Sealing the files first
// and the list last lost them to a stop in between on the way to a
// password.)

// atRest guards these files: a change of the way runs from reading them to
// the last one in its place with nothing else reading or writing them. Two
// changes at once, or a daily backup written in between, left files sealed
// with a key that was never the list's.
var atRest sync.Mutex

type restFile struct {
	path  string
	label string // what it is, for a message
	plain []byte
	mod   time.Time
}

// label names a file of this package for a message.
func label(path string) string {
	name := filepath.Base(path)
	if date, ok := strings.CutPrefix(strings.TrimSuffix(name, ".json"), "auto-"); ok {
		return fmt.Sprintf(i18n.T("%s 的自动备份"), date)
	}
	return i18n.T("WebDAV 设置")
}

// beside is where a file's new version waits for its place.
func beside(path string) string { return path + ".tmp" }

// reached is told how far Rekey got (tests stop it there).
var reached = func(step string) {}

// Rekey takes the files to the way next keeps things, and has change put
// the node list on it (store.UseSealing), in the steps described above. A
// failure up to and with change leaves everything as it was and is
// returned. A file that cannot be opened (sealed with an earlier password)
// is left out and stays as it is: it was lost before. One that is there and
// cannot be read is a failure: nothing says it is lost, and a new key would
// make it so. A daily backup keeps its date.
func Rekey(s *store.Store, dataDir string, next *store.Sealing, change func() error) error {
	atRest.Lock()
	defer atRest.Unlock()
	paths := []string{webdavPath(dataDir)}
	for _, b := range List(dataDir) {
		paths = append(paths, filepath.Join(Dir(dataDir), b.Name))
	}
	var files []restFile
	for _, p := range paths {
		// (what an earlier change left beside it comes first: written over, it
		// would be gone while the file itself may not open)
		if err := settle(s, p); err != nil {
			return fmt.Errorf(i18n.T("%s没能按新的方式保存（%s）"), label(p), err)
		}
		info, err := os.Stat(p)
		if err == nil {
			var b []byte
			if b, err = os.ReadFile(p); err == nil {
				if plain, err := s.OpenAtRest(b); err == nil {
					files = append(files, restFile{path: p, label: label(p), plain: plain, mod: info.ModTime()})
				}
				continue
			}
		}
		if !errors.Is(err, os.ErrNotExist) {
			return fmt.Errorf(i18n.T("%s读不出来（%s）"), label(p), err)
		}
	}
	// (what was written beside the files and is not needed after all)
	drop := func(files []restFile) {
		for _, f := range files {
			os.Remove(beside(f.path))
		}
	}
	for i, f := range files {
		if err := stage(f, next); err != nil {
			drop(files[:i])
			return fmt.Errorf(i18n.T("%s没能按新的方式保存（%s）"), f.label, err)
		}
		reached("beside " + filepath.Base(f.path))
	}
	if err := change(); err != nil {
		drop(files)
		return err
	}
	reached("list")
	for _, f := range files {
		// One that cannot take its place now (another program holds the
		// file) waits beside it, is read from there (open), and takes its
		// place when the file is read next (settle): the change is made.
		if os.Rename(beside(f.path), f.path) == nil {
			os.Chtimes(f.path, f.mod, f.mod)
		}
		reached("placed " + filepath.Base(f.path))
	}
	return nil
}

// stage writes f beside itself, sealed the new way, and reads it back.
func stage(f restFile, next *store.Sealing) error {
	sealed, err := next.Seal(f.plain)
	if err != nil {
		return err
	}
	tmp := beside(f.path)
	if err := writeSynced(tmp, sealed); err != nil {
		return err
	}
	back, err := os.ReadFile(tmp)
	if err == nil && !next.Wrote(back) {
		err = errors.New(i18n.T("文件已损坏"))
	}
	if err == nil {
		back, err = next.Open(back)
	}
	if err == nil && !bytes.Equal(back, f.plain) {
		err = errors.New(i18n.T("文件已损坏"))
	}
	if err != nil {
		os.Remove(tmp)
	}
	return err
}

// settle looks at what a change of the way left beside a file, if anything
// (with atRest held). It takes the file's place when it is kept the way the
// list is now and the file is not: the list went over and the file had not
// followed yet. Anything else beside a file is removed: the change was
// given up or never got to the list, or the file was written or deleted
// since. Nothing is left in plain text beside a protected list that way.
// It returns the failure to put a file in its place.
func settle(s *store.Store, path string) error {
	tmp := beside(path)
	waiting, err := os.ReadFile(tmp)
	if err != nil || s.Locked() {
		return nil // nothing there; or no key yet to tell by
	}
	var now []byte
	info, err := os.Stat(path)
	if err == nil {
		now, err = os.ReadFile(path)
	}
	switch {
	case errors.Is(err, os.ErrNotExist):
	case err != nil:
		return nil // the file cannot be looked at now: nothing is decided
	case !s.SealedNow(now) && s.SealedNow(waiting):
		if err := os.Rename(tmp, path); err != nil {
			return err
		}
		os.Chtimes(path, info.ModTime(), info.ModTime())
		return nil
	}
	os.Remove(tmp)
	return nil
}

// open reads a file of this package (with atRest held).
func open(s *store.Store, path string) ([]byte, error) {
	settle(s, path)
	b, err := os.ReadFile(path)
	if err != nil {
		return nil, err
	}
	plain, err := s.OpenAtRest(b)
	if err != nil {
		// its new version still waits beside it (see Rekey)
		if waiting, rerr := os.ReadFile(beside(path)); rerr == nil && s.SealedNow(waiting) {
			return s.OpenAtRest(waiting)
		}
	}
	return plain, err
}

// remove deletes a file of this package, with what waits beside it.
func remove(path string) error {
	err := os.Remove(path)
	if err == nil {
		os.Remove(beside(path))
	}
	return err
}

// Settle finishes or clears up what a change of the way left beside the
// files when it was stopped (see above): at the start, once the list is
// open. Reading a file does it for that file.
func Settle(s *store.Store, dataDir string) {
	atRest.Lock()
	defer atRest.Unlock()
	settle(s, webdavPath(dataDir))
	entries, _ := os.ReadDir(Dir(dataDir))
	for _, e := range entries {
		if name, ok := strings.CutSuffix(e.Name(), ".tmp"); ok && !e.IsDir() && strings.HasPrefix(name, "auto-") && strings.HasSuffix(name, ".json") {
			settle(s, filepath.Join(Dir(dataDir), name))
		}
	}
}

// writeSynced writes a file and has it reach the disk: what is written here
// takes the place of the only copy.
func writeSynced(path string, b []byte) error {
	f, err := os.OpenFile(path, os.O_WRONLY|os.O_CREATE|os.O_TRUNC, 0o600)
	if err != nil {
		return err
	}
	_, err = f.Write(b)
	if err == nil {
		err = f.Sync()
	}
	if cerr := f.Close(); err == nil {
		err = cerr
	}
	if err != nil {
		os.Remove(path)
	}
	return err
}

// LoadState says how the last upload went.
func LoadState(dataDir string) State {
	var st State
	if b, err := os.ReadFile(statePath(dataDir)); err == nil {
		json.Unmarshal(b, &st)
	}
	return st
}

// SaveState records an upload.
func SaveState(dataDir string, st State) {
	b, _ := json.Marshal(st)
	os.WriteFile(statePath(dataDir), b, 0o600)
}

// measured are the fields of a node, and updated those of a group, that
// change by themselves: what tests found (latency, speed, exit, unlock),
// traffic and detected countries; and what an update of a subscription notes
// about itself (when, how each link went, the traffic its server told). A
// new field of that kind belongs here: left out, every test or automatic
// update counts as a change of the data, and "back up after a change"
// uploads a copy each time (3.1.1: the exit lookup and the subscriptions'
// own updates did).
var (
	measured = []string{"latency", "latencyError", "latencyKind", "testedAt", "speed", "speedError", "speedReason", "speedAt",
		"exitIp", "exitCountry", "exitError", "exitAt", "exitFamily",
		"unlock", "unlockAt", "upload", "download", "country", "countryIp", "countrySource", "countryAt"}
	updated = []string{"updatedAt", "usage", "usageAt", "linkState", "updateError", "partial"}
)

// Hash sums what a backup holds, leaving out what changes by itself (test
// results, traffic, detected countries, the notes of subscription updates):
// an upload "after a change" skips a store that only has new test results.
func Hash(s *store.Store) string { return HashWith(s, nil) }

// HashWith is Hash for an app whose backups hold more than the store:
// extra is that part as it goes into the backup (NextBox for Android's own
// preferences), so that a change of it counts as a change too.
func HashWith(s *store.Store, extra []byte) string {
	raw, err := s.ExportData()
	if err != nil {
		return ""
	}
	var d map[string]any
	json.Unmarshal(raw, &d)
	strip := func(list any, keys []string) {
		items, _ := list.([]any)
		for _, it := range items {
			if m, ok := it.(map[string]any); ok {
				for _, k := range keys {
					delete(m, k)
				}
			}
		}
	}
	strip(d["profiles"], measured)
	strip(d["groups"], updated)
	set, _ := json.Marshal(s.Settings())
	b, _ := json.Marshal(d)
	h := sha256.New()
	h.Write(b)
	h.Write(set)
	h.Write(extra)
	return hex.EncodeToString(h.Sum(nil))
}

// AutoDue reports whether the automatic WebDAV backup should upload now,
// given the settings, the last upload and the store's hash; force is true
// for a daily backup (it uploads even without a change).
func AutoDue(c webdav.Config, st State, hash string) (due, force bool) {
	switch c.Auto {
	case webdav.AutoOnChange:
		return hash != st.Hash, false
	case webdav.AutoDaily:
		return time.Unix(st.Last, 0).Format("2006-01-02") != time.Now().Format("2006-01-02"), true
	}
	return false, false
}

// Delete removes a daily backup ("" removes all of them).
func Delete(dataDir, name string) error {
	atRest.Lock()
	defer atRest.Unlock()
	if name == "" {
		for _, b := range List(dataDir) {
			if err := remove(filepath.Join(Dir(dataDir), b.Name)); err != nil {
				return err
			}
		}
		return nil
	}
	if name != filepath.Base(name) || !strings.HasPrefix(name, "auto-") {
		return errors.New(i18n.T("不是有效的备份文件"))
	}
	return remove(filepath.Join(Dir(dataDir), name))
}
