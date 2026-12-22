package nbtest

import (
	"errors"
	"os"

	"github.com/sagernet/sing-box/common/srs"
	C "github.com/sagernet/sing-box/constant"
	"github.com/sagernet/sing-box/option"
	"github.com/sagernet/sing/common/json"

	nbcore "nextbox/mobile"
)

// A binary rule-set is read back into its source the way `sing-box rule-set
// decompile` does, so that the check of a rule-set address can say what the
// file holds (and refuse one that only begins like a rule-set).
func init() { nbcore.SetRuleSetDecompilerFunc(decompileRuleSet) }

func decompileRuleSet(path string) (string, error) {
	f, err := os.Open(path)
	if err != nil {
		return "", err
	}
	defer f.Close()
	ruleSet, err := srs.Read(f, true)
	if err != nil {
		return "", err
	}
	// rules made from an AdGuard list cannot be written out as source
	if hasAdGuard(ruleSet.Options.Rules) {
		return "", errors.New("unable to decompile binary AdGuard rules to rule-set")
	}
	b, err := json.Marshal(ruleSet)
	if err != nil {
		return "", err
	}
	return string(b), nil
}

func hasAdGuard(rules []option.HeadlessRule) bool {
	for _, rule := range rules {
		switch rule.Type {
		case C.RuleTypeDefault:
			if len(rule.DefaultOptions.AdGuardDomain) > 0 {
				return true
			}
		case C.RuleTypeLogical:
			if hasAdGuard(rule.LogicalOptions.Rules) {
				return true
			}
		}
	}
	return false
}
