package nbcore

import (
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"sync"
	"testing"
	"time"

	"nextbox/internal/store"
)

type eachSeen struct {
	sync.Mutex
	done map[int64]bool
	at   map[int64]time.Time
}

func (e *eachSeen) Done(id int64, failed bool) {
	e.Lock()
	defer e.Unlock()
	e.done[id], e.at[id] = failed, time.Now()
}

// Several subscriptions updated at once: each is told the moment it ends, so
// one whose server is slow keeps only itself waiting.
func TestUpdateSubscriptionsEach(t *testing.T) {
	if err := Open(t.TempDir()); err != nil {
		t.Fatal(err)
	}
	probe.Lock()
	probe.port, probe.secret = 0, ""
	probe.Unlock()
	slow := make(chan struct{})
	web := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/slow":
			<-slow
			w.WriteHeader(http.StatusBadGateway)
		default:
			io.WriteString(w, "trojan://pw@example.com:443#"+r.URL.Path[1:]+"\n")
		}
	}))
	defer web.Close()
	s, _ := current()
	var ids []int64
	for _, name := range []string{"slow", "a", "b"} {
		g, err := s.AddGroup(store.Group{Name: name, URL: web.URL + "/" + name})
		if err != nil {
			t.Fatal(err)
		}
		ids = append(ids, g.ID)
	}
	seen := &eachSeen{done: map[int64]bool{}, at: map[int64]time.Time{}}
	go func() {
		// the slow one answers only after the two others were told
		for i := 0; i < 200; i++ {
			seen.Lock()
			n := len(seen.done)
			seen.Unlock()
			if n >= 2 {
				break
			}
			time.Sleep(20 * time.Millisecond)
		}
		close(slow)
	}()
	b, _ := json.Marshal(ids)
	res, err := UpdateSubscriptionsEach(string(b), "", seen)
	if err != nil {
		t.Fatal(err)
	}
	var out []subUpdate
	json.Unmarshal([]byte(res), &out)
	if len(out) != 3 || out[0].ID != ids[0] || out[0].Error == "" || out[1].Error != "" || out[2].Error != "" {
		t.Fatalf("results in the order asked, the slow one failed: %s", res)
	}
	if len(seen.done) != 3 || !seen.done[ids[0]] || seen.done[ids[1]] || seen.done[ids[2]] {
		t.Fatalf("each told once: %v", seen.done)
	}
	if !seen.at[ids[1]].Before(seen.at[ids[0]]) || !seen.at[ids[2]].Before(seen.at[ids[0]]) {
		t.Fatal("the two that answered were told before the slow one ended")
	}
	if n := len(s.Profiles(ids[1])); n != 1 {
		t.Fatalf("the nodes of a subscription that answered: %d", n)
	}
}
