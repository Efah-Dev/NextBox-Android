package nbcore

import (
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"sync/atomic"
	"testing"

	"nextbox/internal/ruleset"
)

// The built-in ad list comes with the app and only stands in: with no file
// it is taken from inside the app (no network needed), and after connecting
// the real list is downloaded in its place. What is downloaded is looked at:
// a page instead of a rule-set leaves the file that is there alone.
func TestAdListStandsInUntilDownloaded(t *testing.T) {
	const ads = "geosite-category-ads-all"
	if !ruleset.Has(ads) || !ruleset.StandIn(ads) {
		t.Skip("the ad list is not bundled")
	}
	s := openTemp(t)
	fresh := []byte("SRS\x03a newer list")
	var page atomic.Bool
	var asked atomic.Int32
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		asked.Add(1)
		if page.Load() {
			w.Write([]byte("<html>please log in</html>"))
			return
		}
		w.Write(fresh)
	}))
	defer srv.Close()
	set := s.Settings()
	set.BlockAds, set.RouteMode = true, "global"
	if err := s.SaveSettings(set); err != nil {
		t.Fatal(err)
	}
	dir := t.TempDir()
	dest := filepath.Join(dir, ads+".srs")

	// before connecting, with the local mirror: the copy from inside the app
	if err := fetchRuleSets(dir, phoneSettings(s.Settings()), []string{ads}, ""); err != nil {
		t.Fatal(err)
	}
	if !ruleset.IsBundledCopy(ads, dest) {
		t.Fatal("the bundled ad list was not installed")
	}
	if asked.Load() != 0 {
		t.Fatal("something was downloaded")
	}

	// after connecting: a page comes instead of the list, and the copy stays
	set = s.Settings()
	set.RuleSetMirror = srv.URL + "/{kind}/{name}.srs"
	if err := s.SaveSettings(set); err != nil {
		t.Fatal(err)
	}
	page.Store(true)
	if _, err := RefreshRuleSets(dir, ""); err == nil {
		t.Error("a page was taken for a rule-set")
	}
	if asked.Load() != 1 || !ruleset.IsBundledCopy(ads, dest) {
		t.Fatalf("after a page: %d downloads, bundled copy still there: %v", asked.Load(), ruleset.IsBundledCopy(ads, dest))
	}

	// the list itself: it takes the copy's place
	page.Store(false)
	if _, err := RefreshRuleSets(dir, ""); err != nil {
		t.Fatal(err)
	}
	if got, _ := os.ReadFile(dest); string(got) != string(fresh) {
		t.Fatalf("the downloaded list is not in place: %q", got)
	}
	// and is not asked for again: it is no stand-in any more
	n := asked.Load()
	if _, err := RefreshRuleSets(dir, ""); err != nil {
		t.Fatal(err)
	}
	if asked.Load() != n {
		t.Error("the list was downloaded again though it is not the bundled copy")
	}
}
