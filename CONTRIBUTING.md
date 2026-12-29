# Как внести вклад в VaultMT (Contributing)

Спасибо, что хотите помочь в развитии **VaultMT**!

## 🔧 Сборка проекта

Требования: **JDK 21+** (для запуска annotation processor'а `spongeapi`; итоговый байткод `VaultMT` — **Java 11**, `VaultMT-Hikari-Bridge` — **Java 17**) и **Maven 3.6+**.

```bash
git clone https://github.com/Fil112/VaultMT.git
cd VaultMT
mvn -B -nsu clean package -DskipTests
```

Собранные JAR появятся в:
- `VaultMT/target/vaultmt-1.2.0.jar`
- `VaultMT-Hikari-Bridge/target/VaultMT-Hikari-Bridge-1.2.0.jar`

## 🌿 Ветки и Pull Request

1. Создавайте ветку от `main`:
   - `feat/<название>` — новая функция
   - `fix/<название>` — исправление бага
   - `docs/<название>` — документация / README
   - `i18n/<язык>` — перевод локалей
2. Делайте небольшие, понятные коммиты.
3. Перед открытием PR убедитесь, что `mvn -B -nsu clean package -DskipTests` проходит без ошибок.
4. Заполните шаблон Pull Request.

## 📐 Правила кода

- **Java-совместимость:** `VaultMT` — **Java 11**, `VaultMT-Hikari-Bridge` — **Java 17**.
- **Безопасность транзакций:** всегда проверяйте `!Double.isFinite(amount)` и знак суммы (`> 0` для `deposit`/`withdraw`, `>= 0` для `setBalance`). Обновляйте баланс атомарно внутри SQL-транзакции.
- **Пул соединений SQLite:** размер пула равен `1` — никогда не запрашивайте второе соединение из `dataSource` внутри уже открытого соединения (риск дедлока).
- **Многопоточность и Folia:** выносите все обращения к БД, Redis и загрузке профилей из главного потока; для Bukkit используйте `PlatformUtil.runAsync` / `PlatformUtil.runSync` / `PlatformUtil.runAsyncTimer`.
- **Логи и статистика:** для доступа к `addLog`, `getLogs`, `getEconomyStats` используйте `LoggableProvider.unwrap(provider)`, чтобы корректно работать поверх `RedisCachedProvider`.
- **Кэш и зависимости:** сторонние shaded-зависимости (`HikariCP`, `jedis`, `commons-pool2`, `org.json`, `gson`) обязательно релоцируются в `mt.vault.libs.*`. Не релоцируйте `org.slf4j` (используется Velocity API).
- **Локализация:** при добавлении новых ключей обновляйте одновременно `VaultMT/src/main/resources/languages/ru_RU.yml` и `en_US.yml`.
- **Шлюз и мосты:** всегда получайте актуальный провайдер динамически (`VaultMT.getProvider()` / `Provider#get()`), чтобы аддоны не ломались после `/emt reload`.
