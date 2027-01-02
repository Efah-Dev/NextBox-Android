package backups

import (
	"errors"
	"os"
	"path/filepath"
	"runtime"
	"strings"
	"sync"
	"testing"
	"time"

	"nextbox/internal/store"
	"nextbox/internal/webdav"
)

// rekey changes how the node list and what follows it are kept, the way the
// app does (App.SetEncryption). during, when set, runs in the place of the
// list's own change.
func rekey(s *store.Store, dir, mode, password string, during func() error) error {
	next, err := s.NewSealing(mode, password)
	if err != nil {
		return err
	}
	if during == nil {
		during = func() error { return s.UseSealing(next) }
	}
	return Rekey(s, dir, next, during)
}

// tmpFiles are the files left beside the WebDAV settings and the backups.
func tmpFiles(dir string) (left []string) {
	for _, d := range []string{dir, Dir(dir)} {
		entries, _ := os.ReadDir(d)
		for _, e := range entries {
			if strings.HasSuffix(e.Name(), ".tmp") && !e.IsDir() {
				left = append(left, e.Name())
			}
		}
	}
	return left
}

var davConfig = webdav.Config{URL: "https://dav.example.com/dav/", User: "me", Password: "p", Dir: "one", Auto: webdav.AutoOnChange}

// atRestFiles puts the WebDAV settings and two daily backups beside a store
// and returns the backups' paths; today's has a date of three hours ago.
func atRestFiles(t *testing.T, s *store.Store, dir string) (today, earlier string, date time.Time) {
	t.Helper()
	if err := SaveWebDAV(s, dir, davConfig); err != nil {
		t.Fatal(err)
	}
	if err := WriteDaily(s, dir, []byte(`{"app":"NextBox","day":"today"}`)); err != nil {
		t.Fatal(err)
	}
	sealed, err := s.SealAtRest([]byte(`{"app":"NextBox","day":"earlier"}`))
	if err != nil {
		t.Fatal(err)
	}
	earlier = filepath.Join(Dir(dir), "auto-2001-02-03.json")
	os.WriteFile(earlier, sealed, 0o600)
	today = filepath.Join(Dir(dir), TodayName())
	date = time.Now().Add(-3 * time.Hour).Truncate(time.Second)
	os.Chtimes(today, date, date)
	return today, earlier, date
}

// NB-82: a change of the start-up password that some file cannot follow is
// not made at all. Before, the list got the new password first and the
// WebDAV settings and daily backups were sealed again afterwards: one that
// could not be written stayed sealed with the old password, which nothing
// knew any more, and the change was reported as done.
func TestRekeyFailureChangesNothing(t *testing.T) {
	dir := t.TempDir()
	s, _ := storeWithNode(t, dir)
	if err := s.SetEncryption(store.EncryptPassword, "secret1"); err != nil {
		t.Fatal(err)
	}
	today, earlier, date := atRestFiles(t, s, dir)
	files := []string{webdavPath(dir), today, earlier, filepath.Join(dir, "profiles.json")}
	before := map[string]string{}
	for _, f := range files {
		b, _ := os.ReadFile(f)
		before[f] = string(b)
	}
	// everything is as it was: the same bytes on disk, readable with the
	// password there was, and nothing left beside the files
	unchanged := func(what string) {
		t.Helper()
		for f, was := range before {
			if now, _ := os.ReadFile(f); string(now) != was {
				t.Errorf("%s: %s is not as it was", what, filepath.Base(f))
			}
		}
		if s.Encryption() != store.EncryptPassword {
			t.Errorf("%s: the list is kept as %q now", what, s.Encryption())
		}
		if got := WebDAV(s, dir); got != davConfig {
			t.Errorf("%s: the WebDAV settings read %+v", what, got)
		}
		for name, want := range map[string]string{TodayName(): "today", "auto-2001-02-03.json": "earlier"} {
			if b, err := Read(s, dir, name); err != nil || !strings.Contains(string(b), want) {
				t.Errorf("%s: %s reads %q %v", what, name, b, err)
			}
		}
		if info, err := os.Stat(today); err != nil || !info.ModTime().Equal(date) {
			t.Errorf("%s: today's backup lost its date", what)
		}
		re, err := store.Open(dir)
		if err != nil {
			t.Fatal(err)
		}
		if err := re.Unlock("secret1"); err != nil {
			t.Errorf("%s: the password there was no longer opens the list: %v", what, err)
		}
		if left := tmpFiles(dir); len(left) > 0 {
			t.Errorf("%s: left behind: %v", what, left)
		}
	}

	// a file that cannot be written the new way (its place beside is taken)
	block := beside(today)
	os.Mkdir(block, 0o755)
	called := false
	err := rekey(s, dir, store.EncryptPassword, "secret2", func() error { called = true; return nil })
	os.Remove(block)
	if err == nil || called {
		t.Fatalf("a backup could not be written: error %v, the list was changed: %v", err, called)
	}
	if !strings.Contains(err.Error(), time.Now().Format("2006-01-02")+" 的自动备份没能按新的方式保存") {
		t.Errorf("the error does not name the file: %v", err)
	}
	unchanged("a write failure")

	// the list itself cannot be written: the files are still the old ones,
	// and what was written beside them goes
	failed := errors.New("disk full")
	err = rekey(s, dir, store.EncryptNone, "", func() error {
		if left := tmpFiles(dir); len(left) != 3 {
			t.Errorf("beside the files when the list is to change: %v", left)
		}
		if b, _ := os.ReadFile(today); string(b) != before[today] {
			t.Errorf("a file took its place before the list changed")
		}
		return failed
	})
	if !errors.Is(err, failed) {
		t.Fatalf("the list could not be written: %v", err)
	}
	unchanged("the list could not be written")

	// a file that is there and cannot be read (a folder in its place)
	hidden := webdavPath(dir) + ".aside"
	os.Rename(webdavPath(dir), hidden)
	os.Mkdir(webdavPath(dir), 0o755)
	err = rekey(s, dir, store.EncryptPassword, "secret2", func() error { called = true; return nil })
	os.Remove(webdavPath(dir))
	os.Rename(hidden, webdavPath(dir))
	if err == nil || called || !strings.Contains(err.Error(), "WebDAV 设置读不出来") {
		t.Fatalf("a file could not be read: error %v, the list was changed: %v", err, called)
	}
	unchanged("an unreadable file")

	// and the change itself, once nothing is in its way
	if err := rekey(s, dir, store.EncryptPassword, "secret2", nil); err != nil {
		t.Fatal(err)
	}
	if got := WebDAV(s, dir); got != davConfig {
		t.Errorf("after the change: the WebDAV settings read %+v", got)
	}
	for _, name := range []string{TodayName(), "auto-2001-02-03.json"} {
		if _, err := Read(s, dir, name); err != nil {
			t.Errorf("after the change: %s: %v", name, err)
		}
	}
	re, _ := store.Open(dir)
	if re.Unlock("secret1") == nil || re.Unlock("secret2") != nil {
		t.Errorf("after the change the list does not open with the new password alone")
	}
	if got := WebDAV(re, dir); got != davConfig {
		t.Errorf("after a restart with the new password: %+v", got)
	}
	if left := tmpFiles(dir); len(left) > 0 {
		t.Errorf("after the change: left behind: %v", left)
	}
}

type stop struct{} // what the tests end a change with, in the middle

// NB-82: a change of the way the list is kept can be stopped after any of
// its steps (a crash, a power cut) and, at the next start, the list, the
// WebDAV settings and every daily backup open with whatever key the list
// ended on; nothing is left beside the files, in plain text or otherwise.
// With the files sealed first and the list last, a stop in between on the
// way to a password left them sealed with a key that was never the list's.
func TestRekeySurvivesAStopAnywhere(t *testing.T) {
	type way struct{ mode, password string }
	none, windows := way{store.EncryptNone, ""}, way{store.EncryptWindows, ""}
	directions := [][2]way{
		{none, {store.EncryptPassword, "secret2"}},
		{{store.EncryptPassword, "secret1"}, {store.EncryptPassword, "secret2"}},
		{{store.EncryptPassword, "secret1"}, none},
	}
	if runtime.GOOS == "windows" {
		directions = append(directions, [2]way{windows, {store.EncryptPassword, "secret2"}}, [2]way{{store.EncryptPassword, "secret1"}, windows}, [2]way{none, windows}, [2]way{windows, none})
	}
	today, earlier := TodayName(), "auto-2001-02-03.json"
	// (the files in the order they are taken: the settings, the backups newest first)
	steps := []string{
		"beside webdav.json", "beside " + today, "beside " + earlier,
		"before the list", "list",
		"placed webdav.json", "placed " + today, "placed " + earlier,
	}
	old := reached
	defer func() { reached = old }()
	for _, d := range directions {
		from, to := d[0], d[1]
		for i, cut := range steps {
			what := wayName(from.mode) + " to " + wayName(to.mode) + ", stopped at \"" + cut + "\""
			dir := t.TempDir()
			s, _ := storeWithNode(t, dir)
			if from.mode != store.EncryptNone {
				if err := s.SetEncryption(from.mode, from.password); err != nil {
					t.Fatal(err)
				}
			}
			_, _, date := atRestFiles(t, s, dir)

			seen := false
			reached = func(step string) {
				if step == cut {
					seen = true
					panic(stop{})
				}
			}
			func() {
				defer func() {
					if r := recover(); r != nil {
						if _, ours := r.(stop); !ours {
							panic(r)
						}
					}
				}()
				next, err := s.NewSealing(to.mode, to.password)
				if err != nil {
					t.Fatal(err)
				}
				err = Rekey(s, dir, next, func() error {
					reached("before the list")
					return s.UseSealing(next)
				})
				t.Errorf("%s: the change went through to the end (%v)", what, err)
			}()
			if !seen {
				t.Fatalf("%s: the step was never reached", what)
			}

			// NextBox starts again
			re, err := store.Open(dir)
			if err != nil {
				t.Fatalf("%s: %v", what, err)
			}
			want := from // the list had not changed yet
			if i >= 4 {
				want = to
			}
			if re.Locked() {
				if err := re.Unlock(want.password); err != nil {
					t.Fatalf("%s: the list does not open with the password it should be on (%q): %v", what, want.password, err)
				}
			}
			if re.Encryption() != want.mode {
				t.Fatalf("%s: the list is kept as %q, expected %q", what, re.Encryption(), want.mode)
			}
			// reading is enough to find each file...
			if got := WebDAV(re, dir); got != davConfig {
				t.Errorf("%s: the WebDAV settings read %+v", what, got)
			}
			for name, day := range map[string]string{today: "today", earlier: "earlier"} {
				if b, err := Read(re, dir, name); err != nil || !strings.Contains(string(b), day) {
					t.Errorf("%s: %s reads %q %v", what, name, b, err)
				}
			}
			// ...and the start clears up the rest
			Settle(re, dir)
			if left := tmpFiles(dir); len(left) > 0 {
				t.Errorf("%s: left beside the files: %v", what, left)
			}
			for _, f := range []string{webdavPath(dir), filepath.Join(Dir(dir), today), filepath.Join(Dir(dir), earlier)} {
				b, _ := os.ReadFile(f)
				if !re.SealedNow(b) {
					t.Errorf("%s: %s is not kept the way the list is", what, filepath.Base(f))
				}
			}
			if info, err := os.Stat(filepath.Join(Dir(dir), today)); err != nil || !info.ModTime().Equal(date) {
				t.Errorf("%s: today's backup lost its date", what)
			}
			if len(List(dir)) != 2 {
				t.Errorf("%s: backups listed: %+v", what, List(dir))
			}
		}
	}
}

// What a stopped change leaves beside the files is cleared at the start
// also when nothing reads them, and never while the list is still locked
// (there is no key yet to tell by). Beside a file that was deleted it goes
// too.
func TestSettleAtTheStart(t *testing.T) {
	old := reached
	defer func() { reached = old }()
	dir := t.TempDir()
	s, _ := storeWithNode(t, dir)
	if err := s.SetEncryption(store.EncryptPassword, "secret1"); err != nil {
		t.Fatal(err)
	}
	today, earlier, _ := atRestFiles(t, s, dir)
	// on the way to no password, stopped before the list changed: the files
	// are beside the protected list in plain text
	reached = func(step string) {
		if step == "beside "+filepath.Base(earlier) {
			panic(stop{})
		}
	}
	func() {
		defer func() { recover() }()
		rekey(s, dir, store.EncryptNone, "", nil)
	}()
	reached = old
	if left := tmpFiles(dir); len(left) != 3 {
		t.Fatalf("the stopped change left %v", left)
	}
	if b, _ := os.ReadFile(beside(webdavPath(dir))); !strings.Contains(string(b), davConfig.URL) {
		t.Fatalf("the settings beside the file are not in plain text: %q", b)
	}
	os.Remove(earlier) // (deleted by hand meanwhile)

	re, _ := store.Open(dir)
	Settle(re, dir)
	if left := tmpFiles(dir); len(left) != 3 {
		t.Errorf("cleared while the list was locked: %v left", left)
	}
	if err := re.Unlock("secret1"); err != nil {
		t.Fatal(err)
	}
	Settle(re, dir)
	if left := tmpFiles(dir); len(left) > 0 {
		t.Errorf("left after the start: %v", left)
	}
	if got := WebDAV(re, dir); got != davConfig {
		t.Errorf("the WebDAV settings read %+v", got)
	}
	if _, err := Read(re, dir, filepath.Base(today)); err != nil {
		t.Errorf("today's backup: %v", err)
	}
	if _, err := os.Stat(earlier); err == nil {
		t.Errorf("the deleted backup came back")
	}
}

// NB-82: one change at a time, and nothing written in between. Two changes
// at once (保存密码 pressed twice) left files sealed with the first one's key
// while the list ended on the second's, and both reported success; a daily
// backup written between reading the files and changing the list was sealed
// with the old key.
func TestRekeyOneAtATime(t *testing.T) {
	dir := t.TempDir()
	s, _ := storeWithNode(t, dir)
	if err := s.SetEncryption(store.EncryptPassword, "secret1"); err != nil {
		t.Fatal(err)
	}
	atRestFiles(t, s, dir)
	for i := 0; i < 5; i++ {
		b, _ := s.SealAtRest([]byte(`{"app":"NextBox"}`))
		os.WriteFile(filepath.Join(Dir(dir), "auto-2001-03-0"+string(rune('1'+i))+".json"), b, 0o600)
	}
	for round := 0; round < 6; round++ {
		password := "secret" + string(rune('2'+round))
		var wg sync.WaitGroup
		errs := make([]error, 2)
		for i := range errs {
			wg.Add(1)
			go func() {
				defer wg.Done()
				errs[i] = rekey(s, dir, store.EncryptPassword, password, nil)
			}()
		}
		wg.Add(1)
		go func() {
			defer wg.Done()
			for n := 0; n < 20; n++ {
				if err := WriteDaily(s, dir, []byte(`{"app":"NextBox","day":"today"}`)); err != nil {
					t.Error(err)
				}
				if err := SaveWebDAV(s, dir, davConfig); err != nil {
					t.Error(err)
				}
				WebDAV(s, dir)
			}
		}()
		wg.Wait()
		for _, err := range errs {
			if err != nil {
				t.Fatalf("round %d: %v", round, err)
			}
		}
		re, err := store.Open(dir)
		if err != nil {
			t.Fatal(err)
		}
		if err := re.Unlock(password); err != nil {
			t.Fatalf("round %d: the list does not open with the new password: %v", round, err)
		}
		if got := WebDAV(re, dir); got != davConfig {
			t.Errorf("round %d: the WebDAV settings read %+v", round, got)
		}
		list := List(dir)
		if len(list) != 7 {
			t.Errorf("round %d: %d backups", round, len(list))
		}
		for _, b := range list {
			if _, err := Read(re, dir, b.Name); err != nil {
				t.Errorf("round %d: %s: %v", round, b.Name, err)
			}
		}
		if left := tmpFiles(dir); len(left) > 0 {
			t.Errorf("round %d: left behind: %v", round, left)
		}
	}
}

func wayName(mode string) string {
	if mode == store.EncryptNone {
		return "none"
	}
	return mode
}
