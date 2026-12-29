package mt.vault.core;

import mt.vault.api.EconomyProvider;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.JedisPoolConfig;
import redis.clients.jedis.JedisPubSub;

import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class RedisManager {
    private static final String SYNC_CHANNEL = "vaultmt:sync";

    private volatile JedisPool jedisPool;
    private final VaultPlatform platform;
    private volatile JedisPubSub subscriber;
    private volatile EconomyProvider activeProvider;
    private volatile boolean running;
    private final String serverId = UUID.randomUUID().toString();
    private ExecutorService publishExecutor;

    public RedisManager(VaultPlatform platform) {
        this.platform = platform;
    }

    public void setProvider(EconomyProvider provider) {
        this.activeProvider = provider;
    }

    public boolean isConnected() {
        JedisPool pool = this.jedisPool;
        return running && pool != null && !pool.isClosed();
    }

    public boolean connect() {
        try {
            String host = platform.getConfigString("storage.redis.host", "localhost");
            int port = (int) platform.getConfigDouble("storage.redis.port", 6379);
            String password = platform.getConfigString("storage.redis.password", "");

            JedisPoolConfig poolConfig = new JedisPoolConfig();
            poolConfig.setMaxTotal(10);
            poolConfig.setTestOnBorrow(true);

            JedisPool pool;
            if (password == null || password.isEmpty()) {
                pool = new JedisPool(poolConfig, host, port, 2000);
            } else {
                pool = new JedisPool(poolConfig, host, port, 2000, password);
            }

            // Тестовый пинг, чтобы убедиться что сервер отвечает
            try (Jedis jedis = pool.getResource()) {
                jedis.ping();
            } catch (Exception pingEx) {
                pool.close();
                throw pingEx;
            }

            this.jedisPool = pool;
            this.running = true;
            // Однопоточный executor гарантирует порядок PubSub-сообщений
            this.publishExecutor = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "VaultMT-Redis-Publisher");
                t.setDaemon(true);
                return t;
            });

            platform.info("Успешное подключение к Redis-кэшу!");
            startSubscriber();
            return true;
        } catch (Exception e) {
            this.running = false;
            this.jedisPool = null;
            platform.severe("Ошибка при подключении к Redis: " + e.getMessage());
            return false;
        }
    }

    private void startSubscriber() {
        platform.runAsync(() -> {
            while (running) {
                JedisPool pool = this.jedisPool;
                if (pool == null || pool.isClosed()) {
                    break;
                }
                try (Jedis jedis = pool.getResource()) {
                    JedisPubSub sub = new JedisPubSub() {
                        @Override
                        public void onMessage(String channel, String message) {
                            if (!SYNC_CHANNEL.equals(channel) || message == null) return;
                            try {
                                // Формат: serverId:uuid:amount:currency (currency последним, чтобы двоеточие в названии не ломало парсинг)
                                String[] parts = message.split(":", 4);
                                if (parts.length == 4 && activeProvider instanceof RedisCachedProvider) {
                                    if (serverId.equals(parts[0])) {
                                        return; // Игнорируем собственное эхо
                                    }
                                    UUID uuid = UUID.fromString(parts[1]);
                                    double amount = Double.parseDouble(parts[2]);
                                    String currency = parts[3];
                                    if (!Double.isFinite(amount)) return;

                                    ((RedisCachedProvider) activeProvider).updateCacheOnly(uuid, currency, amount);
                                }
                            } catch (Exception parseEx) {
                                platform.warning("Некорректное Redis PubSub сообщение '" + message + "': " + parseEx.getMessage());
                            }
                        }
                    };
                    this.subscriber = sub;
                    jedis.subscribe(sub, SYNC_CHANNEL);
                } catch (Exception e) {
                    if (running && jedisPool != null && !jedisPool.isClosed()) {
                        platform.severe("Сбой в слушателе Redis PubSub: " + e.getMessage() + ". Повтор через 3с...");
                        try {
                            Thread.sleep(3000L);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    } else {
                        break;
                    }
                }
            }
        });
    }

    public JedisPool getPool() {
        return jedisPool;
    }

    public void publishSync(UUID uuid, String currency, double amount) {
        if (!isConnected() || uuid == null || currency == null || !Double.isFinite(amount)) return;
        ExecutorService exec = this.publishExecutor;
        if (exec == null || exec.isShutdown()) return;

        final String payload = serverId + ":" + uuid + ":" + amount + ":" + currency.toLowerCase();
        try {
            exec.execute(() -> {
                JedisPool pool = this.jedisPool;
                if (!running || pool == null || pool.isClosed()) return;
                try (Jedis jedis = pool.getResource()) {
                    jedis.publish(SYNC_CHANNEL, payload);
                } catch (Exception e) {
                    if (running) {
                        platform.severe("Не удалось отправить данные в Redis-канал: " + e.getMessage());
                    }
                }
            });
        } catch (Exception ignored) {
        }
    }

    public void close() {
        this.running = false;

        JedisPubSub sub = this.subscriber;
        this.subscriber = null;
        if (sub != null) {
            try {
                if (sub.isSubscribed()) {
                    sub.unsubscribe();
                }
            } catch (Exception ignored) {
            }
        }

        ExecutorService exec = this.publishExecutor;
        this.publishExecutor = null;
        if (exec != null) {
            exec.shutdownNow();
        }

        JedisPool pool = this.jedisPool;
        this.jedisPool = null;
        if (pool != null && !pool.isClosed()) {
            pool.close();
            platform.info("Пул соединений Redis закрыт.");
        }
    }
}
