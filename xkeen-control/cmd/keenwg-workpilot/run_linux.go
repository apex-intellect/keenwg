package main

import (
	"bufio"
	"bytes"
	"context"
	"errors"
	"fmt"
	"io"
	"net"
	"os"
	"os/exec"
	"regexp"
	"strconv"
	"strings"
	"syscall"
	"time"
)

// The SSH client sends a single cookie line, then holds stdin open only
// for the lifetime of its HTTPS check. Never expose a general VPN interface.
func run(host, zone, endpoint string) error {
	fail := errors.New("pilot failed")
	gateway, port, err := net.SplitHostPort(endpoint)
	n, e := strconv.Atoi(port)
	if err != nil || e != nil || n < 1 || n > 65535 || port != strconv.Itoa(n) {
		return fail
	}
	valid := regexp.MustCompile("^[a-z0-9][a-z0-9.-]{0,251}[a-z0-9]$")
	for _, v := range []string{host, zone, gateway} {
		if !valid.MatchString(v) || !strings.Contains(v, ".") || strings.Contains(v, "..") {
			return fail
		}
	}
	if host == gateway || !strings.HasSuffix(host, "."+zone) || !strings.HasSuffix(gateway, "."+zone) || net.ParseIP(host) != nil {
		return fail
	}
	in := bufio.NewReaderSize(os.Stdin, 16384)
	secret, err := in.ReadSlice('\n')
	if err != nil || len(secret) < 2 || bytes.ContainsAny(secret, "\x00\r") {
		return fail
	}
	ctx, cancel := context.WithTimeout(context.Background(), 90*time.Second)
	defer cancel()
	cmd := exec.CommandContext(ctx, "/opt/sbin/openconnect", "--protocol=anyconnect", "--cookie-on-stdin", "--non-inter", "--no-proxy", "--disable-ipv6", "--reconnect-timeout=5", "--cafile=/opt/etc/ssl/certs/ca-certificates.crt", "--script-tun", "--script=exec /opt/keenwg/workpilot/keenwg-workpilot tunnel "+host+" "+zone+" "+gateway, "https://"+endpoint)
	cmd.Env = []string{"PATH=/opt/sbin:/opt/bin:/usr/sbin:/usr/bin:/sbin:/bin", "LC_ALL=C"}
	cmd.SysProcAttr = &syscall.SysProcAttr{Pdeathsig: syscall.SIGTERM}
	cmd.Stdin = bytes.NewReader(bytes.Clone(secret))
	clear(secret)
	cmd.Cancel = func() error { return cmd.Process.Signal(syscall.SIGTERM) }
	cmd.WaitDelay = 2 * time.Second
	rd, wr := io.Pipe()
	cmd.Stdout, cmd.Stderr = wr, wr
	defer rd.Close()
	defer wr.Close()
	go func() {
		sc := bufio.NewScanner(rd)
		for sc.Scan() {
			if sc.Text() == "KeenWG pilot: ready" {
				fmt.Println("READY")
			}
		}
	}()
	go func() { _, _ = in.ReadByte(); cancel() }()
	if err := cmd.Run(); err != nil && ctx.Err() == nil {
		return fail
	}
	return nil
}
