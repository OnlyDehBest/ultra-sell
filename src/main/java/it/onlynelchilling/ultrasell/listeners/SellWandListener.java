package it.onlynelchilling.ultrasell.listeners;

import it.onlynelchilling.ultrasell.UltraSell;
import it.onlynelchilling.ultrasell.config.ConfigManager.SellWandSettings;
import it.onlynelchilling.ultrasell.wand.CooldownTracker;
import it.onlynelchilling.ultrasell.wand.SellWandManager;
import org.bukkit.block.Container;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

public final class SellWandListener implements Listener {

    private final UltraSell plugin;
    private final CooldownTracker cooldowns = new CooldownTracker();

    public SellWandListener(UltraSell plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    private void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND) return;

        ItemStack item = event.getItem();
        SellWandManager wand = plugin.getSellWandManager();
        if (!wand.isWand(item)) return;

        event.setCancelled(true);

        Player player = event.getPlayer();
        SellWandSettings cfg = plugin.getConfigManager().getSellWand();

        if (!cfg.enabled()) {
            plugin.getMessageUtils().send(player, "wand-disabled-global");
            return;
        }

        if (!player.hasPermission(SellWandManager.USE_PERMISSION)) {
            plugin.getMessageUtils().send(player, "wand-no-permission");
            return;
        }

        if (event.getClickedBlock() == null
                || !(event.getClickedBlock().getState() instanceof Container container)) {
            return;
        }

        if (!cooldowns.tryAcquire(player.getUniqueId(), System.currentTimeMillis(), cfg.cooldownMillis())) return;

        wand.sellContainer(player, container.getInventory());
    }

    @EventHandler
    private void onQuit(PlayerQuitEvent event) {
        cooldowns.remove(event.getPlayer().getUniqueId());
    }
}
