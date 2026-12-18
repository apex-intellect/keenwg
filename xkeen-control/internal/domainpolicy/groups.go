package domainpolicy

import (
	"regexp"
	"strings"
	"unicode"
	"unicode/utf8"
)

type GroupChange struct {
	Name     string   `json:"name"`
	Previous string   `json:"previous"`
	Values   []string `json:"values"`
	Effect   string   `json:"effect"`
	Enabled  bool     `json:"enabled"`
	Delete   bool     `json:"delete"`
}

var zonePattern = regexp.MustCompile(`^([a-z]{2,63}|xn--[a-z0-9-]{1,58}[a-z0-9])$`)

func validGroup(name string) bool {
	return name != "" && name == strings.TrimSpace(name) && utf8.RuneCountInString(name) <= 48 && strings.IndexFunc(name, unicode.IsControl) < 0
}

// Replace all members in one versioned transaction, retaining the group's priority.
func changeGroup(policy Policy, g *GroupChange) (Policy, error) {
	if g == nil || !validGroup(g.Name) || len(g.Values) > 64 || (!g.Delete && len(g.Values) == 0) || (g.Delete && (g.Previous == "" || g.Previous != g.Name)) {
		return Policy{}, ErrInvalidPolicy
	}
	members := []Rule{}
	if !g.Delete {
		for _, value := range g.Values {
			kind := "domain"
			if strings.HasPrefix(value, ".") {
				kind = "suffix"
			}
			r, err := CanonicalizeRule(Rule{Group: g.Name, Kind: kind, Value: value, Effect: g.Effect, Enabled: g.Enabled})
			if err != nil {
				return Policy{}, err
			}
			members = append(members, r)
		}
	}
	found := false
	out := Policy{SchemaVersion: 1, Rules: []Rule{}}
	for _, r := range policy.Rules {
		if g.Previous != "" && r.Group == g.Previous {
			if r.Protected {
				return Policy{}, ErrInvalidPolicy
			}
			if !found {
				out.Rules = append(out.Rules, members...)
			}
			found = true
			continue
		}
		if strings.EqualFold(r.Group, g.Name) {
			return Policy{}, ErrInvalidPolicy
		}
		out.Rules = append(out.Rules, r)
	}
	if g.Previous != "" && !found {
		return Policy{}, ErrInvalidPolicy
	}
	if !found {
		out.Rules = append(out.Rules, members...)
	}
	return out, ValidatePolicy(out)
}
