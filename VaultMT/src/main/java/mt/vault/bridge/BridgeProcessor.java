package mt.vault.bridge;

import mt.vault.api.EconomyProvider;
import mt.vault.api.TransactionResult;
import mt.vault.core.Provider;
import mt.vault.core.VaultPlatform;

import java.util.UUID;

/**
 * Внутренний обработчик запросов от шлюза.
 * Отвечает за валидацию, логирование и вызов методов экономики.
 */
public class BridgeProcessor {

    private final VaultPlatform platform;
    private final Provider providerManager;

    public BridgeProcessor(VaultPlatform platform, Provider providerManager) {
        this.platform = platform;
        this.providerManager = providerManager;
    }

    public boolean processWithdraw(String sourcePlugin, UUID player, double amount) {
        if (!validateRequest(sourcePlugin, "Withdraw", player, amount)) return false;

        EconomyProvider provider = providerManager.get();
        if (provider == null) {
            platform.warning("[Bridge - " + sourcePlugin + "] Отказ: провайдер экономики не инициализирован.");
            return false;
        }

        platform.info("[Bridge - " + sourcePlugin + "] Запрос на списание " + amount + " от " + player);

        TransactionResult result = provider.withdraw(player, amount);

        if (result.isSuccess()) {
            platform.info("[Bridge - " + sourcePlugin + "] Успешно списано.");
            return true;
        } else {
            String err = result.errorMessage() != null ? result.errorMessage() : result.status().name();
            platform.warning("[Bridge - " + sourcePlugin + "] Отказ: Транзакция отклонена для " + player + " (" + err + ")");
            return false;
        }
    }

    public boolean processDeposit(String sourcePlugin, UUID player, double amount) {
        if (!validateRequest(sourcePlugin, "Deposit", player, amount)) return false;

        EconomyProvider provider = providerManager.get();
        if (provider == null) {
            platform.warning("[Bridge - " + sourcePlugin + "] Отказ: провайдер экономики не инициализирован.");
            return false;
        }

        platform.info("[Bridge - " + sourcePlugin + "] Запрос на начисление " + amount + " для " + player);

        TransactionResult result = provider.deposit(player, amount);
        return result.isSuccess();
    }

    public double processBalanceCheck(String sourcePlugin, UUID player) {
        if (player == null) {
            platform.warning("[Bridge - " + sourcePlugin + "] Запрос баланса для null UUID.");
            return 0.0;
        }
        EconomyProvider provider = providerManager.get();
        if (provider == null) {
            platform.warning("[Bridge - " + sourcePlugin + "] Отказ: провайдер экономики не инициализирован.");
            return 0.0;
        }
        return provider.getBalance(player);
    }

    /**
     * Внутренняя защита от некорректных сумм (<= 0, NaN, Infinity) и null UUID
     */
    private boolean validateRequest(String sourcePlugin, String action, UUID player, double amount) {
        if (player == null) {
            platform.severe("[Bridge - " + sourcePlugin + "] КРИТИЧЕСКАЯ ОШИБКА! Попытка " + action + " для null UUID.");
            return false;
        }
        if (!Double.isFinite(amount) || amount <= 0) {
            platform.severe("[Bridge - " + sourcePlugin + "] КРИТИЧЕСКАЯ ОШИБКА! Попытка " + action + " с некорректной суммой: " + amount);
            return false;
        }
        return true;
    }
}