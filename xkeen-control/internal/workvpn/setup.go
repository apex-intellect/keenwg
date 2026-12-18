package workvpn

import (
	"crypto/rand"
	"crypto/sha256"
	"encoding/base64"
	"encoding/hex"
	"encoding/json"
	"os"
	"path/filepath"
	"regexp"
	"slices"
	"strings"
)

type SetupInfo struct {
	Desktops []string `json:"desktops"`
	Desktop  string   `json:"desktop"`
	Revision string   `json:"revision"`
	DNS      string   `json:"dns"`
	Group    string   `json:"group"`
	Outer    bool     `json:"outer"`
}

type SetupRequest struct {
	Desktops  []string          `json:"desktops"`
	Desktop   *string           `json:"desktop"`
	Interface string            `json:"interface"`
	DNS       string            `json:"dns"`
	Group     string            `json:"group"`
	Expand    bool              `json:"expand"`
	Outer     bool              `json:"outer"`
	Keys      map[string]string `json:"keys"`
}

// One atomic document keeps revocations and the profile together. A root
// provisioned managed.json always takes precedence and is never editable here.
type ownerConfig struct {
	Policy managedPolicy     `json:"policy"`
	Pins   map[string]string `json:"pins"`
}

func (m *Manager) attach(policy *managedPolicy) {
	m.lock = policy
	m.state.Managed = true
	m.state.Profiles = []Profile{policy.Profile}
	m.verifyPeers = func(pins map[string]string) bool {
		effective := *policy
		effective.PeerHash = pins
		return len(pins) == 0 || m.verifySetup(effective)
	}
}
func (m *Manager) useOwner(cfg ownerConfig) error {
	m.attach(&cfg.Policy)
	if !m.validPins(cfg.Pins) {
		return os.ErrInvalid
	}
	m.ownerPolicy = true
	m.setAccess(cfg.Pins)
	names := cfg.Policy.desktopNames()
	m.state.Setup = &SetupInfo{Revision: rand.Text(), DNS: cfg.Policy.RouterDNS, Group: cfg.Policy.AuthGroup, Outer: cfg.Policy.AcceptOuterSNI,
		Desktop: strings.Join(names, ", "), Desktops: names}
	return nil
}
func (m *Manager) loadOwner() error {
	path := filepath.Join(m.dir, "owner.json")
	fi, err := os.Lstat(path)
	if os.IsNotExist(err) {
		m.state.Setup = &SetupInfo{Revision: rand.Text(), Desktops: []string{}}
		return nil
	}
	if err != nil || !fi.Mode().IsRegular() || fi.Mode().Perm()&0077 != 0 || fi.Size() > 16384 {
		return os.ErrInvalid
	}
	b, err := os.ReadFile(path)
	var cfg ownerConfig
	if err != nil || json.Unmarshal(b, &cfg) != nil || cfg.Policy.LocalControl || !cfg.Policy.valid() {
		return os.ErrInvalid
	}
	return m.useOwner(cfg)
}

var wgName = regexp.MustCompile("^Wireguard(0|[1-9][0-9]{0,2})$")

func (m *Manager) configure(r Request) string {
	if m.state.Setup == nil || m.lock != nil && !m.ownerPolicy {
		return "managed_policy"
	}
	if m.cancel != nil || m.state.Active != "" {
		return "busy"
	}
	if r.Revision != m.state.Setup.Revision {
		return "stale"
	}
	if m.state.Access != nil && r.Session != m.state.Access.Revision {
		return "stale"
	}
	s := r.Setup
	if s == nil || !wgName.MatchString(s.Interface) || !r.Profile.valid() || len(s.Keys) != len(r.Profile.Devices) || !slices.Contains(m.state.Protocols, r.Profile.Protocol) {
		return "invalid_profile"
	}
	p := managedPolicy{Profile: r.Profile, Interface: "nwg" + strings.TrimPrefix(s.Interface, "Wireguard"), RouterDNS: s.DNS, AuthGroup: s.Group, AllowPeerGrants: s.Expand, AcceptOuterSNI: s.Outer, PeerHash: map[string]string{}}
	if s.Desktops != nil {
		if s.Desktop != nil {
			return "invalid_profile"
		}
		p.Desktops = slices.Clone(s.Desktops)
	} else if m.lock != nil && m.lock.Desktops != nil {
		// Older apps cannot review this policy. Never let them truncate it.
		return "stale"
	} else if s.Desktop != nil {
		p.Desktop = *s.Desktop
	} else if m.state.Setup.Desktop != "" {
		return "stale"
	}
	for _, ip := range p.Profile.Devices {
		key := s.Keys[ip]
		raw, err := base64.StdEncoding.DecodeString(key)
		if err != nil || len(raw) != 32 || base64.StdEncoding.EncodeToString(raw) != key {
			return "device"
		}
		hash := sha256.Sum256([]byte(key + "\n"))
		p.PeerHash[ip] = hex.EncodeToString(hash[:])
	}
	if !p.valid() {
		return "invalid_profile"
	}
	if !m.verifySetup(p) {
		return "device"
	}
	cfg := ownerConfig{p, p.PeerHash}
	if m.storePrivate("owner.json", cfg) != nil {
		return "storage"
	}
	if m.useOwner(cfg) != nil {
		m.lockError = true
		return "storage"
	}
	m.state.Status = "idle"
	return ""
}
