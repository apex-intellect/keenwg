package domainpolicy

import "testing"

func TestGroupChange(t *testing.T) {
	g := GroupChange{Name: "TV", Values: []string{"Example.org", ".dev"}, Effect: "direct", Enabled: true}
	p, err := changeGroup(Policy{SchemaVersion: 1}, &g)
	if err != nil || len(p.Rules) != 2 || p.Rules[1].Kind != "suffix" {
		t.Fatal(p, err)
	}
	if _, err = changeGroup(p, &g); err == nil {
		t.Fatal("duplicate")
	}
	g.Previous = "TV"
	g.Name = "Video"
	g.Enabled = false
	next, err := changeGroup(p, &g)
	if err != nil || next.Rules[0].Enabled || next.Rules[0].Group != "Video" {
		t.Fatal(next, err)
	}
	for _, bad := range []string{"example.org", "..*", ".xx|xx", "https://example.net", ".123"} {
		g.Values = []string{"example.org", bad}
		if _, err = changeGroup(p, &g); err == nil {
			t.Fatal(bad)
		}
	}
	if _, err = applyMutation(p, Mutation{Action: "delete", RuleID: p.Rules[0].ID}); err == nil {
		t.Fatal("partial delete")
	}
	g.Name = "TV"
	g.Delete = true
	if next, err = changeGroup(p, &g); err != nil || len(next.Rules) != 0 {
		t.Fatal(next, err)
	}
}
