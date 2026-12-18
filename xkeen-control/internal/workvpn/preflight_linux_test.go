package workvpn

import (
	"fmt"
	"os"
	"testing"
)

// Optional target test: use a throwaway NAT chain with no jumps to it.
// Never insert, delete or flush any live router chains.
func TestIsolatedPreflight(t *testing.T) {
	dir := os.Getenv("KEENWG_MANAGED_PREFLIGHT")
	if dir == "" {
		t.Skip("requires explicit router staging directory")
	}
	p, err := loadManaged(dir)
	if err != nil || p == nil || !p.verify() {
		t.Fatal("policy or peer mismatch")
	}
	ls, err := linksFor(p.Profile)
	if err != nil || len(ls) != 1 || ls[0].Name != p.Interface {
		t.Fatal("wrong link")
	}
	tag := fmt.Sprintf("kwcheck%d", os.Getpid())
	s := session{Policy: p, Profile: p.Profile, Links: ls, SetName: tag}
	if err = run(iptables, "-w", "-t", "nat", "-N", tag); err != nil {
		t.Fatal("chain", err)
	}
	defer func() {
		if run(iptables, "-w", "-t", "nat", "-X", tag) != nil {
			t.Error("chain cleanup")
		}
	}()
	if err = run(ipset, "create", tag, "hash:ip", "timeout", "30", "maxelem", "8"); err != nil {
		t.Fatal("lease", err)
	}
	defer func() {
		if run(ipset, "destroy", tag) != nil {
			t.Error("lease cleanup")
		}
	}()
	if err = s.renew(); err != nil {
		t.Fatal("refresh", err)
	}
	testRule := func(op string, rule []string) error {
		return run(iptables, append([]string{"-w", "-t", "nat", op, tag}, rule...)...)
	}
	for _, r := range s.rules() {
		if err = testRule("-I", r); err != nil {
			t.Fatal("insert", err)
		}
		check := testRule("-C", r)
		if err = testRule("-D", r); err != nil {
			t.Fatal("delete", err)
		}
		if check != nil {
			t.Fatal("check", check)
		}
	}
}
