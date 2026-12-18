# Work VPN · OpenConnect (experimental)

KeenWG controls one router-side session at a time. This is not a second Android VPN. Use it only with an approved gateway that permits split routing and router-based access. Never share an individual work account with other devices or users. Do not use this mode if your organization requires a managed endpoint, its own client or a full tunnel.

## Prerequisites

- Matching Android and Companion builds, paired with owner access. Older signed Companion assets do not expose this feature.
- Linux ARM64 router with Entware OpenConnect in `/opt/sbin` or `/opt/bin`, trusted CA certificates, and `/opt/sbin/ipset` and `/opt/sbin/iptables`. Needs set timeouts, match-set, comment, NAT REDIRECT and original TCP destination support.
- An IPv4 VPN session with at least one gateway-provided DNS resolver. Web traffic requires TLS over IPv4 TCP port 443 with a visible matching SNI. Optional direct RDP is described below. No UDP/QUIC, IPv6, direct IP access or automatic discovery. ECH is denied unless explicitly enabled for a managed policy.
- Reserved IPv4 addresses on active brN or nwgN interfaces. Source IP filtering is not user authentication. Use a trusted network; avoid guest networks, shared or reassignable IPs.
- Each selected client must use that interface's router address as DNS. Browser secure DNS, Private DNS, other resolvers and previously cached answers can bypass the relay. The 198.19.0.0/16 synthetic range must be unused and routed to this router, including over any remote WireGuard client. Check for conflicts with other proxies.

## WireGuard wizard

Open **System → Work VPN → VPN settings & devices** with an owner pairing. You can inspect the gateway and domain during a session. End the work session before saving a new profile, then sign in again. Changing an individual grant in **Choose devices** does not require disconnecting. An administrator-provisioned `managed.json` takes precedence: its gateway, network scope and policy cannot be replaced from Android.

1. Choose a protocol and the HTTPS gateway. Add one to 32 work domains, one per row. Each entry is **subdomains only**: `example.org` adds `*.example.org`, not the apex. The VPN gateway is always excluded, even when it falls under a listed domain. It can be hosted separately. Do not list a whole zone just to reach one computer.
2. Choose the router WireGuard interface, verify its DNS address, then select up to eight distinct enabled peers with private IPv4 /32 assignments. Use that router DNS on each client. Review any login group and leave ECH compatibility off unless you accept the limitations below.
3. Decide whether future grants may extend beyond the initial selection. Review and save. Companion checks live public keys and addresses. Saving does **not** sign in. Sign in separately, with approval from your organization.

The wizard writes a private `owner.json` in the workvpn directory, including key fingerprints and current grants. This **replaces the active profile list**. Ordinary profiles in `profiles.json` stay on disk but are not used in this mode. To return to ordinary profiles, an administrator must disconnect, securely archive the owner policy outside the active directory and restart Companion. Review the old profiles before reconnecting. Never commit router state or credentials.

## Configure an ordinary profile

Use the reserved-device picker or enter individual addresses below. This mode is based on source IP, not a WireGuard key. Do not assign a shared device to an individual work account. The LAN picker does not extend an existing managed WireGuard policy.

1. Open **System → Work VPN** and add a profile. Choose a protocol advertised by the installed OpenConnect, e.g. AnyConnect or GlobalProtect. The fallback list is for editing only; refresh after installing the client.
2. Enter an HTTPS gateway such as `https://vpn.example.org:443`, domains and individual client IPv4 addresses. Use `*.example.org` for subdomains only or `example.org` to include the root. The gateway hostname is excluded. No default route or general corporate subnet is installed.
3. Save, verify the displayed gateway, and connect with a username and password or an authorized session cookie. No interactive browser SSO, additional challenge dialog or client certificate import is provided. Disconnect before editing or changing profiles. New sessions after restart require signing in again.
4. Pilot with one device and a separate management path. Verify a work hostname, a public hostname, public egress, another unaffected device, and disconnect. Do not rely on this feature until tested on the target firmware.

## Pause or end a session

Under **System → Work VPN**, turn **Work route** off to close current work connections and block matched DNS lookups for the selected devices. Other domains keep using ordinary DNS. Turn it back on to resume while the original session is valid. A new login starts with routing enabled. If a browser cached a failed DNS lookup, retry after its cache expires.

**End VPN session** stops OpenConnect and removes the redirects. This is different from pause: DNS returns to normal and a subsequent login may require MFA. Installing a new Companion also ends the active session.

## Managed WireGuard-only deployment

The router administrator can put a private `managed.json` in `/opt/etc/keenwg/workvpn` (directory 0700, file 0600, both owned by root) before Companion starts. It replaces editable profiles with a read-only policy. The owner can still connect and disconnect. Example structure (replace both example addresses and the fingerprint):

```json
{
  "profile": {
    "name": "Office",
    "server": "https://vpn.example.org:443",
    "protocol": "anyconnect",
    "domains": ["*.example.org"],
    "devices": ["10.8.0.2"]
  },
  "interface": "nwg0",
  "peer_sha256": {"10.8.0.2": "<SHA-256 of the base64 public key line including its LF>"},
  "router_dns": "192.168.1.1",
  "local_control": false,
  "allow_peer_grants": false,
  "accept_outer_sni": false
}
```

The optional `auth_group` selects the login form group. Each address must match exactly one pinned /32 on this WireGuard interface. Companion checks the pins before login and during lease renewal. If either check fails, the whole session is refused or stopped. The DNS redirect accepts the WireGuard interface address and the configured local router address only. The client must route its DNS address and the synthetic range through WireGuard. The public domain apex and the gateway are excluded.

Only when explicitly enabled, `local_control` provides a root-local Unix socket (`control.sock`, 0600) inside that directory. Session commands are `status`, `disconnect` and `cookie <session-cookie>`, each newline-terminated. Pass the cookie on stdin only via a trusted local tool. Do not log, store, paste or include session cookies in arguments. There is no automatic login after a reboot, expiry or revocation; OpenConnect may reconnect while the session is valid.

### Transfer an administrator profile to app management

This is a one-time change in authority, not part of an upgrade. Only proceed if **all paired owners** are trusted to change the gateway, domain, work devices and optional RDP host. Review owner pairings and back up the private directory first. With a matching Companion, end the work session, then have the router administrator send the newline-terminated command `delegate-owner` over the existing local control socket. This command is not accepted over HTTP. If local control is disabled, leave the policy locked pending administrator review.

On `delegated`, refresh Work VPN. Companion retains the effective grants (including revocations), enables *future* verified grants, and disables local control. No session starts and no new peer is granted access. The old policy is archived as `managed.pre-owner.json`; the old `access.json`, if present, is not used by the new `owner.json`. Conflicting files, active sessions or changed pins block transfer. After an interrupted operation inspect the files before retrying. For rollback, stop Companion, archive the owner file securely and reconcile all grants made or revoked since transfer **before** restoring the original managed policy and matching access file.

### Direct Remote Desktop (optional)

Multiple domains and independent computers require both the updated app and Companion (not available in 2.3.9). Earlier profiles load without rewriting. Older Companions keep the single-domain wizard and require the gateway and PC to be under that domain. After saving the new format, older apps cannot overwrite it. For administrator policies, use `"desktops": ["pc.office.local", "pc2.branch.test"]` or `"desktops": []` for the new format without RDP. Do not combine with legacy `desktop`.

In the owner wizard, select **Direct Remote Desktop** only if approved for direct RDP. Add up to eight exact DNS names. With a single web domain, a short name is expanded under that domain; with several, enter full names. Check the preview. Use the same full name in Windows App without an RD Gateway for direct RDP. If a separate RD Gateway is mandatory, use the configuration supplied by IT instead.

All selected WireGuard peers can use all listed computers on TCP 3389. Adding a computer enables its exact DNS lookup and RDP only, not HTTPS or other hosts in its domain. Independent web rules still apply. The relay requires a recent answer from VPN DNS for this peer and name, plus an X.224 connection request. It dials the address from that answer only. There is no WAN listener, subnet route or UDP support. Pausing, ending the session or revoking a peer closes the relevant streams. Credentials for Windows stay in the RDP client. Disable this option to return to web-only access.

### WireGuard access

Use **Choose devices** to load the WireGuard roster on demand. A confirmed switch changes only the work route for that peer, not the WireGuard key itself. Revoking closes that peer’s work streams. The owner can revoke all devices, including the last one. Only authorized devices may use the same work account.

By default only the original pinned peers can be re-enabled. If the administrator explicitly sets `allow_peer_grants` to true, the owner can select other enabled single-address peers on the same WireGuard interface, up to eight authorized devices. Grants require an exact live public-key and IPv4 /32 match. Revocations are possible by address even if the peer is gone. A key change requires revocation and an explicit new grant. No key is automatically granted access when it takes over an address.

The base profile and gateway stay read-only. The active selection persists separately in `access.json` (0600), bound to the managed policy. When changing the base policy, stop Companion, back up both files and explicitly reconcile the authorized list. A stale access file blocks login; removing that file restores the original pins on restart, including previously revoked ones. Do not remove it for a routine upgrade.

### Browsers that advertise ECH

The optional managed-only `accept_outer_sni` setting treats the visible server name as the routing authority even when the browser sends an ECH extension. The name must match the synthetic destination and the policy. Only a recent A lookup through the VPN by this specific WireGuard peer permits forwarding, to a numeric address returned by that lookup. A failed lookup, session change or two minutes without a fresh answer invalidates the peer's permission. This supports browsers sending GREASE ECH, but cannot distinguish GREASE from genuine ECH, validate a hidden inner hostname, or enforce application-layer paths. Keep the setting off if inner-name assurance is required. No TLS certificates are installed on clients.

## Remember sign-in on Android

Only if permitted by your organization, turn on **Remember sign-in on this phone** in the login dialog. Keep the screen open until the session is confirmed. The login is encrypted on the phone, not saved on the router. Changing the gateway, protocol or paired router prevents reuse. Choose **Forget saved sign-in** in the login dialog to erase it. Do not select this for a password containing an OTP. Cookies are never saved. You still start each session explicitly and complete MFA when required.

An unconfirmed status is not a disconnect: the screen retries read-only status checks without repeating any sign-in request. The five-minute initial connection deadline and the OpenConnect reconnection window do not limit the lifetime of a healthy tunnel. The gateway may impose its own idle and session limits.

## Scope and failure behavior

The owner-only `/v1/work-vpn` endpoint stores up to 16 profiles, each with up to 32 suffixes and 8 devices. The session secret is passed on stdin and is never part of the stored JSON. The router and the gateway must both be trusted.

The script-tun child uses a userspace TCP/IP stack. For selected sources, local DNS on port 53 is redirected to 10535. Unmatched questions are relayed to 127.0.0.1:53, which may change per-client DNS filtering. Matched A questions use only the tunnel DNS, returning short-lived synthetic addresses. TCP port 443 (and 3389 only when explicitly configured) to those addresses is redirected to 10536. For HTTPS the relay checks that the visible TLS ClientHello SNI matches the mapped hostname. Missing SNI and non-TLS traffic on 443 are rejected. There is no TLS termination or inspection of encrypted content.

The separate Linux workpilot helper is for a short test via SSH only. It binds loopback port 19443 for one exact TLS name, never installs firewall rules or intercepts client DNS, and never starts a second Companion. Offline mode has no upstream dialer. A real pilot requires an authorized AnyConnect login and the same exact host check. It is not a permanent VPN.

The normal disconnect path removes per-session redirects and sets. If Companion dies, set membership expires within 30 seconds after the last renewal; inactive rule references may remain. Once disconnected, DNS reverts to normal, including for previously matched names. This is not a kill switch. No live router or corporate login is required by the automated tests.
