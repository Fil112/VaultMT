<div align="center">

# 🌉 VaultMT-Hikari-Bridge

**Официальный адаптер для интеграции VaultMT и QuickShop-Hikari**

*Разработано **MT Studio** • Версия `1.2.0`*

[![Version](https://img.shields.io/badge/version-1.2.0-ff7e5f?style=for-the-badge)](https://github.com/Fil112/VaultMT/releases)
[![Java](https://img.shields.io/badge/Java-17%2B-007396?style=for-the-badge&logo=openjdk&logoColor=white)](https://adoptium.net/)
[![Paper](https://img.shields.io/badge/Paper-1.20%2B-4facfe?style=for-the-badge)](https://papermc.io/)
[![License](https://img.shields.io/badge/License-MT%20License-38ef7d?style=for-the-badge)](LICENSE.md)

</div>

---

## 📖 Описание

**VaultMT-Hikari-Bridge** подключает экономику **VaultMT** к современным магазинам **QuickShop-Hikari**:

- Динамически получает активный `EconomyProvider` через `VaultMT.getProvider()`, поэтому корректно переживает `/emt reload` без перезагрузки сервера.
- Проверяет суммы транзакций (`> 0`, конечное значение) и безопасно откатывает списание в `transfer(...)`, если начисление не удалось.
- Поддерживает как валюту по умолчанию из `config.yml`, так и явные мультивалютные запросы от магазинов.
- Потокобезопасное хранение `lastError` (`volatile`, без `null`).

## ⚙️ Требования

- **Java:** 17 или новее (рекомендуется Java 21).
- **Ядро сервера:** Paper или Purpur 1.20+.
- **Обязательные плагины:**
  - `VaultMT` (`1.2.0+`)
  - `QuickShop-Hikari`

## 🚀 Установка

Плагин не требует отдельной конфигурации:

1. Установите `vaultmt-1.2.0.jar` и `QuickShop-Hikari.jar` в папку `plugins/`.
2. Поместите `VaultMT-Hikari-Bridge-1.2.0.jar` в папку `plugins/`.
3. Запустите сервер — в консоли появится сообщение об успешной регистрации экономики `VaultMT` в QuickShop-Hikari.

## 🔨 Сборка

Модуль собирается вместе с корневым проектом из папки `VaultMT-Work`:

```bash
mvn -B -nsu clean package -DskipTests
```

Готовый файл появится в `VaultMT-Hikari-Bridge/target/VaultMT-Hikari-Bridge-1.2.0.jar`.

## 📄 Лицензия

Распространяется по условиям [MT Software License Agreement](LICENSE.md).
