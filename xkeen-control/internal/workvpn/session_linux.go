package workvpn

import (
	"context"
	"crypto/rand"
	"encoding/json"
	"fmt"
	"net"
	"net/netip"
	"os"
	"os/exec"
	"path/filepath"
	"regexp"
	"strconv"
	"strings"
	"syscall"
	"time"
)

// No server supplied scripts or default-route/DNS settings reach the host.
// All data-plane state is confined to the script-tun child and a leased set.
const (
	ipset    = "/opt/sbin/ipset"
	iptables = "/opt/sbin/iptables"
	dnsPort  = "10535"
	dataPort = "10536"
	pool     = "198.19.0.0/16"
)

type link struct{ Name, Address string }
type session struct {
	Pins    map[string]string
	Policy  *managedPolicy
	Profile Profile
	Links   []link
	Parent  int
	SetName string
}

var deviceName = regexp.MustCompile("^(br[0-9]+|nwg[0-9]+)$")

func linksFor(p Profile) ([]link, error) {
	ifs, err := net.Interfaces()
	if err != nil {
		return nil, err
	}
	var links []link
	for _, s := range p.Devices {
		ip := netip.MustParseAddr(s)
		found := false
		for _, i := range ifs {
			if !deviceName.MatchString(i.Name) || i.Flags&net.FlagUp == 0 {
				continue
			}
			addrs, _ := i.Addrs()
			for _, a := range addrs {
				n, e := netip.ParsePrefix(a.String())
				if e != nil || !n.Contains(ip) || n.Addr() == ip || ip == n.Masked().Addr() {
					continue
				}
				if found {
					return nil, fmt.Errorf("ambiguous device")
				}
				found = true
				l := link{i.Name, n.Addr().String()}
				duplicate := false
				for _, old := range links {
					if old == l {
						duplicate = true
					}
				}
				if !duplicate {
					links = append(links, l)
				}
			}
		}
		if !found {
			return nil, fmt.Errorf("device not on LAN or WireGuard")
		}
	}
	return links, nil
}
func run(bin string, args ...string) error {
	ctx, cancel := context.WithTimeout(context.Background(), 3*time.Second)
	defer cancel()
	return exec.CommandContext(ctx, bin, args...).Run()
}
func (s session) rules() [][]string {
	var result [][]string
	for _, l := range s.Links {
		// Restrict both the source interface and the leased IP. No WAN binding.
		base := []string{"-i", l.Name, "-m", "set", "--match-set", s.SetName, "src", "-m", "comment", "--comment", "keenwg-openconnect"}
		destinations := []string{l.Address}
		sources := []string{""}
		if s.Policy != nil {
			if !s.Policy.AllowPeerGrants {
				sources = s.Policy.Profile.Devices
			}
			if l.Address != s.Policy.RouterDNS {
				destinations = append(destinations, s.Policy.RouterDNS)
			}
		}
		for _, addr := range sources {
			src := append([]string{}, base...)
			if addr != "" {
				src = append(src, "-s", addr+"/32")
			}
			add := func(dst, protocol, port, to string) {
				result = append(result, append(append([]string{}, src...), "-d", dst, "-p", protocol, "--dport", port, "-j", "REDIRECT", "--to-ports", to))
			}
			add(pool, "tcp", "443", dataPort)
			if s.Policy != nil && (s.Policy.Desktop != "" || len(s.Policy.Desktops) > 0) {
				add(pool, "tcp", "3389", dataPort)
			}
			for _, dnsAddress := range destinations {
				add(dnsAddress, "tcp", "53", dnsPort)
				add(dnsAddress, "udp", "53", dnsPort)
			}
		}
	}
	return result
}
func rule(op string, args []string) error {
	prefix := []string{"-w", "-t", "nat", op, "PREROUTING"}
	if op == "-I" {
		prefix = append(prefix, "1")
	}
	return run(iptables, append(prefix, args...)...)
}
func (s session) activate() error {
	if err := run(ipset, "create", s.SetName, "hash:ip", "timeout", "30", "maxelem", "8"); err != nil {
		return err
	}
	for _, r := range s.rules() {
		if err := rule("-I", r); err != nil {
			s.cleanup()
			return err
		}
	}
	if err := s.renew(); err != nil {
		s.cleanup()
		return err
	}
	return nil
}
func (s session) renew() error {
	devices := s.Profile.Devices
	if s.Policy != nil {
		p := *s.Policy
		if s.Pins != nil {
			p.PeerHash = s.Pins
			devices = addresses(s.Pins)
		}
		if len(devices) > 0 && !p.verify() {
			return fmt.Errorf("wireguard peer or policy changed")
		}
	}
	for _, ip := range devices {
		if e := run(ipset, "add", s.SetName, ip, "timeout", "30", "-exist"); e != nil {
			return e
		}
	}
	return nil
}
func (s session) cleanup() {
	_ = run(ipset, "flush", s.SetName)
	for _, r := range s.rules() {
		_ = rule("-D", r)
	}
	_ = run(ipset, "destroy", s.SetName)
}
func args(p Profile, r Request, dir string) []string {
	a := []string{"--protocol=" + p.Protocol, "--non-inter", "--no-proxy", "--cafile=/opt/etc/ssl/certs/ca-certificates.crt", "--disable-ipv6", "--reconnect-timeout=300", "--script-tun", "--script=exec /proc/" + strconv.Itoa(os.Getpid()) + "/exe --workvpn-bridge " + dir}
	if r.Cookie {
		a = append(a, "--cookie-on-stdin")
	} else {
		a = append(a, "--user="+r.User, "--passwd-on-stdin")
	}
	return append(a, p.Server)
}
func (m *Manager) start(p Profile, r Request) string {
	ls, e := linksFor(p)
	if e != nil || (m.lock != nil && (len(ls) != 1 || ls[0].Name != m.lock.Interface || !m.verifyPeers(m.pins))) {
		return "device"
	}
	for _, bin := range []string{ipset, iptables} {
		if _, e := os.Stat(bin); e != nil {
			return "requirements"
		}
	}
	dir, e := os.MkdirTemp("/tmp", "keenwg-oc-")
	if e != nil {
		return "storage"
	}
	s := session{Profile: p, Links: ls, Parent: os.Getpid(), SetName: filepath.Base(dir), Policy: m.lock, Pins: m.pins}
	b, _ := json.Marshal(s)
	if os.WriteFile(filepath.Join(dir, "session.json"), b, 0600) != nil {
		os.Remove(dir)
		return "storage"
	}
	ctx, cancel := context.WithCancel(context.Background())
	argv := args(p, r, dir)
	if m.lock != nil && !r.Cookie && m.lock.AuthGroup != "" {
		argv = append([]string{"--authgroup=" + m.lock.AuthGroup}, argv...)
	}
	cmd := exec.CommandContext(ctx, m.bin, argv...)
	cmd.SysProcAttr = &syscall.SysProcAttr{Pdeathsig: syscall.SIGTERM}
	cmd.Stdin = strings.NewReader(r.Secret + "\n")
	cmd.Env = clientEnv()
	cmd.WaitDelay = 2 * time.Second
	cmd.Cancel = func() error { return cmd.Process.Signal(syscall.SIGTERM) }
	if cmd.Start() != nil {
		cancel()
		clearSession(dir)
		return "launch"
	}
	m.state.Active = p.Name
	m.applyPeers = func(pins map[string]string) error {
		// Remove authorization in the bridge before removing leases. This also
		// closes existing streams, including connections tracked by NAT.
		if err := sendPeers(dir, addresses(pins)); err != nil {
			return err
		}
		for ip := range m.pins {
			if _, ok := pins[ip]; !ok {
				if err := run(ipset, "del", s.SetName, ip, "-exist"); err != nil {
					return err
				}
			}
		}
		next := s
		next.Pins = pins
		return next.renew()
	}
	m.state.Session = rand.Text()
	m.route = func(action string) (string, error) { return routeCommand(dir, action) }
	m.state.Status = "connecting"
	m.cancel = cancel
	m.done = make(chan struct{})
	go m.monitor(ctx, cancel, cmd, s, dir)
	return ""
}
func clearSession(dir string) {
	for _, f := range []string{"session.json", "ready", "failed", "route.sock"} {
		_ = os.Remove(filepath.Join(dir, f))
	}
	_ = os.Remove(dir)
}
func (m *Manager) monitor(ctx context.Context, cancel context.CancelFunc, cmd *exec.Cmd, s session, dir string) {
	exited := make(chan error, 1)
	go func() { exited <- cmd.Wait() }()
	tick := time.NewTicker(time.Second)
	defer tick.Stop()
	started := time.Now()
	var renewed time.Time
	result := "authentication_or_network"
	applied := false
	finished := false
loop:
	for {
		select {
		case <-ctx.Done():
			result = "idle"
			break loop
		case <-exited:
			finished = true
			if applied {
				result = "lost"
			}
			break loop
		case <-tick.C:
			if _, err := os.Stat(filepath.Join(dir, "failed")); err == nil {
				result = "bridge"
				break loop
			}
			if applied {
				b, e := os.ReadFile(filepath.Join(dir, "ready"))
				pid, parseErr := strconv.Atoi(string(b))
				if e != nil || parseErr != nil || pid < 2 || syscall.Kill(pid, 0) != nil {
					result = "bridge"
					break loop
				}
			}
			if !applied {
				if time.Since(started) > 300*time.Second {
					result = "timeout"
					break loop
				}
				if _, e := os.Stat(filepath.Join(dir, "ready")); e != nil {
					continue
				}
				if s.activate() != nil {
					result = "firewall"
					break loop
				}
				applied = true
				renewed = time.Now()
				m.mu.Lock()
				if ctx.Err() == nil {
					m.state.Status = "connected"
					m.state.Route = "enabled"
				}
				m.mu.Unlock()
			} else if time.Since(renewed) > 10*time.Second {
				for _, r := range s.rules() {
					if rule("-C", r) != nil {
						result = "firewall"
						break loop
					}
				}
				m.mu.Lock()
				s.Pins = m.pins
				err := s.renew()
				m.mu.Unlock()
				if err != nil {
					result = "firewall"
					break loop
				}
				renewed = time.Now()
			}
		}
	}
	if ctx.Err() != nil {
		result = "idle"
	}
	m.mu.Lock()
	m.applyPeers = nil
	m.state.Status = "stopping"
	m.mu.Unlock()
	cancel()
	if applied {
		s.cleanup()
	}
	if !finished {
		<-exited
	}
	clearSession(dir)
	m.mu.Lock()
	defer m.mu.Unlock()
	m.state.Active = ""
	m.state.Session, m.state.Route, m.route = "", "", nil
	m.state.Status = result
	m.cancel = nil
	close(m.done)
}
