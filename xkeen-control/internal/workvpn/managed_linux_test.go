package workvpn

import (
	"crypto/sha256"
	"encoding/json"
	"fmt"
	"net"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func managedExample() managedPolicy {
	p := sample()
	p.Devices = []string{"10.8.0.2", "10.8.0.5"}
	return managedPolicy{Profile: p, Interface: "nwg0", RouterDNS: "192.168.1.1", LocalControl: true, PeerHash: map[string]string{
		"10.8.0.2": fmt.Sprintf("%x", sha256.Sum256([]byte("key1\n"))),
		"10.8.0.5": fmt.Sprintf("%x", sha256.Sum256([]byte("key2\n"))),
	}}
}
func TestManagedIsolation(t *testing.T) {
	p := managedExample()
	good := "key1\t10.8.0.2/32\nkey2\t10.8.0.5/32\nkey3\t10.8.0.4/32\n"
	if !p.valid() || !p.matchesPeer([]byte(good)) {
		t.Fatal("pins")
	}
	for _, substitution := range []string{"key3\t10.8.0.5/32", "key2\t10.8.0.5/24", "key2\t10.8.0.3/32", ""} {
		if p.matchesPeer([]byte(strings.ReplaceAll(good, "key2\t10.8.0.5/32", substitution))) {
			t.Error("wrong peer accepted")
		}
	}
	s := session{Profile: p.Profile, Policy: &p, SetName: "lease", Links: []link{{"nwg0", "10.8.0.1"}}}
	if len(s.rules()) != 10 {
		t.Fatal("unexpected rules")
	}
	for _, r := range s.rules() {
		line := strings.Join(r, " ")
		if !strings.Contains(line, "-i nwg0 ") || !strings.Contains(line, "--match-set lease src") ||
			!(strings.Contains(line, "-s 10.8.0.2/32 ") || strings.Contains(line, "-s 10.8.0.5/32 ")) ||
			!(strings.Contains(line, "-d 198.19.0.0/16 -p tcp --dport 443 ") || ((strings.Contains(line, "-d 192.168.1.1 ") || strings.Contains(line, "-d 10.8.0.1 ")) && strings.Contains(line, "--dport 53 "))) {
			t.Fatal(line)
		}
	}
	for _, domain := range []string{"example.org", "*.unrelated.test", "*", "*.org"} {
		p.Profile.Domains = []string{domain}
		if p.valid() {
			t.Fatal(domain)
		}
	}
}
func TestManagedFileAndControl(t *testing.T) {
	root := t.TempDir()
	dir := New(root).dir
	if err := os.MkdirAll(dir, 0700); err != nil {
		t.Fatal(err)
	}
	p := managedExample()
	b, _ := json.Marshal(p)
	path := filepath.Join(dir, "managed.json")
	if err := os.WriteFile(path, b, 0600); err != nil {
		t.Fatal(err)
	}
	m := New(root)
	defer m.Close()
	state, code := m.Do(Request{Action: "status"})
	if code != "" || !state.Managed || len(state.Profiles) != 1 {
		t.Fatal(state, code)
	}
	encoded, _ := json.Marshal(state)
	if strings.Contains(string(encoded), "peer_sha256") {
		t.Fatal("private details")
	}
	for _, action := range []string{"save", "delete"} {
		if _, c := m.Do(Request{Action: action, Profile: p.Profile}); c != "managed_policy" {
			t.Error(action)
		}
	}
	fake := p.Profile
	fake.Domains = []string{"*.other.example.org"}
	if _, c := m.Do(Request{Action: "connect", Profile: fake, Secret: "not-real", Cookie: true}); c != "stale" {
		t.Error("forged connect")
	}
	for _, cmd := range []string{"status", "cookie fake", "disconnect"} {
		a, b := net.Pipe()
		go m.handleLocal(a)
		fmt.Fprintln(b, cmd)
		var reply [100]byte
		n, err := b.Read(reply[:])
		b.Close()
		if err != nil || n == 0 || strings.Contains(string(reply[:n]), "fake") {
			t.Fatal("control reply")
		}
	}
	if os.Chmod(path, 0644) != nil {
		t.Fatal("chmod")
	}
	if _, code := New(root).Do(Request{Action: "status"}); code != "managed_policy" {
		t.Fatal("policy fallback")
	}
}
