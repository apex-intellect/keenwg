package workvpn

import (
	"crypto/rand"
	"crypto/sha256"
	"encoding/base64"
	"encoding/hex"
	"encoding/json"
	"errors"
	"maps"
	"net/netip"
	"os"
	"path/filepath"
	"slices"
	"strings"
)

// The immutable profile remains the trust boundary. The owner can always
// narrow its set of devices, but only a router admin can enable expansion.
type Access struct {
	Interface string            `json:"interface"`
	Checks    map[string]string `json:"checks"`
	Revision  string            `json:"revision"`
	Devices   []string          `json:"devices"`
	Expand    bool              `json:"expand"`
}

type savedAccess struct {
	Policy string            `json:"policy"`
	Pins   map[string]string `json:"pins"`
}

func addresses(pins map[string]string) []string {
	result := make([]string, 0, len(pins))
	for ip := range pins {
		result = append(result, ip)
	}
	slices.Sort(result)
	return result
}
func (m *Manager) policyID() string {
	b, _ := json.Marshal(m.lock)
	h := sha256.Sum256(b)
	return hex.EncodeToString(h[:])
}
func (m *Manager) validPins(pins map[string]string) bool {
	if pins == nil || len(pins) > 8 {
		return false
	}
	seen := map[string]bool{}
	for ip, pin := range pins {
		a, err := netip.ParseAddr(ip)
		hash, e := hex.DecodeString(pin)
		if err != nil || !a.Is4() || !a.IsPrivate() || ip == m.lock.RouterDNS || e != nil || len(hash) != 32 || seen[pin] {
			return false
		}
		if !m.lock.AllowPeerGrants && m.lock.PeerHash[ip] != pin {
			return false
		}
		seen[pin] = true
	}
	return true
}
func (m *Manager) setAccess(pins map[string]string) {
	m.pins = pins
	revision := rand.Text()
	checks := map[string]string{}
	for addr, pin := range pins {
		h := sha256.Sum256([]byte(revision + ":" + pin))
		checks[addr] = hex.EncodeToString(h[:])
	}
	m.state.Access = &Access{Revision: revision, Devices: addresses(pins), Expand: m.lock.AllowPeerGrants,
		Interface: "Wireguard" + strings.TrimPrefix(m.lock.Interface, "nwg"), Checks: checks}
}
func (m *Manager) loadAccess() error {
	path := filepath.Join(m.dir, "access.json")
	fi, err := os.Lstat(path)
	if os.IsNotExist(err) {
		m.setAccess(m.lock.PeerHash)
		return nil
	}
	if err != nil || !fi.Mode().IsRegular() || fi.Mode().Perm()&0077 != 0 || fi.Size() > 4096 {
		return errors.New("unsafe access file")
	}
	b, err := os.ReadFile(path)
	var a savedAccess
	if err != nil || json.Unmarshal(b, &a) != nil || a.Policy != m.policyID() || !m.validPins(a.Pins) {
		return errors.New("access policy mismatch")
	}
	m.setAccess(a.Pins)
	return nil
}
func (m *Manager) saveAccess(pins map[string]string) error {
	if m.ownerPolicy {
		return m.storePrivate("owner.json", ownerConfig{*m.lock, pins})
	}
	return m.storePrivate("access.json", savedAccess{m.policyID(), pins})
}
func (m *Manager) storePrivate(name string, value any) error {
	if err := os.MkdirAll(m.dir, 0700); err != nil {
		return err
	}
	fi, err := os.Lstat(m.dir)
	if err != nil || !fi.IsDir() || fi.Mode().Perm()&0077 != 0 {
		return errors.New("unsafe work directory")
	}
	f, err := os.CreateTemp(m.dir, ".access-")
	if err != nil {
		return err
	}
	defer os.Remove(f.Name())
	err = json.NewEncoder(f).Encode(value)
	if err == nil {
		err = f.Sync()
	}
	closeErr := f.Close()
	if err != nil {
		return err
	}
	if closeErr != nil {
		return closeErr
	}
	return os.Rename(f.Name(), filepath.Join(m.dir, name))
}

func (m *Manager) editAccess(r Request) string {
	if m.lock == nil || m.state.Access == nil {
		return "managed_policy"
	}
	if r.Revision != m.state.Access.Revision || r.Session != m.state.Session {
		return "stale"
	}
	if m.cancel != nil && (m.state.Status != "connected" || m.applyPeers == nil) {
		return "busy"
	}
	pins := maps.Clone(m.pins)
	if r.Action == "grant" {
		if _, ok := pins[r.Address]; ok {
			return "stale"
		}
		pin := m.lock.PeerHash[r.Address]
		if r.PublicKey != "" {
			key, err := base64.StdEncoding.DecodeString(r.PublicKey)
			if err != nil || len(key) != 32 || base64.StdEncoding.EncodeToString(key) != r.PublicKey {
				return "device"
			}
			hash := sha256.Sum256([]byte(r.PublicKey + "\n"))
			pin = hex.EncodeToString(hash[:])
		}
		pins[r.Address] = pin
		if len(pins) > 8 {
			return "limit"
		}
		if !m.validPins(pins) || !m.verifyPeers(pins) {
			return "device"
		}
	} else {
		if _, ok := pins[r.Address]; !ok {
			return "stale"
		}
		delete(pins, r.Address)
	}
	// Persist revocations first. A failed operation must never leave the old
	// live ACL running or accidentally persist an unsuccessful new grant.
	if r.Action == "revoke" && m.saveAccess(pins) != nil {
		return "storage"
	}
	if m.applyPeers != nil {
		if err := m.applyPeers(pins); err != nil {
			m.state.Status = "stopping"
			m.cancel()
			if r.Action == "revoke" {
				m.setAccess(pins)
			}
			return "route_unavailable"
		}
	}
	if r.Action == "grant" && m.saveAccess(pins) != nil {
		if m.cancel != nil {
			m.state.Status = "stopping"
			m.cancel()
		}
		return "storage"
	}
	m.setAccess(pins)
	return ""
}
