# KeenWG 2.3.5

## Stable screens and consistent glass

- Refreshing Overview, Servers, routing rules and WireGuard lists keeps existing content in place instead of replacing it with loading placeholders. Refresh feedback occupies fixed-size controls.
- Tapping the selected tab no longer recreates its navigation entry. Removed whole-page fade transitions while preserving back navigation and section state.
- Failed background XKeen status reads keep the last displayed value with an error and disable controls; unknown state is never treated as permission to toggle the router.
- The floating menu now highlights its top and bottom edges, not its sides.
- Add device uses the same glass treatment: backdrop blur/refraction on supported Android versions, rounded shape, top/bottom highlights, native press feedback and accessible disabled state. Older Android versions retain a readable tinted fallback.
- Large-text headers scale with the system font; long secondary toolbar labels use ellipsis instead of being clipped vertically.

## Updating

Install the signed APK over the official app. These are Android UI changes; Companion **2.3.3** remains compatible. No router restart or Companion update is required. The versioned Companion package follows the standard release workflow, without Companion source changes.

## По-русски

- Убраны лишние скачки содержимого при обновлении Обзора, Серверов, Правил и списков WireGuard.
- Повторное нажатие текущей вкладки больше не пересоздаёт экран; убрано затухание всей страницы при переходах.
- Блики плавающего меню перенесены наверх и вниз.
- Кнопка «Добавить устройство» стала стеклянной, с размытием фона, преломлением на поддерживаемых устройствах и такими же бликами по краям.
- Исправлены шапки при крупном системном шрифте.

Достаточно обновить приложение. Можно оставить Companion **2.3.3**; перезапуск роутера не нужен.
