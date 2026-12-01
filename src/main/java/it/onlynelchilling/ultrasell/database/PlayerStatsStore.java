package it.onlynelchilling.ultrasell.database;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

public interface PlayerStatsStore {

    CompletableFuture<PlayerStats> load(UUID uuid);

    void saveAsync(UUID uuid, String name, PlayerStats stats);

    void schedule(Runnable task, long delay, TimeUnit unit);

    void scheduleRepeating(Runnable task, long initialDelay, long period, TimeUnit unit);
}
