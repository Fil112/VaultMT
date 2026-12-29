package mt.vault.core;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import mt.vault.api.EconomyProvider;
import mt.vault.api.TransactionResult;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public class MySQLProvider implements EconomyProvider, LoggableProvider {

    private static final Object FILE_LOG_LOCK = new Object();

    private volatile HikariDataSource dataSource;
    private final VaultPlatform platform;
    private volatile BalanceSyncCallback balanceSyncCallback;

    public MySQLProvider(VaultPlatform platform) {
        this.platform = platform;
    }

    @Override
    public void setBalanceSyncCallback(BalanceSyncCallback callback) {
        this.balanceSyncCallback = callback;
    }

    public boolean isConnected() {
        HikariDataSource ds = this.dataSource;
        return ds != null && !ds.isClosed();
    }

    public void connect() {
        try {
            String host = platform.getConfigString("storage.database.mysql.host", "localhost");
            String port = platform.getConfigString("storage.database.mysql.port", "3306");
            String database = platform.getConfigString("storage.database.mysql.database", "vaultmt");
            String username = platform.getConfigString("storage.database.mysql.username", "root");
            String password = platform.getConfigString("storage.database.mysql.password", "");
            boolean useSSL = platform.getConfigBoolean("storage.database.mysql.use-ssl", false);

            HikariConfig config = new HikariConfig();
            // autoReconnect=true не рекомендуется с HikariCP — пул сам переподключает соединения
            config.setJdbcUrl("jdbc:mysql://" + host + ":" + port + "/" + database + "?useSSL=" + useSSL);
            config.setUsername(username);
            config.setPassword(password);

            // Настройки пула из конфига
            int maxPool = Math.max(1, (int) platform.getConfigDouble("storage.database.mysql.pool-settings.maximum-pool-size", 10.0));
            int minIdle = Math.max(0, Math.min(maxPool, (int) platform.getConfigDouble("storage.database.mysql.pool-settings.minimum-idle", 2.0)));
            long timeout = Math.max(1000L, (long) platform.getConfigDouble("storage.database.mysql.pool-settings.connection-timeout", 30000.0));

            config.setMaximumPoolSize(maxPool);
            config.setMinimumIdle(minIdle);
            config.setConnectionTimeout(timeout);
            config.setPoolName("VaultMT-MySQLPool");

            this.dataSource = new HikariDataSource(config);

            initTables();
            platform.info("База данных MySQL (HikariCP) успешно подключена!");
        } catch (Exception e) {
            if (this.dataSource != null && !this.dataSource.isClosed()) {
                this.dataSource.close();
            }
            this.dataSource = null;
            platform.severe("Ошибка при подключении пула MySQL! Проверьте настройки в конфигурации: " + e.getMessage());
            e.printStackTrace();
        }
    }

    private void initTables() {
        try (Connection conn = dataSource.getConnection(); Statement stmt = conn.createStatement()) {
            stmt.execute("CREATE TABLE IF NOT EXISTS mt_balances (" +
                    "uuid VARCHAR(36), " +
                    "currency VARCHAR(32), " +
                    "amount DOUBLE, " +
                    "last_active TIMESTAMP DEFAULT CURRENT_TIMESTAMP, " +
                    "PRIMARY KEY(uuid, currency))");

            try {
                stmt.execute("ALTER TABLE mt_balances ADD COLUMN last_active TIMESTAMP DEFAULT CURRENT_TIMESTAMP");
            } catch (SQLException ignored) {
            }

            stmt.execute("CREATE TABLE IF NOT EXISTS mt_logs (" +
                    "id INT AUTO_INCREMENT PRIMARY KEY, " +
                    "uuid VARCHAR(36), " +
                    "action TEXT, " +
                    "amount DOUBLE, " +
                    "currency VARCHAR(32), " +
                    "timestamp TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
        } catch (SQLException e) {
            platform.severe("Ошибка при инициализации таблиц MySQL: " + e.getMessage());
            e.printStackTrace();
        }
    }

    @Override
    public void updateLastActive(UUID uuid) {
        if (uuid == null || !isConnected()) return;
        platform.runAsync(() -> {
            if (!isConnected()) return;
            String sql = "UPDATE mt_balances SET last_active = NOW() WHERE uuid = ?";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement pstmt = conn.prepareStatement(sql)) {
                pstmt.setString(1, uuid.toString());
                pstmt.executeUpdate();
            } catch (SQLException e) {
                platform.severe("Ошибка обновления last_active (MySQL): " + e.getMessage());
            }
        });
    }

    @Override
    public void processOfflineTax() {
        if (!platform.getConfigBoolean("economy.offline-tax.enabled", false)) return;
        if (!isConnected()) return;

        int days = Math.max(0, (int) platform.getConfigDouble("economy.offline-tax.inactive-days", 30.0));
        String type = platform.getConfigString("economy.offline-tax.tax-type", "PERCENT");
        double value = platform.getConfigDouble("economy.offline-tax.tax-value", 2.0);
        if (!Double.isFinite(value) || value <= 0) return;

        platform.runAsync(() -> {
            if (!isConnected()) return;
            String selectSql = "SELECT uuid, currency, amount FROM mt_balances WHERE last_active <= DATE_SUB(NOW(), INTERVAL ? DAY) AND amount > 0";
            String updateSql = "UPDATE mt_balances SET amount = ?, last_active = NOW() WHERE uuid = ? AND currency = ?";

            List<TaxRecord> pending = new ArrayList<>();
            List<TaxRecord> applied = new ArrayList<>();

            try (Connection conn = dataSource.getConnection()) {
                try (PreparedStatement pstmt = conn.prepareStatement(selectSql)) {
                    pstmt.setInt(1, days);
                    try (ResultSet rs = pstmt.executeQuery()) {
                        while (rs.next()) {
                            String uuidStr = rs.getString("uuid");
                            String currency = rs.getString("currency");
                            double currentAmount = rs.getDouble("amount");
                            if (!Double.isFinite(currentAmount) || currentAmount <= 0) continue;

                            double taxToPay = type.equalsIgnoreCase("PERCENT") ? currentAmount * (value / 100.0) : value;
                            if (!Double.isFinite(taxToPay) || taxToPay <= 0) continue;

                            double newAmount = Math.max(0.0, currentAmount - taxToPay);
                            double actualDeducted = currentAmount - newAmount;
                            if (actualDeducted > 0) {
                                pending.add(new TaxRecord(UUID.fromString(uuidStr), currency, currentAmount, newAmount, actualDeducted));
                            }
                        }
                    }
                }

                if (pending.isEmpty()) return;

                boolean prevAutoCommit = conn.getAutoCommit();
                conn.setAutoCommit(false);
                try (PreparedStatement updateStmt = conn.prepareStatement(updateSql)) {
                    for (TaxRecord rec : pending) {
                        updateStmt.setDouble(1, rec.newAmount);
                        updateStmt.setString(2, rec.uuid.toString());
                        updateStmt.setString(3, rec.currency.toLowerCase());
                        if (updateStmt.executeUpdate() > 0) {
                            applied.add(rec);
                        }
                    }
                    conn.commit();
                } catch (SQLException e) {
                    conn.rollback();
                    throw e;
                } finally {
                    conn.setAutoCommit(prevAutoCommit);
                }

                BalanceSyncCallback cb = this.balanceSyncCallback;
                for (TaxRecord rec : applied) {
                    addLog(rec.uuid, "Offline", "Офлайн-налог (" + type + ")", -rec.actualDeducted, rec.currency);
                    if (cb != null) {
                        cb.onBalanceChanged(rec.uuid, rec.currency, rec.oldAmount, rec.newAmount, "offline_tax");
                    }
                }

                if (!applied.isEmpty()) {
                    platform.info("Офлайн-налог успешно списан с " + applied.size() + " неактивных счетов.");
                }
            } catch (SQLException e) {
                platform.severe("Ошибка при начислении офлайн-налога (MySQL): " + e.getMessage());
            }
        });
    }

    private static class TaxRecord {
        final UUID uuid;
        final String currency;
        final double oldAmount;
        final double newAmount;
        final double actualDeducted;

        TaxRecord(UUID uuid, String currency, double oldAmount, double newAmount, double actualDeducted) {
            this.uuid = uuid;
            this.currency = currency;
            this.oldAmount = oldAmount;
            this.newAmount = newAmount;
            this.actualDeducted = actualDeducted;
        }
    }

    private String getDefaultCurrency() {
        return platform.getConfigString("economy.default-currency", "mt");
    }

    @Override
    public String getName() {
        return "VaultMT-MySQL";
    }

    @Override
    public boolean hasAccount(UUID uuid) {
        if (uuid == null || !isConnected()) return false;
        String sql = "SELECT 1 FROM mt_balances WHERE uuid = ? AND currency = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, uuid.toString());
            pstmt.setString(2, getDefaultCurrency().toLowerCase());
            try (ResultSet rs = pstmt.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            platform.severe("Ошибка проверки аккаунта (MySQL): " + e.getMessage());
        }
        return false;
    }

    @Override
    public boolean createAccount(UUID uuid) {
        if (uuid == null || !isConnected()) return false;
        double startBal = platform.getConfigDouble("economy.start-balance", 100.0);
        if (!Double.isFinite(startBal) || startBal < 0) {
            startBal = 0.0;
        }
        String sql = "INSERT IGNORE INTO mt_balances (uuid, currency, amount, last_active) VALUES (?, ?, ?, NOW())";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, uuid.toString());
            pstmt.setString(2, getDefaultCurrency().toLowerCase());
            pstmt.setDouble(3, startBal);
            return pstmt.executeUpdate() > 0;
        } catch (SQLException e) {
            platform.severe("Ошибка создания аккаунта (MySQL): " + e.getMessage());
        }
        return false;
    }

    @Override
    public double getBalance(UUID uuid) {
        return getBalance(uuid, getDefaultCurrency());
    }

    @Override
    public double getBalance(UUID uuid, String currency) {
        if (uuid == null || currency == null || !isConnected()) return 0.0;
        String sql = "SELECT amount FROM mt_balances WHERE uuid = ? AND currency = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, uuid.toString());
            pstmt.setString(2, currency.toLowerCase());
            try (ResultSet rs = pstmt.executeQuery()) {
                if (rs.next()) return rs.getDouble("amount");
            }
        } catch (SQLException e) {
            platform.severe("Ошибка получения баланса (MySQL): " + e.getMessage());
        }
        return 0.0;
    }

    @Override
    public TransactionResult setBalance(UUID uuid, double amount) {
        return setBalance(uuid, amount, getDefaultCurrency());
    }

    @Override
    public TransactionResult deposit(UUID uuid, double amount) {
        return deposit(uuid, amount, getDefaultCurrency());
    }

    @Override
    public TransactionResult withdraw(UUID uuid, double amount) {
        return withdraw(uuid, amount, getDefaultCurrency());
    }

    @Override
    public TransactionResult setBalance(UUID uuid, double amount, String currency) {
        if (uuid == null || currency == null) {
            return TransactionResult.failure(TransactionResult.Status.FAILURE, "Некорректные аргументы");
        }
        if (!Double.isFinite(amount) || amount < 0) {
            return TransactionResult.failure(TransactionResult.Status.FAILURE, "Некорректная сумма баланса: " + amount);
        }
        if (!isConnected()) {
            return TransactionResult.failure(TransactionResult.Status.FAILURE, "База данных MySQL недоступна");
        }

        String sql = "INSERT INTO mt_balances (uuid, currency, amount, last_active) VALUES (?, ?, ?, NOW()) " +
                "ON DUPLICATE KEY UPDATE amount = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, uuid.toString());
            pstmt.setString(2, currency.toLowerCase());
            pstmt.setDouble(3, amount);
            pstmt.setDouble(4, amount);
            pstmt.executeUpdate();
            return TransactionResult.success(amount, amount, "set_balance");
        } catch (SQLException e) {
            platform.severe("Ошибка setBalance (MySQL): " + e.getMessage());
            return TransactionResult.failure(TransactionResult.Status.FAILURE, e.getMessage());
        }
    }

    @Override
    public TransactionResult deposit(UUID uuid, double amount, String currency) {
        if (uuid == null || currency == null) {
            return TransactionResult.failure(TransactionResult.Status.FAILURE, "Некорректные аргументы");
        }
        if (!Double.isFinite(amount) || amount <= 0) {
            return TransactionResult.failure(TransactionResult.Status.FAILURE, "Сумма пополнения должна быть больше 0");
        }
        if (!isConnected()) {
            return TransactionResult.failure(TransactionResult.Status.FAILURE, "База данных MySQL недоступна");
        }

        String curr = currency.toLowerCase();
        String upsertSql = "INSERT INTO mt_balances (uuid, currency, amount, last_active) VALUES (?, ?, ?, NOW()) " +
                "ON DUPLICATE KEY UPDATE amount = amount + ?";
        String selectSql = "SELECT amount FROM mt_balances WHERE uuid = ? AND currency = ?";

        try (Connection conn = dataSource.getConnection()) {
            boolean prevAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement upd = conn.prepareStatement(upsertSql)) {
                    upd.setString(1, uuid.toString());
                    upd.setString(2, curr);
                    upd.setDouble(3, amount);
                    upd.setDouble(4, amount);
                    upd.executeUpdate();
                }

                double newBalance;
                try (PreparedStatement sel = conn.prepareStatement(selectSql)) {
                    sel.setString(1, uuid.toString());
                    sel.setString(2, curr);
                    try (ResultSet rs = sel.executeQuery()) {
                        newBalance = rs.next() ? rs.getDouble("amount") : amount;
                    }
                }

                if (!Double.isFinite(newBalance)) {
                    conn.rollback();
                    return TransactionResult.failure(TransactionResult.Status.FAILURE, "Переполнение баланса");
                }

                conn.commit();
                return TransactionResult.success(amount, newBalance, "deposit");
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(prevAutoCommit);
            }
        } catch (SQLException e) {
            platform.severe("Ошибка deposit (MySQL): " + e.getMessage());
            return TransactionResult.failure(TransactionResult.Status.FAILURE, e.getMessage());
        }
    }

    @Override
    public TransactionResult withdraw(UUID uuid, double amount, String currency) {
        if (uuid == null || currency == null) {
            return TransactionResult.failure(TransactionResult.Status.FAILURE, "Некорректные аргументы");
        }
        if (!Double.isFinite(amount) || amount <= 0) {
            return TransactionResult.failure(TransactionResult.Status.FAILURE, "Сумма списания должна быть больше 0");
        }
        if (!isConnected()) {
            return TransactionResult.failure(TransactionResult.Status.FAILURE, "База данных MySQL недоступна");
        }

        String curr = currency.toLowerCase();
        String updateSql = "UPDATE mt_balances SET amount = amount - ? WHERE uuid = ? AND currency = ? AND amount >= ?";
        String selectSql = "SELECT amount FROM mt_balances WHERE uuid = ? AND currency = ?";

        try (Connection conn = dataSource.getConnection()) {
            boolean prevAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {
                int updated;
                try (PreparedStatement upd = conn.prepareStatement(updateSql)) {
                    upd.setDouble(1, amount);
                    upd.setString(2, uuid.toString());
                    upd.setString(3, curr);
                    upd.setDouble(4, amount);
                    updated = upd.executeUpdate();
                }

                if (updated == 0) {
                    conn.rollback();
                    return TransactionResult.failure(TransactionResult.Status.INSUFFICIENT_FUNDS, "Недостаточно средств");
                }

                double newBalance;
                try (PreparedStatement sel = conn.prepareStatement(selectSql)) {
                    sel.setString(1, uuid.toString());
                    sel.setString(2, curr);
                    try (ResultSet rs = sel.executeQuery()) {
                        newBalance = rs.next() ? rs.getDouble("amount") : 0.0;
                    }
                }

                if (!Double.isFinite(newBalance) || newBalance < 0) {
                    conn.rollback();
                    return TransactionResult.failure(TransactionResult.Status.FAILURE, "Ошибка расчёта баланса");
                }

                conn.commit();
                return TransactionResult.success(amount, newBalance, "withdraw");
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(prevAutoCommit);
            }
        } catch (SQLException e) {
            platform.severe("Ошибка withdraw (MySQL): " + e.getMessage());
            return TransactionResult.failure(TransactionResult.Status.FAILURE, e.getMessage());
        }
    }

    @Override
    public void close() {
        HikariDataSource ds = this.dataSource;
        this.dataSource = null;
        if (ds != null && !ds.isClosed()) {
            ds.close();
            platform.info("Пул соединений MySQL успешно закрыт.");
        }
    }

    @Override
    public CompletableFuture<Boolean> hasAccountAsync(UUID uuid) {
        return CompletableFuture.supplyAsync(() -> hasAccount(uuid), platform::runAsync);
    }

    @Override
    public CompletableFuture<Boolean> createAccountAsync(UUID uuid) {
        return CompletableFuture.supplyAsync(() -> createAccount(uuid), platform::runAsync);
    }

    @Override
    public CompletableFuture<Double> getBalanceAsync(UUID uuid, String currency) {
        return CompletableFuture.supplyAsync(() -> getBalance(uuid, currency), platform::runAsync);
    }

    @Override
    public CompletableFuture<TransactionResult> setBalanceAsync(UUID uuid, double amount, String currency, String reason) {
        return CompletableFuture.supplyAsync(() -> {
            TransactionResult res = setBalance(uuid, amount, currency);
            return res.isSuccess() ? TransactionResult.success(amount, res.balance(), reason) : res;
        }, platform::runAsync);
    }

    @Override
    public CompletableFuture<TransactionResult> depositAsync(UUID uuid, double amount, String currency, String reason) {
        return CompletableFuture.supplyAsync(() -> {
            TransactionResult res = deposit(uuid, amount, currency);
            return res.isSuccess() ? TransactionResult.success(amount, res.balance(), reason) : res;
        }, platform::runAsync);
    }

    @Override
    public CompletableFuture<TransactionResult> withdrawAsync(UUID uuid, double amount, String currency, String reason) {
        return CompletableFuture.supplyAsync(() -> {
            TransactionResult res = withdraw(uuid, amount, currency);
            return res.isSuccess() ? TransactionResult.success(amount, res.balance(), reason) : res;
        }, platform::runAsync);
    }

    @Override
    public void addLog(UUID uuid, String playerName, String action, double amount, String currency) {
        if (uuid == null || !isConnected()) return;
        String safeName = (playerName != null ? playerName : "unknown").replaceAll("[^a-zA-Z0-9._-]", "_");
        String curr = currency != null ? currency.toLowerCase() : getDefaultCurrency().toLowerCase();

        platform.runAsync(() -> {
            if (!isConnected()) return;
            String sql = "INSERT INTO mt_logs (uuid, action, amount, currency) VALUES (?, ?, ?, ?)";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement pstmt = conn.prepareStatement(sql)) {
                pstmt.setString(1, uuid.toString());
                pstmt.setString(2, action);
                pstmt.setDouble(3, amount);
                pstmt.setString(4, curr);
                pstmt.executeUpdate();
            } catch (SQLException e) {
                platform.severe("Ошибка записи лога в MySQL: " + e.getMessage());
            }

            synchronized (FILE_LOG_LOCK) {
                try {
                    File logsFolder = new File(platform.getPluginFolder(), "logs");
                    if (!logsFolder.exists()) logsFolder.mkdirs();
                    File userFile = new File(logsFolder, safeName + "_" + uuid.toString() + ".txt");
                    boolean isNewFile = !userFile.exists();
                    SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
                    String time = sdf.format(new Date());

                    try (FileWriter fw = new FileWriter(userFile, true); PrintWriter pw = new PrintWriter(fw)) {
                        if (isNewFile) {
                            pw.println("=========================================");
                            pw.println("Финансовая история пользователя");
                            pw.println("Игрок: " + (playerName != null ? playerName : safeName));
                            pw.println("UUID: " + uuid.toString());
                            pw.println("Создано: " + time);
                            pw.println("=========================================");
                        }
                        pw.println("[" + time + "] " + action + " | Сумма: " + amount + " " + curr);
                    }
                } catch (IOException e) {
                    platform.severe("Ошибка записи лога в файл для " + safeName + ": " + e.getMessage());
                }
            }
        });
    }

    @Override
    public List<String> getLogs(UUID uuid, int page) {
        List<String> logs = new ArrayList<>();
        if (uuid == null || !isConnected()) return logs;

        int safePage = Math.max(1, page);
        int limit = 7;
        int offset = (safePage - 1) * limit;
        String sql = "SELECT timestamp, action, amount, currency FROM mt_logs WHERE uuid = ? ORDER BY timestamp DESC, id DESC LIMIT ? OFFSET ?";

        try (Connection conn = dataSource.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, uuid.toString());
            pstmt.setInt(2, limit);
            pstmt.setInt(3, offset);
            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    String time = rs.getString("timestamp");
                    String action = rs.getString("action");
                    double amount = rs.getDouble("amount");
                    String currency = rs.getString("currency");
                    logs.add("§8[" + time + "] §e" + action + " §a" + amount + " §7" + currency);
                }
            }
        } catch (SQLException e) {
            platform.severe("Ошибка чтения логов (MySQL): " + e.getMessage());
        }
        return logs;
    }

    @Override
    public EconomyStats getEconomyStats(String currency) {
        if (!isConnected()) return new EconomyStats(0, 0.0, null, 0.0);
        String curr = (currency != null ? currency : getDefaultCurrency()).toLowerCase();

        int count = 0;
        double total = 0.0;
        UUID richestUuid = null;
        double richestBalance = 0.0;

        String aggSql = "SELECT COUNT(*) AS cnt, COALESCE(SUM(amount), 0) AS total FROM mt_balances WHERE currency = ?";
        String topSql = "SELECT uuid, amount FROM mt_balances WHERE currency = ? ORDER BY amount DESC LIMIT 1";

        try (Connection conn = dataSource.getConnection()) {
            try (PreparedStatement pstmt = conn.prepareStatement(aggSql)) {
                pstmt.setString(1, curr);
                try (ResultSet rs = pstmt.executeQuery()) {
                    if (rs.next()) {
                        count = rs.getInt("cnt");
                        total = rs.getDouble("total");
                    }
                }
            }
            if (count > 0) {
                try (PreparedStatement pstmt = conn.prepareStatement(topSql)) {
                    pstmt.setString(1, curr);
                    try (ResultSet rs = pstmt.executeQuery()) {
                        if (rs.next()) {
                            richestUuid = UUID.fromString(rs.getString("uuid"));
                            richestBalance = rs.getDouble("amount");
                        }
                    }
                }
            }
        } catch (SQLException e) {
            platform.severe("Ошибка сбора статистики (MySQL): " + e.getMessage());
        }

        return new EconomyStats(count, total, richestUuid, richestBalance);
    }
}
