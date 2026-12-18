# Privacy

KeenWG is local-first. It has no analytics, advertising SDK, crash-upload service, account system or maintainer-operated backend.

Work VPN (optional): the router stores profile names, HTTPS gateways, protocols, DNS suffixes and device IPv4 addresses. Only owners can read or change them. A login or session cookie is sent to the trusted router over pinned HTTPS for the requested session. It is not saved in a profile or returned by the API. Work DNS requests and matching TCP traffic go through the selected VPN. Ordinary DNS from the selected devices is forwarded by the local relay to the router resolver; client-specific DNS policies may differ. Use this feature only with authorization from your organization.

The Android app stores router profiles, encrypted credentials and any locally retained WireGuard configurations in its private storage. Companion stores bounded operational state, certificate identity, routing groups, device exceptions and hashed device credentials on the router. The optional Collector stores bounded local WireGuard history.

Android release checks are optional. A manual check or the opt-in periodic job reads the latest release redirect and, for newer versions, the asset listing on github.com. If unavailable, it tries the public GitHub releases API. Checks never request the APK itself. GitHub receives the request address and HTTP metadata, not router credentials, device lists or VPN profiles. The app remembers the preference and last notified version locally. After you choose Update, KeenWG downloads the release checksums and APK from GitHub and its release asset hosts. It checks the digest, package name, version and signing certificate before requesting Android installation. The temporary file is stored in private cache and removed after staging, failure or cancellation. The manual fallback opens GitHub in your browser. Disable notifications in System → Version & updates to cancel scheduled checks. Router management and configured connection sources remain separate.

On Android, **Remember sign-in on this phone** is off by default. When selected, the app stores the username and password locally after confirming the corresponding VPN session. They are encrypted with an Android Keystore key and scoped to the paired router, certificate, profile, protocol and gateway URL. Use only a reusable password, never a one-time code. Session cookies are never remembered. To remove the saved login, open that profile’s sign-in dialog and choose **Forget saved sign-in**, or remove the router pairing. Saving a password does not enable automatic sign-in or disable MFA.

Managed work access also stores device public-key fingerprints, authorized IPs and the optional full Remote Desktop host name locally on the router. The app reads the WireGuard roster on request and compares revision-specific checks before labeling authorized devices. Private WireGuard keys are not used by this feature.

Subscription URLs, VLESS URIs, UUIDs, routing keys and raw Xray configuration are processed by Companion and are not returned through the Android control API. Android’s share sheet receives an exported file only after the user explicitly chooses to share it.

The sanitized support report excludes credentials, URLs, UUIDs, peer keys, hostnames, MAC addresses and full IP addresses. Review both TXT and JSON before sharing; the selected third-party app applies its own privacy policy.

Uninstalling the Android app removes its private storage according to Android behaviour. Companion uninstall preserves identity and user state by default so an accidental reinstall does not destroy pairing or routing data; explicit data removal is a separate administrative action.
