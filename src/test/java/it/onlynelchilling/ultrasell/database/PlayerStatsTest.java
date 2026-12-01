package it.onlynelchilling.ultrasell.database;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PlayerStatsTest {

    @Test
    void concurrentAddsAreNotLost() throws Exception {
        PlayerStats stats = new PlayerStats(0, 0);
        int threads = 8;
        int iterations = 10_000;
        CountDownLatch start = new CountDownLatch(1);
        List<Thread> workers = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            Thread worker = new Thread(() -> {
                try {
                    start.await();
                } catch (InterruptedException e) {
                    return;
                }
                for (int n = 0; n < iterations; n++) stats.add(1, 0.5);
            });
            workers.add(worker);
            worker.start();
        }
        start.countDown();
        for (Thread worker : workers) worker.join();

        assertEquals((long) threads * iterations, stats.itemsSold());
        assertEquals(threads * iterations * 0.5, stats.moneyEarned(), 0.0001);
    }

    @Test
    void pendingStatsAreNotSyncedUntilLoadedDataIsMerged() {
        PlayerStats pending = PlayerStats.pending(false);
        assertFalse(pending.isSynced());

        pending.mergeLoaded(new PlayerStats(10, 20.0, false, false));

        assertTrue(pending.isSynced());
    }

    @Test
    void mergeAddsLoadedCountersToChangesMadeBeforeTheLoadCompleted() {
        PlayerStats pending = PlayerStats.pending(false);
        pending.add(5, 10.0);

        pending.mergeLoaded(new PlayerStats(100, 200.0, false, false));

        assertEquals(105, pending.itemsSold());
        assertEquals(210.0, pending.moneyEarned(), 0.0001);
        assertTrue(pending.isDirty());
    }

    @Test
    void mergeAppliesLoadedTogglesWhenThePlayerDidNotTouchThem() {
        PlayerStats pending = PlayerStats.pending(false);

        pending.mergeLoaded(new PlayerStats(0, 0, true, true));

        assertTrue(pending.autoSell());
        assertTrue(pending.autoPickup());
    }

    @Test
    void mergeKeepsTogglesChangedBeforeTheLoadCompleted() {
        PlayerStats pending = PlayerStats.pending(false);
        pending.setAutoSell(false);
        boolean pickupNow = pending.toggleAutoPickup();

        pending.mergeLoaded(new PlayerStats(0, 0, true, false));

        assertFalse(pending.autoSell());
        assertEquals(pickupNow, pending.autoPickup());
    }

    @Test
    void loadedStatsAreSyncedAndClean() {
        PlayerStats loaded = new PlayerStats(3, 4.0, true, false);

        assertTrue(loaded.isSynced());
        assertFalse(loaded.isDirty());
    }

    @Test
    void mutationsMarkStatsDirtyAndConsumeClearsTheFlagOnce() {
        PlayerStats stats = new PlayerStats(0, 0);

        stats.add(1, 1.0);

        assertTrue(stats.consumeDirty());
        assertFalse(stats.consumeDirty());
        stats.setAutoSell(true);
        assertTrue(stats.consumeDirty());
        stats.toggleAutoPickup();
        assertTrue(stats.consumeDirty());
    }

    @Test
    void toggleReturnsTheNewValue() {
        PlayerStats stats = new PlayerStats(0, 0, false, false);

        assertTrue(stats.toggleAutoSell());
        assertFalse(stats.toggleAutoSell());
        assertTrue(stats.toggleAutoPickup());
        assertTrue(stats.autoPickup());
    }

    @Test
    void snapshotReflectsCurrentValues() {
        PlayerStats stats = new PlayerStats(7, 8.5, true, false);
        stats.add(3, 1.5);

        PlayerStats.Snapshot snapshot = stats.snapshot();

        assertEquals(10, snapshot.itemsSold());
        assertEquals(10.0, snapshot.moneyEarned(), 0.0001);
        assertTrue(snapshot.autoSell());
        assertFalse(snapshot.autoPickup());
    }
}
