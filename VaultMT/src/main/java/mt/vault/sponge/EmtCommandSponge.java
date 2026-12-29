package mt.vault.sponge;

import mt.vault.api.EconomyProvider;
import mt.vault.api.TransactionResult;
import mt.vault.api.VaultMT;
import mt.vault.core.LoggableProvider;
import mt.vault.core.VaultPlatform;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.spongepowered.api.Sponge;
import org.spongepowered.api.command.Command;
import org.spongepowered.api.command.CommandCause;
import org.spongepowered.api.command.CommandResult;
import org.spongepowered.api.command.parameter.Parameter;
import org.spongepowered.api.entity.living.player.User;
import org.spongepowered.api.entity.living.player.server.ServerPlayer;
import org.spongepowered.api.event.lifecycle.RegisterCommandEvent;
import org.spongepowered.plugin.PluginContainer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public class EmtCommandSponge {

    private static Component text(String msg) {
        return LegacyComponentSerializer.legacySection().deserialize(msg);
    }

    private static String safe(String value, String fallback) {
        return value != null ? value : fallback;
    }

    public static void register(RegisterCommandEvent<Command.Parameterized> event, PluginContainer pluginContainer) {

        Parameter.Value<String> argsParam = Parameter.remainingJoinedStrings().key("args").optional().build();

        Command.Parameterized emtCommand = Command.builder()
                .addParameter(argsParam)
                .executor(context -> {
                    LanguageManager lang = VaultMTSponge.getLang();
                    CommandCause sender = context.cause();

                    Optional<String> rawArgs = context.one(argsParam);
                    String[] args = rawArgs
                            .map(String::trim)
                            .filter(s -> !s.isEmpty())
                            .map(s -> s.split("\\s+"))
                            .orElse(new String[0]);

                    if (args.length == 0) {
                        sendHelp(sender);
                        return CommandResult.success();
                    }

                    String subCommand = args[0].toLowerCase();
                    VaultMTSponge plugin = VaultMTSponge.getInstance();
                    SpongePlatform platform = plugin.getPlatform();

                    switch (subCommand) {
                        case "reload":
                            if (!sender.hasPermission("vaultmt.admin")) {
                                sender.sendMessage(text(lang.getMessage("no-permission")));
                                return CommandResult.success();
                            }

                            platform.loadConfig();
                            lang.loadMessages();
                            plugin.restartOfflineTaxTask();

                            PlatformUtil.runAsync(() -> {
                                plugin.getProviderManager().reload();
                                PlatformUtil.runSync(() -> sender.sendMessage(text(lang.getMessage("reload-success"))));
                            });
                            break;

                        case "help":
                            sendHelp(sender);
                            break;

                        case "version":
                            sender.sendMessage(text("§7====================================="));
                            sender.sendMessage(text("§fPlugin: §fVaultMT (§eEMT§f) Sponge Edition"));
                            sender.sendMessage(text("§fVersion: §f" + pluginContainer.metadata().version()));
                            sender.sendMessage(text("§7====================================="));
                            break;

                        case "give":
                        case "set":
                        case "take": {
                            if (!sender.hasPermission("vaultmt.admin")) {
                                sender.sendMessage(text(lang.getMessage("no-permission")));
                                return CommandResult.success();
                            }

                            if (args.length < 3) {
                                sender.sendMessage(text(lang.getMessage("usage-message").replace("{command}", subCommand)));
                                return CommandResult.success();
                            }

                            double amount;
                            try {
                                amount = Double.parseDouble(args[2]);
                            } catch (NumberFormatException e) {
                                sender.sendMessage(text(lang.getMessage("not-a-number").replace("{value}", args[2])));
                                return CommandResult.success();
                            }

                            if (!Double.isFinite(amount) || (subCommand.equals("set") ? amount < 0 : amount <= 0)) {
                                sender.sendMessage(text(lang.getMessage(amount < 0 || !Double.isFinite(amount) ? "no-amount" : "pay-zero")));
                                return CommandResult.success();
                            }

                            EconomyProvider provider = VaultMT.getProvider();
                            if (provider == null) {
                                sender.sendMessage(text(lang.getMessage("error-provider")));
                                return CommandResult.success();
                            }

                            final String targetArg = args[1];
                            final double finalAmount = amount;
                            final String currency = platform.getConfigString("economy.default-currency", "mt");

                            PlatformUtil.runAsync(() -> {
                                Optional<User> targetUserOpt = Sponge.server().userManager().load(targetArg).join();
                                if (!targetUserOpt.isPresent()) {
                                    PlatformUtil.runSync(() -> sender.sendMessage(text(lang.getMessage("player-never-played").replace("{player}", targetArg))));
                                    return;
                                }

                                User targetOffline = targetUserOpt.get();
                                UUID targetUUID = targetOffline.uniqueId();
                                String targetName = safe(targetOffline.name(), targetArg);

                                TransactionResult result;
                                if (subCommand.equals("give")) {
                                    result = provider.deposit(targetUUID, finalAmount);
                                } else if (subCommand.equals("set")) {
                                    result = provider.setBalance(targetUUID, finalAmount);
                                } else {
                                    result = provider.withdraw(targetUUID, finalAmount);
                                }

                                double currentBal = (!result.isSuccess() && result.status() == TransactionResult.Status.INSUFFICIENT_FUNDS)
                                        ? provider.getBalance(targetUUID)
                                        : result.balance();

                                if (result.isSuccess()) {
                                    LoggableProvider loggable = LoggableProvider.unwrap(provider);
                                    if (loggable != null) {
                                        String actionLabel = subCommand.equals("give") ? "Выдача админом"
                                                : (subCommand.equals("set") ? "Установка баланса админом" : "Изъятие админом");
                                        double loggedAmount = subCommand.equals("take") ? -finalAmount : finalAmount;
                                        loggable.addLog(targetUUID, targetName, actionLabel, loggedAmount, currency);
                                    }
                                }

                                PlatformUtil.runSync(() -> {
                                    if (result.isSuccess()) {
                                        sender.sendMessage(text(lang.getMessage(subCommand + "-sender")
                                                .replace("{amount}", String.valueOf(finalAmount))
                                                .replace("{player}", targetName)));

                                        Sponge.server().player(targetUUID).ifPresent(p ->
                                                p.sendMessage(text(lang.getMessage(subCommand + "-target")
                                                        .replace("{amount}", String.valueOf(finalAmount)))));
                                    } else if (result.status() == TransactionResult.Status.INSUFFICIENT_FUNDS) {
                                        sender.sendMessage(text(lang.getMessage("take-insufficient")
                                                .replace("{balance}", String.format("%.2f", currentBal))));
                                    } else {
                                        sender.sendMessage(text(lang.getMessage("transaction-error")
                                                .replace("{error}", safe(result.errorMessage(), "unknown error"))));
                                    }
                                });
                            });
                            break;
                        }

                        case "bal":
                        case "balance": {
                            EconomyProvider balProvider = VaultMT.getProvider();
                            if (balProvider == null) {
                                sender.sendMessage(text(lang.getMessage("error-provider")));
                                return CommandResult.success();
                            }

                            if (args.length > 1) {
                                final String targetArg = args[1];
                                PlatformUtil.runAsync(() -> {
                                    Optional<User> userOpt = Sponge.server().userManager().load(targetArg).join();
                                    if (!userOpt.isPresent()) {
                                        PlatformUtil.runSync(() -> sender.sendMessage(text(lang.getMessage("player-never-played").replace("{player}", targetArg))));
                                        return;
                                    }
                                    User balTarget = userOpt.get();
                                    double bal = balProvider.getBalance(balTarget.uniqueId());
                                    String name = safe(balTarget.name(), targetArg);
                                    PlatformUtil.runSync(() -> sender.sendMessage(text(lang.getMessage("balance-check")
                                            .replace("{player}", name)
                                            .replace("{balance}", String.format("%.2f", bal)))));
                                });
                            } else if (sender.subject() instanceof ServerPlayer) {
                                ServerPlayer sp = (ServerPlayer) sender.subject();
                                UUID uuid = sp.uniqueId();
                                String name = sp.name();
                                PlatformUtil.runAsync(() -> {
                                    double bal = balProvider.getBalance(uuid);
                                    PlatformUtil.runSync(() -> sender.sendMessage(text(lang.getMessage("balance-check")
                                            .replace("{player}", name)
                                            .replace("{balance}", String.format("%.2f", bal)))));
                                });
                            } else {
                                sender.sendMessage(text(lang.getMessage("console-needs-player")));
                            }
                            break;
                        }

                        case "pay": {
                            if (!(sender.subject() instanceof ServerPlayer)) {
                                sender.sendMessage(text(lang.getMessage("no-console")));
                                return CommandResult.success();
                            }

                            ServerPlayer pSender = (ServerPlayer) sender.subject();

                            if (args.length < 3) {
                                pSender.sendMessage(text(lang.getMessage("pay-usage")));
                                return CommandResult.success();
                            }

                            double payAmount;
                            try {
                                payAmount = Double.parseDouble(args[2]);
                            } catch (NumberFormatException e) {
                                pSender.sendMessage(text(lang.getMessage("not-a-number").replace("{value}", args[2])));
                                return CommandResult.success();
                            }

                            if (!Double.isFinite(payAmount) || payAmount <= 0) {
                                pSender.sendMessage(text(lang.getMessage("pay-zero")));
                                return CommandResult.success();
                            }

                            // 1. Проверка лимитов перевода (корректный путь economy.limits.*)
                            double minPay = platform.getConfigDouble("economy.limits.min-pay",
                                    platform.getConfigDouble("settings.limits.min-pay", 1.0));
                            double maxPay = platform.getConfigDouble("economy.limits.max-pay",
                                    platform.getConfigDouble("settings.limits.max-pay", 100000.0));

                            if (payAmount < minPay) {
                                pSender.sendMessage(text(lang.getMessage("pay-min-limit").replace("{min}", String.valueOf(minPay))));
                                return CommandResult.success();
                            }

                            if (payAmount > maxPay) {
                                pSender.sendMessage(text(lang.getMessage("pay-max-limit").replace("{max}", String.valueOf(maxPay))));
                                return CommandResult.success();
                            }

                            EconomyProvider payProvider = VaultMT.getProvider();
                            if (payProvider == null) {
                                pSender.sendMessage(text(lang.getMessage("error-provider")));
                                return CommandResult.success();
                            }

                            final UUID senderUuid = pSender.uniqueId();
                            final String senderName = pSender.name();
                            final String targetArg = args[1];
                            final double feeRaw = calculateDynamicFee(platform, payAmount);
                            final double finalFee = (Double.isFinite(feeRaw) && feeRaw >= 0) ? feeRaw : 0.0;
                            final double totalDeduction = payAmount + finalFee;
                            final double effectiveFeePercent = (finalFee / payAmount) * 100.0;
                            final String currency = platform.getConfigString("economy.default-currency", "mt");
                            final List<String> blacklist = platform.getConfigStringList("settings.blacklist");

                            PlatformUtil.runAsync(() -> {
                                Optional<User> targetPOpt = Sponge.server().userManager().load(targetArg).join();
                                if (!targetPOpt.isPresent()) {
                                    PlatformUtil.runSync(() -> Sponge.server().player(senderUuid).ifPresent(s ->
                                            s.sendMessage(text(lang.getMessage("player-never-played").replace("{player}", targetArg)))));
                                    return;
                                }

                                User targetP = targetPOpt.get();
                                UUID targetUuid = targetP.uniqueId();
                                String targetName = safe(targetP.name(), targetArg);

                                if (senderUuid.equals(targetUuid)) {
                                    PlatformUtil.runSync(() -> Sponge.server().player(senderUuid).ifPresent(s ->
                                            s.sendMessage(text(lang.getMessage("pay-self")))));
                                    return;
                                }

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
                                    PlatformUtil.runSync(() -> Sponge.server().player(senderUuid).ifPresent(s ->
                                            s.sendMessage(text(lang.getMessage("pay-blacklisted-sender")))));
                                    return;
                                }

                                if (targetBlocked) {
                                    PlatformUtil.runSync(() -> Sponge.server().player(senderUuid).ifPresent(s ->
                                            s.sendMessage(text(lang.getMessage("pay-blacklisted-target").replace("{player}", targetName)))));
                                    return;
                                }

                                TransactionResult withdrawResult = payProvider.withdraw(senderUuid, totalDeduction);

                                if (!withdrawResult.isSuccess()) {
                                    PlatformUtil.runSync(() -> Sponge.server().player(senderUuid).ifPresent(s -> {
                                        if (withdrawResult.status() == TransactionResult.Status.INSUFFICIENT_FUNDS) {
                                            if (finalFee > 0) {
                                                s.sendMessage(text(lang.getMessage("pay-insufficient-fee")
                                                        .replace("{amount}", String.valueOf(payAmount))
                                                        .replace("{fee}", String.format("%.1f", effectiveFeePercent))
                                                        .replace("{total}", String.format("%.2f", totalDeduction))));
                                            } else {
                                                s.sendMessage(text(lang.getMessage("pay-insufficient")));
                                            }
                                        } else {
                                            s.sendMessage(text(lang.getMessage("pay-fail")
                                                    .replace("{error}", safe(withdrawResult.errorMessage(), "unknown error"))));
                                        }
                                    }));
                                    return;
                                }

                                TransactionResult depositResult = payProvider.deposit(targetUuid, payAmount);

                                if (depositResult.isSuccess()) {
                                    LoggableProvider loggable = LoggableProvider.unwrap(payProvider);
                                    if (loggable != null) {
                                        loggable.addLog(senderUuid, senderName, "Перевод игроку " + targetName, -totalDeduction, currency);
                                        loggable.addLog(targetUuid, targetName, "Получено от " + senderName, payAmount, currency);
                                    }

                                    PlatformUtil.runSync(() -> {
                                        Sponge.server().player(senderUuid).ifPresent(s -> {
                                            if (finalFee > 0) {
                                                s.sendMessage(text(lang.getMessage("pay-success-fee")
                                                        .replace("{amount}", String.valueOf(payAmount))
                                                        .replace("{player}", targetName)
                                                        .replace("{fee}", String.format("%.2f", finalFee))));
                                            } else {
                                                s.sendMessage(text(lang.getMessage("pay-success")
                                                        .replace("{amount}", String.valueOf(payAmount))
                                                        .replace("{player}", targetName)));
                                            }
                                        });

                                        Sponge.server().player(targetUuid).ifPresent(p ->
                                                p.sendMessage(text(lang.getMessage("pay-received")
                                                        .replace("{player}", senderName)
                                                        .replace("{amount}", String.valueOf(payAmount)))));
                                    });
                                } else {
                                    TransactionResult refund = payProvider.deposit(senderUuid, totalDeduction);
                                    if (!refund.isSuccess()) {
                                        plugin.getLogger().error("КРИТИЧЕСКАЯ ОШИБКА: не удалось вернуть " + totalDeduction + " игроку " + senderName + " (" + senderUuid + ")!");
                                    } else {
                                        plugin.getLogger().warn("Сбой транзакции /emt pay: " + safe(depositResult.errorMessage(), "unknown error"));
                                    }

                                    PlatformUtil.runSync(() -> Sponge.server().player(senderUuid).ifPresent(s ->
                                            s.sendMessage(text(lang.getMessage("pay-refunded")))));
                                }
                            });
                            break;
                        }

                        default:
                            sender.sendMessage(text(lang.getMessage("unknown-command")));
                            break;
                    }

                    return CommandResult.success();
                })
                .build();

        event.register(pluginContainer, emtCommand, "emt", "economy", "money");
    }

    private static double calculateDynamicFee(VaultPlatform platform, double amount) {
        boolean dynamicEnabled = platform.getConfigBoolean("economy.dynamic-tax.enabled",
                platform.getConfigBoolean("settings.dynamic-tax.enabled", false));

        if (dynamicEnabled) {
            List<String> brackets = platform.getConfigStringList("economy.dynamic-tax.brackets");
            if (brackets.isEmpty()) {
                brackets = platform.getConfigStringList("settings.dynamic-tax.brackets");
            }
            double rate = platform.getConfigDouble("economy.dynamic-tax.default-rate",
                    platform.getConfigDouble("settings.dynamic-tax.default-rate", 0.0));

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

        double staticRate = platform.getConfigDouble("economy.transfer-fee",
                platform.getConfigDouble("settings.transfer-fee", 0.0));
        return amount * Math.max(0.0, staticRate);
    }

    private static void sendHelp(CommandCause sender) {
        LanguageManager lang = VaultMTSponge.getLang();
        sender.sendMessage(text(lang.getMessage("help-header")));
        sender.sendMessage(text(lang.getMessage("help-balance")));
        sender.sendMessage(text(lang.getMessage("help-pay")));
        if (sender.hasPermission("vaultmt.admin")) {
            sender.sendMessage(text(lang.getMessage("help-give")));
            sender.sendMessage(text(lang.getMessage("help-take")));
            sender.sendMessage(text(lang.getMessage("help-set")));
            sender.sendMessage(text(lang.getMessage("help-version")));
            sender.sendMessage(text(lang.getMessage("help-reload")));
        }
        sender.sendMessage(text(lang.getMessage("help-footer")));
    }
}
