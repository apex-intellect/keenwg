# KeenWG 2.3.10 · Work VPN: separate web and Remote Desktop rules

**[Download APK](https://github.com/apex-intellect/keenwg/releases/download/v2.3.10/KeenWG-2.3.10.apk)** · [Setup guide](https://github.com/apex-intellect/keenwg/blob/v2.3.10/docs/OPENCONNECT.md)

In **System → Work VPN → VPN settings & devices**, you can now:

- Set the VPN gateway independently of up to 32 web domains. Each web rule covers subdomains only. The VPN gateway is excluded.
- Add up to eight exact Remote Desktop names, even in unrelated domains. Adding a PC enables its DNS lookup and RDP over TCP 3389, not web access to its domain.
- Review the web rules, computers and WireGuard keys before saving. Every selected key gets access to every listed PC.

**Upgrade:** Install the APK over the official app, back up your configuration and update Companion to 2.3.10 from the app. Updating Companion ends the work session. Edit the profile before signing in again. Older profiles load without conversion; an older app cannot overwrite the new format.

For approved direct RDP, use the full computer name in Windows App **without an RD Gateway**. Use the router as DNS. If your organization requires an RD Gateway, use its instructions instead.

### Русский

В разделе **Система → Рабочий VPN → Настройки VPN и устройств** теперь можно указать до 32 доменов для сайтов и до 8 отдельных ПК для RDP. Адрес VPN-сервера может относиться к другому домену.

Правила для сайтов охватывают только поддомены. Добавление ПК разрешает его DNS-запрос и RDP по TCP 3389, но не открывает его домен для сайтов. Все выбранные ключи WireGuard получают доступ ко всем ПК из списка.

**Обновление:** установите APK поверх официальной версии, сделайте резервную копию настроек и обновите Companion до 2.3.10 из приложения. Рабочий сеанс завершится. Проверьте и сохраните настройки, затем войдите снова. Старые профили сохраняются.

Если прямой RDP разрешён, укажите в Windows App полное имя ПК без шлюза удалённых рабочих столов. Для DNS используйте роутер.

### Deutsch

Unter **System → Work VPN → VPN settings & devices** lassen sich bis zu 32 Webdomains und acht einzelne RDP-Rechner unabhängig vom VPN-Gateway konfigurieren. Webregeln gelten nur für Subdomains. Alle ausgewählten WireGuard-Geräte erhalten RDP-Zugriff auf alle aufgeführten Rechner (TCP 3389).

APK installieren, Konfiguration sichern und Companion in der App auf 2.3.10 aktualisieren. Das Update beendet die Arbeitssitzung. Einstellungen prüfen und anschließend erneut anmelden.
