# KeenWG 2.3.7 · Routing controls and Android updates

**[Android APK](https://github.com/apex-intellect/keenwg/releases/download/v2.3.7/KeenWG-2.3.7.apk)** · [Quick start](https://github.com/apex-intellect/keenwg/blob/v2.3.7/README.md) · [По-русски](https://github.com/apex-intellect/keenwg/blob/v2.3.7/README.ru.md)

### What changed

- **Devices:** find a home client by name, address or MAC. With a fixed IPv4 reservation, bypass XKeen or restore ordinary routing for new connections. The owner action checks the reservation and rule state before writing. It does not change the default route or grant work access.
- **Groups and sites:** create named lists of up to 64 entries within the request size limit. Enter one domain per line or use a leading dot for a whole zone. Choose direct or VPN routing, edit, pause or delete together. Individual sites remain searchable; built-in templates are optional. A group is submitted as one transaction, not one restart per site.
- **Work VPN (experimental):** owners can configure a WireGuard-based split profile and review devices before saving. Ordinary profiles have a reserved-device picker. Administrator-managed profiles remain locked. Only matching subdomains over IPv4 TLS/TCP 443 are supported by the wizard; no general work tunnel. [Requirements, ECH limits and recovery](https://github.com/apex-intellect/keenwg/blob/v2.3.7/docs/OPENCONNECT.md).
- **WireGuard:** connection settings show available public parameters when a private file is unavailable. Existing keys are not silently replaced. Save the original QR code or configuration securely at creation.
- **Android updates:** About can check the latest stable GitHub release. Optional daily checks notify once per new version; Android controls timing. APK download and installation require user action.

### Upgrade

1. Install the signed APK over the existing official build. The ZIP is an alternative download of the same APK. Compare the SHA-256 digest with the attached checksums and verify the signing certificate against a trusted previous build.
2. Update the ARM64 Companion separately from System before using the new controls. Its restart ends any active OpenConnect session; plan to authenticate again. Pairing is preserved. OpenConnect itself is not bundled.
3. Back up rules first. Once groups exist, older clients may not read grouped rules. Device bypass needs an existing compatible `/opt/etc/xkeen/src_exclude.lst` with private IPv4 hosts and the standard `xkeen` NAT and mangle chains. Restore normal routing before releasing an IP. Existing sessions may need to reconnect.
4. Applying site rules may briefly interrupt XKeen. Check the result before retrying. No device is automatically excluded by this update.

### Русский

В «Правилах» появились свои группы сайтов и поиск. Для устройства с закреплённым IPv4 можно включить обход XKeen и вернуться к обычным правилам. Рабочий доступ выдаётся отдельно: мастер сверяет ключи WireGuard, а обычный профиль позволяет выбрать домашнее устройство. Администраторский профиль не перезаписывается.

«Показать настройки подключения» теперь показывает доступные параметры даже без приватного файла. Перевыпуск ключа не происходит автоматически. В «О приложении» можно проверить обновление и включить уведомления о стабильных версиях.

Установите APK поверх официальной версии, затем обновите Companion в «Системе». Перед изменением правил сделайте резервную копию. При перезапуске Companion рабочая сессия завершится, потребуется повторный вход. Применение правил сайтов может кратковременно прервать работу XKeen.
