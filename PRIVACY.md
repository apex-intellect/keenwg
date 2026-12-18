# Privacy

KeenWG is local-first. It has no analytics, advertising SDK, crash-upload service, account system or maintainer-operated backend.

Work VPN (optional): the router stores profile names, HTTPS gateways, protocols, DNS suffixes and device IPv4 addresses. Only owners can read or change them. A login or session cookie is sent to the trusted router over pinned HTTPS for the requested session. It is not saved in a profile or returned by the API. Work DNS requests and matching TCP traffic go through the selected VPN. Ordinary DNS from the selected devices is forwarded by the local relay to the router resolver; client-specific DNS policies may differ. Use this feature only with authorization from your organization.

The Android app stores router profiles, encrypted credentials and generated WireGuard configurations in its private storage. Companion stores bounded operational state, certificate identity and hashed device credentials on the router. The optional Collector stores bounded local WireGuard history. Network requests go only to the router and to connection sources explicitly configured by the owner.

Managed work access also stores device public-key fingerprints and authorized IPs locally on the router. The app reads the WireGuard roster on request and compares revision-specific checks before labeling authorized devices. Private WireGuard keys are not used by this feature.

Subscription URLs, VLESS URIs, UUIDs, routing keys and raw Xray configuration are processed by Companion and are not returned through the Android control API. Android’s share sheet receives an exported file only after the user explicitly chooses to share it.

The sanitized support report excludes credentials, URLs, UUIDs, peer keys, hostnames, MAC addresses and full IP addresses. Review both TXT and JSON before sharing; the selected third-party app applies its own privacy policy.

Uninstalling the Android app removes its private storage according to Android behaviour. Companion uninstall preserves identity and user state by default so an accidental reinstall does not destroy pairing or routing data; explicit data removal is a separate administrative action.
