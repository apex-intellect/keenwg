package workvpn

import (
	"bytes"
	"encoding/binary"
	"errors"
	"net"
	"testing"
	"time"

	"golang.org/x/net/dns/dnsmessage"
)

// Build a synthetic TLS outer hello with the same extension type Edge
// sends. No traffic samples, browser credentials or real servers involved.
func outerHello(t *testing.T, name string) []byte {
	t.Helper()
	wire := clientHello(t, name)
	pos := 44 + int(wire[43])
	pos += 2 + int(binary.BigEndian.Uint16(wire[pos:]))
	pos += 1 + int(wire[pos])
	ext := []byte{0xfe, 0x0d, 0, 58, 0, 0, 1, 0, 1, 7, 0, 32}
	ext = append(ext, make([]byte, 32)...)
	ext = append(ext, 0, 16)
	ext = append(ext, make([]byte, 16)...)
	for _, p := range []int{3, 7, pos} {
		binary.BigEndian.PutUint16(wire[p:], binary.BigEndian.Uint16(wire[p:])+uint16(len(ext)))
	}
	return append(wire, ext...)
}
func TestOuterHelloNameIsMandatory(t *testing.T) {
	for _, name := range []string{"git.example.org", "notgit.example.org", "git.example.org.invalid", "192.0.2.1"} {
		data := outerHello(t, name)
		a, b := net.Pipe()
		go func() { defer a.Close(); _, _ = a.Write(data) }()
		captured, ech := inspectHello(b, "git.example.org")
		b.Close()
		if name == "git.example.org" {
			if !bytes.Equal(captured, data) || !ech {
				t.Fatalf("outer hello not identified: %v", ech)
			}
		} else if len(captured) != 0 {
			t.Fatal("mismatched name accepted", name)
		}
	}
}

func TestOuterNameNeedsPeerSpecificDNS(t *testing.T) {
	p := managedExample()
	f := &fakeTunnel{}
	r := newRelay(p.Profile, f)
	peer := &net.UDPAddr{IP: net.ParseIP("10.8.0.2")}
	other := &net.TCPAddr{IP: net.ParseIP("10.8.0.5")}
	client := &net.TCPAddr{IP: peer.IP}
	const git = "git.example.org"
	const portal = "x.portal.example.org"
	query := func(name string) {
		t.Helper()
		msg := dnsmessage.Message{Questions: []dnsmessage.Question{{Name: dnsmessage.MustNewName(name + "."), Type: dnsmessage.TypeA, Class: dnsmessage.ClassINET}}}
		b, err := msg.Pack()
		if err != nil {
			t.Fatal(err)
		}
		r.dns(b, "udp4", peer)
	}
	query(git)
	if r.echDestination(client, git) != "" {
		t.Fatal("must default to strict")
	}
	r.acceptOuterSNI = true
	query(git)
	if r.echDestination(client, git) != "10.25.0.1" || r.echDestination(other, git) != "" || r.echDestination(client, portal) != "" {
		t.Fatal("incorrect scope")
	}
	query(portal)
	if r.echDestination(client, portal) != "10.25.0.1" {
		t.Fatal("nested subdomain")
	}
	for _, host := range []string{"example.org", "vpn.example.org", "personal.test", "badexample.org", "git.example.org.invalid"} {
		r.noteAnswer(peer, host, []string{"10.25.0.1"}, nil)
		if r.echDestination(client, host) != "" {
			t.Fatal(host)
		}
	}
	r.grants[grantKey{"10.8.0.2", git}] = dnsGrant{r.grants[grantKey{"10.8.0.2", git}].ip, time.Now().Add(-time.Second)}
	if r.echDestination(client, git) != "" {
		t.Fatal("expired answer")
	}
	r.noteAnswer(peer, portal, nil, errors.New("dns offline"))
	if r.echDestination(client, portal) != "" {
		t.Fatal("stale answer")
	}
}
