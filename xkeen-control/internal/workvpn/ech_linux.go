package workvpn

import (
	"net"
	"net/netip"
	"time"
)

// Only the configured WireGuard peer that requested this exact work name
// can use its DNS answer. Never dial an address supplied by the browser.
type grantKey struct{ peer, host string }
type dnsGrant struct {
	ip      netip.Addr
	expires time.Time
}

func (r *relay) noteAnswer(source net.Addr, host string, ips []string, err error) {
	peer, _, e := net.SplitHostPort(source.String())
	if e != nil || !r.workName(host) || !r.allow(source) {
		return
	}
	key := grantKey{peer, host}
	r.mu.Lock()
	defer r.mu.Unlock()
	delete(r.grants, key)
	if err != nil {
		return
	}
	if len(r.grants) >= 4096 {
		now := time.Now()
		for k, g := range r.grants {
			if !now.Before(g.expires) {
				delete(r.grants, k)
			}
		}
		if len(r.grants) >= 4096 {
			return
		}
	}
	for _, str := range ips {
		ip, e := netip.ParseAddr(str)
		if e != nil || !ip.Is4() || !ip.IsGlobalUnicast() || ip.As4()[0] == 0 || (ip.As4()[0] == 198 && ip.As4()[1] == 19) {
			continue
		}
		// Bound browser DNS caching separately from the synthetic DNS TTL.
		r.grants[key] = dnsGrant{ip, time.Now().Add(2 * time.Minute)}
		return
	}
}

func (r *relay) echDestination(source net.Addr, host string) string {
	if !r.acceptOuterSNI || !r.profile.matches(host) {
		return ""
	}
	return r.freshDestination(source, host)
}

func (r *relay) freshDestination(source net.Addr, host string) string {
	if !r.workName(host) || !r.allow(source) {
		return ""
	}
	peer, _, err := net.SplitHostPort(source.String())
	if err != nil {
		return ""
	}
	r.mu.Lock()
	grant := r.grants[grantKey{peer, host}]
	r.mu.Unlock()
	if !grant.ip.Is4() || !time.Now().Before(grant.expires) {
		return ""
	}
	return grant.ip.String()
}
