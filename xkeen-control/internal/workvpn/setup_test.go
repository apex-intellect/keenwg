package workvpn

import (
	"encoding/base64"
	"slices"
	"strings"
	"testing"
)

func TestIndependentWorkRules(t *testing.T) {
	root := t.TempDir()
	m := New(root)
	m.state.Protocols = []string{"anyconnect"}
	m.verifySetup = func(managedPolicy) bool { return true }
	p := sample()
	p.Domains = []string{"*.first.test", "*.second.test"}
	key := base64.StdEncoding.EncodeToString(make([]byte, 32))
	names := []string{"ws.office.local", "another.other.org"}
	req := Request{Action: "configure", Profile: p, Revision: m.state.Setup.Revision, Setup: &SetupRequest{
		Interface: "Wireguard0", DNS: "10.8.0.1", Keys: map[string]string{p.Devices[0]: key},
	}}
	for _, bad := range []string{"", "vpn.example.org", "*.test", "ws.office.local", "192.168.1.1", "pc", "http://pc.test", "work.test:3389"} {
		req.Setup.Desktops = []string{names[0], bad}
		if _, code := m.Do(req); code != "invalid_profile" {
			t.Fatalf("unexpected result for %q: %s", bad, code)
		}
	}
	req.Setup.Desktops = names
	if _, code := m.Do(req); code != "" {
		t.Fatal(code)
	}
	m = New(root)
	m.state.Protocols = []string{"anyconnect"}
	m.verifySetup = func(managedPolicy) bool { return true }
	if m.lockError || !slices.Equal(m.state.Setup.Desktops, names) || !sameProfile(m.state.Profiles[0], p) {
		t.Fatal("rules lost on reload")
	}
	req.Revision, req.Session = m.state.Setup.Revision, m.state.Access.Revision
	req.Setup.Desktops = nil
	if _, code := m.Do(req); code != "stale" {
		t.Fatal("legacy overwrite", code)
	}
	req.Setup.Desktops = []string{}
	if _, code := m.Do(req); code != "" || len(New(root).lock.desktopNames()) != 0 {
		t.Fatal("disable RDP", code)
	}
}

func TestSetupPins(t *testing.T) {
	root := t.TempDir()
	m := New(root)
	m.state.Protocols = []string{"anyconnect"}
	p := sample()
	p.Devices = []string{"10.8.0.2"}
	key := base64.StdEncoding.EncodeToString([]byte(strings.Repeat("x", 32)))
	r := Request{Action: "configure", Profile: p, Revision: m.state.Setup.Revision, Setup: &SetupRequest{
		Interface: "Wireguard0", DNS: "10.8.0.1", Keys: map[string]string{p.Devices[0]: key},
	}}
	m.verifySetup = func(managedPolicy) bool { return false }
	if _, err := m.Do(r); err != "device" {
		t.Fatal("unverified", err)
	}
	m.verifySetup = func(managedPolicy) bool { return true }
	state, err := m.Do(r)
	if err != "" || state.Access == nil || len(state.Access.Devices) != 1 {
		t.Fatal("setup", err)
	}
	if _, err = m.Do(r); err != "stale" {
		t.Fatal("stale", err)
	}
	restored := New(root)
	if restored.lockError || !restored.ownerPolicy || restored.state.Access == nil || restored.lock.LocalControl {
		t.Fatal("reload")
	}
	restored.ownerPolicy = false
	if _, err = restored.Do(r); err != "managed_policy" {
		t.Fatal("protected", err)
	}
}
