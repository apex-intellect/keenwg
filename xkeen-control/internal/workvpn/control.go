package workvpn

import (
	"bufio"
	"fmt"
	"net"
	"os"
	"path/filepath"
	"strings"
	"time"
)

// Optional router-root CLI for cookie handoff over SSH. Not a network API.
// Only root can hand off an idle managed profile to the paired owner.
func (m *Manager) LocalControl() func() {
	m.mu.Lock()
	defer m.mu.Unlock()
	noop := func() {}
	if m.lock == nil || !m.lock.LocalControl || os.Geteuid() != 0 || m.root != "" {
		return noop
	}
	fi, e := os.Lstat(m.dir)
	if e != nil || !fi.IsDir() || fi.Mode().Perm() != 0700 {
		return noop
	}
	path := filepath.Join(m.dir, "control.sock")
	if st, err := os.Lstat(path); err == nil {
		if st.Mode()&os.ModeSocket == 0 {
			return noop
		}
		if c, err := net.DialTimeout("unix", path, time.Second); err == nil {
			c.Close()
			return noop
		}
		if os.Remove(path) != nil {
			return noop
		}
	}
	ln, err := net.ListenUnix("unix", &net.UnixAddr{Name: path, Net: "unix"})
	if err != nil {
		return noop
	}
	ln.SetUnlinkOnClose(true)
	if os.Chmod(path, 0600) != nil {
		ln.Close()
		return noop
	}
	go func() {
		for {
			c, err := ln.AcceptUnix()
			if err != nil {
				return
			}
			m.handleLocal(c)
		}
	}()
	return func() { ln.Close() }
}

func (m *Manager) handleLocal(c net.Conn) {
	defer c.Close()
	_ = c.SetDeadline(time.Now().Add(8 * time.Second))
	b, e := bufio.NewReaderSize(c, 4150).ReadSlice('\n')
	m.mu.Lock()
	policy := m.lock
	m.mu.Unlock()
	if e != nil || policy == nil || !policy.LocalControl {
		return
	}
	defer clear(b)
	line := string(b[:len(b)-1])
	if line == "delegate-owner" {
		fmt.Fprintln(c, m.delegateOwner())
		return
	}
	op := Request{Action: line}
	switch {
	case line == "status", line == "disconnect":
	case strings.HasPrefix(line, "cookie "):
		op = Request{Action: "connect", Profile: policy.Profile, Cookie: true, Secret: strings.TrimPrefix(line, "cookie ")}
	default:
		return
	}
	op.local = true
	state, code := m.Do(op)
	if code != "" {
		fmt.Fprintln(c, "error", code)
		return
	}
	fmt.Fprintln(c, state.Status)
}
