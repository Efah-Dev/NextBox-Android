package nbcore

import (
	"encoding/json"
	"strings"
	"testing"
)

// A pasted node that cannot be used is told with its reason, by Classify
// (which the app asks first) and by ImportText alike; text that holds no node
// at all has no reason to give.
func TestRefusedNodeSaysWhy(t *testing.T) {
	openTemp(t)
	// a sing-box WireGuard endpoint whose private key is none
	bad := `{"type":"wireguard","tag":"wg","address":["10.0.0.2/32"],"private_key":"not-a-key",
"peers":[{"address":"192.0.2.1","port":51820,"public_key":"also-not-a-key","allowed_ips":["0.0.0.0/0"]}]}`
	var c struct {
		Kind string `json:"kind"`
		Why  string `json:"why"`
	}
	if err := json.Unmarshal([]byte(Classify(bad)), &c); err != nil {
		t.Fatal(err)
	}
	if c.Kind != "none" || !strings.Contains(c.Why, "私钥") {
		t.Errorf("classify = %+v, want no nodes and the reason (the private key)", c)
	}
	if _, err := ImportText(bad, 0); err == nil || err.Error() != c.Why {
		t.Errorf("import = %v, want the same reason: %s", err, c.Why)
	}
	c.Why = ""
	json.Unmarshal([]byte(Classify("just some words")), &c)
	if c.Kind != "none" || c.Why != "" {
		t.Errorf("text without nodes: %+v", c)
	}
	// and what can be imported is classified as before
	c.Kind = ""
	json.Unmarshal([]byte(Classify("trojan://p@192.0.2.2:443#b")), &c)
	if c.Kind != "nodes" || c.Why != "" {
		t.Errorf("a node link: %+v", c)
	}
}
