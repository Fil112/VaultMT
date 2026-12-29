package mt.vault.core;

import mt.vault.api.EconomyProvider;
import mt.vault.api.VaultMT;

public class Provider {

    private volatile EconomyProvider activeProvider;
    private VaultPlatform platform;
    private RedisManager redisManager;

    public void setup(VaultPlatform platform) {
        this.platform = platform;
        platform.info("Запуск системы экономики...");

        // Исправлен путь до типа базы данных (storage.database.type)
        String dbType = platform.getConfigString("storage.database.type", "sqlite").toLowerCase();
        EconomyProvider baseProvider;

        if (dbType.equals("mysql")) {
            platform.info("Подключение к удаленной базе данных MySQL...");
            MySQLProvider mysql = new MySQLProvider(platform);
            mysql.connect();
            baseProvider = mysql;
        } else {
            platform.info("Запуск локальной базы данных SQLite...");
            SQLiteProvider sqlite = new SQLiteProvider(platform);
            sqlite.connect();
            baseProvider = sqlite;
        }

        // Проверяем, включен ли Redis-кэш в конфиге
        boolean useRedis = platform.getConfigBoolean("storage.redis.enabled", false);

        if (useRedis) {
            this.redisManager = new RedisManager(platform);
            if (this.redisManager.connect()) {
                // Оборачиваем нашу базу данных в Redis-кэш только при успешном подключении
                RedisCachedProvider redisProvider = new RedisCachedProvider(platform, baseProvider, redisManager);
                setProvider(redisProvider);
                platform.info("Слой кэширования Redis успешно наложен поверх БД!");
            } else {
                this.redisManager = null;
                platform.warning("Не удалось подключиться к Redis — работа продолжается напрямую с БД.");
                setProvider(baseProvider);
            }
        } else {
            this.redisManager = null;
            setProvider(baseProvider);
        }
    }

    public void setProvider(EconomyProvider provider) {
        this.activeProvider = provider;
        VaultMT.setProvider(provider);
        if (platform != null && provider != null) {
            platform.info("Установлен активный провайдер экономики: " + provider.getName());
        }
    }

    public synchronized void reload() {
        close();
        if (platform != null) {
            setup(platform);
        }
    }

    public synchronized void close() {
        EconomyProvider current = this.activeProvider;
        this.activeProvider = null;
        this.redisManager = null;
        VaultMT.setProvider(null);
        if (current != null) {
            // Закрытие активного провайдера само закроет и Redis, и БД
            current.close();
        }
    }

    public EconomyProvider get() {
        return activeProvider;
    }
}