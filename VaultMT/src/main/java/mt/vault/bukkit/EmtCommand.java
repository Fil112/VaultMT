package mt.vault.bukkit;

import mt.vault.api.EconomyProvider;
import mt.vault.api.TransactionResult;
import mt.vault.api.VaultMT;
import mt.vault.core.LoggableProvider;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

public class EmtCommand implements CommandExecutor {

    private static String safe(String value, String fallback) {
        return value != null ? value : fallback;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        VaultMTBukkit plugin = VaultMTBukkit.getInstance();
        LanguageManager lang = plugin.getLangManager();

        if (args.length == 0) {
            sendHelp(sender, lang);
            return true;
        }

        String subCommand = args[0].toLowerCase();

        switch (subCommand) {
            case "reload":
                if (!sender.hasPermission("vaultmt.admin")) {
                    sender.sendMessage(lang.getMessage("no-permission"));
                    return true;
                }

                plugin.reloadConfig();
                lang.loadMessages();
                plugin.restartOfflineTaxTask();

                PlatformUtil.runAsync(plugin, () -> {
                    plugin.getProviderManager().reload();
                    PlatformUtil.runSync(plugin, () -> sender.sendMessage(lang.getMessage("reload-success")));
                });
                break;

            case "help":
                sendHelp(sender, lang);
                break;

            case "version":
                sender.sendMessage("§7=====================================");
                sender.sendMessage("§fPlugin: §fVaultMT (§eEMT§f)");
                sender.sendMessage("§fVersion: §f" + plugin.getDescription().getVersion());
                sender.sendMessage("§7=====================================");
                break;

            case "give":
            case "set":
            case "take": {
                if (!sender.hasPermission("vaultmt.admin")) {
                    sender.sendMessage(lang.getMessage("no-permission"));
                    return true;
                }

                if (args.length < 3) {
                    sender.sendMessage(lang.getMessage("usage-message").replace("{command}", subCommand));
                    return true;
                }

                double amount;
                try {
                    amount = Double.parseDouble(args[2]);
                } catch (NumberFormatException e) {
                    sender.sendMessage(lang.getMessage("not-a-number").replace("{value}", args[2]));
                    return true;
                }

                if (!Double.isFinite(amount) || (subCommand.equals("set") ? amount < 0 : amount <= 0)) {
                    sender.sendMessage(lang.getMessage(amount < 0 || !Double.isFinite(amount) ? "no-amount" : "pay-zero"));
                    return true;
                }

                OfflinePlayer targetOffline = Bukkit.getOfflinePlayer(args[1]);
                if (!targetOffline.hasPlayedBefore() && !targetOffline.isOnline()) {
                    sender.sendMessage(lang.getMessage("player-never-played").replace("{player}", args[1]));
                    return true;
                }

                EconomyProvider provider = VaultMT.getProvider();
                if (provider == null) {
                    sender.sendMessage(lang.getMessage("error-provider"));
                    return true;
                }

                final UUID targetUuid = targetOffline.getUniqueId();
                final String targetName = safe(targetOffline.getName(), args[1]);
                final double finalAmount = amount;
                final String currency = getDefaultCurrency(plugin.getConfig());

                PlatformUtil.runAsync(plugin, () -> {
                    TransactionResult result;
                    if (subCommand.equals("give")) {
                        result = provider.deposit(targetUuid, finalAmount);
                    } else if (subCommand.equals("set")) {
                        result = provider.setBalance(targetUuid, finalAmount);
                    } else {
                        result = provider.withdraw(targetUuid, finalAmount);
                    }

                    double currentBal = (!result.isSuccess() && result.status() == TransactionResult.Status.INSUFFICIENT_FUNDS)
                            ? provider.getBalance(targetUuid)
                            : result.balance();

                    if (result.isSuccess()) {
                        LoggableProvider loggable = LoggableProvider.unwrap(provider);
                        if (loggable != null) {
                            String actionLabel = subCommand.equals("give") ? "Выдача админом"
                                    : (subCommand.equals("set") ? "Установка баланса админом" : "Изъятие админом");
                            double loggedAmount = subCommand.equals("take") ? -finalAmount : finalAmount;
                            loggable.addLog(targetUuid, targetName, actionLabel, loggedAmount, currency);
                        }
                    }

                    PlatformUtil.runSync(plugin, () -> {
                        if (result.isSuccess()) {
                            sender.sendMessage(lang.getMessage(subCommand + "-sender")
                                    .replace("{amount}", String.valueOf(finalAmount))
                                    .replace("{player}", targetName));

                            Player onlineTarget = Bukkit.getPlayer(targetUuid);
                            if (onlineTarget != null) {
                                onlineTarget.sendMessage(lang.getMessage(subCommand + "-target")
                                        .replace("{amount}", String.valueOf(finalAmount)));
                            }
                        } else if (result.status() == TransactionResult.Status.INSUFFICIENT_FUNDS) {
                            sender.sendMessage(lang.getMessage("take-insufficient")
                                    .replace("{balance}", String.format("%.2f", currentBal)));
                        } else {
                            sender.sendMessage(lang.getMessage("transaction-error")
                                    .replace("{error}", safe(result.errorMessage(), "unknown error")));
                        }
                    });
                });
                break;
            }

            case "stats": {
                if (!sender.hasPermission("vaultmt.admin")) {
                    sender.sendMessage(lang.getMessage("no-permission"));
                    return true;
                }

                EconomyProvider statsProvider = VaultMT.getProvider();
                if (statsProvider == null) {
                    sender.sendMessage(lang.getMessage("error-provider"));
                    return true;
                }

                sender.sendMessage(lang.getMessage("stats-loading"));
                LoggableProvider loggable = LoggableProvider.unwrap(statsProvider);

                if (loggable != null) {
                    String currency = getDefaultCurrency(plugin.getConfig());
                    PlatformUtil.runAsync(plugin, () -> {
                        LoggableProvider.EconomyStats stats = loggable.getEconomyStats(currency);

                        PlatformUtil.runSync(plugin, () -> {
                            String richestName = "Никто";
                            if (stats.getRichestUuid() != null) {
                                OfflinePlayer richestPlayer = Bukkit.getOfflinePlayer(stats.getRichestUuid());
                                richestName = safe(richestPlayer.getName(), stats.getRichestUuid().toString());
                            }

                            sender.sendMessage(lang.getMessage("stats-title"));
                            sender.sendMessage(lang.getMessage("stats-accounts").replace("{count}", String.valueOf(stats.getAccountCount())));
                            sender.sendMessage(lang.getMessage("stats-total").replace("{total}", String.format("%.2f", stats.getTotalMoney())));
                            if (stats.getAccountCount() > 0) {
                                sender.sendMessage(lang.getMessage("stats-richest")
                                        .replace("{player}", richestName)
                                        .replace("{balance}", String.format("%.2f", stats.getRichestBalance())));
                            }
                            sender.sendMessage(lang.getMessage("stats-footer"));
                        });
                    });
                } else {
                    // Запасной вариант для стороннего провайдера — снимок OfflinePlayer снимаем в главном потоке
                    OfflinePlayer[] offlinePlayers = Bukkit.getOfflinePlayers();
                    List<UUID> uuids = new ArrayList<>(offlinePlayers.length);
                    List<String> names = new ArrayList<>(offlinePlayers.length);
                    for (OfflinePlayer op : offlinePlayers) {
                        uuids.add(op.getUniqueId());
                        names.add(safe(op.getName(), "Неизвестно"));
                    }

                    PlatformUtil.runAsync(plugin, () -> {
                        double totalMoney = 0;
                        double topBalance = -1;
                        String richestPlayer = "Никто";
                        int accountCount = 0;

                        for (int i = 0; i < uuids.size(); i++) {
                            UUID u = uuids.get(i);
                            if (statsProvider.hasAccount(u)) {
                                double bal = statsProvider.getBalance(u);
                                totalMoney += bal;
                                accountCount++;

                                if (bal > topBalance) {
                                    topBalance = bal;
                                    richestPlayer = names.get(i);
                                }
                            }
                        }

                        final double finalTotal = totalMoney;
                        final String finalRichest = richestPlayer;
                        final double finalTopBal = topBalance;
                        final int finalCount = accountCount;

                        PlatformUtil.runSync(plugin, () -> {
                            sender.sendMessage(lang.getMessage("stats-title"));
                            sender.sendMessage(lang.getMessage("stats-accounts").replace("{count}", String.valueOf(finalCount)));
                            sender.sendMessage(lang.getMessage("stats-total").replace("{total}", String.format("%.2f", finalTotal)));
                            if (finalCount > 0) {
                                sender.sendMessage(lang.getMessage("stats-richest")
                                        .replace("{player}", finalRichest)
                                        .replace("{balance}", String.format("%.2f", finalTopBal)));
                            }
                            sender.sendMessage(lang.getMessage("stats-footer"));
                        });
                    });
                }
                break;
            }

            case "bal":
            case "balance": {
                OfflinePlayer target;
                if (args.length > 1) {
                    target = Bukkit.getOfflinePlayer(args[1]);
                } else if (sender instanceof Player) {
                    target = (OfflinePlayer) sender;
                } else {
                    sender.sendMessage(lang.getMessage("console-needs-player"));
                    return true;
                }

                EconomyProvider balProvider = VaultMT.getProvider();
                if (balProvider == null) {
                    sender.sendMessage(lang.getMessage("error-provider"));
                    return true;
                }

                final UUID targetUuid = target.getUniqueId();
                final String targetName = safe(target.getName(), args.length > 1 ? args[1] : sender.getName());

                PlatformUtil.runAsync(plugin, () -> {
                    double bal = balProvider.getBalance(targetUuid);
                    PlatformUtil.runSync(plugin, () -> sender.sendMessage(lang.getMessage("balance-check")
                            .replace("{player}", targetName)
                            .replace("{balance}", String.format("%.2f", bal))));
                });
                break;
            }

            case "pay": {
                if (!(sender instanceof Player)) {
                    sender.sendMessage(lang.getMessage("no-console"));
                    return true;
                }

                Player pSender = (Player) sender;

                if (args.length < 3) {
                    pSender.sendMessage(lang.getMessage("pay-usage"));
                    return true;
                }

                double payAmount;
                try {
                    payAmount = Double.parseDouble(args[2]);
                } catch (NumberFormatException e) {
                    pSender.sendMessage(lang.getMessage("not-a-number").replace("{value}", args[2]));
                    return true;
                }

                if (!Double.isFinite(payAmount) || payAmount <= 0) {
                    pSender.sendMessage(lang.getMessage("pay-zero"));
                    return true;
                }

                FileConfiguration config = plugin.getConfig();
                // 1. Проверка лимитов перевода (с корректным путём economy.limits.*)
                double minPay = config.getDouble("economy.limits.min-pay", config.getDouble("settings.limits.min-pay", 1.0));
                double maxPay = config.getDouble("economy.limits.max-pay", config.getDouble("settings.limits.max-pay", 100000.0));

                if (payAmount < minPay) {
                    pSender.sendMessage(lang.getMessage("pay-min-limit").replace("{min}", String.valueOf(minPay)));
                    return true;
                }

                if (payAmount > maxPay) {
                    pSender.sendMessage(lang.getMessage("pay-max-limit").replace("{max}", String.valueOf(maxPay)));
                    return true;
                }

                OfflinePlayer targetP = Bukkit.getOfflinePlayer(args[1]);
                if (!targetP.hasPlayedBefore() && !targetP.isOnline()) {
                    pSender.sendMessage(lang.getMessage("player-never-played").replace("{player}", args[1]));
                    return true;
                }

                final UUID senderUuid = pSender.getUniqueId();
                final String senderName = pSender.getName();
                final UUID targetUuid = targetP.getUniqueId();
                final String targetName = safe(targetP.getName(), args[1]);

                if (senderUuid.equals(targetUuid)) {
                    pSender.sendMessage(lang.getMessage("pay-self"));
                    return true;
                }

                // 2. Проверка черного списка (по нику или UUID)
                List<String> blacklist = config.getStringList("settings.blacklist");
                boolean senderBlocked = false;
                boolean targetBlocked = false;

                for (String blocked : blacklist) {
                    if (blocked.equalsIgnoreCase(senderName) || blocked.equalsIgnoreCase(senderUuid.toString())) {
                        senderBlocked = true;
                    }
                    if (blocked.equalsIgnoreCase(targetName) || blocked.equalsIgnoreCase(targetUuid.toString())) {
                        targetBlocked = true;
                    }
                }

                if (senderBlocked) {
                    pSender.sendMessage(lang.getMessage("pay-blacklisted-sender"));
                    return true;
                }

                if (targetBlocked) {
                    pSender.sendMessage(lang.getMessage("pay-blacklisted-target").replace("{player}", targetName));
                    return true;
                }

                EconomyProvider payProvider = VaultMT.getProvider();
                if (payProvider == null) {
                    pSender.sendMessage(lang.getMessage("error-provider"));
                    return true;
                }

                double fee = calculateDynamicFee(config, payAmount);
                if (!Double.isFinite(fee) || fee < 0) {
                    fee = 0.0;
                }
                final double finalFee = fee;
                final double totalDeduction = payAmount + fee;
                final double effectiveFeePercent = (fee / payAmount) * 100.0;
                final String currency = getDefaultCurrency(config);

                PlatformUtil.runAsync(plugin, () -> {
                    TransactionResult withdrawResult = payProvider.withdraw(senderUuid, totalDeduction);

                    if (!withdrawResult.isSuccess()) {
                        PlatformUtil.runSync(plugin, () -> {
                            Player onlineSender = Bukkit.getPlayer(senderUuid);
                            if (onlineSender == null) return;
                            if (withdrawResult.status() == TransactionResult.Status.INSUFFICIENT_FUNDS) {
                                if (finalFee > 0) {
                                    onlineSender.sendMessage(lang.getMessage("pay-insufficient-fee")
                                            .replace("{amount}", String.valueOf(payAmount))
                                            .replace("{fee}", String.format("%.1f", effectiveFeePercent))
                                            .replace("{total}", String.format("%.2f", totalDeduction)));
                                } else {
                                    onlineSender.sendMessage(lang.getMessage("pay-insufficient"));
                                }
                            } else {
                                onlineSender.sendMessage(lang.getMessage("pay-fail")
                                        .replace("{error}", safe(withdrawResult.errorMessage(), "unknown error")));
                            }
                        });
                        return;
                    }

                    TransactionResult depositResult = payProvider.deposit(targetUuid, payAmount);

                    if (depositResult.isSuccess()) {
                        LoggableProvider loggable = LoggableProvider.unwrap(payProvider);
                        if (loggable != null) {
                            loggable.addLog(senderUuid, senderName, "Перевод игроку " + targetName, -totalDeduction, currency);
                            loggable.addLog(targetUuid, targetName, "Получено от " + senderName, payAmount, currency);
                        }

                        PlatformUtil.runSync(plugin, () -> {
                            Player onlineSender = Bukkit.getPlayer(senderUuid);
                            if (onlineSender != null) {
                                if (finalFee > 0) {
                                    onlineSender.sendMessage(lang.getMessage("pay-success-fee")
                                            .replace("{amount}", String.valueOf(payAmount))
                                            .replace("{player}", targetName)
                                            .replace("{fee}", String.format("%.2f", finalFee)));
                                } else {
                                    onlineSender.sendMessage(lang.getMessage("pay-success")
                                            .replace("{amount}", String.valueOf(payAmount))
                                            .replace("{player}", targetName));
                                }
                            }

                            Player onlineTarget = Bukkit.getPlayer(targetUuid);
                            if (onlineTarget != null) {
                                onlineTarget.sendMessage(lang.getMessage("pay-received")
                                        .replace("{player}", senderName)
                                        .replace("{amount}", String.valueOf(payAmount)));
                            }
                        });
                    } else {
                        TransactionResult refund = payProvider.deposit(senderUuid, totalDeduction);
                        if (!refund.isSuccess()) {
                            plugin.getLogger().severe("КРИТИЧЕСКАЯ ОШИБКА: не удалось вернуть " + totalDeduction + " игроку " + senderName + " (" + senderUuid + ")!");
                        } else {
                            plugin.getLogger().warning("Сбой транзакции /emt pay: " + safe(depositResult.errorMessage(), "unknown error"));
                        }

                        PlatformUtil.runSync(plugin, () -> {
                            Player onlineSender = Bukkit.getPlayer(senderUuid);
                            if (onlineSender != null) {
                                onlineSender.sendMessage(lang.getMessage("pay-refunded"));
                            }
                        });
                    }
                });
                break;
            }

            case "log": {
                if (!sender.hasPermission("vaultmt.admin")) {
                    sender.sendMessage(lang.getMessage("no-permission"));
                    return true;
                }

                if (args.length < 2) {
                    sender.sendMessage(lang.getMessage("log-usage"));
                    return true;
                }

                OfflinePlayer logTarget = Bukkit.getOfflinePlayer(args[1]);
                if (!logTarget.hasPlayedBefore() && !logTarget.isOnline()) {
                    sender.sendMessage(lang.getMessage("player-never-played").replace("{player}", args[1]));
                    return true;
                }

                int page = 1;
                if (args.length >= 3) {
                    try {
                        page = Math.max(1, Integer.parseInt(args[2]));
                    } catch (NumberFormatException e) {
                        sender.sendMessage(lang.getMessage("page-not-number"));
                        return true;
                    }
                }

                final int finalPage = page;
                final UUID targetUuid = logTarget.getUniqueId();
                final String targetName = safe(logTarget.getName(), args[1]);
                LoggableProvider loggable = LoggableProvider.unwrap(VaultMT.getProvider());

                if (loggable != null) {
                    PlatformUtil.runAsync(plugin, () -> {
                        List<String> logs = loggable.getLogs(targetUuid, finalPage);

                        PlatformUtil.runSync(plugin, () -> {
                            sender.sendMessage(lang.getMessage("log-header")
                                    .replace("{player}", targetName)
                                    .replace("{page}", String.valueOf(finalPage)));
                            if (logs.isEmpty()) {
                                sender.sendMessage(lang.getMessage("log-empty"));
                            } else {
                                for (String logStr : logs) {
                                    sender.sendMessage(logStr);
                                }
                            }
                        });
                    });
                } else {
                    sender.sendMessage(lang.getMessage("log-only-db"));
                }
                break;
            }

            default:
                sender.sendMessage(lang.getMessage("unknown-command"));
                break;
        }

        return true;
    }

    private String getDefaultCurrency(FileConfiguration config) {
        return config.getString("economy.default-currency", "mt");
    }

    // Рассчитывает налог на основе отсортированных порогов из конфига
    private double calculateDynamicFee(FileConfiguration config, double amount) {
        if (config.getBoolean("economy.dynamic-tax.enabled", config.getBoolean("settings.dynamic-tax.enabled", false))) {
            List<String> brackets = config.getStringList("economy.dynamic-tax.brackets");
            if (brackets.isEmpty()) {
                brackets = config.getStringList("settings.dynamic-tax.brackets");
            }
            double rate = config.getDouble("economy.dynamic-tax.default-rate",
                    config.getDouble("settings.dynamic-tax.default-rate", 0.0));

            List<double[]> parsed = new ArrayList<>();
            for (String bracket : brackets) {
                try {
                    String[] split = bracket.split(":");
                    if (split.length < 2) continue;
                    double threshold = Double.parseDouble(split[0].trim());
                    double bracketRate = Double.parseDouble(split[1].trim());
                    if (Double.isFinite(threshold) && Double.isFinite(bracketRate)) {
                        parsed.add(new double[]{threshold, bracketRate});
                    }
                } catch (Exception ignored) {
                }
            }
            parsed.sort(Comparator.comparingDouble(a -> a[0]));

            for (double[] entry : parsed) {
                if (amount >= entry[0]) {
                    rate = entry[1];
                }
            }
            return amount * Math.max(0.0, rate);
        }

        double staticRate = config.getDouble("economy.transfer-fee",
                config.getDouble("settings.transfer-fee", config.getDouble("transfer-fee", 0.0)));
        return amount * Math.max(0.0, staticRate);
    }

    private void sendHelp(CommandSender sender, LanguageManager lang) {
        sender.sendMessage(lang.getMessage("help-header"));
        sender.sendMessage(lang.getMessage("help-balance"));
        sender.sendMessage(lang.getMessage("help-pay"));
        if (sender.hasPermission("vaultmt.admin")) {
            sender.sendMessage(lang.getMessage("help-stats"));
            sender.sendMessage(lang.getMessage("help-give"));
            sender.sendMessage(lang.getMessage("help-take"));
            sender.sendMessage(lang.getMessage("help-set"));
            sender.sendMessage(lang.getMessage("help-log"));
            sender.sendMessage(lang.getMessage("help-version"));
            sender.sendMessage(lang.getMessage("help-reload"));
        }
        sender.sendMessage(lang.getMessage("help-footer"));
    }
}
