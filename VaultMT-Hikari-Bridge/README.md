<div align="center">

# 🌉 VaultMT-Hikari-Bridge

**Официальный адаптер для интеграции VaultMT и QuickShop-Hikari**

*Разработано **MT Studio** • Версия `1.2.0`*

[![Version](https://img.shields.io/badge/version-1.2.0-ff7e5f?style=for-the-badge)](https://github.com/Fil112/VaultMT/releases)
[![Java](https://img.shields.io/badge/Java-17%2B-007396?style=for-the-badge&logo=openjdk&logoColor=white)](https://adoptium.net/)
[![Paper](https://img.shields.io/badge/Paper-1.20%2B-4facfe?style=for-the-badge)](https://papermc.io/)
[![Folia](https://img.shields.io/badge/Folia-Supported-6f42c1?style=for-the-badge)](https://papermc.io/software/folia)
[![License](https://img.shields.io/badge/License-MT%20License-38ef7d?style=for-the-badge)](LICENSE.md)

</div>

---

## 📖 Описание

**VaultMT-Hikari-Bridge** подключает экономику **VaultMT** напрямую к современным магазинам **QuickShop-Hikari** (`6.2.0.11+`):

- Динамически получает активный `EconomyProvider` через `VaultMT.getProvider()`, поэтому корректно переживает `/emt reload` без перезагрузки сервера.
- Защищён от гонки запуска QuickShop-Hikari (`economyLoader::load` выполняется через 1 тик): повторно активирует провайдер `VaultMT` через 2 тика (безопасно для Paper и Folia) и при повторном включении QuickShop-Hikari.
- Проверяет `QUser` / `UUID`, суммы транзакций (`> 0`, конечное значение) и откатывает списание в `transfer(...)`, если начисление не удалось.
- Берёт валюту по умолчанию, символ и формат напрямую из `VaultMT/config.yml` (`economy.default-currency`, `economy.currencies.<валюта>`) и поддерживает мультивалютность.
- Потокобезопасное хранение `lastError` (`volatile`, без `null`).

## ⚙️ Требования

- **Java:** 17 или новее (рекомендуется Java 21).
- **Ядро сервера:** Paper, Purpur или Folia 1.20+.
- **Обязательные плагины:**
  - `VaultMT` (`1.2.0+`)
  - `QuickShop-Hikari` (`6.2.0.11+`)

## 🚀 Установка

1. Установите `vaultmt-1.2.0.jar` и `QuickShop-Hikari.jar` в папку `plugins/`.
2. Поместите `VaultMT-Hikari-Bridge-1.2.0.jar` в папку `plugins/`.
3. Если на сервере **не установлен Vault**, откройте `plugins/QuickShop-Hikari/config.yml` и укажите:
   ```yaml
   economy-type: -1
   ```
   *(Это отключает поиск Vault, чтобы QuickShop-Hikari не создавал boot-ошибку — мост подключит `VaultMT` напрямую.)*
4. Запустите сервер — в консоли появится сообщение об успешной регистрации экономики `VaultMT` в QuickShop-Hikari.

## 🔨 Сборка

Модуль собирается вместе с корневым проектом из папки `VaultMT-Work`:

```bash
mvn -B -nsu clean package -DskipTests
```

Готовый файл появится в `VaultMT-Hikari-Bridge/target/VaultMT-Hikari-Bridge-1.2.0.jar`.

## 📄 Лицензия

Распространяется по условиям [MT Software License Agreement](LICENSE.md).
