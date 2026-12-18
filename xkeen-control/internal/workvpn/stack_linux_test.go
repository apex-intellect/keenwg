package workvpn

import (
	"context"
	"io"
	"net/netip"
	"os"
	"os/exec"
	"path/filepath"
	"testing"
	"time"

	"golang.org/x/net/dns/dnsmessage"
	"golang.org/x/sys/unix"
)

// Two isolated test processes exchange real TCP and DNS packets over the
// datagram descriptor used by script-tun. No host routing or network access.
func TestScriptTunnel(t *testing.T) {
	ctx, cancel := context.WithTimeout(context.Background(), 8*time.Second)
	defer cancel()
	server := netip.MustParseAddr("10.50.0.1")
	client := netip.MustParseAddr("10.50.0.2")
	ready := os.Getenv("KEENWG_TEST_READY")
	switch os.Getenv("KEENWG_TEST_STACK") {
	case "server":
		stack, _, err := tunnelStack(os.NewFile(3, "fd"), server, nil, 1300)
		if err != nil {
			t.Fatal(err)
		}
		ln, err := stack.ListenTCPAddrPort(netip.AddrPortFrom(server, 443))
		if err != nil {
			t.Fatal(err)
		}
		dns, err := stack.ListenUDPAddrPort(netip.AddrPortFrom(server, 53))
		if err != nil {
			t.Fatal(err)
		}
		go func() {
			buf := make([]byte, 1500)
			for {
				n, peer, err := dns.ReadFrom(buf)
				if err != nil {
					return
				}
				var msg dnsmessage.Message
				if msg.Unpack(buf[:n]) != nil || len(msg.Questions) != 1 {
					continue
				}
				q := msg.Questions[0]
				msg.Response = true
				msg.RecursionAvailable = true
				if q.Type == dnsmessage.TypeA && q.Name.String() == "one.example.org." {
					msg.Answers = []dnsmessage.Resource{{Header: dnsmessage.ResourceHeader{Name: q.Name, Type: q.Type, Class: q.Class, TTL: 10}, Body: &dnsmessage.AResource{A: server.As4()}}}
				}
				b, _ := msg.Pack()
				_, _ = dns.WriteTo(b, peer)
			}
		}()
		if err := os.WriteFile(ready, nil, 0600); err != nil {
			t.Fatal(err)
		}
		conn, err := ln.Accept()
		if err != nil {
			t.Fatal(err)
		}
		defer conn.Close()
		if _, err := io.WriteString(conn, "hello"); err != nil {
			t.Fatal(err)
		}
		if _, err := io.ReadFull(conn, make([]byte, 1)); err != nil {
			t.Fatal(err)
		}
		return
	case "client":
		stack, _, err := tunnelStack(os.NewFile(3, "fd"), client, []netip.Addr{server}, 1300)
		if err != nil {
			t.Fatal(err)
		}
		conn, err := stack.DialContext(ctx, "tcp4", "one.example.org:443")
		if err != nil {
			t.Fatal(err)
		}
		defer conn.Close()
		buf := make([]byte, 5)
		if _, err := io.ReadFull(conn, buf); err != nil || string(buf) != "hello" {
			t.Fatal("missing data", err)
		}
		if _, err := conn.Write([]byte{1}); err != nil {
			t.Fatal(err)
		}
		return
	}
	pair, err := unix.Socketpair(unix.AF_UNIX, unix.SOCK_DGRAM, 0)
	if err != nil {
		t.Fatal(err)
	}
	ready = filepath.Join(t.TempDir(), "ready")
	run := func(role string, fd int) *exec.Cmd {
		cmd := exec.CommandContext(ctx, os.Args[0], "-test.run=^TestScriptTunnel$")
		cmd.Env = append(os.Environ(), "KEENWG_TEST_STACK="+role, "KEENWG_TEST_READY="+ready)
		f := os.NewFile(uintptr(fd), "vpnfd")
		t.Cleanup(func() { f.Close() })
		cmd.ExtraFiles = []*os.File{f}
		cmd.Stderr, cmd.Stdout = os.Stderr, os.Stdout
		return cmd
	}
	peer := run("server", pair[0])
	if err := peer.Start(); err != nil {
		t.Fatal(err)
	}
	defer func() {
		if err := peer.Wait(); err != nil {
			t.Error(err)
		}
	}()
	for {
		if _, err := os.Stat(ready); err == nil {
			break
		}
		if ctx.Err() != nil {
			t.Fatal("server unavailable")
		}
		time.Sleep(10 * time.Millisecond)
	}
	if err := run("client", pair[1]).Run(); err != nil {
		cancel()
		t.Fatal(err)
	}
}
