<div align="center">

# 💰 VaultMT

**Лёгкая, потокобезопасная и кроссплатформенная экосистема экономики для серверов Minecraft**

*Разработано **MT Studio** • Поддержка Paper / Folia / Spigot / Sponge / BungeeCord / Velocity*

[![Version](https://img.shields.io/badge/version-1.2.0-ff7e5f?style=for-the-badge)](https://github.com/Fil112/VaultMT/releases)
[![Java](https://img.shields.io/badge/Java-11%2B%20%7C%2017%2B-007396?style=for-the-badge&logo=openjdk&logoColor=white)](https://adoptium.net/)
[![Folia](https://img.shields.io/badge/Folia-Supported-6f42c1?style=for-the-badge)](https://papermc.io/software/folia)
[![Build](https://img.shields.io/badge/Build-Maven-C71A36?style=for-the-badge&logo=apachemaven&logoColor=white)](pom.xml)
[![License](https://img.shields.io/badge/License-MT%20License-38ef7d?style=for-the-badge)](VaultMT/LICENSE.md)

[Модули](#-структура-проекта) •
[Возможности](#-возможности) •
[Сборка](#-сборка-из-исходников) •
[Команды](#-команды) •
[API](#-пример-использования-api) •
[RoadMap](RoadMap.md) •
[Contributing](CONTRIBUTING.md)

</div>

---

**VaultMT-Work** — мультимодульный Maven-проект, объединяющий ядро экономики **VaultMT** и официальные аддоны (мосты) от **MT Studio**.

## 📂 Структура проекта

| Модуль | Описание | Требования | Артефакт |
| :--- | :--- | :--- | :--- |
| **[📦 VaultMT](./VaultMT/)** | Главное ядро экономики и API: атомарные транзакции, SQLite/MySQL (HikariCP), кэш и синхронизация через Redis Pub/Sub, поддержка Bukkit/Paper/Folia, Sponge, BungeeCord и Velocity. | `Java 11+` | `VaultMT/target/vaultmt-1.2.0.jar` |
| **[🌉 VaultMT-Hikari-Bridge](./VaultMT-Hikari-Bridge/)** | Официальный адаптер (мост) для интеграции VaultMT с магазинами **QuickShop-Hikari** (`6.2.0.11+`, без Vault: `economy-type: -1`). | `Java 17+`, `Paper / Folia 1.20+` | `VaultMT-Hikari-Bridge/target/VaultMT-Hikari-Bridge-1.2.0.jar` |

---

## ✨ Возможности

| Модуль | Что умеет |
| :--- | :--- |
| ⚡ **Атомарные транзакции** | Безопасные `deposit` / `withdraw` / `setBalance` внутри SQL-транзакций с защитой от `NaN`, `Infinity`, отрицательных сумм и двойного списания. |
| 🧵 **Folia и асинхронность** | Автоматическое определение Folia (`AsyncScheduler` / `GlobalRegionScheduler`), все операции с БД и Redis выполняются вне главного потока. |
| 🗄️ **SQLite и MySQL (HikariCP)** | Настраиваемый пул соединений HikariCP, безопасная миграция таблиц, единый SQL-запрос для `/emt stats` и автоматическое создание счетов при входе. |
| 🔴 **Redis-кэш и Pub/Sub** | Опциональный слой кэширования поверх БД с TTL, фильтром self-echo, автопереподключением слушателя и сохранением порядка публикаций. |
| 🌐 **BungeeCord и Velocity** | Полноценный прокси-режим с БД/Redis, защищённой ретрансляцией канала `vaultmt:main` (пакеты от клиентов блокируются) и админ-командой `/vmtp`. |
| 💸 **Налоги и лимиты** | Динамическая прогрессивная шкала комиссий, статическая комиссия, лимиты `min-pay`/`max-pay`, чёрный список (по нику или UUID) и офлайн-налог за неактивность. |
| 📝 **Логи и локализация** | История транзакций в БД и `.txt` файлах (`/emt log`), готовые переводы `ru_RU.yml` и `en_US.yml` с fallback. |
| 🧩 **Интеграции и API** | **PlaceholderAPI** (`%vaultmt_balance%`, `%vaultmt_formatted%`, `%vaultmt_fee%`), событие `VaultMTBalanceChangeEvent`, шлюз `BridgeGateway` и адаптер для **QuickShop-Hikari**. |
| 📦 **Изолированные зависимости** | Все shaded-библиотеки (`HikariCP`, `jedis`, `commons-pool2`, `org.json`, `gson`) релоцированы в `mt.vault.libs.*` без конфликтов с другими плагинами. |

---

## 🔨 Сборка из исходников

Требуется **JDK 17+** (компилирует `VaultMT` под **Java 11** и `VaultMT-Hikari-Bridge` под **Java 17**) и **Maven 3.6+**:

```bash
git clone https://github.com/Fil112/VaultMT.git
cd VaultMT
mvn -B -nsu clean package -DskipTests
```

После сборки готовые плагины появятся в:
- `VaultMT/target/vaultmt-1.2.0.jar`
- `VaultMT-Hikari-Bridge/target/VaultMT-Hikari-Bridge-1.2.0.jar`

---

## ⌨️ Команды

### Игровые серверы (Bukkit / Paper / Folia / Sponge)

| Команда | Описание | Право |
| :--- | :--- | :--- |
| `/emt balance [игрок]` | Проверить свой или чужой баланс | *всем* |
| `/emt pay <игрок> <сумма>` | Перевести деньги игроку *(Bukkit/Sponge)* | *всем* |
| `/emt stats` | Статистика экономики *(Bukkit)* | `vaultmt.admin` |
| `/emt give <игрок> <сумма>` | Выдать монеты игроку | `vaultmt.admin` |
| `/emt take <игрок> <сумма>` | Забрать монеты у игрока | `vaultmt.admin` |
| `/emt set <игрок> <сумма>` | Установить точный баланс | `vaultmt.admin` |
| `/emt log <игрок> [стр]` | Просмотр истории транзакций *(Bukkit)* | `vaultmt.admin` |
| `/emt version` | Показать версию плагина | `vaultmt.admin` |
| `/emt reload` | Перезагрузить конфиг, языки, БД и таймер налога | `vaultmt.admin` |

### Прокси (BungeeCord / Velocity)

Команда `/vaultmtproxy` (алиас `/vmtp`, право `vaultmt.admin`) не перехватывает `/emt` на бэкенд-серверах:

| Команда | Описание |
| :--- | :--- |
| `/vmtp version` | Версия прокси-плагина |
| `/vmtp reload` | Перезагрузить конфиг, провайдер и таймер налога |
| `/vmtp stats` | Сводная статистика счетов и оборота |
| `/vmtp bal <игрок\|uuid>` | Проверить баланс (по онлайну или UUID) |
| `/vmtp give\|take\|set <игрок\|uuid> <сумма>` | Изменить баланс игрока |

---

## 💻 Пример использования API

```java
import mt.vault.api.EconomyProvider;
import mt.vault.api.TransactionResult;
import mt.vault.api.VaultMT;

EconomyProvider economy = VaultMT.getProvider();
if (economy != null) {
    TransactionResult result = economy.withdraw(playerUuid, 50.0);
    if (result.isSuccess()) {
        double newBalance = result.balance();
    }
}
```

Подробнее о каждом модуле:
- **[📖 Документация VaultMT](./VaultMT/README.md)**
- **[📖 Документация VaultMT-Hikari-Bridge](./VaultMT-Hikari-Bridge/README.md)**

---

## 🧩 Экосистема MT Studio

**VaultMT** входит в экосистему плагинов **MT Studio**:
- **ChatMT** — модульный чат, модерация, кросс-сервер и ИИ
- **AuthMT** — авторизация и безопасность
- **PackMT** — ресурспаки и визуал

---

## 📄 Лицензии

Модули репозитория лицензируются раздельно:
- **`VaultMT` (ядро и API):** [MT Software License Agreement](VaultMT/LICENSE.md) ([RU](VaultMT/LICENSE_RU.md)), включает исключение для совместимости с независимыми мостами (раздел 12).
- **`VaultMT-Hikari-Bridge`:** **GNU AGPL-3.0-only** ([LICENSE.md](VaultMT-Hikari-Bridge/LICENSE.md), [AGPL-3.0.txt](VaultMT-Hikari-Bridge/AGPL-3.0.txt)) с защитой бренда MT Studio (разделы 7(c) и 7(e)).

<div align="center">
  <sub>Сделано с ❤️ командой <b>MT Studio</b></sub>
</div>
