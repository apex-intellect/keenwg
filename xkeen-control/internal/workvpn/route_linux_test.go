package workvpn

import (
	"context"
	"encoding/base64"
	"encoding/json"
	"io"
	"net"
	"os"
	"path/filepath"
	"testing"
	"time"

	"golang.org/x/net/dns/dnsmessage"
)

type testConn struct {
	net.Conn
	ip string
}

func (c testConn) RemoteAddr() net.Addr { return &net.TCPAddr{IP: net.ParseIP(c.ip)} }

type pipeTunnel struct {
	*fakeTunnel
	upstream chan net.Conn
}

func (f pipeTunnel) DialContext(ctx context.Context, network, addr string) (net.Conn, error) {
	a, b := net.Pipe()
	f.upstream <- b
	return a, nil
}
func TestLiveRoute(t *testing.T) {
	p := managedExample()
	f := pipeTunnel{&fakeTunnel{}, make(chan net.Conn, 2)}
	r := newRelay(p.Profile, f)
	dir := t.TempDir()
	ln, err := r.routeControl(dir)
	if err != nil {
		t.Fatal(err)
	}
	defer ln.Close()
	host := "git.example.org"
	open := func(ip string) net.Conn {
		t.Helper()
		a, b := net.Pipe()
		t.Cleanup(func() { a.Close(); b.Close() })
		_ = a.SetDeadline(time.Now().Add(2 * time.Second))
		go func() { defer b.Close(); r.forwardClient(testConn{b, ip}, host) }()
		hello := clientHello(t, host)
		if _, err := a.Write(hello); err != nil {
			t.Fatal(err)
		}
		select {
		case u := <-f.upstream:
			t.Cleanup(func() { u.Close() })
			u.SetDeadline(time.Now().Add(3 * time.Second))
			if _, err := io.ReadFull(u, make([]byte, len(hello))); err != nil {
				t.Fatal(err)
			}
		case <-time.After(time.Second):
			t.Fatal("not forwarded")
		}
		return a
	}
	first, second := p.Profile.Devices[0], p.Profile.Devices[1]
	a, b := open(first), open(second)
	checkClosed := func(c net.Conn) {
		t.Helper()
		if _, e := c.Read(make([]byte, 1)); e != io.EOF {
			t.Fatal("expected closed stream", e)
		}
	}
	if err := sendPeers(dir, []string{second}); err != nil {
		t.Fatal(err)
	}
	checkClosed(a)
	if r.allow(testConn{a, first}.RemoteAddr()) || !r.allow(testConn{b, second}.RemoteAddr()) {
		t.Fatal("wrong peer")
	}
	_ = b.SetReadDeadline(time.Now().Add(20 * time.Millisecond))
	if _, e := b.Read(make([]byte, 1)); !os.IsTimeout(e) {
		t.Fatal("other peer disrupted", e)
	}
	_ = b.SetReadDeadline(time.Now().Add(time.Second))
	m := New(t.TempDir())
	m.state.Session = "live"
	m.state.Status = "connected"
	m.route = func(a string) (string, error) { return routeCommand(dir, a) }
	if _, code := m.Do(Request{Action: "pause", Session: "old"}); code != "stale" {
		t.Fatal(code)
	}
	check := func(cmd, want string) {
		t.Helper()
		st, code := m.Do(Request{Action: cmd, Session: "live"})
		if code != "" || st.Route != want || st.Status != "connected" {
			t.Fatal(cmd, st, code)
		}
	}
	check("pause", "paused")
	checkClosed(b)
	check("pause", "paused")
	check("status", "paused")
	if err := sendPeers(dir, []string{first, second}); err != nil {
		t.Fatal(err)
	}
	local := 0
	r.ordinary = func(_ context.Context, b []byte, network string) ([]byte, error) { local++; return b, nil }
	ask := func(host string) dnsmessage.Message {
		q := dnsmessage.Message{Questions: []dnsmessage.Question{{Name: dnsmessage.MustNewName(host + "."), Type: dnsmessage.TypeA, Class: dnsmessage.ClassINET}}}
		data, _ := q.Pack()
		var answer dnsmessage.Message
		if e := answer.Unpack(r.dns(data, "udp4", testConn{a, first}.RemoteAddr())); e != nil {
			t.Fatal(e)
		}
		return answer
	}
	ask("personal.test")
	if ask(host).RCode != dnsmessage.RCodeServerFailure || len(f.names) > 0 || local != 1 {
		t.Fatal("incorrect paused DNS")
	}
	check("resume", "enabled")
	if len(ask(host).Answers) != 1 || len(f.names) != 1 {
		t.Fatal("resume")
	}
	open(first)
	check("pause", "paused")
}

func TestOwnerAccessPersistence(t *testing.T) {
	for _, expand := range []bool{false, true} {
		root := t.TempDir()
		dir := New(root).dir
		if e := os.MkdirAll(dir, 0700); e != nil {
			t.Fatal(e)
		}
		p := managedExample()
		p.AllowPeerGrants = expand
		b, _ := json.Marshal(p)
		if e := os.WriteFile(filepath.Join(dir, "managed.json"), b, 0600); e != nil {
			t.Fatal(e)
		}
		m := New(root)
		m.verifyPeers = func(map[string]string) bool { return true }
		r := Request{Action: "revoke", Revision: m.state.Access.Revision, Address: "10.8.0.2"}
		if _, code := m.Do(r); code != "" {
			t.Fatal(code)
		}
		if _, code := m.Do(r); code != "stale" {
			t.Fatal(code)
		}
		if got := New(root).state.Access; got == nil || len(got.Devices) != 1 || got.Devices[0] != "10.8.0.5" {
			t.Fatal("lost revocation")
		}
		r.Address = "10.8.0.5"
		r.Revision = m.state.Access.Revision
		if _, code := m.Do(r); code != "" || len(New(root).state.Access.Devices) != 0 {
			t.Fatal("last revocation")
		}
		r.Action = "grant"
		r.Revision = m.state.Access.Revision
		if _, code := m.Do(r); code != "" {
			t.Fatal(code)
		}
		r.Address = "10.8.0.7"
		r.PublicKey = base64.StdEncoding.EncodeToString(make([]byte, 32))
		r.Revision = m.state.Access.Revision
		m.verifyPeers = func(map[string]string) bool { return false }
		if _, code := m.Do(r); code != "device" {
			t.Fatal("missing peer accepted")
		}
		m.verifyPeers = func(map[string]string) bool { return true }
		if _, code := m.Do(r); (code == "") != expand {
			t.Fatal("policy expansion", code)
		}
	}
}
