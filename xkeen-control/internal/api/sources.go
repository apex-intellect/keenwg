package api

import (
	"context"
	"crypto/sha256"
	"fmt"
	"net/http"
	"net/netip"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"sync"
	"time"

	"github.com/apex-intellect/keenwg/xkeen-control/internal/routerlocal"
)

const sourceFile = "/opt/etc/xkeen/src_exclude.lst"

var sourceLock sync.Mutex

type sourceStatus struct {
	Revision string   `json:"revision"`
	Direct   []string `json:"direct"`
}
type sourceChange struct {
	Revision string `json:"revision"`
	MAC      string `json:"mac"`
	IP       string `json:"ip"`
	Direct   *bool  `json:"direct"`
}

func sourceList(body string) (sourceStatus, map[string]int, bool) {
	status := sourceStatus{fmt.Sprintf("%x", sha256.Sum256([]byte(body))), []string{}}
	lines := map[string]int{}
	for i, line := range strings.Split(body, "\n") {
		raw, _, _ := strings.Cut(line, "#")
		value := strings.TrimSpace(raw)
		if value == "" {
			continue
		}
		ip, err := netip.ParseAddr(strings.TrimSuffix(value, "/32"))
		if err != nil || !ip.Is4() || !ip.IsPrivate() {
			return status, nil, false
		}
		if _, exists := lines[ip.String()]; exists {
			return status, nil, false
		}
		status.Direct = append(status.Direct, ip.String())
		lines[ip.String()] = i
	}
	return status, lines, true
}

func reservedFor(change sourceChange, devices []routerlocal.HomeDevice) bool {
	ip, err := netip.ParseAddr(change.IP)
	if err != nil || !ip.Is4() || !ip.IsPrivate() || change.MAC == "" {
		return false
	}
	matched := 0
	for _, d := range devices {
		if d.IP != change.IP && d.ReservedIP != change.IP {
			continue
		}
		if !strings.EqualFold(d.MAC, change.MAC) || !d.StaticReservation || d.ReservedIP != change.IP || (d.IP != "" && d.IP != change.IP) {
			return false
		}
		matched++
	}
	return matched == 1
}

func hasSourceRoute(ip string) bool {
	if ip == "" {
		return false
	}
	fi, err := os.Lstat(sourceFile)
	if err != nil || !fi.Mode().IsRegular() || fi.Size() > 65536 {
		return false
	}
	b, err := os.ReadFile(sourceFile)
	_, lines, ok := sourceList(string(b))
	_, found := lines[ip]
	return err == nil && ok && found
}

func (s *SecureServer) handleSources(w http.ResponseWriter, r *http.Request) {
	var op sourceChange
	switch r.Method {
	case http.MethodGet:
	case http.MethodPost:
		if !decodeSecureJSONLimit(w, r, &op, 1024) {
			return
		}
	default:
		writeError(w, 405, "method_not_allowed")
		return
	}
	sourceLock.Lock()
	defer sourceLock.Unlock()
	info, err := os.Lstat(sourceFile)
	if err != nil || !info.Mode().IsRegular() || info.Size() > 65536 {
		writeError(w, 503, "feature_unavailable")
		return
	}
	raw, err := os.ReadFile(sourceFile)
	state, lines, ok := sourceList(string(raw))
	if err != nil || !ok {
		writeError(w, 503, "feature_unavailable")
		return
	}
	if r.Method == http.MethodGet {
		writeJSON(w, 200, state)
		return
	}
	doc, err := s.routerLocal.SnapshotHome(r.Context())
	if err != nil || op.Revision != state.Revision || op.Direct == nil || !reservedFor(op, doc.Devices) {
		writeError(w, 409, "stale_state")
		return
	}
	idx, exists := lines[op.IP]
	if exists == *op.Direct {
		writeJSON(w, 200, state)
		return
	}
	next := string(raw)
	if exists {
		list := strings.Split(next, "\n")
		next = strings.Join(append(list[:idx], list[idx+1:]...), "\n")
	} else {
		if next != "" && !strings.HasSuffix(next, "\n") {
			next += "\n"
		}
		next += op.IP + "/32 # KeenWG\n"
	}
	if len(next) > 65536 || !commitSource(op.IP, *op.Direct, sourceExec, func() bool { return saveSources(string(raw), next, info.Mode().Perm()) }) {
		writeError(w, 503, "verify_required")
		return
	}
	updated, _, _ := sourceList(next)
	writeJSON(w, 200, updated)
}

func saveSources(old, next string, mode os.FileMode) bool {
	f, err := os.CreateTemp(filepath.Dir(sourceFile), ".keenwg-src-*")
	if err != nil {
		return false
	}
	defer os.Remove(f.Name())
	defer f.Close()
	if f.Chmod(mode) != nil {
		return false
	}
	if _, err = f.WriteString(next); err != nil || f.Sync() != nil || f.Close() != nil {
		return false
	}
	current, err := os.ReadFile(sourceFile)
	return err == nil && string(current) == old && os.Rename(f.Name(), sourceFile) == nil
}

func sourceExec(args ...string) (string, error) {
	ctx, cancel := context.WithTimeout(context.Background(), 2*time.Second)
	defer cancel()
	out, err := exec.CommandContext(ctx, "/opt/sbin/iptables", append([]string{"-w"}, args...)...).Output()
	return string(out), err
}

func commitSource(ip string, direct bool, run func(...string) (string, error), save func() bool) bool {
	tables := []string{"nat", "mangle"}
	rule := []string{"-s", ip + "/32", "-m", "comment", "--comment", "xkeen_rule", "-j", "RETURN"}
	matches := func(table string, want bool) bool {
		out, err := run("-t", table, "-S", "xkeen")
		if err != nil || !strings.Contains(out, "--comment xkeen_rule ") {
			return false
		}
		count := 0
		for _, line := range strings.Split(out, "\n") {
			if line == "-A xkeen "+strings.Join(rule, " ") {
				count++
			}
		}
		return (want && count == 1) || (!want && count == 0)
	}
	apply := func(table string, add bool) error {
		args := []string{"-t", table, "-D", "xkeen"}
		if add {
			args = []string{"-t", table, "-I", "xkeen", "1"}
		}
		_, err := run(append(args, rule...)...)
		return err
	}
	for _, table := range tables {
		if !matches(table, !direct) {
			return false
		}
	}
	changed := []string{}
	committed := false
	defer func() {
		if !committed {
			for _, table := range changed {
				if matches(table, direct) {
					_ = apply(table, !direct)
				}
			}
		}
	}()
	for _, table := range tables {
		if apply(table, direct) != nil {
			return false
		}
		changed = append(changed, table)
	}
	for _, table := range tables {
		if !matches(table, direct) {
			return false
		}
	}
	committed = save()
	return committed
}
