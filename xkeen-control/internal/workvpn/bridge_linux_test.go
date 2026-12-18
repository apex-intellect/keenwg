package workvpn

import (
	"bytes"
	"context"
	"errors"
	"golang.org/x/net/dns/dnsmessage"
	"net"
	"strings"
	"testing"
)

type fakeTunnel struct {
	names  []string
	failed bool
}

func (*fakeTunnel) DialContext(context.Context, string, string) (net.Conn, error) {
	panic("unexpected dial")
}
func (f *fakeTunnel) LookupContextHost(_ context.Context, s string) ([]string, error) {
	f.names = append(f.names, s)
	if f.failed {
		return nil, errors.New("offline")
	}
	return []string{"10.25.0.1"}, nil
}
func TestSplitDNS(t *testing.T) {
	f := &fakeTunnel{}
	r := newRelay(sample(), f)
	local := 0
	r.ordinary = func(_ context.Context, b []byte, network string) ([]byte, error) { local++; return b, nil }
	ask := func(host string, kind dnsmessage.Type) dnsmessage.Message {
		t.Helper()
		q := dnsmessage.Message{Header: dnsmessage.Header{ID: 33}, Questions: []dnsmessage.Question{{Name: dnsmessage.MustNewName(host + "."), Type: kind, Class: dnsmessage.ClassINET}}}
		b, err := q.Pack()
		if err != nil {
			t.Fatal(err)
		}
		var out dnsmessage.Message
		if err := out.Unpack(r.dns(b, "udp4", &net.UDPAddr{IP: net.ParseIP("192.168.1.13")})); err != nil || out.ID != 33 {
			t.Fatal("invalid reply", err)
		}
		return out
	}
	for _, host := range []string{"vpn.example.org", "not-example.org", "example.org"} {
		ask(host, dnsmessage.TypeA)
	}
	if local != 3 || len(f.names) != 0 {
		t.Fatal("wrong DNS scope")
	}
	lookup := func(host string) [4]byte {
		a := ask(host, dnsmessage.TypeA)
		if len(a.Answers) != 1 || !a.Response {
			t.Fatal("missing answer")
		}
		return a.Answers[0].Body.(*dnsmessage.AResource).A
	}
	ip := lookup("one.example.org")
	if ip[0] != 198 || ip[1] != 19 || lookup("ONE.example.org") != ip || lookup("two.example.org") == ip || r.byIP[ip] != "one.example.org" {
		t.Fatal("bad mapping")
	}
	if out := ask("one.example.org", dnsmessage.TypeAAAA); out.RCode != dnsmessage.RCodeSuccess || len(out.Answers) != 0 {
		t.Fatal("IPv6")
	}
	f.failed = true
	if out := ask("one.example.org", dnsmessage.TypeA); out.RCode != dnsmessage.RCodeServerFailure || local != 3 {
		t.Fatal("work query leaked")
	}
	if !r.allow(&net.TCPAddr{IP: net.ParseIP("192.168.1.13")}) || r.allow(&net.UDPAddr{IP: net.ParseIP("192.168.1.14")}) {
		t.Fatal("source filter")
	}
	f.failed = false
	r.profile.Domains = append(r.profile.Domains, "*.second.org")
	r.desktops = []string{"pc.office.local"}
	if lookup("pc.office.local") == lookup("test.second.org") {
		t.Fatal("web and desktop names shared a synthetic destination")
	}
	for _, name := range []string{"office.local", "other.office.local", "sub.pc.office.local", "second.org", "vpn.example.org"} {
		ask(name, dnsmessage.TypeA)
	}
	if local != 8 || r.freshDestination(&net.TCPAddr{IP: net.ParseIP("192.168.1.13")}, "pc.office.local") != "10.25.0.1" {
		t.Fatal("wrong DNS scope or missing RDP grant")
	}
}
func TestNoSecretOnCommandLineAndScopedRules(t *testing.T) {
	p := sample()
	for _, cookie := range []bool{false, true} {
		a := strings.Join(args(p, Request{Cookie: cookie, Secret: "test-secret", User: "test-user"}, "/tmp/example"), " ")
		if strings.Contains(a, "test-secret") || !strings.Contains(a, "--script-tun") || strings.Contains(a, "--cookie-on-stdin") != cookie || strings.Contains(a, "--passwd-on-stdin") == cookie {
			t.Fatal("unsafe args")
		}
	}
	s := session{Profile: p, Links: []link{{"br0", "192.168.1.1"}}, SetName: "testset"}
	if len(s.rules()) != 3 {
		t.Fatal("rule count")
	}
	for _, rule := range s.rules() {
		line := strings.Join(rule, " ")
		if !strings.Contains(line, "-i br0 ") || !strings.Contains(line, "--match-set testset src") || !(strings.Contains(line, "-d 192.168.1.1 ") && strings.Contains(line, "--dport 53 ") || strings.Contains(line, "-d "+pool+" -p tcp ")) {
			t.Fatal(line)
		}
	}
	if out := newRelay(p, &fakeTunnel{}).dns(bytes.Repeat([]byte{0}, 4100), "udp4", nil); out != nil {
		t.Fatal("oversized request")
	}
}
