package it.onlynelchilling.ultrasell.autosell;

import it.onlynelchilling.ultrasell.UltraSell;
import it.onlynelchilling.ultrasell.cache.CachedPlayer;
import it.onlynelchilling.ultrasell.config.ConfigManager;
import it.onlynelchilling.ultrasell.config.ConfigManager.SoundEntry;
import it.onlynelchilling.ultrasell.sell.SellService;
import it.onlynelchilling.ultrasell.utils.SchedulerUtil;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.Map;
import java.util.Optional;

public final class AutoSellTask {

    public static final String PERMISSION = "ultrasell.auto";

    private static final int STORAGE_SLOTS = 36;

    private final UltraSell plugin;
    private volatile Runnable cancel;

    public AutoSellTask(UltraSell plugin) {
        this.plugin = plugin;
    }

    public void start() {
        stop();
        ConfigManager cfg = plugin.getConfigManager();
        if (!cfg.isAutoSellEnabled()) return;
        long period = Math.max(20L, cfg.getAutoSellIntervalSeconds() * 20L);
        cancel = SchedulerUtil.runGlobalRepeating(plugin, this::tick, period, period);
    }

    public void stop() {
        Runnable current = cancel;
        if (current != null) {
            try { current.run(); } catch (Throwable ignored) {}
            cancel = null;
        }
    }

    private void tick() {
        boolean regionized = SchedulerUtil.isFolia();
        for (CachedPlayer cp : plugin.getPlayerCache().all().values()) {
            if (!cp.stats().autoSell()) continue;
            Player player = Bukkit.getPlayer(cp.uuid());
            if (player == null) continue;
            if (regionized) {
                SchedulerUtil.runForEntity(plugin, player, () -> process(player), null);
            } else {
                process(player);
            }
        }
    }

    private void process(Player player) {
        if (!player.isOnline() || !player.hasPermission(PERMISSION)) return;

        ConfigManager cfg = plugin.getConfigManager();
        Map<Material, Double> prices = cfg.getPrices();
        PlayerInventory inventory = player.getInventory();
        ItemStack[] contents = inventory.getStorageContents();
        int limit = Math.min(contents.length, STORAGE_SLOTS);
        int skippedSlot = cfg.isAutoSellIgnoreHand() ? inventory.getHeldItemSlot() : -1;

        double total = 0.0;
        int count = 0;
        for (int slot = 0; slot < limit; slot++) {
            if (slot == skippedSlot) continue;
            double unit = SellService.unitPrice(contents[slot], prices);
            if (unit <= 0) continue;
            int amount = contents[slot].getAmount();
            total += unit * amount;
            count += amount;
        }

        if (count == 0 || total <= 0) return;

        SellService sell = plugin.getSellService();
        Optional<SellService.Payment> payment = sell.tryDeposit(player, total, count, 1.0);
        if (payment.isEmpty()) return;

        for (int slot = 0; slot < limit; slot++) {
            if (slot == skippedSlot) continue;
            if (SellService.unitPrice(contents[slot], prices) > 0) inventory.setItem(slot, null);
        }

        if (!cfg.isAutoSellNotify()) return;

        sell.notify(player, payment.get(), "auto-sell-success", false);

        SoundEntry sound = cfg.getSellSuccessSound();
        if (sound != null) sound.play(player);
    }
}
