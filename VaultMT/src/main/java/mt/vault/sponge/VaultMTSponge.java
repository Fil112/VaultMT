package mt.vault.sponge;

import com.google.inject.Inject;
import mt.vault.api.EconomyProvider;
import mt.vault.core.Provider;
import org.apache.logging.log4j.Logger;
import org.spongepowered.api.Server;
import org.spongepowered.api.Sponge;
import org.spongepowered.api.command.Command;
import org.spongepowered.api.config.ConfigDir;
import org.spongepowered.api.event.Listener;
import org.spongepowered.api.event.lifecycle.RegisterCommandEvent;
import org.spongepowered.api.event.lifecycle.StartedEngineEvent;
import org.spongepowered.api.event.lifecycle.StoppingEngineEvent;
import org.spongepowered.api.scheduler.ScheduledTask;
import org.spongepowered.api.scheduler.Task;
import org.spongepowered.plugin.PluginContainer;
import org.spongepowered.plugin.builtin.jvm.Plugin;

import java.nio.file.Path;
import java.time.Duration;

@Plugin("vaultmt")
public class VaultMTSponge {

    @Inject
    private Logger logger;

    @Inject
    @ConfigDir(sharedRoot = false)
    private Path configDir;

    @Inject
    private PluginContainer container;

    private static VaultMTSponge instance;
    private Provider providerManager;
    private SpongePlatform platform;
    private ScheduledTask offlineTaxTask;

    private static LanguageManager languageManager;

    @Listener
    public void onServerStart(StartedEngineEvent<Server> event) {
        instance = this;
        logger.info("Инициализация ядра VaultMT на платформе SpongeNeo (1.21.x)...");

        // 1. Инициализация платформы (создаст папку и конфиги)
        this.platform = new SpongePlatform(this, logger, configDir);
        languageManager = new LanguageManager(platform);

        // 2. Инициализация провайдера экономики (создаст базу данных)
        this.providerManager = new Provider();
        this.providerManager.setup(platform);
        Sponge.eventManager().registerListeners(container, new SpongeJoinListener());

        // 3. Запуск таймера офлайн-налога
        startOfflineTaxTask();

        logger.info("VaultMT успешно запущен на Sponge!");
    }

    @Listener
    public void onRegisterCommands(RegisterCommandEvent<Command.Parameterized> event) {
        EmtCommandSponge.register(event, container);
        logger.info("Команды VaultMT успешно зарегистрированы!");
    }

    @Listener
    public void onServerStop(StoppingEngineEvent<Server> event) {
        logger.info("Выключение VaultMT...");
        cancelOfflineTaxTask();
        if (providerManager != null) {
            providerManager.close();
        }
    }

    public void restartOfflineTaxTask() {
        cancelOfflineTaxTask();
        startOfflineTaxTask();
    }

    private void cancelOfflineTaxTask() {
        if (offlineTaxTask != null) {
            offlineTaxTask.cancel();
            offlineTaxTask = null;
        }
    }

    private void startOfflineTaxTask() {
        if (platform.getConfigBoolean("economy.offline-tax.enabled", false)) {
            long intervalHours = Math.max(1L, (long) platform.getConfigDouble("economy.offline-tax.check-interval-hours", 24.0));

            Task taxTask = Task.builder()
                    .plugin(container)
                    .execute(() -> {
                        EconomyProvider provider = providerManager.get();
                        if (provider != null) {
                            provider.processOfflineTax();
                        }
                    })
                    .delay(Duration.ofHours(intervalHours))
                    .interval(Duration.ofHours(intervalHours))
                    .build();

            this.offlineTaxTask = Sponge.asyncScheduler().submit(taxTask);
            logger.info("Таймер офлайн-налога запущен (интервал проверки: " + intervalHours + " ч.)");
        }
    }

    public static VaultMTSponge getInstance() {
        return instance;
    }

    public Logger getLogger() {
        return logger;
    }

    public SpongePlatform getPlatform() {
        return platform;
    }

    public Provider getProviderManager() {
        return providerManager;
    }

    public static LanguageManager getLang() {
        return languageManager;
    }
}
