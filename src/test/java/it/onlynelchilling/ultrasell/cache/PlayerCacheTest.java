package it.onlynelchilling.ultrasell.cache;

import it.onlynelchilling.ultrasell.database.PlayerStats;
import it.onlynelchilling.ultrasell.database.PlayerStatsStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PlayerCacheTest {

    private static final class FakeStore implements PlayerStatsStore {

        final List<CompletableFuture<PlayerStats>> loads = new ArrayList<>();
        final List<UUID> saved = new ArrayList<>();
        final List<Runnable> scheduled = new ArrayList<>();
        final Map<UUID, Integer> loadCount = new HashMap<>();

        @Override
        public CompletableFuture<PlayerStats> load(UUID uuid) {
            CompletableFuture<PlayerStats> future = new CompletableFuture<>();
            loads.add(future);
            loadCount.merge(uuid, 1, Integer::sum);
            return future;
        }

        @Override
        public void saveAsync(UUID uuid, String name, PlayerStats stats) {
            saved.add(uuid);
        }

        @Override
        public void schedule(Runnable task, long delay, TimeUnit unit) {
            scheduled.add(task);
        }

        @Override
        public void scheduleRepeating(Runnable task, long initialDelay, long period, TimeUnit unit) {
        }

        CompletableFuture<PlayerStats> lastLoad() {
            return loads.get(loads.size() - 1);
        }

        void runScheduled() {
            List<Runnable> copy = new ArrayList<>(scheduled);
            scheduled.clear();
            for (Runnable task : copy) task.run();
        }
    }

    private FakeStore store;
    private PlayerCache cache;

    @BeforeEach
    void setUp() {
        store = new FakeStore();
        cache = new PlayerCache(store, Logger.getLogger("cache-test"), () -> false, player -> 1.0);
    }

    @Test
    void registerStartsOneLoadAndReturnsTheSameEntryAfterwards() {
        UUID id = UUID.randomUUID();

        CachedPlayer first = cache.register(id, "Steve", 1.0);
        CachedPlayer second = cache.register(id, "Steve", 1.0);

        assertSame(first, second);
        assertEquals(1, store.loadCount.get(id));
    }

    @Test
    void loadedDataIsMergedIntoChangesMadeWhileLoading() {
        UUID id = UUID.randomUUID();
        CachedPlayer entry = cache.register(id, "Steve", 1.0);
        entry.stats().add(5, 10.0);

        store.lastLoad().complete(new PlayerStats(100, 200.0, true, true));

        assertEquals(105, entry.stats().itemsSold());
        assertEquals(210.0, entry.stats().moneyEarned(), 0.0001);
        assertTrue(entry.stats().autoSell());
        assertTrue(entry.stats().isSynced());
    }

    @Test
    void loadCompletingAfterUnloadDoesNotResurrectThePlayer() {
        UUID id = UUID.randomUUID();
        cache.register(id, "Steve", 1.0);
        cache.unload(id);

        store.lastLoad().complete(new PlayerStats(100, 200.0, true, true));

        assertFalse(cache.all().containsKey(id));
    }

    @Test
    void staleLoadFromAPreviousSessionIsNotMergedIntoTheNewOne() {
        UUID id = UUID.randomUUID();
        cache.register(id, "Steve", 1.0);
        CompletableFuture<PlayerStats> firstLoad = store.lastLoad();
        cache.unload(id);
        CachedPlayer rejoined = cache.register(id, "Steve", 1.0);

        firstLoad.complete(new PlayerStats(999, 999.0, true, true));

        assertEquals(0, rejoined.stats().itemsSold());
        assertFalse(rejoined.stats().isSynced());
        store.lastLoad().complete(new PlayerStats(7, 7.0, false, false));
        assertEquals(7, rejoined.stats().itemsSold());
        assertTrue(rejoined.stats().isSynced());
    }

    @Test
    void failedLoadIsRetriedAndStatsStayUnsyncedUntilItSucceeds() {
        UUID id = UUID.randomUUID();
        CachedPlayer entry = cache.register(id, "Steve", 1.0);

        store.lastLoad().completeExceptionally(new IllegalStateException("db down"));
        assertFalse(entry.stats().isSynced());
        assertEquals(1, store.scheduled.size());

        store.runScheduled();
        assertEquals(2, store.loadCount.get(id));
        store.lastLoad().complete(new PlayerStats(11, 12.0, false, false));

        assertTrue(entry.stats().isSynced());
        assertEquals(11, entry.stats().itemsSold());
    }

    @Test
    void loadGivesUpAfterThreeFailuresWithoutMarkingStatsAsSynced() {
        UUID id = UUID.randomUUID();
        CachedPlayer entry = cache.register(id, "Steve", 1.0);

        for (int attempt = 0; attempt < 3; attempt++) {
            store.lastLoad().completeExceptionally(new IllegalStateException("db down"));
            store.runScheduled();
        }

        assertEquals(3, store.loadCount.get(id));
        assertFalse(entry.stats().isSynced());
        assertTrue(store.scheduled.isEmpty());
    }

    @Test
    void unloadRemovesTheEntryAndRequestsASave() {
        UUID id = UUID.randomUUID();
        cache.register(id, "Steve", 1.0);

        cache.unload(id);

        assertFalse(cache.all().containsKey(id));
        assertEquals(List.of(id), store.saved);
    }

    @Test
    void flushAllSavesEveryoneAndEmptiesTheCache() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        cache.register(first, "A", 1.0);
        cache.register(second, "B", 1.0);

        cache.flushAll();

        assertTrue(cache.all().isEmpty());
        assertEquals(2, store.saved.size());
    }

    @Test
    void flushDirtySavesOnlySyncedAndModifiedEntries() {
        UUID modified = UUID.randomUUID();
        UUID untouched = UUID.randomUUID();
        UUID unsynced = UUID.randomUUID();
        CachedPlayer modifiedEntry = cache.register(modified, "A", 1.0);
        CachedPlayer untouchedEntry = cache.register(untouched, "B", 1.0);
        CachedPlayer unsyncedEntry = cache.register(unsynced, "C", 1.0);
        modifiedEntry.stats().mergeLoaded(new PlayerStats(0, 0, false, false));
        untouchedEntry.stats().mergeLoaded(new PlayerStats(0, 0, false, false));
        untouchedEntry.stats().consumeDirty();
        modifiedEntry.stats().add(1, 1.0);
        unsyncedEntry.stats().add(1, 1.0);

        cache.flushDirty();

        assertEquals(List.of(modified), store.saved);
    }

    @Test
    void registeringAnotherPlayerCreatesADistinctEntry() {
        CachedPlayer first = cache.register(UUID.randomUUID(), "A", 1.0);
        CachedPlayer second = cache.register(UUID.randomUUID(), "B", 2.5);

        assertNotSame(first, second);
        assertEquals(2.5, second.multiplier(), 0.0001);
    }
}
