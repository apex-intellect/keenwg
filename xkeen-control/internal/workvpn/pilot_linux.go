package workvpn

import (
	"errors"
	"fmt"
	"net"
	"net/netip"
	"os"
	"strings"
	"time"
)

// Pilot accepts only loopback traffic forwarded over a dedicated SSH
// session. No Manager, router firewall, host DNS or default route changes.
// The offline check has no VPN descriptor and no upstream dialer.
func Pilot(host, zone, gateway string, offline bool) error {
	if !validDNS(host) || !validDNS(zone) || !validDNS(gateway) || !strings.HasSuffix(host, "."+zone) || host == gateway {
		return errors.New("invalid pilot target")
	}
	if _, err := netip.ParseAddr(host); err == nil {
		return errors.New("literal IP not allowed")
	}
	var stack tunnel
	var stop <-chan struct{}
	if !offline {
		var err error
		stack, stop, err = scriptStack()
		if err != nil {
			return err
		}
	}
	ln, err := net.ListenTCP("tcp4", &net.TCPAddr{IP: net.IPv4(127, 0, 0, 1), Port: 19443})
	if err != nil {
		return err
	}
	defer ln.Close()
	timeout := time.After(100 * time.Second)
	if offline {
		timeout = time.After(25 * time.Second)
	}
	fmt.Fprintln(os.Stderr, "KeenWG pilot: ready")
	done := make(chan struct{})
	go func() {
		defer close(done)
		for attempts := 0; attempts < 8; attempts++ {
			c, e := ln.AcceptTCP()
			if e != nil {
				return
			}
			if offline {
				if len(checkedHello(c, host)) > 0 {
					fmt.Fprint(c, "MATCH")
				} else {
					fmt.Fprint(c, "BLOCK")
				}
			} else {
				forwardHTTPS(c, host, stack, 30*time.Second)
			}
			c.Close()
		}
	}()
	select {
	case <-stop:
		return errors.New("tunnel stopped")
	case <-timeout:
	case <-done:
	}
	return nil
}
