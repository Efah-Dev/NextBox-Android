package nbtest

import (
	"os"
	"path/filepath"
	"strings"
	"testing"
)

// A source rule-set compiles into a binary one that matches what it lists.
func TestCompileRuleSet(t *testing.T) {
	dir := t.TempDir()
	src, dest := filepath.Join(dir, "a.json"), filepath.Join(dir, "a.srs")
	os.WriteFile(src, []byte(`{"version":3,"rules":[{"domain_suffix":["example.com"]},{"ip_cidr":["10.9.0.0/16"]}]}`), 0o644)
	if err := compileRuleSet(src, dest); err != nil {
		t.Fatal(err)
	}
	for host, want := range map[string]bool{"www.example.com": true, "10.9.1.2": true, "example.org": false} {
		if ok, err := matchRuleSet(dest, host); err != nil || ok != want {
			t.Errorf("%s: %v %v", host, ok, err)
		}
	}
	os.WriteFile(src, []byte(`payload:\n  - DOMAIN-SUFFIX,example.com`), 0o644)
	if compileRuleSet(src, dest) == nil {
		t.Error("a Clash rule provider was accepted")
	}
}

// A binary rule-set reads back as the source it was compiled from.
func TestDecompileRuleSet(t *testing.T) {
	dir := t.TempDir()
	src, dest := filepath.Join(dir, "a.json"), filepath.Join(dir, "a.srs")
	os.WriteFile(src, []byte(`{"version":3,"rules":[{"domain_suffix":["example.com"]},{"ip_cidr":["10.9.0.0/16"]}]}`), 0o644)
	if err := compileRuleSet(src, dest); err != nil {
		t.Fatal(err)
	}
	got, err := decompileRuleSet(dest)
	if err != nil {
		t.Fatal(err)
	}
	for _, want := range []string{`"domain_suffix"`, `example.com`, `10.9.0.0/16`} {
		if !strings.Contains(got, want) {
			t.Errorf("%s is missing in %s", want, got)
		}
	}
	os.WriteFile(dest, []byte("SRS and then nothing a rule-set has"), 0o644)
	if _, err := decompileRuleSet(dest); err == nil {
		t.Error("a file that only begins like a rule-set was read")
	}
}
