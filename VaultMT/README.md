<div align="center">

# 📦 VaultMT

**Ядро экономики, кросс-серверной синхронизации и API для серверов Minecraft**

*Разработано **MT Studio** • Версия `1.2.0`*

[![Version](https://img.shields.io/badge/version-1.2.0-ff7e5f?style=for-the-badge)](https://github.com/Fil112/VaultMT/releases)
[![Java](https://img.shields.io/badge/Java-11%2B-007396?style=for-the-badge&logo=openjdk&logoColor=white)](https://adoptium.net/)
[![Folia](https://img.shields.io/badge/Folia-Supported-6f42c1?style=for-the-badge)](https://papermc.io/software/folia)
[![Sponge](https://img.shields.io/badge/Sponge-Supported-f5af19?style=for-the-badge)](https://www.spongepowered.org/)
[![Velocity](https://img.shields.io/badge/Velocity-Supported-4facfe?style=for-the-badge)](https://papermc.io/software/velocity)
[![BungeeCord](https://img.shields.io/badge/BungeeCord-Supported-00b894?style=for-the-badge)](https://www.spigotmc.org/)
[![License](https://img.shields.io/badge/License-MT%20License-38ef7d?style=for-the-badge)](LICENSE.md)

[Возможности](#-возможности) •
[Установка](#-установка) •
[Команды и права](#-команды-и-права) •
[Конфигурация](#-конфигурация) •
[API](#-api-для-разработчиков)

</div>

---

## ✨ Возможности

| Категория | Подробности |
| :--- | :--- |
| **Кроссплатформенность** | Один JAR работает на Bukkit/Spigot/Paper, Folia, Sponge, BungeeCord и Velocity. |
| **Надёжные транзакции** | Атомарные SQL-операции в транзакциях, защита от double-spend, `NaN`, `Infinity` и отрицательных сумм. |
| **SQLite и MySQL** | Пул соединений **HikariCP**, автоматическое создание/миграция таблиц, единый SQL-запрос для `/emt stats`. |
| **Redis Pub/Sub** | Опциональное кэширование поверх БД с фильтром self-echo, автопереподключением и сохранением порядка сообщений. |
| **Прокси-синхронизация** | Безопасный ретранслятор `vaultmt:main` (пакеты от клиентов блокируются) и админ-команда `/vmtp` на BungeeCord и Velocity. |
| **Налоги и лимиты** | Прогрессивная шкала динамического налога, статическая комиссия, лимиты переводов, чёрный список (ник / UUID) и офлайн-налог. |
| **Логи и локализация** | Запись операций в БД и `logs/<игрок>_<uuid>.txt` (с санитизацией и синхронизацией), языки `ru_RU.yml` и `en_US.yml`. |
| **Изоляция зависимостей** | Shaded `HikariCP`, `jedis`, `commons-pool2`, `org.json`, `gson` релоцированы в `mt.vault.libs.*`. |

---

## 📦 Установка

1. Поместите `vaultmt-1.2.0.jar` в папку `plugins/` вашего сервера или прокси (для Sponge — `mods/`).
2. Запустите сервер для генерации `config.yml` и файлов локализации (`languages/ru_RU.yml`, `languages/en_US.yml`).
3. Выберите тип БД (`sqlite` или `mysql`) и при необходимости включите `storage.redis.enabled: true`.
4. Примените изменения командой `/emt reload` (или `/vmtp reload` на прокси).

> **Примечание:** Для работы с **QuickShop-Hikari** (`6.2.0.11+`) дополнительно установите [VaultMT-Hikari-Bridge](../VaultMT-Hikari-Bridge/) и (если не установлен Vault) укажите `economy-type: -1` в `plugins/QuickShop-Hikari/config.yml`.

---

## ⌨️ Команды и права

### Игровые серверы (Bukkit / Paper / Folia / Sponge)

| Команда | Описание | Право |
| :--- | :--- | :--- |
| `/emt balance [игрок]` | Узнать баланс (свой или чужой) | *всем* |
| `/emt pay <игрок> <сумма>` | Перевести деньги игроку | *всем* |
| `/emt stats` | Статистика экономики *(Bukkit)* | `vaultmt.admin` |
| `/emt give <игрок> <сумма>` | Выдать монеты игроку | `vaultmt.admin` |
| `/emt take <игрок> <сумма>` | Забрать монеты у игрока | `vaultmt.admin` |
| `/emt set <игрок> <сумма>` | Установить точный баланс | `vaultmt.admin` |
| `/emt log <игрок> [страница]` | История транзакций *(Bukkit)* | `vaultmt.admin` |
| `/emt version` | Показать версию плагина | `vaultmt.admin` |
| `/emt reload` | Перезагрузить конфиг, языки, БД и таймер налога | `vaultmt.admin` |

### Прокси (BungeeCord / Velocity)

| Команда | Алиас | Описание | Право |
| :--- | :--- | :--- | :--- |
| `/vaultmtproxy help` | `/vmtp` | Справка по прокси-командам | `vaultmt.admin` |
| `/vaultmtproxy reload` | `/vmtp reload` | Перезагрузка конфига, БД и таймера налога | `vaultmt.admin` |
| `/vaultmtproxy stats` | `/vmtp stats` | Общая статистика экономики | `vaultmt.admin` |
| `/vaultmtproxy bal <игрок\|uuid>` | `/vmtp bal` | Баланс игрока | `vaultmt.admin` |
| `/vaultmtproxy give\|take\|set <игрок\|uuid> <сумма>` | `/vmtp ...` | Изменение баланса | `vaultmt.admin` |

---

## 🧩 PlaceholderAPI

- `%vaultmt_balance%` — баланс игрока (число).
- `%vaultmt_formatted%` — форматированный баланс с символом валюты из `economy.currencies.<валюта>`.
- `%vaultmt_fee%` — базовая ставка комиссии в процентах (динамическая или статическая).

---

## ⚙️ Конфигурация

Основные секции `config.yml`:

```yaml
economy:
  default-currency: "mt"
  start-balance: 100.0
  transfer-fee: 0.05
  limits:
    min-pay: 1.0
    max-pay: 100000.0
  offline-tax:
    enabled: true
    inactive-days: 30
    check-interval-hours: 24
    tax-type: "PERCENT" # PERCENT | FIXED
    tax-value: 2.0
  dynamic-tax:
    enabled: true
    default-rate: 0.01
    brackets:
      - "1000:0.02"
      - "5000:0.05"
      - "25000:0.10"

storage:
  database:
    type: "sqlite" # sqlite | mysql
  redis:
    enabled: false
    host: "localhost"
    port: 6379
    password: ""

settings:
  language: "ru_RU" # ru_RU | en_US
  blacklist: []
```

---

## 💻 API для разработчиков

- **Получение провайдера:** `VaultMT.getProvider()` (всегда запрашивайте динамически, не кэшируйте в `final`, чтобы корректно переживать `/emt reload`).
- **Асинхронные операции:** `depositAsync`, `withdrawAsync`, `setBalanceAsync`, `getBalanceAsync`, `createAccountAsync`, `hasAccountAsync`.
- **Событие Bukkit/Paper:** `mt.vault.api.events.VaultMTBalanceChangeEvent` (срабатывает при изменении баланса через `RedisCachedProvider` и синхронизации между серверами).
- **Шлюз для мостов:** `mt.vault.bridge.BridgeGateway.getInstance()`.

---

## 📄 Лицензия

Распространяется по условиям [MT Software License Agreement](LICENSE.md) ([RU](LICENSE_RU.md)).
