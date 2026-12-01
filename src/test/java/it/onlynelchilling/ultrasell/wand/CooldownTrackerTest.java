package it.onlynelchilling.ultrasell.wand;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class CooldownTrackerTest {

    @Test
    void firstUseIsAllowedAndImmediateRetryIsRejected() {
        CooldownTracker tracker = new CooldownTracker();
        UUID id = UUID.randomUUID();

        assertTrue(tracker.tryAcquire(id, 0L, 1000L));
        assertFalse(tracker.tryAcquire(id, 10L, 1000L));
    }

    @Test
    void rejectedAttemptsDoNotExtendTheCooldown() {
        CooldownTracker tracker = new CooldownTracker();
        UUID id = UUID.randomUUID();

        assertTrue(tracker.tryAcquire(id, 0L, 1000L));
        assertFalse(tracker.tryAcquire(id, 500L, 1000L));
        assertFalse(tracker.tryAcquire(id, 900L, 1000L));
        assertTrue(tracker.tryAcquire(id, 1000L, 1000L));
    }

    @Test
    void zeroCooldownAlwaysAllows() {
        CooldownTracker tracker = new CooldownTracker();
        UUID id = UUID.randomUUID();

        assertTrue(tracker.tryAcquire(id, 0L, 0L));
        assertTrue(tracker.tryAcquire(id, 0L, 0L));
    }

    @Test
    void playersAreTrackedIndependently() {
        CooldownTracker tracker = new CooldownTracker();

        assertTrue(tracker.tryAcquire(UUID.randomUUID(), 0L, 1000L));
        assertTrue(tracker.tryAcquire(UUID.randomUUID(), 0L, 1000L));
    }

    @Test
    void removeClearsThePlayerCooldown() {
        CooldownTracker tracker = new CooldownTracker();
        UUID id = UUID.randomUUID();
        tracker.tryAcquire(id, 0L, 1000L);

        tracker.remove(id);

        assertTrue(tracker.tryAcquire(id, 1L, 1000L));
    }

    @Test
    void onlyOneOfManyConcurrentAttemptsIsGranted() throws Exception {
        CooldownTracker tracker = new CooldownTracker();
        UUID id = UUID.randomUUID();
        AtomicInteger granted = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        List<Thread> workers = new ArrayList<>();
        for (int i = 0; i < 16; i++) {
            Thread worker = new Thread(() -> {
                try {
                    start.await();
                } catch (InterruptedException e) {
                    return;
                }
                if (tracker.tryAcquire(id, 5L, 1000L)) granted.incrementAndGet();
            });
            workers.add(worker);
            worker.start();
        }
        start.countDown();
        for (Thread worker : workers) worker.join();

        assertEquals(1, granted.get());
    }
}
