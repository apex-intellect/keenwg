# KeenWG 2.3.8 · Work VPN settings

**[Android APK](https://github.com/apex-intellect/keenwg/releases/download/v2.3.8/KeenWG-2.3.8.apk)** · [English](https://github.com/apex-intellect/keenwg/blob/v2.3.8/README.md) · [Русский](https://github.com/apex-intellect/keenwg/blob/v2.3.8/README.ru.md) · [Deutsch](https://github.com/apex-intellect/keenwg/blob/v2.3.8/README.de.md)

### What changed

- **System → Work VPN → VPN settings & devices.** Inspect the gateway and work domain while connected. Review changes to an owner profile before saving. Changing a profile requires ending the session; granting or revoking a verified WireGuard peer does not.
- **Direct Remote Desktop**, off by default. Allow one verified computer name under the work domain over TCP 3389 for all selected peers. Requires the router DNS and an organization that permits direct RDP. No general corporate subnet route or RD Gateway is created.
- **Remember sign-in** is optional. Reusable credentials are encrypted on this phone and bound to the router, profile and gateway. Session cookies are never saved. MFA still applies.
- **Status recovery.** A lost response triggers bounded read-only checks, not another sign-in or a duplicate route change.

### Upgrade

Install the signed APK over the official app. Back up the router configuration, then update Companion to 2.3.8. A running work session will end. Sign in again after the update. Administrator profiles remain locked unless explicitly [transferred by the router administrator](https://github.com/apex-intellect/keenwg/blob/v2.3.8/docs/OPENCONNECT.md#transfer-an-administrator-profile-to-app-management). Review **all** paired owners before transferring. No extra device is granted access automatically.

### Русский

В разделе «Система → Рабочий VPN → Настройки VPN и устройств» видны сервер и домен. Владелец может менять свой профиль и управлять доступом ключей WireGuard. Прямой RDP к одному ПК включается отдельно для всех выбранных устройств. Сохранение логина и пароля на телефоне — по желанию. После сбоя связи приложение повторно запрашивает статус без повторного входа.

Установите APK поверх официальной версии. После резервного копирования обновите Companion до 2.3.8. Рабочий сеанс завершится, потребуется повторный вход. Закреплённый профиль остаётся защищённым, пока администратор не передаст его под управление приложения. Передача даёт право редактирования всем сопряжённым владельцам и не добавляет новых пользователей WireGuard.
