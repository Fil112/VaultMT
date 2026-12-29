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

public class SQLiteProvider implements EconomyProvider, LoggableProvider {

    private static final Object FILE_LOG_LOCK = new Object();

    private volatile HikariDataSource dataSource;
    private final VaultPlatform platform;
    private volatile BalanceSyncCallback balanceSyncCallback;

    public SQLiteProvider(VaultPlatform platform) {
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
            File dataFolder = new File(platform.getPluginFolder(), "data");
            if (!dataFolder.exists()) {
                dataFolder.mkdirs();
            }
            File dbFile = new File(dataFolder, "database.db");

            HikariConfig config = new HikariConfig();
            config.setJdbcUrl("jdbc:sqlite:" + dbFile.getAbsolutePath());
            config.setPoolName("VaultMT-SQLitePool");

            // Для SQLite критически важно использовать пул размером 1,
            // чтобы избежать ошибок 'database is locked'. HikariCP выстроит запросы в очередь.
            config.setMaximumPoolSize(1);

            this.dataSource = new HikariDataSource(config);

            initTables();
            platform.info("База данных SQLite (HikariCP) успешно подключена!");
        } catch (Exception e) {
            if (this.dataSource != null && !this.dataSource.isClosed()) {
                this.dataSource.close();
            }
            this.dataSource = null;
            platform.severe("Ошибка при подключении к SQLite: " + e.getMessage());
            e.printStackTrace();
        }
    }

    private void initTables() {
        try (Connection conn = dataSource.getConnection(); Statement stmt = conn.createStatement()) {
            stmt.execute("CREATE TABLE IF NOT EXISTS mt_balances (" +
                    "uuid VARCHAR(36), " +
                    "currency VARCHAR(32), " +
                    "amount DOUBLE, " +
                    "last_active DATETIME DEFAULT CURRENT_TIMESTAMP, " +
                    "PRIMARY KEY(uuid, currency))");

            // Безопасное обновление старых баз данных
            try {
                stmt.execute("ALTER TABLE mt_balances ADD COLUMN last_active DATETIME DEFAULT CURRENT_TIMESTAMP");
                platform.info("Таблица mt_balances успешно обновлена (добавлен last_active).");
            } catch (SQLException ignored) {
            }

            stmt.execute("CREATE TABLE IF NOT EXISTS mt_logs (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "uuid VARCHAR(36), " +
                    "action TEXT, " +
                    "amount DOUBLE, " +
                    "currency VARCHAR(32), " +
                    "timestamp DATETIME DEFAULT CURRENT_TIMESTAMP)");
        } catch (SQLException e) {
            platform.severe("Ошибка при инициализации таблиц SQLite: " + e.getMessage());
            e.printStackTrace();
        }
    }

    // --- МЕТОДЫ ОФЛАЙН-НАЛОГА ---

    @Override
    public void updateLastActive(UUID uuid) {
        if (uuid == null || !isConnected()) return;
        platform.runAsync(() -> {
            if (!isConnected()) return;
            String sql = "UPDATE mt_balances SET last_active = CURRENT_TIMESTAMP WHERE uuid = ?";
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement pstmt = conn.prepareStatement(sql)) {
                pstmt.setString(1, uuid.toString());
                pstmt.executeUpdate();
            } catch (SQLException e) {
                platform.severe("Ошибка обновления last_active (SQLite): " + e.getMessage());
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
            platform.info("Запуск проверки офлайн-налога (SQLite)...");
            String modifier = "-" + days + " days";
            String selectSql = "SELECT uuid, currency, amount FROM mt_balances WHERE last_active <= datetime('now', ?) AND amount > 0";
            String updateSql = "UPDATE mt_balances SET amount = ?, last_active = CURRENT_TIMESTAMP WHERE uuid = ? AND currency = ?";

            List<TaxRecord> pending = new ArrayList<>();
            List<TaxRecord> applied = new ArrayList<>();

            try (Connection conn = dataSource.getConnection()) {
                // 1. Сначала читаем все счета и закрываем ResultSet (без вложенных соединений — избегаем дедлока!)
                try (PreparedStatement pstmt = conn.prepareStatement(selectSql)) {
                    pstmt.setString(1, modifier);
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

                // 2. Обновляем все счета в одной транзакции на том же соединении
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

                // 3. Логируем и уведомляем Redis-кэш после коммита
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
                platform.severe("Ошибка при начислении офлайн-налога (SQLite): " + e.getMessage());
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

    // --------------------------------------

    private String getDefaultCurrency() {
        return platform.getConfigString("economy.default-currency", "mt");
    }

    @Override
    public String getName() {
        return "VaultMT-SQLite";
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
            platform.severe("Ошибка проверки аккаунта (SQLite): " + e.getMessage());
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
        String sql = "INSERT OR IGNORE INTO mt_balances (uuid, currency, amount, last_active) VALUES (?, ?, ?, CURRENT_TIMESTAMP)";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, uuid.toString());
            pstmt.setString(2, getDefaultCurrency().toLowerCase());
            pstmt.setDouble(3, startBal);
            return pstmt.executeUpdate() > 0;
        } catch (SQLException e) {
            platform.severe("Ошибка создания аккаунта (SQLite): " + e.getMessage());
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
                if (rs.next()) {
                    return rs.getDouble("amount");
                }
            }
        } catch (SQLException e) {
            platform.severe("Ошибка получения баланса (SQLite): " + e.getMessage());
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
            return TransactionResult.failure(TransactionResult.Status.FAILURE, "База данных SQLite недоступна");
        }

        String curr = currency.toLowerCase();
        String updateSql = "UPDATE mt_balances SET amount = ? WHERE uuid = ? AND currency = ?";
        String insertSql = "INSERT OR IGNORE INTO mt_balances (uuid, currency, amount, last_active) VALUES (?, ?, ?, CURRENT_TIMESTAMP)";

        try (Connection conn = dataSource.getConnection()) {
            boolean prevAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {
                int updated;
                try (PreparedStatement upd = conn.prepareStatement(updateSql)) {
                    upd.setDouble(1, amount);
                    upd.setString(2, uuid.toString());
                    upd.setString(3, curr);
                    updated = upd.executeUpdate();
                }

                if (updated == 0) {
                    int inserted;
                    try (PreparedStatement ins = conn.prepareStatement(insertSql)) {
                        ins.setString(1, uuid.toString());
                        ins.setString(2, curr);
                        ins.setDouble(3, amount);
                        inserted = ins.executeUpdate();
                    }
                    if (inserted == 0) {
                        try (PreparedStatement upd = conn.prepareStatement(updateSql)) {
                            upd.setDouble(1, amount);
                            upd.setString(2, uuid.toString());
                            upd.setString(3, curr);
                            upd.executeUpdate();
                        }
                    }
                }

                conn.commit();
                return TransactionResult.success(amount, amount, "set_balance");
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(prevAutoCommit);
            }
        } catch (SQLException e) {
            platform.severe("Ошибка setBalance (SQLite): " + e.getMessage());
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
            return TransactionResult.failure(TransactionResult.Status.FAILURE, "База данных SQLite недоступна");
        }

        String curr = currency.toLowerCase();
        String updateSql = "UPDATE mt_balances SET amount = amount + ? WHERE uuid = ? AND currency = ?";
        String insertSql = "INSERT OR IGNORE INTO mt_balances (uuid, currency, amount, last_active) VALUES (?, ?, ?, CURRENT_TIMESTAMP)";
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
                    updated = upd.executeUpdate();
                }

                if (updated == 0) {
                    int inserted;
                    try (PreparedStatement ins = conn.prepareStatement(insertSql)) {
                        ins.setString(1, uuid.toString());
                        ins.setString(2, curr);
                        ins.setDouble(3, amount);
                        inserted = ins.executeUpdate();
                    }
                    if (inserted == 0) {
                        try (PreparedStatement upd = conn.prepareStatement(updateSql)) {
                            upd.setDouble(1, amount);
                            upd.setString(2, uuid.toString());
                            upd.setString(3, curr);
                            upd.executeUpdate();
                        }
                    }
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
            platform.severe("Ошибка deposit (SQLite): " + e.getMessage());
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
            return TransactionResult.failure(TransactionResult.Status.FAILURE, "База данных SQLite недоступна");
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
            platform.severe("Ошибка withdraw (SQLite): " + e.getMessage());
            return TransactionResult.failure(TransactionResult.Status.FAILURE, e.getMessage());
        }
    }

    @Override
    public void close() {
        HikariDataSource ds = this.dataSource;
        this.dataSource = null;
        if (ds != null && !ds.isClosed()) {
            ds.close();
            platform.info("Пул соединений SQLite успешно закрыт.");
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
                platform.severe("Ошибка записи лога в SQLite: " + e.getMessage());
            }

            synchronized (FILE_LOG_LOCK) {
                try {
                    File logsFolder = new File(platform.getPluginFolder(), "logs");
                    if (!logsFolder.exists()) {
                        logsFolder.mkdirs();
                    }

                    File userFile = new File(logsFolder, safeName + "_" + uuid.toString() + ".txt");
                    boolean isNewFile = !userFile.exists();
                    SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
                    String time = sdf.format(new Date());

                    try (FileWriter fw = new FileWriter(userFile, true);
                         PrintWriter pw = new PrintWriter(fw)) {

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
            platform.severe("Ошибка чтения логов (SQLite): " + e.getMessage());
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
            platform.severe("Ошибка сбора статистики (SQLite): " + e.getMessage());
        }

        return new EconomyStats(count, total, richestUuid, richestBalance);
    }
}
