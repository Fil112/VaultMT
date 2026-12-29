package mt.vault.bukkit;

import mt.vault.api.EconomyProvider;
import mt.vault.bridge.BridgeGateway;
import mt.vault.bridge.BridgeProcessor;
import mt.vault.core.Provider;
import mt.vault.core.VaultPlatform;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.concurrent.TimeUnit;

public class VaultMTBukkit extends JavaPlugin {

    private static VaultMTBukkit instance;
    private String prefix;
    private LanguageManager langManager;
    private Provider providerManager;
    private VaultPlatform platform;
    private Runnable offlineTaxCanceller;

    @Override
    public void onEnable() {
        instance = this;

        // 1. Сохраняем стандартный config.yml самым первым
        saveDefaultConfig();

        // Устанавливаем префикс для красивых логов
        String ymlPrefix = getDescription().getPrefix();
        this.prefix = (ymlPrefix != null && !ymlPrefix.isEmpty()) ? "[" + ymlPrefix + "] " : "[VaultMT] ";

        logInfo("Инициализация ядра VaultMT...");

        // 2. Инициализируем локализацию СРАЗУ ПОСЛЕ конфига, до баз данных и команд
        this.langManager = new LanguageManager(this);

        // 3. Подключаем платформу и базу данных
        this.platform = new BukkitPlatform(this);
        this.providerManager = new Provider();
        this.providerManager.setup(platform);

        // Создаем обработчик мостов, передаем ему ТУ ЖЕ платформу
        BridgeProcessor processor = new BridgeProcessor(this.platform, this.providerManager);
        BridgeGateway.init(processor);

        // 4. Регистрация слушателей событий
        getServer().getPluginManager().registerEvents(new PlayerJoin(), this);

        // 5. Регистрация команд
        if (getCommand("emt") != null) {
            getCommand("emt").setExecutor(new EmtCommand());
        }

        logInfo("VaultMT успешно запущен! Версия: " + getDescription().getVersion());

        // 6. Интеграция с PlaceholderAPI
        if (getServer().getPluginManager().getPlugin("PlaceholderAPI") != null) {
            new EmtExpansion().register();
            logInfo("PlaceholderAPI найден! Плейсхолдеры зарегистрированы.");
        } else {
            logInfo("PlaceholderAPI не найден. Плейсхолдеры отключены.");
        }

        // 7. Запуск таймера офлайн-налога
        startOfflineTaxTask();
    }

    @Override
    public void onDisable() {
        logInfo("Выключение VaultMT...");
        cancelOfflineTaxTask();
        if (providerManager != null) {
            providerManager.close();
        }
        logInfo("Плагин выключен.");
    }

    public void logInfo(String message) {
        getServer().getConsoleSender().sendMessage(prefix + "§a" + message);
    }

    public void restartOfflineTaxTask() {
        cancelOfflineTaxTask();
        startOfflineTaxTask();
    }

    private void cancelOfflineTaxTask() {
        if (offlineTaxCanceller != null) {
            offlineTaxCanceller.run();
            offlineTaxCanceller = null;
        }
    }

    private void startOfflineTaxTask() {
        if (getConfig().getBoolean("economy.offline-tax.enabled", false)) {
            long intervalHours = Math.max(1L, (long) getConfig().getDouble("economy.offline-tax.check-interval-hours", 24.0));

            this.offlineTaxCanceller = PlatformUtil.runAsyncTimer(this, () -> {
                EconomyProvider provider = providerManager.get();
                if (provider != null) {
                    provider.processOfflineTax();
                }
            }, intervalHours, intervalHours, TimeUnit.HOURS);

            logInfo("Таймер офлайн-налога запущен (интервал проверки: " + intervalHours + " ч.)");
        }
    }

    // ==========================================
    // ГЕТТЕРЫ ДЛЯ ДОСТУПА ИЗ ДРУГИХ КЛАССОВ
    // ==========================================

    public static VaultMTBukkit getInstance() {
        return instance;
    }

    public LanguageManager getLangManager() {
        return langManager;
    }

    public Provider getProviderManager() {
        return providerManager;
    }

    public VaultPlatform getPlatform() {
        return platform;
    }
}
