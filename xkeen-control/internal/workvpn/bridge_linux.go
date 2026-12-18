package workvpn

import (
	"context"
	"crypto/sha256"
	"encoding/binary"
	"encoding/json"
	"fmt"
	"io"
	"net"
	"net/netip"
	"os"
	"path/filepath"
	"slices"
	"strconv"
	"strings"
	"sync"
	"syscall"
	"time"
	"unsafe"

	"golang.org/x/net/dns/dnsmessage"
	"golang.org/x/sys/unix"
	"golang.zx2c4.com/wireguard/tun/netstack"
)

// Bridge runs only as the script-tun child. No host TUN, system DNS or
// routing table is configured. The child exits with its OpenConnect session.
func Bridge(dir string) error {
	var s session
	b, err := os.ReadFile(filepath.Join(dir, "session.json"))
	if err != nil || json.Unmarshal(b, &s) != nil || !s.Profile.valid() || s.Parent < 2 {
		return fmt.Errorf("invalid session")
	}
	fail := func() error {
		_ = os.WriteFile(filepath.Join(dir, "failed"), nil, 0600)
		return fmt.Errorf("tunnel unavailable")
	}
	stack, stop, e := scriptStack()
	if e != nil {
		return fail()
	}
	proxy := newRelay(s.Profile, stack)
	if s.Policy != nil {
		if !s.Policy.valid() || !sameProfile(s.Profile, s.Policy.Profile) || len(s.Links) != 1 || s.Links[0].Name != s.Policy.Interface {
			return fail()
		}
		proxy.acceptOuterSNI = s.Policy.AcceptOuterSNI
		proxy.desktops = s.Policy.desktopNames()
		if s.Pins == nil {
			return fail()
		}
		proxy.setDevices(addresses(s.Pins))
	}
	control, e := proxy.routeControl(dir)
	if e != nil {
		return fail()
	}
	defer control.Close()
	for _, l := range s.Links {
		if err := proxy.listen(l); err != nil {
			return fail()
		}
	}
	if os.WriteFile(filepath.Join(dir, "ready"), []byte(strconv.Itoa(os.Getpid())), 0600) != nil {
		return fail()
	}
	t := time.NewTicker(time.Second)
	defer t.Stop()
	for {
		select {
		case <-stop:
			return fail()
		case <-t.C:
			if unix.Kill(s.Parent, 0) != nil {
				return fmt.Errorf("parent exited")
			}
			if _, e := os.Stat(filepath.Join(dir, "session.json")); e != nil {
				return e
			}
		}
	}
}

func scriptStack() (*netstack.Net, <-chan struct{}, error) {
	fd, err := strconv.Atoi(os.Getenv("VPNFD"))
	if err != nil || fd < 3 {
		return nil, nil, fmt.Errorf("missing tunnel")
	}
	sock := os.NewFile(uintptr(fd), "vpnfd")
	if sock == nil {
		return nil, nil, fmt.Errorf("no socket")
	}
	ip, e := netip.ParseAddr(os.Getenv("INTERNAL_IP4_ADDRESS"))
	var resolvers []netip.Addr
	for _, str := range strings.Fields(os.Getenv("INTERNAL_IP4_DNS")) {
		if a, err := netip.ParseAddr(str); err == nil && a.Is4() && !a.IsUnspecified() {
			resolvers = append(resolvers, a)
		}
	}
	if e != nil || !ip.Is4() || ip.IsUnspecified() || len(resolvers) == 0 {
		return nil, nil, fmt.Errorf("missing VPN address or DNS")
	}
	mtu, _ := strconv.Atoi(os.Getenv("INTERNAL_IP4_MTU"))
	if mtu < 576 || mtu > 9000 {
		mtu = 1300
	}
	return tunnelStack(sock, ip, resolvers, mtu)
}

func tunnelStack(sock *os.File, ip netip.Addr, resolvers []netip.Addr, mtu int) (*netstack.Net, <-chan struct{}, error) {
	tun, stack, e := netstack.CreateNetTUN([]netip.Addr{ip}, resolvers, mtu)
	if e != nil {
		return nil, nil, e
	}
	stop := make(chan struct{}, 2)
	go func() {
		defer func() { stop <- struct{}{} }()
		buf := make([]byte, 65535)
		sizes := make([]int, 1)
		for {
			if _, e := tun.Read([][]byte{buf}, sizes, 0); e != nil {
				return
			}
			if _, e := sock.Write(buf[:sizes[0]]); e != nil {
				return
			}
		}
	}()
	go func() {
		defer func() { stop <- struct{}{} }()
		buf := make([]byte, 65535)
		for {
			n, e := sock.Read(buf)
			if e != nil || n == 0 {
				return
			}
			if _, e = tun.Write([][]byte{buf[:n]}, 0); e != nil {
				return
			}
		}
	}()
	return stack, stop, nil
}

type tunnel interface {
	DialContext(ctx context.Context, network, address string) (net.Conn, error)
	LookupContextHost(ctx context.Context, host string) ([]string, error)
}
type relay struct {
	desktops       []string
	accessMu       sync.Mutex
	paused         bool
	peers          map[string]*routeGate
	acceptOuterSNI bool
	grants         map[grantKey]dnsGrant
	profile        Profile
	net            tunnel
	mu             sync.Mutex
	byName         map[string][4]byte
	byIP           map[[4]byte]string
	slots          chan struct{}
	dnsSlots       chan struct{}
	ordinary       func(context.Context, []byte, string) ([]byte, error)
}

func newRelay(p Profile, t tunnel) *relay {
	r := &relay{profile: p, net: t, byName: map[string][4]byte{}, byIP: map[[4]byte]string{}, grants: map[grantKey]dnsGrant{},
		slots: make(chan struct{}, 96), dnsSlots: make(chan struct{}, 32), ordinary: localDNS}
	r.setDevices(p.Devices)
	return r
}

func (r *relay) allow(addr net.Addr) bool {
	return r.gate(addr) != nil
}
func (r *relay) gate(addr net.Addr) *routeGate {
	r.accessMu.Lock()
	defer r.accessMu.Unlock()
	if addr == nil {
		return nil
	}
	host, _, e := net.SplitHostPort(addr.String())
	if e != nil {
		return nil
	}
	return r.peers[host]
}
func (r *relay) listen(l link) error {
	// Bind to the local address AND receiving interface, never a wildcard.
	cfg := net.ListenConfig{Control: func(_, _ string, c syscall.RawConn) error {
		var err error
		if e := c.Control(func(fd uintptr) { err = unix.BindToDevice(int(fd), l.Name) }); e != nil {
			return e
		}
		return err
	}}
	packet, e := cfg.ListenPacket(context.Background(), "udp4", net.JoinHostPort(l.Address, dnsPort))
	if e != nil {
		return e
	}
	go func() {
		buf := make([]byte, 4096)
		for {
			n, addr, e := packet.ReadFrom(buf)
			if e != nil {
				return
			}
			if !r.allow(addr) {
				continue
			}
			select {
			case r.dnsSlots <- struct{}{}:
				q := slices.Clone(buf[:n])
				go func() {
					defer func() { <-r.dnsSlots }()
					if a := r.dns(q, "udp4", addr); len(a) > 0 {
						_, _ = packet.WriteTo(a, addr)
					}
				}()
			default:
			}
		}
	}()
	for _, port := range []string{dnsPort, dataPort} {
		slots := r.slots
		if port == dnsPort {
			slots = r.dnsSlots
		}
		ln, e := cfg.Listen(context.Background(), "tcp4", net.JoinHostPort(l.Address, port))
		if e != nil {
			return e
		}
		go func() {
			for {
				conn, e := ln.Accept()
				if e != nil {
					return
				}
				if !r.allow(conn.RemoteAddr()) {
					conn.Close()
					continue
				}
				select {
				case slots <- struct{}{}:
					go func() {
						defer func() { <-slots }()
						defer conn.Close()
						if port == dnsPort {
							r.serveDNS(conn)
						} else {
							r.serveTCP(conn.(*net.TCPConn))
						}
					}()
				default:
					conn.Close()
				}
			}
		}()
	}
	return nil
}
func (r *relay) serveDNS(c net.Conn) {
	_ = c.SetDeadline(time.Now().Add(10 * time.Second))
	var header [2]byte
	if _, e := io.ReadFull(c, header[:]); e != nil {
		return
	}
	n := binary.BigEndian.Uint16(header[:])
	if n > 4096 {
		return
	}
	b := make([]byte, n)
	if _, e := io.ReadFull(c, b); e != nil {
		return
	}
	a := r.dns(b, "tcp4", c.RemoteAddr())
	if len(a) > 0 {
		_, _ = c.Write(binary.BigEndian.AppendUint16(nil, uint16(len(a))))
		_, _ = c.Write(a)
	}
}
func localDNS(ctx context.Context, b []byte, network string) ([]byte, error) {
	var d net.Dialer
	conn, e := d.DialContext(ctx, network, "127.0.0.1:53")
	if e != nil {
		return nil, e
	}
	defer conn.Close()
	deadline, _ := ctx.Deadline()
	_ = conn.SetDeadline(deadline)
	if network == "tcp4" {
		b = append(binary.BigEndian.AppendUint16(nil, uint16(len(b))), b...)
	}
	if _, e = conn.Write(b); e != nil {
		return nil, e
	}
	if network == "tcp4" {
		var hdr [2]byte
		if _, e = io.ReadFull(conn, hdr[:]); e != nil {
			return nil, e
		}
		buf := make([]byte, binary.BigEndian.Uint16(hdr[:]))
		_, e = io.ReadFull(conn, buf)
		return buf, e
	}
	buf := make([]byte, 4096)
	n, e := conn.Read(buf)
	return buf[:n], e
}

// A desktop grants DNS and RDP for that exact host, never web access.
func (r *relay) workName(host string) bool {
	return r.profile.matches(host) || slices.Contains(r.desktops, host)
}

func (r *relay) dns(b []byte, network string, source net.Addr) []byte {
	var req dnsmessage.Message
	if len(b) > 4096 || req.Unpack(b) != nil || req.Response || req.OpCode != 0 || len(req.Questions) != 1 {
		return nil
	}
	q := req.Questions[0]
	host := strings.ToLower(strings.TrimSuffix(q.Name.String(), "."))
	work := r.workName(host)
	parent := context.Background()
	if work {
		gate := r.gate(source)
		if gate == nil {
			return nil
		}
		parent = gate.begin()
		if parent == nil {
			// Do not leak a paused work name to the ordinary resolver.
			answer, _ := (&dnsmessage.Message{Header: dnsmessage.Header{ID: req.ID, Response: true, RCode: dnsmessage.RCodeServerFailure}, Questions: req.Questions}).Pack()
			return answer
		}
		defer gate.active.Done()
	}
	ctx, cancel := context.WithTimeout(parent, 5*time.Second)
	defer cancel()
	resp := dnsmessage.Message{Header: dnsmessage.Header{ID: req.ID, Response: true, RecursionDesired: req.RecursionDesired, RecursionAvailable: true}, Questions: req.Questions}
	if !work {
		if answer, err := r.ordinary(ctx, b, network); err == nil {
			return answer
		}
		resp.RCode = dnsmessage.RCodeServerFailure
	} else if q.Type == dnsmessage.TypeA && q.Class == dnsmessage.ClassINET {
		// Resolve only within the VPN. Never hand a shared corporate IP to
		// clients: unrelated domains pointing at that IP must stay outside.
		ips, e := r.net.LookupContextHost(ctx, host)
		if (r.acceptOuterSNI || slices.Contains(r.desktops, host)) && source != nil && r.allow(source) {
			r.noteAnswer(source, host, ips, e)
		}
		if e != nil || len(ips) == 0 {
			resp.RCode = dnsmessage.RCodeServerFailure
		} else {
			r.mu.Lock()
			ip, ok := r.byName[host]
			if !ok && len(r.byName) < 4096 {
				// Don't renumber every cached answer when connection order changes.
				h := sha256.Sum256([]byte(r.profile.Server + "\x00" + host))
				for n := binary.BigEndian.Uint16(h[:]); ; n++ {
					ip = [4]byte{198, 19, byte(n >> 8), byte(n)}
					if ip[3] != 0 && ip[3] != 255 && r.byIP[ip] == "" {
						break
					}
				}
				r.byName[host] = ip
				r.byIP[ip] = host
				ok = true
			}
			r.mu.Unlock()
			if !ok {
				resp.RCode = dnsmessage.RCodeServerFailure
			} else {
				resp.Answers = []dnsmessage.Resource{{Header: dnsmessage.ResourceHeader{Name: q.Name, Type: dnsmessage.TypeA, Class: dnsmessage.ClassINET, TTL: 10}, Body: &dnsmessage.AResource{A: ip}}}
			}
		}
	}
	a, _ := resp.Pack()
	return a
}
func original(c *net.TCPConn) ([4]byte, uint16, error) {
	var sa unix.RawSockaddrInet4
	raw, e := c.SyscallConn()
	if e != nil {
		return sa.Addr, 0, e
	}
	var errno unix.Errno
	e = raw.Control(func(fd uintptr) {
		size := uint32(unsafe.Sizeof(sa))
		_, _, errno = unix.Syscall6(unix.SYS_GETSOCKOPT, fd, unix.SOL_IP, unix.SO_ORIGINAL_DST, uintptr(unsafe.Pointer(&sa)), uintptr(unsafe.Pointer(&size)), 0)
	})
	if e != nil || errno != 0 || sa.Family != unix.AF_INET {
		return sa.Addr, 0, fmt.Errorf("no destination")
	}
	return sa.Addr, binary.BigEndian.Uint16((*[2]byte)(unsafe.Pointer(&sa.Port))[:]), nil
}
func (r *relay) serveTCP(c *net.TCPConn) {
	ip, port, e := original(c)
	if e != nil || (port != 443 && port != 3389) {
		return
	}
	r.mu.Lock()
	host := r.byIP[ip]
	r.mu.Unlock()
	if host == "" {
		return
	}
	if port == 3389 {
		r.forwardDesktop(c, host)
		return
	}
	r.forwardClient(c, host)
}

// Keep RDP separate from the TLS/SNI path. Require a recent VPN DNS
// answer for this exact peer and host; never accept a client-supplied IP.
func (r *relay) forwardDesktop(c net.Conn, host string) {
	if host == "" || !slices.Contains(r.desktops, host) {
		return
	}
	gate := r.gate(c.RemoteAddr())
	if gate == nil {
		return
	}
	parent := gate.begin()
	if parent == nil {
		return
	}
	defer gate.active.Done()
	defer context.AfterFunc(parent, func() { c.Close() })()
	// TPKT v3 and X.224 Connection Request.
	_ = c.SetReadDeadline(time.Now().Add(8 * time.Second))
	var header [6]byte
	if _, err := io.ReadFull(c, header[:]); err != nil || header[0] != 3 || header[1] != 0 || header[4] < 6 ||
		int(binary.BigEndian.Uint16(header[2:4])) != int(header[4])+5 || header[5] != 0xe0 {
		return
	}
	target := r.freshDestination(c.RemoteAddr(), host)
	if target == "" {
		return
	}
	relayStream(parent, c, net.JoinHostPort(target, "3389"), r.net, 4*time.Hour, header[:])
}

func (r *relay) forwardClient(c net.Conn, host string) {
	gate := r.gate(c.RemoteAddr())
	if gate == nil || !r.profile.matches(host) {
		return
	}
	parent := gate.begin()
	if parent == nil {
		return
	}
	defer gate.active.Done()
	defer context.AfterFunc(parent, func() { c.Close() })()
	prefix, ech := inspectHello(c, host)
	if len(prefix) == 0 {
		return
	}
	target := host
	if ech {
		target = r.echDestination(c.RemoteAddr(), host)
		if target == "" {
			return
		}
	}
	relayTLS(parent, c, target, r.net, 4*time.Hour, prefix)
}

func forwardHTTPS(c net.Conn, host string, stack tunnel, limit time.Duration) {
	prefix := checkedHello(c, host)
	relayTLS(context.Background(), c, host, stack, limit, prefix)
}

func relayTLS(parent context.Context, c net.Conn, host string, stack tunnel, limit time.Duration, prefix []byte) {
	if len(prefix) == 0 {
		return
	}
	relayStream(parent, c, net.JoinHostPort(host, "443"), stack, limit, prefix)
}

func relayStream(parent context.Context, c net.Conn, address string, stack tunnel, limit time.Duration, prefix []byte) {
	ctx, cancel := context.WithTimeout(parent, 12*time.Second)
	defer cancel()
	target, e := stack.DialContext(ctx, "tcp4", address)
	if e != nil {
		return
	}
	defer target.Close()
	defer context.AfterFunc(parent, func() { target.Close() })()
	if parent.Err() != nil {
		return
	}
	deadline := time.Now().Add(limit)
	_ = c.SetDeadline(deadline)
	_ = target.SetDeadline(deadline)
	if _, e := target.Write(prefix); e != nil {
		return
	}
	go func() {
		_, _ = io.Copy(target, c)
		if x, ok := target.(interface{ CloseWrite() error }); ok {
			_ = x.CloseWrite()
		} else {
			target.Close()
		}
	}()
	_, _ = io.Copy(c, target)
}
