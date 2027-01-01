package nbcore

import (
	"encoding/json"
	"strings"
	"testing"
)

// A backup that cannot be taken whole is not taken at all: what is wrong with
// it is found before its node list goes in. (Once the list went in first, and
// "the settings are damaged" came with the nodes here already replaced.)
func TestImportBackupTakesNothingWhenItFails(t *testing.T) {
	openTemp(t)
	gid, _ := AddGroup("theirs")
	ImportText("ss://YWVzLTEyOC1nY206cGFzcw@192.0.2.1:8388#a\ntrojan://p@192.0.2.2:443#b", gid)
	out, err := ExportBackup(opts(true, true, true, "", false), `{"perAppList":["com.example.app"]}`)
	if err != nil {
		t.Fatal(err)
	}
	// the same backup with one thing wrong in it
	broken := func(change func(doc map[string]json.RawMessage)) string {
		var doc map[string]json.RawMessage
		if err := json.Unmarshal([]byte(out), &doc); err != nil {
			t.Fatal(err)
		}
		change(doc)
		b, _ := json.Marshal(doc)
		return string(b)
	}
	cases := map[string]string{
		"a setting of the wrong kind": broken(func(doc map[string]json.RawMessage) {
			var set map[string]json.RawMessage
			json.Unmarshal(doc["settings"], &set)
			set["testTimeout"] = json.RawMessage(`"soon"`)
			doc["settings"], _ = json.Marshal(set)
		}),
		"settings that are no object": broken(func(doc map[string]json.RawMessage) { doc["settings"] = json.RawMessage(`[1,2]`) }),
		"a node list that is none":    broken(func(doc map[string]json.RawMessage) { doc["profiles"] = json.RawMessage(`"nodes"`) }),
	}
	for name, backup := range cases {
		t.Run(name, func(t *testing.T) {
			s := openTemp(t)
			mine, _ := AddGroup("mine")
			ImportText("trojan://p@192.0.2.9:443#keep-me", mine)
			before, _ := s.ExportData()
			rules := ruleList(s.Settings().Rules)

			res, err := ImportBackup(backup, opts(true, true, true, "", true))
			if err == nil {
				t.Fatalf("the backup was taken: %s", res)
			}
			if !strings.Contains(err.Error(), "没有导入") {
				t.Errorf("the error does not say that nothing was taken: %v", err)
			}
			if strings.Contains(res, "com.example.app") {
				t.Errorf("the Android preferences came back with a failed import: %s", res)
			}
			after, _ := s.ExportData()
			if string(after) != string(before) {
				t.Errorf("the node list changed:\n%s\nwas\n%s", after, before)
			}
			if got := ruleList(s.Settings().Rules); got != rules {
				t.Errorf("the rules changed: %s, were %s", got, rules)
			}
		})
	}

	// with only the node list asked for, settings nobody reads are no obstacle
	s := openTemp(t)
	if _, err := ImportBackup(cases["a setting of the wrong kind"], opts(true, false, false, "", true)); err != nil {
		t.Fatalf("the node list alone: %v", err)
	}
	if n := len(s.Profiles(0)); n != 2 {
		t.Fatalf("%d nodes after importing the list alone, want 2", n)
	}
}
