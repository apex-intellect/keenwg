package workvpn

import (
	"context"
	"encoding/base64"
	"errors"
	"net"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestDelegateRetainsOnlyCurrentGrants(t *testing.T) {
	root := t.TempDir()
	p := managedExample()
	if err := New(root).storePrivate("managed.json", p); err != nil {
		t.Fatal(err)
	}
	m := New(root)
	m.verifySetup = func(managedPolicy) bool { return true }
	if _, code := m.Do(Request{Action: "delegate-owner"}); code != "invalid_request" {
		t.Fatal("remote delegation", code)
	}
	m.state.Active = "Work"
	if m.delegateOwner() != "error busy" {
		t.Fatal("active")
	}
	m.state.Active = ""
	m.done = make(chan struct{})
	close(m.done) // monitor keeps the completed session handle until next login
	if _, code := m.Do(Request{Action: "revoke", Revision: m.state.Access.Revision, Address: "10.8.0.5"}); code != "" {
		t.Fatal(code)
	}
	if msg := m.delegateOwner(); msg != "delegated" {
		t.Fatal(msg)
	}
	if _, code := m.Do(Request{Action: "disconnect", local: true}); code != "managed_policy" {
		t.Fatal("local control still active")
	}
	if _, err := os.Stat(filepath.Join(m.dir, "managed.pre-owner.json")); err != nil {
		t.Fatal(err)
	}
	restored := New(root)
	if restored.lockError || !restored.ownerPolicy || restored.lock.LocalControl || !restored.state.Access.Expand ||
		len(restored.pins) != 1 || restored.pins["10.8.0.2"] != p.PeerHash["10.8.0.2"] {
		t.Fatal("incorrect transfer")
	}
	grant := Request{Action: "grant", Address: "10.8.0.7", Revision: restored.state.Access.Revision, PublicKey: base64.StdEncoding.EncodeToString(make([]byte, 32))}
	restored.verifySetup = func(managedPolicy) bool { return false }
	if _, code := restored.Do(grant); code != "device" {
		t.Fatal("unverified", code)
	}
	restored.verifySetup = func(managedPolicy) bool { return true }
	if _, code := restored.Do(grant); code != "" {
		t.Fatal(code)
	}
	if len(New(root).pins) != 2 {
		t.Fatal("not persisted")
	}
}

type desktopTunnel struct {
	fakeTunnel
	dial string
}

func (f *desktopTunnel) DialContext(_ context.Context, network, address string) (net.Conn, error) {
	f.dial = network + " " + address
	return nil, errors.New("offline")
}

type desktopClient struct {
	net.Conn
	peer string
}

func (c desktopClient) RemoteAddr() net.Addr { return &net.TCPAddr{IP: net.ParseIP(c.peer)} }

func TestDesktopScope(t *testing.T) {
	p := managedExample()
	for _, name := range []string{"pc", "other.test", "example.org", "vpn.example.org", "*.example.org", "10.96.1.1", "pc.example.org."} {
		p.Desktop = name
		if p.valid() {
			t.Fatal("accepted", name)
		}
	}
	p.Desktop = "pc.example.org"
	if !p.valid() {
		t.Fatal("denied")
	}
	s := session{Policy: &p, Profile: p.Profile, Links: []link{{"nwg0", "10.8.0.1"}}, SetName: "lease"}
	count := 0
	for _, rule := range s.rules() {
		line := strings.Join(rule, " ")
		if strings.Contains(line, "3389") {
			count++
			if !strings.Contains(line, "-i nwg0 -m set --match-set lease src") || !strings.Contains(line, "-d 198.19.0.0/16 -p tcp --dport 3389") {
				t.Fatal(line)
			}
		}
	}
	if count != 2 {
		t.Fatal(count)
	}
	f := &desktopTunnel{}
	r := newRelay(p.Profile, f)
	const peer = "10.8.0.2"
	try := func(ip, host string, kind byte, want string) {
		t.Helper()
		a, b := net.Pipe()
		defer a.Close()
		defer b.Close()
		go func() { _, _ = b.Write([]byte{3, 0, 0, 11, 6, kind}) }()
		f.dial = ""
		r.forwardDesktop(desktopClient{a, ip}, host)
		if f.dial != want {
			t.Fatalf("%s %s: unexpected %s", ip, host, f.dial)
		}
	}
	addr := &net.UDPAddr{IP: net.ParseIP(peer)}
	r.noteAnswer(addr, p.Desktop, []string{"10.25.0.1"}, nil)
	try(peer, p.Desktop, 224, "")
	r.desktops = p.desktopNames()
	try(peer, p.Desktop, 224, "tcp4 10.25.0.1:3389")
	try("10.8.0.5", p.Desktop, 224, "")
	try(peer, "other.example.org", 224, "")
	try(peer, p.Desktop, 1, "")
	r.desktops = []string{"pc.office.local", "two.other.test"}
	r.acceptOuterSNI = true
	for _, host := range r.desktops {
		try(peer, host, 224, "")
		r.noteAnswer(addr, host, []string{"10.25.0.1"}, nil)
		try(peer, host, 224, "tcp4 10.25.0.1:3389")
		try("10.8.0.5", host, 224, "")
		if r.echDestination(addr, host) != "" || r.profile.matches(host) {
			t.Fatal("RDP-only name became a web route")
		}
	}
	try(peer, p.Desktop, 224, "")
	try(peer, "sub.pc.office.local", 224, "")
	r.desktops = p.desktopNames()
	r.setDevices(nil)
	r.setDevices(p.Profile.Devices)
	try(peer, p.Desktop, 224, "")
}
