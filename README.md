# V2Failover

Автономный Android VPN-клиент на базе **Jetpack Compose** и встроенного ядра **Xray-core (libXray 26.6.27)** с мониторингом доступности YouTube, Telegram и Gemini/AI Studio, автоматическим переключением серверов и сохранением рабочих узлов в архив.

**Текущая версия:** `1.2.1` (`versionCode = 4`)

## Основные возможности

- **Встроенное ядро Xray-core (`libXray`)**: автономная работа VPN без внешних приложений, поддержка Custom Xray JSON и share-ссылок (`vless://`, `vmess://`, `trojan://`, `ss://`).
- **Монитор и автопереключение**: проверка активного сервера с настраиваемым интервалом, анти-флаппинг, приоритет серверов той же страны и фоновая проверка топ-3 резервных узлов через изолированные локальные SOCKS5-порты без обрыва текущего VPN-соединения.
- **Проверка YouTube, Telegram и Gemini/AI Studio**:
  - YouTube: проверка воспроизведения и загрузки видеопотока, диагностика антибота Google / `/sorry` / `LOGIN_REQUIRED`.
  - Telegram: доступность `api.telegram.org` и TCP-подключения к дата-центрам (DC).
  - Gemini / AI Studio: определение страны глазами Google (`INNERTUBE_CONTEXT_GL`), обнаружение редиректов на `available-regions`, HTML meta/JS-редиректов и расхождений с Cloudflare GeoIP.
- **Проверка блокировки рекламы на YouTube (Вариант 1)**:
  - Определение страны глазами Google и параллельная проверка 3 рекламных доменов Google (`doubleclick.net`, `googlesyndication.com`, `adservice.google.com`).
  - Метки в карточках (`Без рекл. (RU)`, `AdBlock`, `Без рекл.+AdBlock`, `С рекл.`) и фильтр **«Без рекл.»** на вкладке «Серверы».
- **Управление подписками**: метаданные подписки (трафик, срок действия, анонсы, ссылки), обновление всех или отдельных подписок, редактирование URL/имени и удаление.
- **Поиск и фильтрация**: поиск по названию, стране и протоколу, фильтры (Избранное, С Gemini, Без рекл., Та же страна, В паузе), фильтры по странам, сортировка по пингу YT/TG/Gemini, массовая проверка по области (Все / Фильтр / Непроверенные).
- **Архив пропавших серверов**:
  - Автоматическое сохранение серверов, удалённых из подписки, если они проходили `YT + TG`, были в избранном или активны (без лимита по количеству).
  - Равноправное участие в автопереключении.
  - Настраиваемое удаление только после заданного числа дней **и** подряд идущих неудачных проверок (по умолчанию: 5 дней и 4 сбоя).
  - Режимы проверки архива: мягкий фон (раз в N часов), раз в сутки или вручную; закрепление серверов в архиве.
- **Раздельное туннелирование (Split Tunnel)**: выбор приложений для обхода или работы через VPN.

## Стек технологий

- **Kotlin** + **Jetpack Compose** + **Material 3** (адаптивная навигация: NavigationBar / NavigationRail)
- **Xray-core**: `io.github.toolshubofficial:libxray:26.6.27`
- **Локальное хранилище**: Room (схема v7, миграции `1→7`) + DataStore Preferences
- **Сеть**: OkHttp 4.10.0, Kotlin Coroutines & Flow
- **Тесты**: JUnit 4, Robolectric 4.16.1, Compose UI Test

## Структура проекта

- `app/src/main/java/com/example/core/` — ядро проверок (`ServiceProbe`), парсеры подписок и метаданных, `FailoverEngine`, `ServerArchiveManager`, `MultiOutboundBuilder`, `XrayCoreEngine`
- `app/src/main/java/com/example/data/` — Room база данных (`Entities`, `Daos`, `AppDatabase`), настройки DataStore и `FailoverRepository`
- `app/src/main/java/com/example/service/` — фоновые сервисы `V2FailoverVpnService` и `FailoverMonitorService`
- `app/src/main/java/com/example/ui/` — экраны (`MonitorScreen`, `ServersScreen`, `ArchiveScreen`, `LogsScreen`, `SettingsScreen`) и общие компоненты

## Сборка и тестирование

```bash
# Сборка debug APK
./gradlew :app:assembleDebug

# Запуск unit и Robolectric тестов
./gradlew :app:testDebugUnitTest
```

## Правило версионирования

После **любого** изменения проекта необходимо обновлять версию:

1. Увеличивать `versionCode` на `+1` в `app/build.gradle.kts`.
2. Обновлять `versionName` по принципу SemVer (`MAJOR.MINOR.PATCH`):
   - `PATCH` (`1.1.x`) — исправления ошибок и мелкие правки;
   - `MINOR` (`1.x.0`) — новые функции и заметные улучшения;
   - `MAJOR` (`x.0.0`) — крупные несовместимые изменения.
3. Обновлять текущую версию и раздел **История версий** в этом `README.md`.

## Автоматические релизы на GitHub

В проект добавлен workflow `.github/workflows/release.yml`. При каждом пуше в `main` или `master` с новой версией `versionName` GitHub Actions автоматически:

1. Собирает `debug APK` (подписывает ключом из `debug.keystore.base64`, чтобы обновления ставились поверх).
2. Вшивает точную ссылку на создаваемый релиз в `BuildConfig.GITHUB_RELEASES_URL`.
3. Подтягивает описание изменений для этой версии из раздела **«История версий»** в `README.md`.
4. Создаёт тег `v<versionName>`, публикует **GitHub Release** и прикрепляет файл `V2Failover-v<versionName>.apk`.

## История версий

### `1.2.1` (`versionCode = 4`)
- На вкладке «Монитор» добавлены метки наличия рекламы YouTube и кнопка «Избранное» (звёздочка) в верхнем баннере, карточке активного узла и списках резервных серверов.
- Добавлен workflow `.github/workflows/ci.yml` для автоматической проверки сборки и тестов на Pull Request.
- Workflow `.github/workflows/release.yml` и `ci.yml` обновлены до версий экшенов с поддержкой Node.js 24 (`actions/checkout@v6`, `actions/setup-java@v5`, `gradle/actions/setup-gradle@v6`).
- Добавлен файл `.env.example` для корректной работы Secrets Gradle Plugin.

### `1.2.0` (`versionCode = 3`)
- Добавлен GitHub Actions workflow для автоматической сборки и публикации `debug APK` в GitHub Releases при изменении версии.
- Внизу экрана «Настройки» добавлена карточка со ссылкой на релизы на GitHub (ссылка подставляется автоматически в APK, собранных GitHub Actions, либо задаётся вручную).

### `1.1.0` (`versionCode = 2`)
- Добавлена проверка блокировки рекламы на YouTube (Вариант 1: страна глазами Google + проверка 3 рекламных доменов Google), метки на вкладках «Серверы» и «Архив», фильтр «Без рекл.».
- Добавлено отображение версии приложения в настройках.
- Добавлен `README.md` с правилами версионирования и историей изменений.

### `1.0` (`versionCode = 1`)
- Базовая версия V2Failover: встроенное ядро Xray-core, мониторинг YouTube/Telegram/Gemini, автопереключение с фоновой проверкой топ-3 резервных серверов, метаданные подписок, исправления проверки Google AI Studio и диагностики YouTube, вкладка «Архив».
