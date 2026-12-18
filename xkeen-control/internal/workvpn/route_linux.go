package workvpn

import (
	"context"
	"encoding/json"
	"errors"
	"io"
	"net"
	"os"
	"path/filepath"
	"sync"
	"time"
)

// Only work DNS and forwarded TLS join this gate. The tunnel, lease checks
// and ordinary DNS continue to run even when the owner pauses the route.
type routeGate struct {
	mu     sync.Mutex
	ctx    context.Context
	cancel context.CancelFunc
	active sync.WaitGroup
}

func (g *routeGate) begin() context.Context {
	g.mu.Lock()
	defer g.mu.Unlock()
	if g.ctx != nil {
		g.active.Add(1)
	}
	return g.ctx
}

// Single writer: the private socket processes commands in order.
func (g *routeGate) set(on bool) {
	g.mu.Lock()
	if on && g.ctx == nil {
		g.ctx, g.cancel = context.WithCancel(context.Background())
	} else if !on && g.ctx != nil {
		g.cancel()
		g.ctx, g.cancel = nil, nil
	}
	g.mu.Unlock()
	if !on {
		g.active.Wait()
	}
}

// The socket lives inside the 0700 session directory. Unlike a signal,
// the reply confirms completion, and retries set an explicit target state.
func (r *relay) routeControl(dir string) (net.Listener, error) {
	path := filepath.Join(dir, "route.sock")
	ln, err := net.Listen("unix", path)
	if err != nil {
		return nil, err
	}
	if err = os.Chmod(path, 0600); err != nil {
		ln.Close()
		return nil, err
	}
	go func() {
		for {
			c, err := ln.Accept()
			if err != nil {
				return
			}
			r.handleRoute(c)
			c.Close()
		}
	}()
	return ln, nil
}

// Serialized by the session socket. Never hold accessMu while draining
// connections, as outstanding DNS lookups also check membership.
func (r *relay) setDevices(ips []string) {
	r.accessMu.Lock()
	old := r.peers
	r.peers = make(map[string]*routeGate, len(ips))
	for _, ip := range ips {
		g := old[ip]
		if g == nil {
			g = &routeGate{}
			g.set(!r.paused)
		}
		r.peers[ip] = g
		delete(old, ip)
	}
	r.accessMu.Unlock()
	for ip, g := range old {
		g.set(false)
		r.mu.Lock()
		for key := range r.grants {
			if key.peer == ip {
				delete(r.grants, key)
			}
		}
		r.mu.Unlock()
	}
}

func sendPeers(dir string, ips []string) error {
	c, err := net.DialTimeout("unix", filepath.Join(dir, "route.sock"), time.Second)
	if err != nil {
		return err
	}
	defer c.Close()
	_ = c.SetDeadline(time.Now().Add(6 * time.Second))
	b, err := json.Marshal(ips)
	if err != nil {
		return err
	}
	if _, err = c.Write(append([]byte{'P'}, b...)); err != nil {
		return err
	}
	var reply [1]byte
	if _, err = io.ReadFull(c, reply[:]); err != nil {
		return err
	}
	if reply[0] != 'P' {
		return errors.New("bridge refused peer update")
	}
	return nil
}

func (r *relay) handleRoute(c net.Conn) {
	_ = c.SetDeadline(time.Now().Add(6 * time.Second))
	var b [1]byte
	if _, err := io.ReadFull(c, b[:]); err != nil {
		return
	}
	switch b[0] {
	case 'P':
		var ips []string
		if json.NewDecoder(io.LimitReader(c, 512)).Decode(&ips) != nil || ips == nil || len(ips) > 8 {
			return
		}
		r.setDevices(ips)
		_, _ = c.Write(b[:])
		return
	case '0':
		r.paused = true
		for _, g := range r.peers {
			g.set(false)
		}
		r.mu.Lock()
		clear(r.grants)
		r.mu.Unlock()
	case '1':
		r.paused = false
		for _, g := range r.peers {
			g.set(true)
		}
	case '?':
	default:
		return
	}
	if !r.paused {
		b[0] = '1'
	} else {
		b[0] = '0'
	}
	_, _ = c.Write(b[:])
}

func routeCommand(dir, action string) (string, error) {
	cmd := map[string]byte{"pause": '0', "resume": '1', "status": '?'}[action]
	if cmd == 0 {
		return "", errors.New("invalid route action")
	}
	c, err := net.DialTimeout("unix", filepath.Join(dir, "route.sock"), time.Second)
	if err != nil {
		return "", err
	}
	defer c.Close()
	_ = c.SetDeadline(time.Now().Add(6 * time.Second))
	if _, err = c.Write([]byte{cmd}); err != nil {
		return "", err
	}
	var b [1]byte
	if _, err = io.ReadFull(c, b[:]); err != nil {
		return "", err
	}
	if cmd == '?' || b[0] == cmd {
		switch b[0] {
		case '0':
			return "paused", nil
		case '1':
			return "enabled", nil
		}
	}
	return "", errors.New("unexpected route state")
}
