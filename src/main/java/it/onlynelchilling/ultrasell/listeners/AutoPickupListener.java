package it.onlynelchilling.ultrasell.listeners;

import it.onlynelchilling.ultrasell.UltraSell;
import it.onlynelchilling.ultrasell.config.ConfigManager;
import it.onlynelchilling.ultrasell.config.ConfigManager.SoundEntry;
import it.onlynelchilling.ultrasell.utils.MessageUtils;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.Collection;
import java.util.Map;

public final class AutoPickupListener implements Listener {

    private static final String PERMISSION = "ultrasell.pickup";

    private final UltraSell plugin;

    public AutoPickupListener(UltraSell plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    private void onBlockBreak(BlockBreakEvent event) {
        ConfigManager cfg = plugin.getConfigManager();
        if (!cfg.isAutoPickupEnabled() || !event.isDropItems()) return;

        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE) return;
        if (!player.hasPermission(PERMISSION)) return;
        if (!plugin.getPlayerCache().get(player).stats().autoPickup()) return;

        PlayerInventory inventory = player.getInventory();
        Collection<ItemStack> drops;
        try {
            drops = event.getBlock().getDrops(inventory.getItemInMainHand(), player);
        } catch (RuntimeException e) {
            return;
        }
        if (drops.isEmpty()) return;

        event.setDropItems(false);

        World world = event.getBlock().getWorld();
        Location dropLocation = event.getBlock().getLocation();
        int collected = 0;

        for (ItemStack drop : drops) {
            if (drop == null || drop.getType().isAir() || drop.getAmount() <= 0) continue;
            int original = drop.getAmount();
            int remaining = 0;
            Map<Integer, ItemStack> leftovers = inventory.addItem(drop.clone());
            for (ItemStack leftover : leftovers.values()) {
                if (leftover == null || leftover.getType().isAir() || leftover.getAmount() <= 0) continue;
                remaining += leftover.getAmount();
                world.dropItemNaturally(dropLocation, leftover);
            }
            collected += original - remaining;
        }

        if (collected <= 0 || !cfg.isAutoPickupNotify()) return;

        MessageUtils msg = plugin.getMessageUtils();
        msg.sendActionBar(player, "auto-pickup-collected", "{amount}", collected);

        SoundEntry sound = cfg.getSellSuccessSound();
        if (sound != null) sound.play(player);
    }
}
