# KeenWG 2.3.6 · Work VPN

- **System → Work VPN**: manage an optional router-side OpenConnect session. Only the owner can change it.
- Pause and resume the work route without signing out. Ending a session is a separate, confirmed action.
- Managed WireGuard profiles: choose which authorized devices may use the route. Revocations close existing work streams for that device. New grants outside the pinned list require explicit router configuration.
- Experimental: IPv4 TLS on TCP 443 with a matching visible hostname, not a general-purpose corporate VPN. See [setup, policy and limits](https://github.com/apex-intellect/keenwg/blob/v2.3.6/docs/OPENCONNECT.md).

Requires the matching Companion and a separately installed Entware OpenConnect client. Updating Companion ends any active work session; plan for a new sign-in and MFA.

## По-русски

- **Система → Рабочий VPN**: управление OpenConnect на роутере для владельца.
- Рабочий маршрут можно поставить на паузу и включить снова без выхода из действующего сеанса.
- Для закреплённого профиля можно выбрать ключи WireGuard и отозвать доступ у отдельного устройства. Выбор сохраняется на роутере.
- Экспериментальная функция для HTTPS по IPv4 (TCP 443). Нужны Companion 2.3.6 и пакет OpenConnect из Entware. Обновление Companion завершает рабочий сеанс. Подготовьтесь к повторному входу и MFA.
