package mt.vault.bungee;

import mt.vault.api.EconomyProvider;
import mt.vault.api.TransactionResult;
import mt.vault.api.VaultMT;
import mt.vault.bridge.BridgeGateway;
import mt.vault.bridge.BridgeProcessor;
import mt.vault.core.LoggableProvider;
import mt.vault.core.Provider;
import net.md_5.bungee.api.CommandSender;
import net.md_5.bungee.api.ProxyServer;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.config.ServerInfo;
import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.connection.Server;
import net.md_5.bungee.api.event.PluginMessageEvent;
import net.md_5.bungee.api.plugin.Command;
import net.md_5.bungee.api.plugin.Listener;
import net.md_5.bungee.api.plugin.Plugin;
import net.md_5.bungee.api.scheduler.ScheduledTask;
import net.md_5.bungee.event.EventHandler;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

public class VaultMTBungee extends Plugin implements Listener {

    public static final String CHANNEL = "vaultmt:main";

    private static VaultMTBungee instance;
    private BungeePlatform platform;
    private Provider providerManager;
    private ScheduledTask offlineTaxTask;

    @Override
    public void onEnable() {
        instance = this;
        this.platform = new BungeePlatform(this, getLogger());

        platform.info("Инициализация VaultMT на BungeeCord/Waterfall...");

        // 1. Инициализируем провайдер экономики (БД + опциональный Redis)
        this.providerManager = new Provider();
        this.providerManager.setup(platform);

        // 2. Инициализируем шлюз мостов
        BridgeProcessor processor = new BridgeProcessor(platform, providerManager);
        BridgeGateway.init(processor);

        // 3. Регистрируем канал связи и слушатель ретрансляции
        getProxy().registerChannel(CHANNEL);
        getProxy().getPluginManager().registerListener(this, this);
        platform.info("Канал " + CHANNEL + " успешно зарегистрирован!");

        // 4. Регистрируем прокси-команду управления (не перехватывает /emt бэкендов)
        getProxy().getPluginManager().registerCommand(this, new ProxyAdminCommand());

        // 5. Запускаем таймер офлайн-налога, если включён
        startOfflineTaxTask();

        platform.info("VaultMT (BungeeCord) успешно запущен! Версия: " + getDescription().getVersion());
    }

    @Override
    public void onDisable() {
        platform.info("Выключение VaultMT (BungeeCord)...");
        cancelOfflineTaxTask();
        getProxy().getPluginManager().unregisterListener(this);
        getProxy().unregisterChannel(CHANNEL);
        if (providerManager != null) {
            providerManager.close();
        }
        platform.info("VaultMT (BungeeCord) выключен.");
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
            this.offlineTaxTask = getProxy().getScheduler().schedule(this, () -> {
                EconomyProvider provider = providerManager.get();
                if (provider != null) {
                    provider.processOfflineTax();
                }
            }, intervalHours, intervalHours, TimeUnit.HOURS);
            platform.info("Таймер офлайн-налога запущен (интервал проверки: " + intervalHours + " ч.)");
        }
    }

    @EventHandler
    public void onPluginMessage(PluginMessageEvent event) {
        if (!CHANNEL.equals(event.getTag())) {
            return;
        }

        // Защита от спуфинга: принимаем сообщения ТОЛЬКО от бэкенд-серверов, не от клиентов!
        if (!(event.getSender() instanceof Server)) {
            event.setCancelled(true);
            return;
        }

        event.setCancelled(true);
        Server sourceServer = (Server) event.getSender();
        String sourceName = sourceServer.getInfo().getName();
        byte[] data = event.getData();
        if (data == null || data.length == 0) {
            return;
        }

        // Ретранслируем пакет всем остальным бэкенд-серверам с игроками
        for (ServerInfo target : getProxy().getServers().values()) {
            if (!target.getName().equalsIgnoreCase(sourceName) && !target.getPlayers().isEmpty()) {
                target.sendData(CHANNEL, data, false);
            }
        }
    }

    private class ProxyAdminCommand extends Command {
        ProxyAdminCommand() {
            super("vaultmtproxy", "vaultmt.admin", "vmtp");
        }

        @Override
        public void execute(CommandSender sender, String[] args) {
            if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
                send(sender, "§7=== §eVaultMT Proxy (BungeeCord) §7===");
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
                    send(sender, "§fVaultMT (BungeeCord) §ev" + getDescription().getVersion());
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
        ProxiedPlayer player = ProxyServer.getInstance().getPlayer(input);
        return player != null ? player.getUniqueId() : null;
    }

    private void send(CommandSender sender, String message) {
        sender.sendMessage(TextComponent.fromLegacyText(message));
    }

    public static VaultMTBungee getInstance() {
        return instance;
    }

    public BungeePlatform getPlatform() {
        return platform;
    }

    public Provider getProviderManager() {
        return providerManager;
    }
}
