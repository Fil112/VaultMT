package mt.bridge;

import com.ghostchu.quickshop.api.obj.QUser;
import mt.vault.api.EconomyProvider;
import mt.vault.api.TransactionResult;
import mt.vault.api.VaultMT;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;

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
        return true;
    }

    @Override
    public @NotNull String format(@NotNull BigDecimal amount, @NotNull String world, @Nullable String currency) {
        String curr = isDefaultCurrency(currency) ? "mt" : currency;
        return String.format("%.2f %s", amount.doubleValue(), curr);
    }

    @Override
    public @NotNull BigDecimal balance(@NotNull QUser user, @NotNull String world, @Nullable String currency) {
        EconomyProvider mtCore = core();
        if (mtCore == null) {
            setError("VaultMT provider is unavailable");
            return BigDecimal.ZERO;
        }
        double bal = isDefaultCurrency(currency)
                ? mtCore.getBalance(user.getUniqueId())
                : mtCore.getBalance(user.getUniqueId(), currency);
        if (!Double.isFinite(bal)) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.valueOf(bal);
    }

    @Override
    public boolean deposit(@NotNull QUser user, @NotNull String world, @Nullable String currency, @NotNull BigDecimal amount) {
        EconomyProvider mtCore = core();
        if (mtCore == null) {
            setError("VaultMT provider is unavailable");
            return false;
        }
        if (!isValidAmount(amount)) {
            return false;
        }

        double amt = amount.doubleValue();
        TransactionResult result = isDefaultCurrency(currency)
                ? mtCore.deposit(user.getUniqueId(), amt)
                : mtCore.deposit(user.getUniqueId(), amt, currency);

        if (!result.isSuccess()) {
            setError(result.errorMessage() != null ? result.errorMessage() : result.status().name());
        }
        return result.isSuccess();
    }

    @Override
    public boolean withdraw(@NotNull QUser user, @NotNull String world, @Nullable String currency, @NotNull BigDecimal amount) {
        EconomyProvider mtCore = core();
        if (mtCore == null) {
            setError("VaultMT provider is unavailable");
            return false;
        }
        if (!isValidAmount(amount)) {
            return false;
        }

        double amt = amount.doubleValue();
        TransactionResult result = isDefaultCurrency(currency)
                ? mtCore.withdraw(user.getUniqueId(), amt)
                : mtCore.withdraw(user.getUniqueId(), amt, currency);

        if (!result.isSuccess()) {
            setError(result.errorMessage() != null ? result.errorMessage() : result.status().name());
        }
        return result.isSuccess();
    }

    @Override
    public boolean transfer(@NotNull QUser from, @NotNull QUser to, @NotNull String world, @Nullable String currency, @NotNull BigDecimal amount) {
        EconomyProvider mtCore = core();
        if (mtCore == null) {
            setError("VaultMT provider is unavailable");
            return false;
        }
        if (!isValidAmount(amount)) {
            return false;
        }

        double amt = amount.doubleValue();
        boolean useDefault = isDefaultCurrency(currency);

        TransactionResult withdraw = useDefault
                ? mtCore.withdraw(from.getUniqueId(), amt)
                : mtCore.withdraw(from.getUniqueId(), amt, currency);

        if (!withdraw.isSuccess()) {
            setError(withdraw.errorMessage() != null ? withdraw.errorMessage() : withdraw.status().name());
            return false;
        }

        TransactionResult deposit = useDefault
                ? mtCore.deposit(to.getUniqueId(), amt)
                : mtCore.deposit(to.getUniqueId(), amt, currency);

        if (deposit.isSuccess()) {
            return true;
        }

        // Откат при ошибке начисления
        TransactionResult refund = useDefault
                ? mtCore.deposit(from.getUniqueId(), amt)
                : mtCore.deposit(from.getUniqueId(), amt, currency);

        if (!refund.isSuccess()) {
            setError("Deposit failed and refund failed for " + from.getUniqueId());
        } else {
            setError(deposit.errorMessage() != null ? deposit.errorMessage() : deposit.status().name());
        }
        return false;
    }
}
