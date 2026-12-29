package mt.bridge;

import com.ghostchu.quickshop.api.obj.QUser;
import mt.vault.api.EconomyProvider;
import mt.vault.api.TransactionResult;
import mt.vault.api.VaultMT;
import mt.vault.bukkit.VaultMTBukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.util.UUID;

public class HikariEconomyAdapter implements com.ghostchu.quickshop.api.economy.EconomyProvider {

    private volatile String lastError = "";

    private EconomyProvider core() {
        return VaultMT.getProvider();
    }

    private void setError(@Nullable String error) {
        this.lastError = (error != null) ? error : "";
    }

    private boolean isDefaultCurrency(@Nullable String currency) {
        return currency == null || currency.isEmpty();
    }

    private String resolveDefaultCurrency() {
        VaultMTBukkit plugin = VaultMTBukkit.getInstance();
        if (plugin != null) {
            return plugin.getConfig().getString("economy.default-currency", "mt");
        }
        return "mt";
    }

    private boolean isValidUser(@Nullable QUser user) {
        if (user == null || user.getUniqueId() == null) {
            setError("User or UUID is null");
            return false;
        }
        return true;
    }

    private boolean isValidAmount(@Nullable BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) {
            setError("Amount must be greater than zero");
            return false;
        }
        double val = amount.doubleValue();
        if (!Double.isFinite(val) || val <= 0) {
            setError("Amount is not a finite positive number");
            return false;
        }
        return true;
    }

    @Override
    public @NotNull String name() {
        return "VaultMT";
    }

    @Override
    public String providerName() {
        return "VaultMT-Bridge";
    }

    @Override
    public @NotNull String lastError() {
        String err = this.lastError;
        return err != null ? err : "";
    }

    @Override
    public boolean valid() {
        return core() != null;
    }

    @Override
    public boolean multiCurrency() {
        return true;
    }

    @Override
    public boolean supportsCurrency(@NotNull String world, @Nullable String currency) {
        if (isDefaultCurrency(currency)) {
            return true;
        }
        VaultMTBukkit plugin = VaultMTBukkit.getInstance();
        if (plugin == null) {
            return true;
        }
        ConfigurationSection section = plugin.getConfig().getConfigurationSection("economy.currencies");
        if (section == null || section.getKeys(false).isEmpty()) {
            return true;
        }
        for (String key : section.getKeys(false)) {
            if (key.equalsIgnoreCase(currency)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public @NotNull String format(@NotNull BigDecimal amount, @NotNull String world, @Nullable String currency) {
        String curr = isDefaultCurrency(currency) ? resolveDefaultCurrency() : currency;
        String symbol = curr;
        String format = "%.2f %s";

        VaultMTBukkit plugin = VaultMTBukkit.getInstance();
        if (plugin != null) {
            FileConfiguration config = plugin.getConfig();
            symbol = config.getString("economy.currencies." + curr.toLowerCase() + ".symbol",
                    config.getString("economy.currencies." + curr + ".symbol", curr));
            format = config.getString("economy.currencies." + curr.toLowerCase() + ".format",
                    config.getString("economy.currencies." + curr + ".format", "%.2f %s"));
        }

        double val = amount.doubleValue();
        try {
            if (format.contains("%s")) {
                return String.format(format, val, symbol);
            }
            return String.format(format, val);
        } catch (Exception e) {
            return String.format("%.2f %s", val, symbol);
        }
    }

    @Override
    public @NotNull BigDecimal balance(@NotNull QUser user, @NotNull String world, @Nullable String currency) {
        if (!isValidUser(user)) {
            return BigDecimal.ZERO;
        }
        EconomyProvider mtCore = core();
        if (mtCore == null) {
            setError("VaultMT provider is unavailable");
            return BigDecimal.ZERO;
        }
        UUID uuid = user.getUniqueId();
        double bal = isDefaultCurrency(currency)
                ? mtCore.getBalance(uuid)
                : mtCore.getBalance(uuid, currency);
        if (!Double.isFinite(bal)) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.valueOf(bal);
    }

    @Override
    public boolean deposit(@NotNull QUser user, @NotNull String world, @Nullable String currency, @NotNull BigDecimal amount) {
        if (!isValidUser(user)) {
            return false;
        }
        EconomyProvider mtCore = core();
        if (mtCore == null) {
            setError("VaultMT provider is unavailable");
            return false;
        }
        if (!isValidAmount(amount)) {
            return false;
        }

        UUID uuid = user.getUniqueId();
        double amt = amount.doubleValue();
        TransactionResult result = isDefaultCurrency(currency)
                ? mtCore.deposit(uuid, amt)
                : mtCore.deposit(uuid, amt, currency);

        if (!result.isSuccess()) {
            setError(result.errorMessage() != null ? result.errorMessage() : result.status().name());
        }
        return result.isSuccess();
    }

    @Override
    public boolean withdraw(@NotNull QUser user, @NotNull String world, @Nullable String currency, @NotNull BigDecimal amount) {
        if (!isValidUser(user)) {
            return false;
        }
        EconomyProvider mtCore = core();
        if (mtCore == null) {
            setError("VaultMT provider is unavailable");
            return false;
        }
        if (!isValidAmount(amount)) {
            return false;
        }

        UUID uuid = user.getUniqueId();
        double amt = amount.doubleValue();
        TransactionResult result = isDefaultCurrency(currency)
                ? mtCore.withdraw(uuid, amt)
                : mtCore.withdraw(uuid, amt, currency);

        if (!result.isSuccess()) {
            setError(result.errorMessage() != null ? result.errorMessage() : result.status().name());
        }
        return result.isSuccess();
    }

    @Override
    public boolean transfer(@NotNull QUser from, @NotNull QUser to, @NotNull String world, @Nullable String currency, @NotNull BigDecimal amount) {
        if (!isValidUser(from) || !isValidUser(to)) {
            return false;
        }
        EconomyProvider mtCore = core();
        if (mtCore == null) {
            setError("VaultMT provider is unavailable");
            return false;
        }
        if (!isValidAmount(amount)) {
            return false;
        }

        UUID fromUuid = from.getUniqueId();
        UUID toUuid = to.getUniqueId();
        if (fromUuid.equals(toUuid)) {
            return true;
        }

        double amt = amount.doubleValue();
        boolean useDefault = isDefaultCurrency(currency);

        TransactionResult withdraw = useDefault
                ? mtCore.withdraw(fromUuid, amt)
                : mtCore.withdraw(fromUuid, amt, currency);

        if (!withdraw.isSuccess()) {
            setError(withdraw.errorMessage() != null ? withdraw.errorMessage() : withdraw.status().name());
            return false;
        }

        TransactionResult deposit = useDefault
                ? mtCore.deposit(toUuid, amt)
                : mtCore.deposit(toUuid, amt, currency);

        if (deposit.isSuccess()) {
            return true;
        }

        // Откат при ошибке начисления
        TransactionResult refund = useDefault
                ? mtCore.deposit(fromUuid, amt)
                : mtCore.deposit(fromUuid, amt, currency);

        if (!refund.isSuccess()) {
            setError("Deposit failed and refund failed for " + fromUuid);
        } else {
            setError(deposit.errorMessage() != null ? deposit.errorMessage() : deposit.status().name());
        }
        return false;
    }
}
