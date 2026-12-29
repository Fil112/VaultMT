package mt.vault.velocity;

import com.google.inject.Inject;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.scheduler.ScheduledTask;
import mt.vault.api.EconomyProvider;
import mt.vault.api.TransactionResult;
import mt.vault.api.VaultMT;
import mt.vault.bridge.BridgeGateway;
import mt.vault.bridge.BridgeProcessor;
import mt.vault.core.LoggableProvider;
import mt.vault.core.Provider;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.slf4j.Logger;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

@Plugin(id = "vaultmt", name = "VaultMT", version = "1.2.0", authors = {"MT Studio"})
public class VaultMTVelocity {

    public static final MinecraftChannelIdentifier CHANNEL = MinecraftChannelIdentifier.from("vaultmt:main");

    private final ProxyServer server;
    private final Logger logger;
    private final Path dataDirectory;
    private VelocityPlatform platform;
    private Provider providerManager;
    private ScheduledTask offlineTaxTask;

    @Inject
    public VaultMTVelocity(ProxyServer server, Logger logger, @DataDirectory Path dataDirectory) {
        this.server = server;
        this.logger = logger;
        this.dataDirectory = dataDirectory;
    }

    @Subscribe
    public void onProxyInitialization(ProxyInitializeEvent event) {
        this.platform = new VelocityPlatform(this, server, logger, dataDirectory);
        platform.info("Инициализация VaultMT на Velocity...");

        // 1. Инициализируем провайдер экономики (БД + опциональный Redis)
        this.providerManager = new Provider();
        this.providerManager.setup(platform);

        // 2. Инициализируем шлюз мостов
        BridgeProcessor processor = new BridgeProcessor(platform, providerManager);
        BridgeGateway.init(processor);

        // 3. Регистрируем канал связи
        server.getChannelRegistrar().register(CHANNEL);
        platform.info("Канал vaultmt:main успешно зарегистрирован!");

        // 4. Регистрируем прокси-команду управления (не перехватывает /emt бэкендов)
        server.getCommandManager().register(
                server.getCommandManager().metaBuilder("vaultmtproxy")
                        .aliases("vmtp")
                        .plugin(this)
                        .build(),
                new ProxyAdminCommand()
        );

        // 5. Запускаем таймер офлайн-налога, если включён
        startOfflineTaxTask();

        platform.info("VaultMT (Velocity) успешно запущен! Версия: 1.2.0");
    }

    @Subscribe
    public void onProxyShutdown(ProxyShutdownEvent event) {
        if (platform != null) {
            platform.info("Выключение VaultMT (Velocity)...");
        }
        cancelOfflineTaxTask();
        server.getChannelRegistrar().unregister(CHANNEL);
        if (providerManager != null) {
            providerManager.close();
        }
        if (platform != null) {
            platform.info("VaultMT (Velocity) выключен.");
        }
    }

    @Subscribe
    public void onPluginMessage(PluginMessageEvent event) {
        if (!CHANNEL.equals(event.getIdentifier())) {
            return;
        }

        // Всегда помечаем пакет как обработанный, чтобы клиентские пакеты не уходили на бэкенды
        event.setResult(PluginMessageEvent.ForwardResult.handled());

        // Защита от спуфинга: принимаем сообщения ТОЛЬКО от бэкенд-серверов
        if (!(event.getSource() instanceof ServerConnection)) {
            return;
        }

        ServerConnection source = (ServerConnection) event.getSource();
        String sourceName = source.getServerInfo().getName();
        byte[] data = event.getData();
        if (data == null || data.length == 0) {
            return;
        }

        // Ретранслируем пакет всем остальным бэкенд-серверам с игроками
        for (RegisteredServer target : server.getAllServers()) {
            if (!target.getServerInfo().getName().equalsIgnoreCase(sourceName)
                    && !target.getPlayersConnected().isEmpty()) {
                target.sendPluginMessage(CHANNEL, data);
            }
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
            this.offlineTaxTask = server.getScheduler()
                    .buildTask(this, () -> {
                        EconomyProvider provider = providerManager.get();
                        if (provider != null) {
                            provider.processOfflineTax();
                        }
                    })
                    .delay(Duration.ofHours(intervalHours))
                    .repeat(Duration.ofHours(intervalHours))
                    .schedule();
            platform.info("Таймер офлайн-налога запущен (интервал проверки: " + intervalHours + " ч.)");
        }
    }

    private class ProxyAdminCommand implements SimpleCommand {

        @Override
        public boolean hasPermission(Invocation invocation) {
            return invocation.source().hasPermission("vaultmt.admin");
        }

        @Override
        public void execute(Invocation invocation) {
            CommandSource sender = invocation.source();
            String[] args = invocation.arguments();

            if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
                send(sender, "§7=== §eVaultMT Proxy (Velocity) §7===");
                send(sender, "§e/vmtp version §7— Версия плагина");
                send(sender, "§e/vmtp reload §7— Перезагрузить конфиг и БД");
                send(sender, "§e/vmtp stats §7— Статистика экономики");
                send(sender, "§e/vmtp bal <игрок|uuid> §7— Проверить баланс");
                send(sender, "§e/vmtp give|take|set <игрок|uuid> <сумма> §7— Изменить баланс");
                return;
            }

            String sub = args[0].toLowerCase();
            switch (sub) {
                case "version":
                    send(sender, "§fVaultMT (Velocity) §ev1.2.0");
                    break;

                case "reload":
                    platform.runAsync(() -> {
                        platform.loadConfig();
                        providerManager.reload();
                        restartOfflineTaxTask();
                        send(sender, "§a[VaultMT] Конфигурация и провайдер успешно перезагружены!");
                    });
                    break;

                case "stats": {
                    EconomyProvider prov = VaultMT.getProvider();
                    LoggableProvider loggable = LoggableProvider.unwrap(prov);
                    if (loggable == null) {
                        send(sender, "§cСтатистика недоступна для текущего провайдера.");
                        return;
                    }
                    String curr = platform.getConfigString("economy.default-currency", "mt");
                    platform.runAsync(() -> {
                        LoggableProvider.EconomyStats stats = loggable.getEconomyStats(curr);
                        send(sender, "§7=== §eСтатистика VaultMT (" + curr + ") §7===");
                        send(sender, "§fАккаунтов: §e" + stats.getAccountCount());
                        send(sender, "§fВсего в обороте: §e" + String.format("%.2f", stats.getTotalMoney()));
                        if (stats.getRichestUuid() != null) {
                            send(sender, "§fТоп UUID: §b" + stats.getRichestUuid() + " §f(§e" + String.format("%.2f", stats.getRichestBalance()) + "§f)");
                        }
                    });
                    break;
                }

                case "bal":
                case "balance": {
                    if (args.length < 2) {
                        send(sender, "§cИспользование: /vmtp bal <игрок|uuid>");
                        return;
                    }
                    UUID targetUuid = resolveUuid(args[1]);
                    if (targetUuid == null) {
                        send(sender, "§cИгрок не в сети. Укажите UUID или ник онлайн-игрока.");
                        return;
                    }
                    EconomyProvider prov = VaultMT.getProvider();
                    if (prov == null) {
                        send(sender, "§cОшибка: Экономика временно недоступна!");
                        return;
                    }
                    platform.runAsync(() -> {
                        double bal = prov.getBalance(targetUuid);
                        send(sender, "§eБаланс §b" + args[1] + "§e: §a" + String.format("%.2f", bal));
                    });
                    break;
                }

                case "give":
                case "take":
                case "set": {
                    if (args.length < 3) {
                        send(sender, "§cИспользование: /vmtp " + sub + " <игрок|uuid> <сумма>");
                        return;
                    }
                    double amount;
                    try {
                        amount = Double.parseDouble(args[2]);
                    } catch (NumberFormatException e) {
                        send(sender, "§cОшибка: " + args[2] + " не является числом!");
                        return;
                    }
                    if (!Double.isFinite(amount) || (sub.equals("set") ? amount < 0 : amount <= 0)) {
                        send(sender, "§cНекорректная сумма: " + args[2]);
                        return;
                    }
                    UUID targetUuid = resolveUuid(args[1]);
                    if (targetUuid == null) {
                        send(sender, "§cИгрок не в сети. Укажите UUID или ник онлайн-игрока.");
                        return;
                    }
                    EconomyProvider prov = VaultMT.getProvider();
                    if (prov == null) {
                        send(sender, "§cОшибка: Экономика временно недоступна!");
                        return;
                    }
                    String targetName = args[1];
                    String curr = platform.getConfigString("economy.default-currency", "mt");
                    platform.runAsync(() -> {
                        TransactionResult res;
                        if (sub.equals("give")) {
                            res = prov.deposit(targetUuid, amount);
                        } else if (sub.equals("set")) {
                            res = prov.setBalance(targetUuid, amount);
                        } else {
                            res = prov.withdraw(targetUuid, amount);
                        }

                        if (res.isSuccess()) {
                            LoggableProvider loggable = LoggableProvider.unwrap(prov);
                            if (loggable != null) {
                                double logged = sub.equals("take") ? -amount : amount;
                                loggable.addLog(targetUuid, targetName, "Proxy " + sub, logged, curr);
                            }
                            send(sender, "§aУспешно! Новый баланс §b" + targetName + "§a: §e" + String.format("%.2f", res.balance()));
                        } else {
                            String err = res.errorMessage() != null ? res.errorMessage() : res.status().name();
                            send(sender, "§cОшибка операции: " + err);
                        }
                    });
                    break;
                }

                default:
                    send(sender, "§cНеизвестная подкоманда. Используйте /vmtp help");
                    break;
            }
        }
    }

    private UUID resolveUuid(String input) {
        try {
            return UUID.fromString(input);
        } catch (IllegalArgumentException ignored) {
        }
        Optional<Player> player = server.getPlayer(input);
        return player.map(Player::getUniqueId).orElse(null);
    }

    private void send(CommandSource sender, String message) {
        sender.sendMessage(LegacyComponentSerializer.legacySection().deserialize(message));
    }

    public ProxyServer getServer() {
        return server;
    }

    public VelocityPlatform getPlatform() {
        return platform;
    }

    public Provider getProviderManager() {
        return providerManager;
    }
}
