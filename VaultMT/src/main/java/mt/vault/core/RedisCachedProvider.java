package mt.vault.core;

import mt.vault.api.EconomyProvider;
import mt.vault.api.TransactionResult;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public class RedisCachedProvider implements EconomyProvider {

    private static final int CACHE_EXPIRY = 300; // Кэш живет 5 минут

    private final VaultPlatform platform;
    private final EconomyProvider baseProvider;
    private final RedisManager redis;

    private static volatile boolean bukkitChecked = false;
    private static volatile boolean bukkitAvailable = false;
    private static volatile Constructor<?> eventConstructor;
    private static volatile Method getPluginManagerMethod;
    private static volatile Method callEventMethod;

    public RedisCachedProvider(VaultPlatform platform, EconomyProvider baseProvider, RedisManager redis) {
        this.platform = platform;
        this.baseProvider = baseProvider;
        this.redis = redis;
        this.redis.setProvider(this);

        if (baseProvider instanceof LoggableProvider) {
            ((LoggableProvider) baseProvider).setBalanceSyncCallback((uuid, currency, oldAmount, newAmount, reason) -> {
                syncToRedis(uuid, currency, newAmount);
                callBalanceEvent(uuid, currency, oldAmount, newAmount, reason);
            });
        }
    }

    public EconomyProvider getBaseProvider() {
        return baseProvider;
    }

    private String getKey(UUID uuid, String currency) {
        return "vaultmt:bal:" + uuid.toString() + ":" + currency.toLowerCase();
    }

    // Безопасный вызов Bukkit-ивента через рефлексию (без жёсткой привязки на Velocity/Sponge/Bungee)
    private void callBalanceEvent(UUID uuid, String currency, double oldAmount, double newAmount, String reason) {
        if (!bukkitChecked) {
            synchronized (RedisCachedProvider.class) {
                if (!bukkitChecked) {
                    try {
                        Class<?> bukkitClass = Class.forName("org.bukkit.Bukkit");
                        Class<?> eventClass = Class.forName("mt.vault.api.events.VaultMTBalanceChangeEvent");
                        Class<?> baseEventClass = Class.forName("org.bukkit.event.Event");
                        Class<?> pluginManagerClass = Class.forName("org.bukkit.plugin.PluginManager");

                        eventConstructor = eventClass.getConstructor(UUID.class, String.class, double.class, double.class, String.class, boolean.class);
                        getPluginManagerMethod = bukkitClass.getMethod("getPluginManager");
                        callEventMethod = pluginManagerClass.getMethod("callEvent", baseEventClass);
                        bukkitAvailable = true;
                    } catch (Throwable ignored) {
                        bukkitAvailable = false;
                    } finally {
                        bukkitChecked = true;
                    }
                }
            }
        }

        if (!bukkitAvailable) return;
        try {
            Object event = eventConstructor.newInstance(uuid, currency, oldAmount, newAmount, reason, true);
            Object pluginManager = getPluginManagerMethod.invoke(null);
            if (pluginManager != null) {
                callEventMethod.invoke(pluginManager, event);
            }
        } catch (Throwable ignored) {
        }
    }

    // Вызывается менеджером, когда по PubSub прилетает обновление с другого сервера
    public void updateCacheOnly(UUID uuid, String currency, double amount) {
        if (uuid == null || currency == null || !Double.isFinite(amount)) return;

        String key = getKey(uuid, currency);
        Double oldCached = null;

        JedisPool pool = redis.getPool();
        if (pool != null && !pool.isClosed()) {
            try (Jedis jedis = pool.getResource()) {
                String prev = jedis.get(key);
                if (prev != null) {
                    try {
                        oldCached = Double.parseDouble(prev);
                    } catch (NumberFormatException ignored) {
                    }
                }
                jedis.setex(key, CACHE_EXPIRY, String.valueOf(amount));
            } catch (Exception ignored) {
            }
        }

        if (oldCached != null && Double.compare(oldCached, amount) != 0) {
            callBalanceEvent(uuid, currency, oldCached, amount, "sync_update");
        }
    }

    @Override
    public double getBalance(UUID uuid, String currency) {
        if (uuid == null || currency == null) return 0.0;
        String key = getKey(uuid, currency);

        JedisPool pool = redis.getPool();
        if (pool != null && !pool.isClosed()) {
            try (Jedis jedis = pool.getResource()) {
                String cached = jedis.get(key);
                if (cached != null) {
                    try {
                        double val = Double.parseDouble(cached);
                        if (Double.isFinite(val)) {
                            return val;
                        }
                    } catch (NumberFormatException ignored) {
                        jedis.del(key);
                    }
                }
            } catch (Exception e) {
                platform.severe("Redis недоступен, падаем на базу: " + e.getMessage());
            }
        }

        double amount = baseProvider.getBalance(uuid, currency);

        if (pool != null && !pool.isClosed() && Double.isFinite(amount)) {
            try (Jedis jedis = pool.getResource()) {
                jedis.setex(key, CACHE_EXPIRY, String.valueOf(amount));
            } catch (Exception ignored) {
            }
        }

        return amount;
    }

    @Override
    public TransactionResult setBalance(UUID uuid, double amount, String currency) {
        return setBalanceWithReason(uuid, amount, currency, "set_balance");
    }

    @Override
    public TransactionResult deposit(UUID uuid, double amount, String currency) {
        return depositWithReason(uuid, amount, currency, "deposit");
    }

    @Override
    public TransactionResult withdraw(UUID uuid, double amount, String currency) {
        return withdrawWithReason(uuid, amount, currency, "withdraw");
    }

    private TransactionResult setBalanceWithReason(UUID uuid, double amount, String currency, String reason) {
        double oldAmount = getBalance(uuid, currency);
        TransactionResult result = baseProvider.setBalance(uuid, amount, currency);

        if (result.isSuccess()) {
            syncToRedis(uuid, currency, result.balance());
            callBalanceEvent(uuid, currency, oldAmount, result.balance(), reason);
            return TransactionResult.success(amount, result.balance(), reason);
        }
        return result;
    }

    private TransactionResult depositWithReason(UUID uuid, double amount, String currency, String reason) {
        double oldAmount = getBalance(uuid, currency);
        TransactionResult result = baseProvider.deposit(uuid, amount, currency);

        if (result.isSuccess()) {
            syncToRedis(uuid, currency, result.balance());
            callBalanceEvent(uuid, currency, oldAmount, result.balance(), reason);
            return TransactionResult.success(amount, result.balance(), reason);
        }
        return result;
    }

    private TransactionResult withdrawWithReason(UUID uuid, double amount, String currency, String reason) {
        double oldAmount = getBalance(uuid, currency);
        TransactionResult result = baseProvider.withdraw(uuid, amount, currency);

        if (result.isSuccess()) {
            syncToRedis(uuid, currency, result.balance());
            callBalanceEvent(uuid, currency, oldAmount, result.balance(), reason);
            return TransactionResult.success(amount, result.balance(), reason);
        }
        return result;
    }

    private void syncToRedis(UUID uuid, String currency, double newAmount) {
        String key = getKey(uuid, currency);
        JedisPool pool = redis.getPool();
        if (pool != null && !pool.isClosed()) {
            try (Jedis jedis = pool.getResource()) {
                jedis.setex(key, CACHE_EXPIRY, String.valueOf(newAmount));
            } catch (Exception e) {
                // Пытаемся инвалидировать старый кэш, чтобы не отдавать устаревший баланс
                try (Jedis jedis = pool.getResource()) {
                    jedis.del(key);
                } catch (Exception ignored) {
                }
                platform.warning("Не удалось обновить ключ Redis для " + uuid + ": " + e.getMessage());
            }
        }

        redis.publishSync(uuid, currency, newAmount);
    }

    @Override
    public String getName() {
        return "Redis + " + baseProvider.getName();
    }

    private String getDefaultCurrency() {
        return platform.getConfigString("economy.default-currency", "mt");
    }

    @Override
    public double getBalance(UUID uuid) {
        return getBalance(uuid, getDefaultCurrency());
    }

    @Override
    public TransactionResult setBalance(UUID uuid, double amount) {
        return setBalance(uuid, amount, getDefaultCurrency());
    }

    @Override
    public TransactionResult deposit(UUID uuid, double amount) {
        return deposit(uuid, amount, getDefaultCurrency());
    }

    @Override
    public TransactionResult withdraw(UUID uuid, double amount) {
        return withdraw(uuid, amount, getDefaultCurrency());
    }

    @Override
    public boolean hasAccount(UUID uuid) {
        return baseProvider.hasAccount(uuid);
    }

    @Override
    public boolean createAccount(UUID uuid) {
        return baseProvider.createAccount(uuid);
    }

    @Override
    public void updateLastActive(UUID uuid) {
        baseProvider.updateLastActive(uuid);
    }

    @Override
    public void processOfflineTax() {
        baseProvider.processOfflineTax();
    }

    @Override
    public void close() {
        if (baseProvider instanceof LoggableProvider) {
            ((LoggableProvider) baseProvider).setBalanceSyncCallback(null);
        }
        redis.close();
        baseProvider.close();
    }

    @Override
    public CompletableFuture<Boolean> hasAccountAsync(UUID uuid) {
        return baseProvider.hasAccountAsync(uuid);
    }

    @Override
    public CompletableFuture<Boolean> createAccountAsync(UUID uuid) {
        return baseProvider.createAccountAsync(uuid);
    }

    @Override
    public CompletableFuture<Double> getBalanceAsync(UUID uuid, String currency) {
        return CompletableFuture.supplyAsync(() -> getBalance(uuid, currency), platform::runAsync);
    }

    @Override
    public CompletableFuture<TransactionResult> setBalanceAsync(UUID uuid, double amount, String currency, String reason) {
        return CompletableFuture.supplyAsync(() -> setBalanceWithReason(uuid, amount, currency, reason), platform::runAsync);
    }

    @Override
    public CompletableFuture<TransactionResult> depositAsync(UUID uuid, double amount, String currency, String reason) {
        return CompletableFuture.supplyAsync(() -> depositWithReason(uuid, amount, currency, reason), platform::runAsync);
    }

    @Override
    public CompletableFuture<TransactionResult> withdrawAsync(UUID uuid, double amount, String currency, String reason) {
        return CompletableFuture.supplyAsync(() -> withdrawWithReason(uuid, amount, currency, reason), platform::runAsync);
    }
}
