package it.onlynelchilling.ultrasell.database;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.DoubleAdder;

public final class PlayerStats {

    private record Toggles(boolean autoSell, boolean autoPickup, boolean autoSellTouched, boolean autoPickupTouched) {

        Toggles withAutoSell(boolean value) {
            return new Toggles(value, autoPickup, true, autoPickupTouched);
        }

        Toggles withAutoPickup(boolean value) {
            return new Toggles(autoSell, value, autoSellTouched, true);
        }

        Toggles mergedWith(boolean loadedAutoSell, boolean loadedAutoPickup) {
            return new Toggles(
                    autoSellTouched ? autoSell : loadedAutoSell,
                    autoPickupTouched ? autoPickup : loadedAutoPickup,
                    autoSellTouched,
                    autoPickupTouched);
        }
    }

    public record Snapshot(long itemsSold, double moneyEarned, boolean autoSell, boolean autoPickup) {}

    private final AtomicLong itemsSold = new AtomicLong();
    private final DoubleAdder moneyEarned = new DoubleAdder();
    private final AtomicReference<Toggles> toggles;
    private final AtomicBoolean dirty = new AtomicBoolean();
    private volatile boolean synced;

    public PlayerStats(long itemsSold, double moneyEarned) {
        this(itemsSold, moneyEarned, false, false);
    }

    public PlayerStats(long itemsSold, double moneyEarned, boolean autoSell) {
        this(itemsSold, moneyEarned, autoSell, false);
    }

    public PlayerStats(long itemsSold, double moneyEarned, boolean autoSell, boolean autoPickup) {
        this(itemsSold, moneyEarned, autoSell, autoPickup, true);
    }

    private PlayerStats(long itemsSold, double moneyEarned, boolean autoSell, boolean autoPickup, boolean synced) {
        this.itemsSold.set(itemsSold);
        this.moneyEarned.add(moneyEarned);
        this.toggles = new AtomicReference<>(new Toggles(autoSell, autoPickup, false, false));
        this.synced = synced;
    }

    public static PlayerStats pending(boolean autoSellDefault) {
        return new PlayerStats(0, 0, autoSellDefault, false, false);
    }

    public long itemsSold() { return itemsSold.get(); }
    public double moneyEarned() { return moneyEarned.sum(); }
    public boolean autoSell() { return toggles.get().autoSell(); }
    public boolean autoPickup() { return toggles.get().autoPickup(); }

    public void setAutoSell(boolean value) {
        toggles.updateAndGet(current -> current.withAutoSell(value));
        dirty.set(true);
    }

    public void setAutoPickup(boolean value) {
        toggles.updateAndGet(current -> current.withAutoPickup(value));
        dirty.set(true);
    }

    public boolean toggleAutoSell() {
        Toggles updated = toggles.updateAndGet(current -> current.withAutoSell(!current.autoSell()));
        dirty.set(true);
        return updated.autoSell();
    }

    public boolean toggleAutoPickup() {
        Toggles updated = toggles.updateAndGet(current -> current.withAutoPickup(!current.autoPickup()));
        dirty.set(true);
        return updated.autoPickup();
    }

    public void add(long items, double money) {
        itemsSold.addAndGet(items);
        moneyEarned.add(money);
        dirty.set(true);
    }

    public void mergeLoaded(PlayerStats loaded) {
        itemsSold.addAndGet(loaded.itemsSold());
        moneyEarned.add(loaded.moneyEarned());
        toggles.updateAndGet(current -> current.mergedWith(loaded.autoSell(), loaded.autoPickup()));
        synced = true;
    }

    public Snapshot snapshot() {
        Toggles current = toggles.get();
        return new Snapshot(itemsSold.get(), moneyEarned.sum(), current.autoSell(), current.autoPickup());
    }

    public boolean isSynced() { return synced; }
    public boolean isDirty() { return dirty.get(); }
    public void markDirty() { dirty.set(true); }
    public boolean consumeDirty() { return dirty.getAndSet(false); }
}
