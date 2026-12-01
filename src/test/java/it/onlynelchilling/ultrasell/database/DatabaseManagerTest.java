package it.onlynelchilling.ultrasell.database;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.File;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class DatabaseManagerTest {

    @TempDir
    Path directory;

    private DatabaseManager open(String type, String table, boolean autoSellDefault) {
        DatabaseSettings settings = new DatabaseSettings(type, table, "localhost", 3306, "ultrasell", "stats", "", "", 1);
        DatabaseManager manager = new DatabaseManager(Logger.getLogger("ultrasell-test"), directory.toFile(), settings, () -> autoSellDefault);
        assertTrue(manager.connect());
        return manager;
    }

    private static PlayerStats dirty(long itemsSold, double moneyEarned, boolean autoSell, boolean autoPickup) {
        PlayerStats stats = new PlayerStats(itemsSold, moneyEarned, autoSell, autoPickup);
        stats.markDirty();
        return stats;
    }

    @ParameterizedTest
    @ValueSource(strings = {"sqlite", "h2"})
    void savedStatsAreLoadedBack(String type) throws Exception {
        UUID id = UUID.randomUUID();
        DatabaseManager manager = open(type, "ultrasell_stats", false);

        manager.saveAsync(id, "Steve", dirty(42, 123.5, true, true));
        manager.close();

        DatabaseManager reopened = open(type, "ultrasell_stats", false);
        PlayerStats loaded = reopened.load(id).get();
        reopened.close();

        assertEquals(42, loaded.itemsSold());
        assertEquals(123.5, loaded.moneyEarned(), 0.0001);
        assertTrue(loaded.autoSell());
        assertTrue(loaded.autoPickup());
        assertTrue(loaded.isSynced());
    }

    @ParameterizedTest
    @ValueSource(strings = {"sqlite", "h2"})
    void missingPlayerGetsDefaultsWithConfiguredAutoSell(String type) throws Exception {
        DatabaseManager manager = open(type, "ultrasell_stats", true);

        PlayerStats loaded = manager.load(UUID.randomUUID()).get();
        manager.close();

        assertEquals(0, loaded.itemsSold());
        assertTrue(loaded.autoSell());
        assertFalse(loaded.autoPickup());
        assertTrue(loaded.isSynced());
    }

    @ParameterizedTest
    @ValueSource(strings = {"sqlite", "h2"})
    void queuedSavesAreOrderedAndDrainedOnClose(String type) throws Exception {
        UUID id = UUID.randomUUID();
        DatabaseManager manager = open(type, "ultrasell_stats", false);
        PlayerStats stats = new PlayerStats(0, 0);

        for (int i = 0; i < 200; i++) {
            stats.add(1, 1.0);
            manager.saveAsync(id, "Alex", stats);
        }
        manager.close();

        DatabaseManager reopened = open(type, "ultrasell_stats", false);
        PlayerStats loaded = reopened.load(id).get();
        reopened.close();

        assertEquals(200, loaded.itemsSold());
        assertEquals(200.0, loaded.moneyEarned(), 0.0001);
    }

    @Test
    void unsyncedStatsNeverOverwriteStoredData() throws Exception {
        UUID id = UUID.randomUUID();
        DatabaseManager manager = open("sqlite", "ultrasell_stats", false);
        manager.saveAsync(id, "Steve", dirty(50, 75.0, false, false));

        PlayerStats pending = PlayerStats.pending(false);
        pending.markDirty();
        manager.saveAsync(id, "Steve", pending);
        manager.close();

        DatabaseManager reopened = open("sqlite", "ultrasell_stats", false);
        PlayerStats loaded = reopened.load(id).get();
        reopened.close();

        assertEquals(50, loaded.itemsSold());
        assertEquals(75.0, loaded.moneyEarned(), 0.0001);
    }

    @Test
    void cleanStatsAreNotWrittenAgain() throws Exception {
        UUID id = UUID.randomUUID();
        DatabaseManager manager = open("sqlite", "ultrasell_stats", false);
        PlayerStats stats = new PlayerStats(1, 1.0, false, false);

        manager.saveAsync(id, "Steve", stats);
        manager.close();

        DatabaseManager reopened = open("sqlite", "ultrasell_stats", false);
        PlayerStats loaded = reopened.load(id).get();
        reopened.close();

        assertEquals(0, loaded.itemsSold());
    }

    @Test
    void sqliteDatabaseUsesWriteAheadLogging() throws Exception {
        DatabaseManager manager = open("sqlite", "ultrasell_stats", false);
        manager.close();

        File file = new File(directory.toFile(), "stats.db");
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
             Statement statement = connection.createStatement();
             java.sql.ResultSet resultSet = statement.executeQuery("PRAGMA journal_mode")) {
            assertTrue(resultSet.next());
            assertEquals("wal", resultSet.getString(1).toLowerCase(java.util.Locale.ROOT));
        }
    }

    @Test
    void loadAfterCloseFailsInsteadOfReturningDefaults() throws Exception {
        DatabaseManager manager = open("sqlite", "ultrasell_stats", false);
        manager.close();

        CompletableFuture<PlayerStats> future = manager.load(UUID.randomUUID());

        assertThrows(ExecutionException.class, future::get);
    }

    @Test
    void invalidTableNameFallsBackToTheDefaultTable() throws Exception {
        UUID id = UUID.randomUUID();
        DatabaseManager manager = open("sqlite", "stats; DROP TABLE x", false);

        PlayerStats stats = new PlayerStats(0, 0);
        stats.add(9, 9.0);
        manager.saveAsync(id, "Steve", stats);
        manager.close();

        DatabaseManager reopened = open("sqlite", "stats; DROP TABLE x", false);
        PlayerStats loaded = reopened.load(id).get();
        reopened.close();

        assertEquals(9, loaded.itemsSold());
    }

    @Test
    void legacyTableWithoutToggleColumnsIsMigrated() throws Exception {
        File file = new File(directory.toFile(), "stats.db");
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE ultrasell_stats (uuid VARCHAR(36) PRIMARY KEY, name VARCHAR(32) NOT NULL, "
                    + "items_sold BIGINT NOT NULL DEFAULT 0, money_earned DOUBLE NOT NULL DEFAULT 0)");
        }
        UUID id = UUID.randomUUID();
        DatabaseManager manager = open("sqlite", "ultrasell_stats", false);

        manager.saveAsync(id, "Steve", dirty(5, 6.0, true, true));
        manager.close();

        DatabaseManager reopened = open("sqlite", "ultrasell_stats", false);
        PlayerStats loaded = reopened.load(id).get();
        reopened.close();

        assertEquals(5, loaded.itemsSold());
        assertTrue(loaded.autoSell());
        assertTrue(loaded.autoPickup());
    }
}
