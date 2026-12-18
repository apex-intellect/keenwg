package workvpn

import (
	"os"
	"path/filepath"
	"slices"
	"strings"
	"testing"
)

func sample() Profile {
	return Profile{"Work", "https://vpn.example.org:9443", "anyconnect", []string{"*.example.org"}, []string{"192.168.1.13"}}
}
func TestBoundaries(t *testing.T) {
	p := sample()
	if !p.valid() {
		t.Fatal("valid profile rejected")
	}
	for name, want := range map[string]bool{"a.example.org": true, "A.b.Example.org.": true, "example.org": false, "vpn.example.org": false, "otherexample.org": false, "a.example.org.attacker.net": false} {
		if p.matches(name) != want {
			t.Error(name)
		}
	}
	p.Domains = []string{"example.org"}
	if !p.matches("example.org") || !p.matches("b.example.org") {
		t.Fatal("apex")
	}
	for _, gateway := range []string{"http://vpn.example.org", "https://u:p@vpn.example.org", "https://vpn.example.org:99999", "https://vpn.example.org?token=a", "-v"} {
		bad := sample()
		bad.Server = gateway
		if bad.valid() {
			t.Error(gateway)
		}
	}
	for _, entry := range []string{"*.org", "*", "10.1.1.1", "bad..example.org", "*.example.org"} {
		bad := sample()
		bad.Domains = append(bad.Domains, entry)
		if bad.valid() {
			t.Error(entry)
		}
	}
	for _, ip := range []string{"192.168.1.13", "0.0.0.0/0", "10.0.0.0/8", "127.0.0.1", "::1", "1.1.1.1"} {
		bad := sample()
		bad.Devices = append(bad.Devices, ip)
		if bad.valid() {
			t.Error(ip)
		}
	}
}
func TestProfileLifecycle(t *testing.T) {
	root := t.TempDir()
	m := New(root)
	p := sample()
	r := Request{Action: "save", Profile: p, Secret: "test-secret", User: "test-user"}
	if _, code := m.Do(r); code != "" {
		t.Fatal(code)
	}
	path := filepath.Join(m.dir, "profiles.json")
	b, err := os.ReadFile(path)
	if err != nil || strings.Contains(string(b), "test-") {
		t.Fatal("persistence")
	}
	if fi, e := os.Stat(path); e != nil || fi.Mode().Perm() != 0600 {
		t.Fatal("insecure file")
	}
	m = New(root)
	s, code := m.Do(Request{Action: "status"})
	if code != "" || len(s.Profiles) != 1 || !sameProfile(p, s.Profiles[0]) {
		t.Fatal("reload")
	}
	r.Action = "connect"
	if _, code := m.Do(r); code != "unsupported" {
		t.Fatal(code)
	}
	r.Profile.Server = "https://another.example.org"
	if _, code := m.Do(r); code != "stale" {
		t.Fatal(code)
	}
	r.Secret = "test\nsecret"
	if _, code := m.Do(r); code != "credentials" {
		t.Fatal(code)
	}
	if s, code := m.Do(Request{Action: "delete", Profile: p}); code != "" || len(s.Profiles) != 0 {
		t.Fatal("delete")
	}
}
func TestSupportedProtocols(t *testing.T) {
	got := protocols("OpenConnect 9.12\nSupported protocols: anyconnect (default), nc, gp, pulse, f5, fortinet, array, future, --bad\n")
	if !slices.Equal(got, []string{"anyconnect", "nc", "gp", "pulse", "f5", "fortinet", "array", "future"}) {
		t.Fatal(got)
	}
}
