package nbcore

import (
	"encoding/json"

	"nextbox/internal/i18n"
	"nextbox/internal/link"
)

// Classify tells what a scanned QR code, the clipboard or a shared text holds
// (see link.Classify, shared with NextBox for Windows), as JSON. When it
// holds something that was read as a node and cannot be used, "why" says what
// is wrong with it: "nothing to import" alone would leave the user guessing
// (a pasted WireGuard node with a key that is none, say). Text that was not
// recognised as anything has no reason to give.
func Classify(text string) string {
	out := struct {
		link.Classified
		Why string `json:"why,omitempty"`
	}{Classified: link.Classify(text)}
	if out.Kind == "none" {
		if _, _, err := link.ParseContent(text); err != nil {
			switch why := err.Error(); why {
			case i18n.T("内容为空"), i18n.T("无法识别的订阅内容"), i18n.T("没有找到可用的节点"):
			default:
				out.Why = why
			}
		}
	}
	b, _ := json.Marshal(out)
	return string(b)
}
