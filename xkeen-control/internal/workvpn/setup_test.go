package workvpn

import (
	"encoding/base64"
	"strings"
	"testing"
)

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
