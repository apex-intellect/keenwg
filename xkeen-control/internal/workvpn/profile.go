// Package workvpn owns a single isolated OpenConnect session per router.
package workvpn

import (
	"context"
	"encoding/json"
	"net/netip"
	"net/url"
	"os"
	"os/exec"
	"path/filepath"
	"regexp"
	"strconv"
	"strings"
	"sync"
	"time"
)

type Profile struct {
	Name     string   `json:"name"`
	Server   string   `json:"server"`
	Protocol string   `json:"protocol"`
	Domains  []string `json:"domains"`
	Devices  []string `json:"devices"`
}
type Request struct {
	local     bool
	Setup     *SetupRequest `json:"setup"`
	Revision  string        `json:"revision"`
	Address   string        `json:"address"`
	PublicKey string        `json:"public_key"`
	Session   string        `json:"session"`
	Action    string        `json:"action"`
	Profile   Profile       `json:"profile"`
	User      string        `json:"user"`
	Secret    string        `json:"secret"`
	Cookie    bool          `json:"cookie"`
}
type State struct {
	Setup     *SetupInfo `json:"setup,omitempty"`
	Access    *Access    `json:"access,omitempty"`
	Session   string     `json:"session,omitempty"`
	Route     string     `json:"route,omitempty"`
	Managed   bool       `json:"managed"`
	Protocols []string   `json:"protocols"`
	Profiles  []Profile  `json:"profiles"`
	Active    string     `json:"active"`
	Status    string     `json:"status"`
}

var label = regexp.MustCompile("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$")
var safeName = regexp.MustCompile("^[a-z0-9][a-z0-9_-]{0,31}$")

func validDNS(s string) bool {
	if len(s) > 253 || !strings.Contains(s, ".") {
		return false
	}
	for _, part := range strings.Split(s, ".") {
		if !label.MatchString(part) {
			return false
		}
	}
	return true
}
func (p Profile) matches(name string) bool {
	name = strings.ToLower(strings.TrimSuffix(name, "."))
	u, err := url.Parse(p.Server)
	if err != nil || strings.EqualFold(name, u.Hostname()) || !validDNS(name) {
		return false
	}
	for _, d := range p.Domains {
		suffix := strings.TrimPrefix(d, "*.")
		if name == d || strings.HasSuffix(name, "."+suffix) {
			return true
		}
	}
	return false
}
func clean(s string, n int) bool {
	return len(s) > 0 && len(s) <= n && !strings.ContainsAny(s, "\x00\r\n")
}
func (p Profile) valid() bool {
	u, err := url.Parse(p.Server)
	if err != nil || u.Scheme != "https" || u.User != nil || u.RawQuery != "" || u.ForceQuery || u.Fragment != "" || !validDNS(strings.ToLower(u.Hostname())) || !clean(p.Server, 512) || strings.HasSuffix(u.Host, ":") {
		return false
	}
	if port := u.Port(); port != "" {
		n, e := strconv.Atoi(port)
		if e != nil || n < 1 || n > 65535 {
			return false
		}
	}
	if !clean(p.Name, 80) || strings.TrimSpace(p.Name) != p.Name || !safeName.MatchString(p.Protocol) || len(p.Devices) < 1 || len(p.Devices) > 8 || len(p.Domains) < 1 || len(p.Domains) > 32 {
		return false
	}
	seen := map[string]bool{}
	for _, d := range p.Domains {
		host := strings.TrimPrefix(d, "*.")
		if !validDNS(host) || seen[d] {
			return false
		}
		if _, e := netip.ParseAddr(host); e == nil {
			return false
		}
		seen[d] = true
	}
	for _, s := range p.Devices {
		ip, e := netip.ParseAddr(s)
		if e != nil || !ip.Is4() || !ip.IsPrivate() || seen[s] {
			return false
		}
		seen[s] = true
	}
	return true
}
func protocols(s string) []string {
	result := []string{}
	for _, line := range strings.Split(s, "\n") {
		_, tail, ok := strings.Cut(line, "Supported protocols:")
		if !ok {
			continue
		}
		for _, item := range strings.Split(tail, ",") {
			f := strings.Fields(item)
			if len(f) > 0 && safeName.MatchString(f[0]) {
				result = append(result, f[0])
			}
		}
	}
	return result
}

type Manager struct {
	ownerPolicy    bool
	verifySetup    func(managedPolicy) bool
	pins           map[string]string
	applyPeers     func(map[string]string) error
	verifyPeers    func(map[string]string) bool
	route          func(string) (string, error)
	closed         bool
	lock           *managedPolicy
	lockError      bool
	mu             sync.Mutex
	root, dir, bin string
	state          State
	cancel         context.CancelFunc
	done           chan struct{}
}

func New(root string) *Manager {
	m := &Manager{root: root, dir: filepath.Join(root, "/opt/etc/keenwg/workvpn"), state: State{Status: "idle", Profiles: []Profile{}, Protocols: []string{}}}
	policy, err := loadManaged(m.dir)
	m.lockError = err != nil
	m.verifySetup = func(p managedPolicy) bool { return p.verify() }
	if policy == nil && err == nil {
		m.lockError = m.loadOwner() != nil
	}
	if policy != nil && !m.lockError {
		m.attach(policy)
		m.lockError = m.loadAccess() != nil
	}
	return m
}
func (m *Manager) detect() {
	m.bin = ""
	m.state.Protocols = []string{}
	for _, bin := range []string{"/opt/sbin/openconnect", "/opt/bin/openconnect"} {
		path := filepath.Join(m.root, bin)
		if fi, e := os.Stat(path); e == nil && fi.Mode().IsRegular() && fi.Mode()&0111 != 0 {
			m.bin = path
			break
		}
	}
	if m.bin == "" {
		return
	}
	ctx, cancel := context.WithTimeout(context.Background(), 3*time.Second)
	defer cancel()
	cmd := exec.CommandContext(ctx, m.bin, "--version")
	cmd.Env = clientEnv()
	if out, e := cmd.CombinedOutput(); e == nil {
		m.state.Protocols = protocols(string(out))
	}
}
func (m *Manager) store(ps []Profile) error {
	if err := os.MkdirAll(m.dir, 0700); err != nil {
		return err
	}
	b, e := json.Marshal(ps)
	if e != nil {
		return e
	}
	f, e := os.CreateTemp(m.dir, ".profiles-")
	if e != nil {
		return e
	}
	defer os.Remove(f.Name())
	_, e = f.Write(b)
	closeErr := f.Close()
	if e != nil {
		return e
	}
	if closeErr != nil {
		return closeErr
	}
	return os.Rename(f.Name(), filepath.Join(m.dir, "profiles.json"))
}
func (m *Manager) Do(r Request) (State, string) {
	m.mu.Lock()
	defer m.mu.Unlock()
	if m.closed {
		return State{}, "busy"
	}
	if m.lockError || r.local && (m.lock == nil || !m.lock.LocalControl) {
		return State{}, "managed_policy"
	}
	if m.done == nil && m.lock == nil {
		data, e := os.ReadFile(filepath.Join(m.dir, "profiles.json"))
		if e == nil {
			var ps []Profile
			if json.Unmarshal(data, &ps) != nil || ps == nil || len(ps) > 16 {
				return State{}, "storage"
			}
			for _, p := range ps {
				if !p.valid() {
					return State{}, "storage"
				}
			}
			m.state.Profiles = ps
		} else if !os.IsNotExist(e) {
			return State{}, "storage"
		}
	}
	if r.Action == "status" && m.cancel == nil {
		m.detect()
	}
	ps := append([]Profile{}, m.state.Profiles...)
	idx := -1
	for i, p := range ps {
		if p.Name == r.Profile.Name {
			idx = i
		}
	}
	switch r.Action {
	case "configure":
		if code := m.configure(r); code != "" {
			return State{}, code
		}
	case "grant", "revoke":
		if code := m.editAccess(r); code != "" {
			return State{}, code
		}
	case "status":
		if m.state.Status == "connected" && m.route != nil {
			// A lost acknowledgement must not leave the UI guessing.
			actual, err := m.route("status")
			if err != nil {
				m.state.Route = "unknown"
			} else {
				m.state.Route = actual
			}
		}
	case "pause", "resume":
		if m.state.Status != "connected" || m.route == nil || r.Session == "" || r.Session != m.state.Session {
			return State{}, "stale"
		}
		actual, err := m.route(r.Action)
		if err != nil {
			m.state.Route = "unknown"
			return State{}, "route_unavailable"
		}
		m.state.Route = actual
	case "save", "delete":
		if m.lock != nil {
			return State{}, "managed_policy"
		}
		if m.cancel != nil {
			return State{}, "busy"
		}
		if r.Action == "save" {
			if !r.Profile.valid() {
				return State{}, "invalid_profile"
			}
			if idx < 0 {
				if len(ps) >= 16 {
					return State{}, "limit"
				}
				ps = append(ps, r.Profile)
			} else {
				ps[idx] = r.Profile
			}
		} else {
			if idx < 0 {
				return State{}, "unknown_profile"
			}
			ps = append(ps[:idx], ps[idx+1:]...)
		}
		if m.store(ps) != nil {
			return State{}, "storage"
		}
		m.state.Profiles = ps
		m.state.Status = "idle"
	case "connect":
		if m.cancel != nil {
			return State{}, "busy"
		}
		if idx < 0 || !clean(r.Secret, 4096) || (!r.Cookie && !clean(r.User, 128)) {
			return State{}, "credentials"
		}
		p := ps[idx]
		if !sameProfile(p, r.Profile) {
			return State{}, "stale"
		}
		m.detect()
		supported := false
		for _, proto := range m.state.Protocols {
			if p.Protocol == proto {
				supported = true
			}
		}
		if !supported {
			return State{}, "unsupported"
		}
		if code := m.start(p, r); code != "" {
			return State{}, code
		}
	case "disconnect":
		if r.Session != "" && r.Session != m.state.Session {
			return State{}, "stale"
		}
		if m.cancel != nil {
			m.state.Route = ""
			m.state.Status = "stopping"
			m.cancel()
		} else {
			m.state.Status = "idle"
		}
	default:
		return State{}, "invalid_request"
	}
	return m.state, ""
}
func clientEnv() []string {
	return []string{"PATH=/opt/sbin:/opt/bin:/usr/sbin:/usr/bin:/sbin:/bin", "LC_ALL=C"}
}
func sameProfile(a, b Profile) bool {
	x, _ := json.Marshal(a)
	y, _ := json.Marshal(b)
	return string(x) == string(y)
}
func (m *Manager) Close() {
	m.mu.Lock()
	m.closed = true
	if m.cancel != nil {
		m.cancel()
	}
	done := m.done
	m.mu.Unlock()
	if done != nil {
		<-done
	}
}
