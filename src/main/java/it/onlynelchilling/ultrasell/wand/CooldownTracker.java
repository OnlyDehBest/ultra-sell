package it.onlynelchilling.ultrasell.wand;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class CooldownTracker {

    private final ConcurrentHashMap<UUID, Long> lastGranted = new ConcurrentHashMap<>();

    public boolean tryAcquire(UUID id, long nowMillis, long cooldownMillis) {
        if (cooldownMillis <= 0) return true;
        while (true) {
            Long last = lastGranted.get(id);
            if (last == null) {
                if (lastGranted.putIfAbsent(id, nowMillis) == null) return true;
                continue;
            }
            if (nowMillis - last < cooldownMillis) return false;
            if (lastGranted.replace(id, last, nowMillis)) return true;
        }
    }

    public void remove(UUID id) {
        lastGranted.remove(id);
    }
}
