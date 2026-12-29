package mt.vault.core;

import mt.vault.api.EconomyProvider;

import java.util.List;
import java.util.UUID;

public interface LoggableProvider {

    void addLog(UUID uuid, String playerName, String action, double amount, String currency);

    List<String> getLogs(UUID uuid, int page);

    EconomyStats getEconomyStats(String currency);

    void setBalanceSyncCallback(BalanceSyncCallback callback);

    static LoggableProvider unwrap(EconomyProvider provider) {
        EconomyProvider current = provider;
        while (current instanceof RedisCachedProvider) {
            current = ((RedisCachedProvider) current).getBaseProvider();
        }
        if (current instanceof LoggableProvider) {
            return (LoggableProvider) current;
        }
        return null;
    }

    @FunctionalInterface
    interface BalanceSyncCallback {
        void onBalanceChanged(UUID uuid, String currency, double oldAmount, double newAmount, String reason);
    }

    class EconomyStats {
        private final int accountCount;
        private final double totalMoney;
        private final UUID richestUuid;
        private final double richestBalance;

        public EconomyStats(int accountCount, double totalMoney, UUID richestUuid, double richestBalance) {
            this.accountCount = accountCount;
            this.totalMoney = totalMoney;
            this.richestUuid = richestUuid;
            this.richestBalance = richestBalance;
        }

        public int getAccountCount() {
            return accountCount;
        }

        public double getTotalMoney() {
            return totalMoney;
        }

        public UUID getRichestUuid() {
            return richestUuid;
        }

        public double getRichestBalance() {
            return richestBalance;
        }
    }
}
