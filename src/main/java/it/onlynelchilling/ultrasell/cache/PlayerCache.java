package it.onlynelchilling.ultrasell.cache;

import it.onlynelchilling.ultrasell.UltraSell;
import it.onlynelchilling.ultrasell.database.PlayerStats;
import it.onlynelchilling.ultrasell.database.PlayerStatsStore;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.ToDoubleFunction;
import java.util.logging.Logger;

public final class PlayerCache {

    private static final int MAX_LOAD_ATTEMPTS = 3;
    private static final long LOAD_RETRY_DELAY_SECONDS = 5L;
    private static final long AUTOSAVE_PERIOD_MINUTES = 5L;

    private final PlayerStatsStore store;
    private final Logger logger;
    private final BooleanSupplier autoSellDefault;
    private final ToDoubleFunction<Player> multiplierResolver;
    private final ConcurrentHashMap<UUID, CachedPlayer> players = new ConcurrentHashMap<>();

    public PlayerCache(UltraSell plugin) {
        this(plugin.getDatabaseManager(), plugin.getLogger(),
                () -> plugin.getConfigManager().isAutoSellDefault(),
                player -> CachedPlayer.resolveMultiplier(plugin, player));
    }

    public PlayerCache(PlayerStatsStore store, Logger logger, BooleanSupplier autoSellDefault,
                       ToDoubleFunction<Player> multiplierResolver) {
        this.store = store;
        this.logger = logger;
        this.autoSellDefault = autoSellDefault;
        this.multiplierResolver = multiplierResolver;
    }

    public void startAutoSave() {
        store.scheduleRepeating(this::flushDirty, AUTOSAVE_PERIOD_MINUTES, AUTOSAVE_PERIOD_MINUTES, TimeUnit.MINUTES);
    }

    public void loadAsync(Player player) {
        get(player);
    }

    public CachedPlayer get(Player player) {
        UUID id = player.getUniqueId();
        CachedPlayer cached = players.get(id);
        if (cached != null) return cached;
        double multiplier = multiplierResolver.applyAsDouble(player);
        if (!player.isOnline()) {
            return new CachedPlayer(id, player.getName(), multiplier, PlayerStats.pending(autoSellDefault.getAsBoolean()));
        }
        return register(id, player.getName(), multiplier);
    }

    public CachedPlayer register(UUID id, String name, double multiplier) {
        CachedPlayer existing = players.get(id);
        if (existing != null) return existing;
        CachedPlayer created = new CachedPlayer(id, name, multiplier, PlayerStats.pending(autoSellDefault.getAsBoolean()));
        CachedPlayer raced = players.putIfAbsent(id, created);
        if (raced != null) return raced;
        startLoad(created, 1);
        return created;
    }

    private void startLoad(CachedPlayer entry, int attempt) {
        store.load(entry.uuid()).whenComplete((loaded, error) -> onLoadFinished(entry, attempt, loaded, error));
    }

    private void onLoadFinished(CachedPlayer entry, int attempt, PlayerStats loaded, Throwable error) {
        if (players.get(entry.uuid()) != entry) return;
        if (error == null) {
            entry.stats().mergeLoaded(loaded);
            return;
        }
        if (attempt >= MAX_LOAD_ATTEMPTS) {
            logger.severe("Could not load stats of " + entry.name() + " after " + attempt
                    + " attempts, their changes this session will not be saved: " + error.getMessage());
            return;
        }
        logger.warning("Stats load failed for " + entry.name() + " (attempt " + attempt + "): " + error.getMessage());
        store.schedule(() -> startLoad(entry, attempt + 1), LOAD_RETRY_DELAY_SECONDS, TimeUnit.SECONDS);
    }

    public double multiplier(Player player) {
        return multiplierResolver.applyAsDouble(player);
    }

    public void unload(UUID id) {
        CachedPlayer removed = players.remove(id);
        if (removed != null) store.saveAsync(id, removed.name(), removed.stats());
    }

    public void flushAll() {
        for (Map.Entry<UUID, CachedPlayer> entry : players.entrySet()) {
            CachedPlayer cached = entry.getValue();
            store.saveAsync(entry.getKey(), cached.name(), cached.stats());
        }
        players.clear();
    }

    void flushDirty() {
        for (Map.Entry<UUID, CachedPlayer> entry : players.entrySet()) {
            CachedPlayer cached = entry.getValue();
            if (cached.stats().isSynced() && cached.stats().isDirty()) {
                store.saveAsync(entry.getKey(), cached.name(), cached.stats());
            }
        }
    }

    public Map<UUID, CachedPlayer> all() { return players; }
}
