package it.onlynelchilling.ultrasell.database;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import it.onlynelchilling.ultrasell.UltraSell;
import it.onlynelchilling.ultrasell.config.ConfigType;

import java.io.File;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.logging.Logger;

public class DatabaseManager implements PlayerStatsStore {

    private static final long CLOSE_TIMEOUT_SECONDS = 20L;
    private static final int MAX_NAME_LENGTH = 32;
    private static final String DEFAULT_FILE = "data";

    private final Logger logger;
    private final File dataFolder;
    private final DatabaseSettings settings;
    private final BooleanSupplier autoSellDefault;
    private final ScheduledThreadPoolExecutor executor;

    private volatile HikariDataSource source;
    private volatile DatabaseType type;
    private volatile String table;
    private volatile String selectSql;
    private volatile String upsertSql;

    public DatabaseManager(UltraSell plugin) {
        this(plugin.getLogger(), plugin.getDataFolder(), DatabaseSettings.from(ConfigType.DATABASE.getConfig()),
                () -> plugin.getConfigManager().isAutoSellDefault());
    }

    public DatabaseManager(Logger logger, File dataFolder, DatabaseSettings settings, BooleanSupplier autoSellDefault) {
        this.logger = logger;
        this.dataFolder = dataFolder;
        this.settings = settings;
        this.autoSellDefault = autoSellDefault;
        this.executor = new ScheduledThreadPoolExecutor(1, databaseThreadFactory());
        this.executor.setRemoveOnCancelPolicy(true);
        this.executor.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
    }

    private static ThreadFactory databaseThreadFactory() {
        return runnable -> {
            Thread thread = new Thread(runnable, "UltraSell-Database");
            thread.setDaemon(true);
            return thread;
        };
    }

    public boolean connect() {
        type = DatabaseType.from(settings.type());
        if (!settings.hasValidTable()) {
            logger.warning("Invalid database.table '" + settings.table() + "', using '" + DatabaseSettings.DEFAULT_TABLE + "'");
        }
        table = settings.safeTable();
        selectSql = "SELECT items_sold, money_earned, auto_sell, auto_pickup FROM " + table + " WHERE uuid=?";
        upsertSql = buildUpsertSql();

        HikariConfig hikari = new HikariConfig();
        hikari.setDriverClassName(type.driver());
        hikari.setJdbcUrl(buildUrl());
        hikari.setPoolName("UltraSell-Pool");
        hikari.setMaximumPoolSize(type == DatabaseType.SQLITE ? 1 : Math.max(1, settings.poolSize()));
        hikari.setMinimumIdle(1);
        if (type == DatabaseType.MYSQL || type == DatabaseType.MARIADB) {
            hikari.setUsername(settings.user());
            hikari.setPassword(settings.password());
        }
        if (type == DatabaseType.SQLITE) {
            hikari.addDataSourceProperty("journal_mode", "WAL");
            hikari.addDataSourceProperty("synchronous", "NORMAL");
            hikari.addDataSourceProperty("busy_timeout", "5000");
        }
        try {
            source = new HikariDataSource(hikari);
            createTable();
            return true;
        } catch (Exception e) {
            logger.severe("DB connect failed: " + e.getMessage());
            close();
            return false;
        }
    }

    private String buildUrl() {
        String file = settings.file() == null || settings.file().isBlank() ? DEFAULT_FILE : settings.file();
        return switch (type) {
            case SQLITE -> "jdbc:sqlite:" + new File(dataFolder, file + ".db").getAbsolutePath();
            case H2 -> "jdbc:h2:file:" + new File(dataFolder, file).getAbsolutePath() + ";MODE=MySQL";
            case MYSQL -> "jdbc:mysql://" + settings.host() + ":" + settings.port() + "/" + settings.name() + "?useSSL=false&autoReconnect=true";
            case MARIADB -> "jdbc:mariadb://" + settings.host() + ":" + settings.port() + "/" + settings.name() + "?autoReconnect=true";
        };
    }

    private String buildUpsertSql() {
        String columns = " (uuid,name,items_sold,money_earned,auto_sell,auto_pickup) ";
        return switch (type) {
            case SQLITE -> "INSERT OR REPLACE INTO " + table + columns + "VALUES(?,?,?,?,?,?)";
            case H2 -> "MERGE INTO " + table + columns + "KEY(uuid) VALUES(?,?,?,?,?,?)";
            default -> "INSERT INTO " + table + columns + "VALUES(?,?,?,?,?,?) "
                    + "ON DUPLICATE KEY UPDATE name=VALUES(name), items_sold=VALUES(items_sold), "
                    + "money_earned=VALUES(money_earned), auto_sell=VALUES(auto_sell), auto_pickup=VALUES(auto_pickup)";
        };
    }

    private void createTable() throws SQLException {
        try (Connection connection = source.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE IF NOT EXISTS " + table + " ("
                    + "uuid VARCHAR(36) PRIMARY KEY,"
                    + "name VARCHAR(" + MAX_NAME_LENGTH + ") NOT NULL,"
                    + "items_sold BIGINT NOT NULL DEFAULT 0,"
                    + "money_earned DOUBLE NOT NULL DEFAULT 0,"
                    + "auto_sell TINYINT NOT NULL DEFAULT 0,"
                    + "auto_pickup TINYINT NOT NULL DEFAULT 0)");
            Set<String> columns = readColumns(connection);
            addColumnIfMissing(statement, columns, "auto_sell");
            addColumnIfMissing(statement, columns, "auto_pickup");
        }
    }

    private Set<String> readColumns(Connection connection) throws SQLException {
        Set<String> columns = new HashSet<>();
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("SELECT * FROM " + table + " WHERE 1=0")) {
            ResultSetMetaData metaData = resultSet.getMetaData();
            for (int index = 1; index <= metaData.getColumnCount(); index++) {
                columns.add(metaData.getColumnLabel(index).toLowerCase(Locale.ROOT));
            }
        }
        return columns;
    }

    private void addColumnIfMissing(Statement statement, Set<String> columns, String column) throws SQLException {
        if (columns.contains(column)) return;
        statement.execute("ALTER TABLE " + table + " ADD COLUMN " + column + " TINYINT NOT NULL DEFAULT 0");
    }

    @Override
    public CompletableFuture<PlayerStats> load(UUID uuid) {
        CompletableFuture<PlayerStats> future = new CompletableFuture<>();
        try {
            executor.execute(() -> {
                try {
                    future.complete(read(uuid));
                } catch (Exception e) {
                    future.completeExceptionally(e);
                }
            });
        } catch (RejectedExecutionException e) {
            future.completeExceptionally(e);
        }
        return future;
    }

    private PlayerStats read(UUID uuid) throws SQLException {
        try (Connection connection = source.getConnection(); PreparedStatement statement = connection.prepareStatement(selectSql)) {
            statement.setString(1, uuid.toString());
            try (ResultSet resultSet = statement.executeQuery()) {
                if (resultSet.next()) {
                    return new PlayerStats(resultSet.getLong(1), resultSet.getDouble(2), resultSet.getInt(3) != 0, resultSet.getInt(4) != 0);
                }
            }
        }
        return new PlayerStats(0, 0, autoSellDefault.getAsBoolean(), false);
    }

    @Override
    public void saveAsync(UUID uuid, String name, PlayerStats stats) {
        try {
            executor.execute(() -> save(uuid, name, stats));
        } catch (RejectedExecutionException e) {
            logger.warning("DB save skipped for " + uuid + ": database executor is stopped");
        }
    }

    public void save(UUID uuid, String name, PlayerStats stats) {
        if (!stats.isSynced() || !stats.consumeDirty()) return;
        if (!tryWrite(uuid, name, stats.snapshot())) stats.markDirty();
    }

    private boolean tryWrite(UUID uuid, String name, PlayerStats.Snapshot snapshot) {
        try {
            write(uuid, name, snapshot);
            return true;
        } catch (Exception e) {
            if (!isStaleFile(e)) {
                logger.warning("DB save failed: " + e.getMessage());
                return false;
            }
        }
        logger.warning("DB file changed on disk, reconnecting...");
        softEvictConnections();
        try {
            write(uuid, name, snapshot);
            return true;
        } catch (Exception retry) {
            logger.warning("DB save failed after reconnect: " + retry.getMessage());
            return false;
        }
    }

    private void write(UUID uuid, String name, PlayerStats.Snapshot snapshot) throws SQLException {
        String storedName = name.length() > MAX_NAME_LENGTH ? name.substring(0, MAX_NAME_LENGTH) : name;
        try (Connection connection = source.getConnection(); PreparedStatement statement = connection.prepareStatement(upsertSql)) {
            statement.setString(1, uuid.toString());
            statement.setString(2, storedName);
            statement.setLong(3, snapshot.itemsSold());
            statement.setDouble(4, snapshot.moneyEarned());
            statement.setInt(5, snapshot.autoSell() ? 1 : 0);
            statement.setInt(6, snapshot.autoPickup() ? 1 : 0);
            statement.executeUpdate();
        }
    }

    private boolean isStaleFile(Exception e) {
        String message = String.valueOf(e.getMessage());
        return message.contains("SQLITE_READONLY")
                || message.contains("attempt to write a readonly database");
    }

    private void softEvictConnections() {
        try {
            source.getHikariPoolMXBean().softEvictConnections();
        } catch (RuntimeException ignored) {
        }
    }

    @Override
    public void schedule(Runnable task, long delay, TimeUnit unit) {
        try {
            executor.schedule(guarded(task), delay, unit);
        } catch (RejectedExecutionException ignored) {
        }
    }

    @Override
    public void scheduleRepeating(Runnable task, long initialDelay, long period, TimeUnit unit) {
        try {
            executor.scheduleWithFixedDelay(guarded(task), initialDelay, period, unit);
        } catch (RejectedExecutionException ignored) {
        }
    }

    private Runnable guarded(Runnable task) {
        return () -> {
            try {
                task.run();
            } catch (RuntimeException e) {
                logger.warning("DB task failed: " + e.getMessage());
            }
        };
    }

    public void close() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(CLOSE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                logger.warning("DB tasks did not finish in time, dropping the remaining ones");
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
        HikariDataSource current = source;
        if (current != null && !current.isClosed()) current.close();
    }
}
