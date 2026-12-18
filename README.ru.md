# KeenWG

![KeenWG — локальное управление сетью](docs/media/hero-light.svg)

[English](README.md) · **Русский** · [Deutsch](README.de.md)

[Скачать APK](https://github.com/apex-intellect/keenwg/releases/latest) · [Начало работы](#быстрый-старт) · [Безопасность](SECURITY.md)

[![Release](https://img.shields.io/github/v/release/apex-intellect/keenwg)](https://github.com/apex-intellect/keenwg/releases/latest)
[![CI](https://github.com/apex-intellect/keenwg/actions/workflows/verify.yml/badge.svg)](https://github.com/apex-intellect/keenwg/actions/workflows/verify.yml)
[![License](https://img.shields.io/github/license/apex-intellect/keenwg)](LICENSE)
![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84)

KeenWG — локальная Android-панель для Keenetic и Netcraze. Она объединяет управление WireGuard-доступами, ручной выбор XKeen/VLESS-подключения, маршруты Xray, IP-исключения, статические адреса, диагностику и резервное копирование. Облачного аккаунта и внешнего управляющего сервера нет.

Проект разрабатывают [Apex Intellect](https://apex-intellect.ru/) и участники сообщества. Официальный исходный код, релизы и трекер находятся только в репозитории [`apex-intellect/keenwg`](https://github.com/apex-intellect/keenwg); ведущий разработчик — [@th-notorious](https://github.com/th-notorious).

Линейка 2.x оставляет только один защищённый путь управления XKeen: локальный компонент на роутере (в технической документации — Companion) по HTTPS с точным pin сертификата и отдельным отзываемым токеном каждого телефона. В приложении это называется просто «защищённый доступ». Старый самостоятельный HTTP-сервис удалён.

## Экраны приложения

<p align="center">
  <picture><source media="(prefers-color-scheme: dark)" srcset="docs/media/overview-dark.png"><img src="docs/media/overview-light.png" alt="Overview — router setup required" width="31%"></picture>
  <picture><source media="(prefers-color-scheme: dark)" srcset="docs/media/system-dark.png"><img src="docs/media/system-light.png" alt="System — local router management" width="31%"></picture>
  <picture><source media="(prefers-color-scheme: dark)" srcset="docs/media/add-dark.png"><img src="docs/media/add-light.png" alt="WireGuard access form" width="31%"></picture>
</p>

Снимки Android-эмулятора без подключённого роутера: без приватных ключей и выдуманной статистики.

## Возможности

**Система → [Рабочий VPN](docs/OPENCONNECT.md)** — пауза рабочего маршрута без завершения сеанса и выбор устройств WireGuard для закреплённого профиля. Экспериментальная функция для владельца роутера. Нужны Companion 2.3.6 и отдельный пакет OpenConnect в Entware.

Обновлённый интерфейс: слоновая кость и графит, светлая и тёмная темы, плавающая полупрозрачная навигация, единые компоненты и отступы. Значения на экранах приходят из текущего состояния роутера; демонстрационные данные в приложение не добавлены.

Меню располагается поверх прокручиваемого содержимого и размывает фон на Android 12+; на Android 13+ добавлено лёгкое преломление у края. На Android 8–11 используется тонированная панель без размытия. Кнопки имеют единые скругления и компактные размеры с сохранением удобной области нажатия. Новый знак Route K и логотип компании выдержаны в палитре слоновой кости и графита.

- создание, включение, ротация и отзыв WireGuard-доступов;
- несколько профилей роутеров с секретами в Android Keystore;
- добавление VLESS-ссылок и URL подписок прямо в приложение с немедленной загрузкой списка;
- название, срок действия и расход трафика из совместимых с HAPP метаданных [`profile-title` и `subscription-userinfo`](https://github.com/HappDev/happ_su/blob/main/dev-docs/app-management.md);
- ручное обновление подписки, проверка узла и подтверждённый выбор страны;
- доменные правила, GeoSite, IP/CIDR-исключения и объяснение выбранного маршрута;
- статические DHCP-адреса для устройств Keenetic;
- готовые правила маршрутизации с просмотром изменений, read-back и откатом;
- зашифрованный owner-only backup/restore;
- доверенные телефоны со scope `viewer`, `operator` и `owner`;
- подписанные обновления роутерного компонента из приложения без повторного ввода пароля;
- безопасный диагностический отчёт без токенов, ключей, URL, MAC и полных IP;
- необязательная локальная история WireGuard: Collector хранит данные на роутере, Companion отдаёт их телефону по уже защищённому каналу.

Все сетевые изменения запускаются вручную. KeenWG не обновляет подписку, не меняет страну и не применяет готовые правила при открытии приложения или в фоне.

## Архитектура

```mermaid
flowchart LR
    A[Android · KeenWG] -->|HTTPS 18779<br/>exact certificate pin<br/>per-device token| C[Companion on router]
    C --> X[XKeen / Xray]
    C -->|bounded ndmq commands| K[KeeneticOS]
    A -. legacy RCI for unpaired profiles .-> K
    C -. bounded read-only HTTP<br/>private IPv4 only .-> H[WireGuard Collector]
```

Модули независимы:

- Companion — стандартный защищённый путь для подключений, маршрутов, домашних устройств, статических адресов, WireGuard-доступов, backup, диагностики и доверенных телефонов;
- XKeen/Xray нужен только для связанных с ним подключений и маршрутов;
- RCI сохранён как локальный legacy-режим для профилей без Companion и не требует повторной настройки после успешного подключения Companion;
- Collector нужен только для истории и не влияет на текущее состояние или управление. Телефон не знает его адрес или токен и никогда не подключается к нему напрямую.

## Быстрый старт

1. Скачайте подписанный APK из [последнего релиза](https://github.com/apex-intellect/keenwg/releases/latest).
2. Для установки защищённого компонента нужен Entware. Если его нет, KeenWG покажет [инструкцию сообщества XKeen](https://github.com/Corvus-Malus/XKeen) и ничего не будет форматировать или устанавливать сам. Сам XKeen необязателен: без него недоступны только связанные с ним подключения и маршруты.
3. Откройте «Система» → «Подключение к роутеру».
4. Один раз введите логин и пароль, с которыми устанавливали XKeen/Entware. Обычно это `root`, порт `222`; адрес нового профиля — `192.168.1.1`, его можно изменить на этом же экране.
5. KeenWG сам проверит роутер, при необходимости установит системный пакет `ndmq` через Entware, сохранит существующие XKeen/Xray/ASC/WireGuard и создаст для телефона отдельный отзываемый доступ. Накопители и разделы приложение не форматирует.
6. После подключения домашние устройства и все существующие WireGuard-доступы открываются без повторного ввода пароля. Если на роутере установлен штатный Collector, история WireGuard подключится автоматически: адрес и отдельный токен на телефоне не нужны.

Версии до 2.2.0 ещё не умеют принимать подписанное обновление через защищённый канал. При первом переходе KeenWG один последний раз попросит пароль роутера; следующие обновления устанавливаются из раздела «О KeenWG» → «Компонент на роутере» без пароля. Архив проверяется подписью Apex Intellect, а не только токеном телефона.

Если актуальный роутерный компонент уже установлен и его бинарник совпадает, мастер выполняет только привязку телефона: бинарник и конфигурация на роутере не перезаписываются. При несовпадении той же версии выполняется проверяемое транзакционное обновление. Обновление сохраняет identity, доверенные устройства, активный маршрут, подписки и пользовательские правила.

Подробный процесс и варианты восстановления: [настройка Companion](docs/COMPANION-SETUP.md).

## Совместимость

Физически подтверждённая платформа:

- Netcraze Hopper SE (NC-3812);
- KeeneticOS 5.01.C.1.0-0;
- ARM64 и Entware;
- XKeen 2.0 и Xray 26.3.27.

Другие ARM64-модели могут работать, но считаются experimental до прохождения полного физического цикла. MIPS/MIPSel, публичный/WAN listener Companion и автоматическая смена страны не поддерживаются. Точная матрица: [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md).

## Сборка

Требуются JDK 17 и Android SDK 35. Репозиторий содержит Gradle Wrapper 8.12.

```powershell
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Linux/macOS:

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Companion и Collector требуют Go 1.26.12:

```bash
(cd xkeen-control && go test ./... && go vet ./...)
(cd collector && go test ./... && go vet ./...)
```

Релизная проверка дополнительно запускает race detector, `govulncheck`, fuzz targets, shell lifecycle, Android lint, SBOM и secret scan. Инструкции для изменений находятся в [CONTRIBUTING.md](CONTRIBUTING.md).

## Безопасность и приватность

Не публикуйте subscription URL, VLESS URI, WireGuard private key, пароль доступа к роутеру, pairing secret, device token, backup, hostname, MAC или полный публичный IP. Для отчёта используйте только встроенный санитизированный экспорт.

- [Security policy](SECURITY.md)
- [Модель безопасности](docs/SECURITY-MODEL.md)
- [Privacy](PRIVACY.md)
- [Политика подписи APK](docs/SIGNING.md)

## Официальные сборки и зеркала

Неизменённый APK можно свободно размещать на сторонних площадках: приложение само сверяет сертификат подписи с опубликованным сертификатом Apex Intellect и показывает происхождение сборки в разделе «О KeenWG». Поэтому точное зеркало остаётся проверяемой официальной сборкой независимо от сайта загрузки.

Для изменённой сборки нужны отдельные название, иконка, application ID и ключ подписи, чтобы пользователь не спутал форк с официальным релизом. Подробности: [правила бренда и распространения](TRADEMARKS.md), [проверка подписи](docs/SIGNING.md).

## Лицензия

Исходный код — [Apache License 2.0](LICENSE). Лицензия разрешает форки и распространение; правила использования названия, иконки и обозначения официальной сборки описаны отдельно в [TRADEMARKS.md](TRADEMARKS.md). Названия WireGuard, Keenetic, Netcraze, XKeen и Xray принадлежат их владельцам; упоминание означает совместимость, а не одобрение проекта.
