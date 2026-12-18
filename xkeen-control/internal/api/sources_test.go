package api

import (
	"errors"
	"github.com/apex-intellect/keenwg/xkeen-control/internal/routerlocal"
	"strings"
	"testing"
)

func TestSourceRules(t *testing.T) {
	const ip = "192.168.1.80"
	const mac = "00:11:22:33:44:55"
	if _, _, ok := sourceList(ip + "/32 # TV\n"); !ok {
		t.Fatal("valid")
	}
	for _, bad := range []string{"192.168.1.0/24", ip + "\n" + ip + "/32", "8.8.8.8", "--foo"} {
		if _, _, ok := sourceList(bad); ok {
			t.Fatal(bad)
		}
	}
	op := sourceChange{MAC: mac, IP: ip}
	d := routerlocal.HomeDevice{IP: ip, ReservedIP: ip, MAC: mac, StaticReservation: true}
	if !reservedFor(op, []routerlocal.HomeDevice{d}) || reservedFor(op, []routerlocal.HomeDevice{d, d}) {
		t.Fatal("reservation")
	}
	d.MAC = "other"
	if reservedFor(op, []routerlocal.HomeDevice{d}) {
		t.Fatal("stale address")
	}
	rules := map[string]string{}
	fail := true
	run := func(a ...string) (string, error) {
		table := a[1]
		switch a[2] {
		case "-S":
			return "-A xkeen -m comment --comment xkeen_rule -j RETURN\n" + rules[table], nil
		case "-I":
			if table == "mangle" && fail {
				return "", errors.New("locked")
			}
			rules[table] = "-A xkeen " + strings.Join(a[5:], " ")
		case "-D":
			rules[table] = ""
		default:
			t.Fatal(a)
		}
		return "", nil
	}
	save := func() bool { return true }
	if commitSource(ip, true, run, save) || rules["nat"] != "" {
		t.Fatal("partial")
	}
	fail = false
	if commitSource(ip, true, run, func() bool { return false }) || rules["mangle"] != "" || rules["nat"] != "" {
		t.Fatal("rollback")
	}
	if !commitSource(ip, true, run, save) || !commitSource(ip, false, run, save) {
		t.Fatal("round trip")
	}
}
