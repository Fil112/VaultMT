package mt.vault.bukkit;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import mt.vault.api.EconomyProvider;
import mt.vault.api.VaultMT;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.file.FileConfiguration;
import org.jetbrains.annotations.NotNull;

public class EmtExpansion extends PlaceholderExpansion {

    @Override
    public @NotNull String getIdentifier() {
        return "vaultmt";
    }

    @Override
    public @NotNull String getAuthor() {
        return "Keylo";
    }

    @Override
    public @NotNull String getVersion() {
        VaultMTBukkit plugin = VaultMTBukkit.getInstance();
        return plugin != null ? plugin.getDescription().getVersion() : "1.2.0";
    }

    @Override
    public String onRequest(OfflinePlayer player, @NotNull String params) {
        if (player == null) return "";

        EconomyProvider provider = VaultMT.getProvider();
        if (provider == null) return "0.0";

        FileConfiguration config = VaultMTBukkit.getInstance().getConfig();

        // %vaultmt_balance% — просто число
        if (params.equalsIgnoreCase("balance")) {
            return String.valueOf(provider.getBalance(player.getUniqueId()));
        }

        // %vaultmt_formatted% — баланс с символом валюты (из конфига)
        if (params.equalsIgnoreCase("formatted")) {
            double bal = provider.getBalance(player.getUniqueId());
            String defaultCurr = config.getString("economy.default-currency", "mt");
            String symbol = config.getString("economy.currencies." + defaultCurr + ".symbol",
                    config.getString("economy.currency.symbol", "$"));
            String format = config.getString("economy.currencies." + defaultCurr + ".format",
                    config.getString("economy.currency.format", "%.2f %s"));
            try {
                if (format.contains("%s")) {
                    return String.format(format, bal, symbol);
                }
                return String.format(format, bal);
            } catch (Exception e) {
                return String.format("%.2f %s", bal, symbol);
            }
        }

        // %vaultmt_fee% — текущая комиссия в процентах для инфо-панелей
        if (params.equalsIgnoreCase("fee")) {
            double feeRate;
            if (config.getBoolean("economy.dynamic-tax.enabled", false)) {
                feeRate = config.getDouble("economy.dynamic-tax.default-rate", 0.0);
            } else {
                feeRate = config.getDouble("economy.transfer-fee", config.getDouble("transfer-fee", 0.0));
            }
            return String.format("%.1f%%", feeRate * 100.0);
        }

        return null;
    }
}
