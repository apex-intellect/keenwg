# KeenWG 2.3.3

## Connection recovery

- Overview and connection screens refresh their reads when returning to the foreground or changing networks, including recovery after airplane mode.
- Catalog reads and mutations are serialized. Repeated refreshes are coalesced, and replaced reads cannot overwrite newer confirmed state.
- Stale lists and uncertain operation results are explicitly marked. Switching is blocked until state is confirmed; network recovery does not replay mutations.
- Fixed a reproducible double-active catalog state when switching from an imported key back to an XKeen subscription. Independent WireGuard connections remain untouched.

## Safer Companion control

- Only one NDM command executes at a time in Companion, with a bounded queue and existing execution timeout.
- After two command failures, Companion pauses NDM requests for 30 seconds. It never automatically retries a mutation.
- Router-management availability is reported separately from Companion process health. A management failure does not imply that WireGuard or internet forwarding has stopped.
- Sanitized diagnostics record command category, duration and result, without command arguments, configuration contents, keys or browsing history. Recent events are included in support reports.
- Public health and watchdog behavior remain compatible. No automatic router reboot has been added.

## Updating

Install the signed APK over the existing official app, then update Companion to **2.3.3** through the app's router-component update screen. The Companion changes require both updates; the APK alone does not update the router automatically. Existing profiles, keys, pairing and routing configuration are preserved by the update workflow.

This release improves fault containment, recovery and diagnostics. It does **not** establish a fix for the underlying router-firmware NDM stall. Collector retains its existing independent timeout and backoff policy. No firmware upgrade or WireGuard-server migration is included.

## По-русски

- Исправлено восстановление состояния после смены сети и авиарежима.
- Устранена воспроизведённая двойная отметка активности при переходе с ручного ключа на подписку XKeen.
- Добавлены ограничение запросов к управлению роутером, пауза после ошибок и безопасная диагностика.
- Сначала обновите приложение, затем Companion до **2.3.3**. Автоперезагрузки роутера нет; первопричина зависания NDM пока не установлена.
