package workvpn

import (
	"bytes"
	"context"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"errors"
	"net"
	"net/netip"
	"net/url"
	"os"
	"os/exec"
	"path/filepath"
	"regexp"
	"strings"
	"time"
)

// Optional router-admin policy: an immutable profile, one fingerprint
// per WireGuard address and a local DNS endpoint. Pins never leave the router.
type managedPolicy struct {
	Desktop         string            `json:"desktop,omitempty"`
	AllowPeerGrants bool              `json:"allow_peer_grants,omitempty"`
	AcceptOuterSNI  bool              `json:"accept_outer_sni,omitempty"`
	AuthGroup       string            `json:"auth_group,omitempty"`
	LocalControl    bool              `json:"local_control,omitempty"`
	Profile         Profile           `json:"profile"`
	Interface       string            `json:"interface"`
	PeerHash        map[string]string `json:"peer_sha256"`
	RouterDNS       string            `json:"router_dns"`
}

func (p managedPolicy) valid() bool {
	if p.AuthGroup != "" && !clean(p.AuthGroup, 64) {
		return false
	}
	if !p.Profile.valid() || len(p.Profile.Devices) != len(p.PeerHash) || len(p.Profile.Domains) != 1 || !strings.HasPrefix(p.Profile.Domains[0], "*.") {
		return false
	}
	u, _ := url.Parse(p.Profile.Server)
	if p.Desktop != "" && (!p.Profile.matches(p.Desktop) || strings.ToLower(p.Desktop) != p.Desktop || !validDNS(p.Desktop)) {
		return false
	}
	zone := strings.TrimPrefix(p.Profile.Domains[0], "*.")
	if !strings.HasSuffix(strings.ToLower(u.Hostname()), "."+zone) || !regexp.MustCompile("^nwg[0-9]+$").MatchString(p.Interface) {
		return false
	}
	seen := map[string]bool{}
	for _, addr := range p.Profile.Devices {
		pin := p.PeerHash[addr]
		hash, err := hex.DecodeString(pin)
		if err != nil || len(hash) != sha256.Size || seen[pin] || p.RouterDNS == addr {
			return false
		}
		seen[pin] = true
	}
	ip, err := netip.ParseAddr(p.RouterDNS)
	return err == nil && ip.Is4() && ip.IsPrivate()
}

func loadManaged(dir string) (*managedPolicy, error) {
	path := filepath.Join(dir, "managed.json")
	fi, err := os.Lstat(path)
	if os.IsNotExist(err) {
		return nil, nil
	}
	if err != nil || !fi.Mode().IsRegular() || fi.Mode().Perm()&0077 != 0 || fi.Size() > 8192 {
		return nil, errors.New("invalid policy file")
	}
	data, err := os.ReadFile(path)
	if err != nil {
		return nil, err
	}
	var policy managedPolicy
	d := json.NewDecoder(bytes.NewReader(data))
	d.DisallowUnknownFields()
	if !json.Valid(data) || d.Decode(&policy) != nil || !policy.valid() {
		return nil, errors.New("invalid policy")
	}
	return &policy, nil
}

func (p managedPolicy) matchesPeer(out []byte) bool {
	matched := map[string]bool{}
	for _, line := range strings.Split(string(out), "\n") {
		f := strings.Fields(line)
		if len(f) != 2 || !strings.HasSuffix(f[1], "/32") {
			continue
		}
		addr := strings.TrimSuffix(f[1], "/32")
		pin, ok := p.PeerHash[addr]
		if !ok {
			continue
		}
		hash := sha256.Sum256([]byte(f[0] + "\n"))
		if hex.EncodeToString(hash[:]) != pin || matched[addr] {
			return false
		}
		matched[addr] = true
	}
	return len(matched) > 0 && len(matched) == len(p.PeerHash)
}
func (p managedPolicy) verify() bool {
	addrs, err := net.InterfaceAddrs()
	if err != nil {
		return false
	}
	found := false
	for _, a := range addrs {
		prefix, e := netip.ParsePrefix(a.String())
		if e == nil && prefix.Addr().String() == p.RouterDNS {
			found = true
			break
		}
	}
	if !found {
		return false
	}
	ctx, cancel := context.WithTimeout(context.Background(), 2*time.Second)
	defer cancel()
	out, err := exec.CommandContext(ctx, "/opt/bin/wg", "show", p.Interface, "allowed-ips").Output()
	return err == nil && p.matchesPeer(out)
}
