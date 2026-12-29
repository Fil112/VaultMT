# 🗺️ Дорожная карта VaultMT (Roadmap)

Добро пожаловать в публичную дорожную карту экосистемы экономики **VaultMT** от **MT Studio**! Здесь собрана история всех выпущенных версий и планы развития собственного API нового поколения (clean-room альтернативы Vault без нарушения сторонних лицензий).

Легенда статусов:

- ✅ — Версия выпущена (Релиз)
- 🔄 — Версия в активной разработке
- ⏳ — Запланировано на будущее
- 🟢 — Функция полностью готова
- 🟡 — Функция в процессе разработки
- ⚪ — Ожидает начала разработки

---

## ✅ VaultMT v0.0.1-A — Alpha [РЕЛИЗ • 2026-05-23]

Первая публичная альфа-сборка.

- 🟢 Базовое экономическое API и ядро для Paper / Folia.
- 🟢 Гибридная архитектура провайдеров.
- 🟢 Ориентация на многопоточные окружения.

## ✅ VaultMT v0.0.2-A [РЕЛИЗ • 2026-05-24]

- 🟢 Добавлены новые команды управления экономикой.

## ✅ VaultMT v0.0.3-A [РЕЛИЗ • 2026-05-24]

- 🟢 Поддержка `/emt give`, `/emt set`, `/emt take` для оффлайн-игроков.
- 🟢 Команда переводов `/emt pay`.
- 🟢 Базовая поддержка **PlaceholderAPI**.
- 🟢 Команда перезагрузки `/emt reload` и исправления багов.

## ✅ VaultMT v0.0.4S [РЕЛИЗ • 2026-05-25]

- 🟢 Добавлена конфигурация локализации.
- 🟢 Поддержка версий 1.16+.
- 🟢 Добавлена поддержка баз данных.

## ✅ VaultMT v0.0.4 [РЕЛИЗ • 2026-06-01]

- 🟢 Исправлены проблемы локализации (`Fix Lang`).

## ✅ VaultMT v1.0.0 Pre1 [PRE-RELEASE • 2026-06-12]

- 🟢 Поддержка нескольких валют.
- 🟢 Комиссия на переводы.
- 🟢 Логирование операций и команда просмотра истории.
- 🟢 Расширенные плейсхолдеры PlaceholderAPI.

## ✅ VaultMT v1.0.0 Pre2 [PRE-RELEASE • 2026-06-14]

- 🟢 Переход на `CompletableFuture` (асинхронные операции).
- 🟢 Добавлена поддержка **Sponge**.
- 🟢 Расширена поддержка версий Minecraft (1.8–26.2).

## ✅ VaultMT v1.0.0 Pre3 [PRE-RELEASE • 2026-06-16]

- 🟢 Улучшен перевод плагина.
- 🟢 Добавлена поддержка **BungeeCord**, **Waterfall** и **Velocity**.

## ✅ VaultMT v1.0.0 [РЕЛИЗ • 2026-06-18]

- 🟢 Система динамического (прогрессивного) налога.
- 🟢 Лимиты переводов и чёрный список транзакций.
- 🟢 Доработана поддержка Sponge, Velocity и BungeeCord.

## ✅ VaultMT v1.1.0 [РЕЛИЗ • 2026-07-22]

- 🟢 Поддержка Bukkit-версий начиная с 1.0.
- 🟢 Добавлено VMTAPI.

## ✅ VaultMT v1.2.0 [РЕЛИЗ • 2026-12-29]

Крупное обновление: мультимодульная архитектура, Redis, полноценные прокси, стабильность и официальный мост для QuickShop-Hikari.

- 🟢 **Мультимодульный проект:** ядро `VaultMT` (`Java 11+`, MT Software License Agreement с разделом 12) и отдельный мост `VaultMT-Hikari-Bridge` (`Java 17+`, `AGPL-3.0-only`).
- 🟢 **Redis Pub/Sub слой** (`RedisCachedProvider` / `RedisManager`): кэширование поверх SQLite/MySQL, фильтр self-echo, автопереподключение и упорядоченная публикация.
- 🟢 **Событие и шлюз:** `VaultMTBalanceChangeEvent` и `BridgeGateway` / `BridgeProcessor`.
- 🟢 **Полноценные BungeeCord и Velocity:** жизненный цикл `Provider`, защищённая ретрансляция `vaultmt:main` (блок спуфинга от клиентов), таймер офлайн-налога и команда `/vaultmtproxy` (`/vmtp`).
- 🟢 **Настоящая поддержка Folia:** `AsyncScheduler` / `GlobalRegionScheduler` в `PlatformUtil` и `folia-supported: true` в обоих модулях.
- 🟢 **Стабильность транзакций:** атомарные SQL-операции (`deposit`/`withdraw`/`setBalance`/`createAccount`), защита от `NaN`/`Infinity`/отрицательных сумм, исправлен дедлок офлайн-налога в SQLite, единый SQL-запрос `/emt stats`.
- 🟢 **Логи, конфиг и изоляция:** `LoggableProvider.unwrap(...)` (работает с SQLite, MySQL и поверх Redis), исправлены пути `economy.*`, регистрация `PlayerJoin`, права обычных игроков на `/emt balance` и `/emt pay`, корректный `close()` при остановке, relocation shaded-зависимостей в `mt.vault.libs.*`.
- 🟢 **QuickShop-Hikari Bridge:** динамический `VaultMT.getProvider()`, перерегистрация через 2 тика, валидация `QUser`/`UUID`, null-safe проверка `economy-type`, поддержка `1.20`–`26.4.1` (подтверждена совместимость с QuickShop-Hikari `6.2.0.11` и `6.3.0.6`).
- 🟢 **GitHub Actions CI, Dependabot, шаблоны Issue/PR, публикации на GitHub Releases и Modrinth** (включая `26.3`–`26.4.1`).

---

## ⏳ VaultMT v1.3.0 — Economy API v2 & QoL [ПЛАНИРУЕТСЯ]

Развитие собственного API экономики (без зависимости от Vault и нарушения чужих лицензий) и улучшение удобства для игроков и админов.

- ⚪ **Выделенный модуль `vaultmt-api`:** лёгкий Maven-артефакт без БД/платформенных зависимостей + Javadoc и публикация в JitPack.
- ⚪ **Точность `BigDecimal`:** перегрузки методов экономики на `BigDecimal` с `default`-мостами для обратной совместимости с `1.2.0`.
- ⚪ **Атомарный `transfer(from, to, amount, currency, fee, reason)`:** единая SQL-транзакция для переводов (исключает потерю средств между списанием и начислением).
- ⚪ **Полноценная мультивалютность в командах и налогах:** `[валюта]` в `/emt balance/pay/give/take/set/stats`, учёт `allow-pay` и `fee` для каждой валюты, плейсхолдеры `%vaultmt_balance_<currency>%` и `%vaultmt_formatted_<currency>%`.
- ⚪ **Реестр валют (`Currency`):** метаданные `id`, `name`, `symbol`, `decimals`, `format(amount)`.
- ⚪ **Топ богатейших (`/emt top` / `/baltop`):** постраничный вывод с кэшированием и плейсхолдеры `%vaultmt_top_name_<n>%`, `%vaultmt_top_balance_<n>%`, `%vaultmt_rank%`.
- ⚪ **Tab-Completion и короткие алиасы:** автодополнение на Bukkit/Folia, Sponge, BungeeCord и Velocity + опциональные `/bal`, `/pay`, `/baltop`.
- ⚪ **Кросс-платформенная шина событий:** `VaultMT.events()` без жёсткой привязки к Bukkit `Event` (единый API для Paper, Folia, Sponge, BungeeCord и Velocity).
- ⚪ **Кросс-серверный `PAY_NOTIFY` и оффлайн-сводка:** безопасные уведомления о переводах через прокси и сводка при входе (сколько получено и сколько списано налогом в оффлайне).
- ⚪ **Проверка обновлений (`settings.check-updates`):** проверка новых релизов через Modrinth API.
- ⚪ **Паритет команд на Sponge:** добавить `/emt stats` и `/emt log`.
- ⚪ **Уборка флагов и техдолга:** убрать неиспользуемый `api.enable-vault-hook` из `config.yml`, вынести общий код в `AbstractSQLProvider`, добавить JUnit-тесты для `SQLiteProvider` и включить их в GitHub Actions.

---

## ⏳ VaultMT v1.4.0 — Permissions & Chat Meta API [ПЛАНИРУЕТСЯ]

Закрытие остальных ролей классического Vault собственным чистым API в `mt.vault.api.*`.

- ⚪ **`PermissionProvider`:** проверка/выдача прав и групп с поддержкой контекстов (`world`, `server`) и async-методов.
- ⚪ **`ChatMetaProvider`:** `getPrefix`, `getSuffix`, `getMeta`, `setMeta`.
- ⚪ **Единый реестр сервисов:** `VaultMT.economy()`, `VaultMT.permissions()`, `VaultMT.chat()` с приоритетами провайдеров (с сохранением `VaultMT.getProvider()`).
- ⚪ **Интеграция с `ChatMT`:** нативное отображение префиксов, баланса и уведомлений о транзакциях через MiniMessage / ActionBar.
- ⚪ **Расширение `VaultMT-Hikari-Bridge`:** логирование покупок/продаж QuickShop-Hikari в `mt_logs` и поддержка `tax-account`.

---

## ⏳ VaultMT v1.5.0 — Shared Accounts, Migration & Ecosystem [ПЛАНИРУЕТСЯ]

- ⚪ **Общие счета и банки (`AccountType`: `PLAYER`, `BANK`, `CLAN`, `SERVER`):** роли, права доступа участников и аудит операций.
- ⚪ **Мигратор `/emt migrate`:** перенос данных `SQLite ↔ MySQL` и импорт балансов из EssentialsX / сторонних экономик.
- ⚪ **Аудит и история в публичном API:** `getHistoryAsync(uuid, page, limit)` и экспорт отчётов.
- ⚪ **Новые официальные мосты и документация:** Wiki для разработчиков, гайды по созданию мостов и интеграции с ботами.
