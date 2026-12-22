package nbcore

import "nextbox/internal/errtext"

// ExplainError says what a message of failure means, as JSON
// {"title","detail","retry"}: what failed, and for the faults everybody meets
// (no answer in time, a name that does not resolve, a server that says 403)
// why and what to try. The message of any other fault is kept as it is, in
// title (and detail, when it has a sentence of ours in front).
func ExplainError(message string) string {
	out, _ := marshal(errtext.Explain(message))
	return out
}
