# KeenWG 2.3.4

## Accurate connection status

- Overview no longer reports a limited connection just because no router-management command has run recently. Passive `unknown` and `stale` states are not connection failures.
- Confirmed router-management failures still show a warning. A failed Companion request remains an error; this change does not hide communication failures or add background router commands.
- Separately imported XKeen keys now display correctly on Overview, including gRPC keys with an `owned-` identifier. Validation remains strict, and these keys are still activated through the catalog API.
- A failed XKeen status read now asks you to refresh instead of claiming the VPN server is unavailable.

## Updating

Install the signed APK over the existing official app. These fixes are in the Android app and work with Companion **2.3.3**; updating Companion or restarting the router is not required for them. The release includes a versioned Companion bundle for the standard installation workflow, with no Companion code changes from 2.3.3.

## По-русски

- Убрано ложное «Подключение ограничено» при запуске и после паузы: отсутствие свежей проверки само по себе не означает сбой.
- Сохранены предупреждения о реальном отказе управления роутером и ошибках связи с Companion.
- Исправлено отображение отдельно добавленных ключей XKeen, включая gRPC.
- Ошибка чтения статуса больше не выдаётся за недоступность VPN-сервера.

Достаточно обновить приложение поверх установленного. Для этих исправлений можно оставить Companion **2.3.3**; перезапуск роутера не нужен.
