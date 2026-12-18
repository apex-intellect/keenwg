package workvpn

import (
	"maps"
	"os"
	"path/filepath"
	"reflect"
)

// This operation is intentionally not an HTTP action. Only a root admin
// with local_control enabled can transfer authority to paired owners.
func (m *Manager) delegateOwner() string {
	m.mu.Lock()
	defer m.mu.Unlock()
	if m.lockError || m.lock == nil || !m.lock.LocalControl || m.ownerPolicy || m.closed {
		return "error managed_policy"
	}
	if m.cancel != nil || m.state.Active != "" {
		return "error busy"
	}
	current, err := loadManaged(m.dir)
	if err != nil || !reflect.DeepEqual(current, m.lock) || !m.validPins(m.pins) {
		return "error stale"
	}
	for _, name := range []string{"owner.json", "managed.pre-owner.json"} {
		if _, e := os.Lstat(filepath.Join(m.dir, name)); !os.IsNotExist(e) {
			return "error conflict"
		}
	}
	check := &Manager{dir: m.dir, lock: current}
	if check.loadAccess() != nil || !maps.Equal(check.pins, m.pins) {
		return "error stale"
	}
	if !m.verifyPeers(m.pins) {
		return "error device"
	}
	current.LocalControl = false
	current.AllowPeerGrants = true
	cfg := ownerConfig{*current, maps.Clone(m.pins)}
	// Until the last rename the original admin policy still takes precedence.
	if m.storePrivate("owner.json", cfg) != nil || os.Rename(filepath.Join(m.dir, "managed.json"), filepath.Join(m.dir, "managed.pre-owner.json")) != nil {
		return "error storage"
	}
	if m.useOwner(cfg) != nil {
		m.lockError = true
		return "error storage"
	}
	return "delegated"
}
