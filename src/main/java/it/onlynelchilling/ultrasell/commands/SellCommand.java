package it.onlynelchilling.ultrasell.commands;

import co.aikar.commands.BaseCommand;
import co.aikar.commands.annotation.*;
import co.aikar.commands.bukkit.contexts.OnlinePlayer;
import it.onlynelchilling.ultrasell.UltraSell;
import it.onlynelchilling.ultrasell.utils.SchedulerUtil;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

@CommandAlias("sell")
public class SellCommand extends BaseCommand {

    private final UltraSell plugin;
    private final AtomicBoolean reloading = new AtomicBoolean();

    public SellCommand(UltraSell plugin) {
        this.plugin = plugin;
    }

    @Default
    public void onSell(Player player) {
        plugin.getSellGUISystem().openSellGUI(player);
    }

    @Subcommand("hand")
    public void onSellHand(Player player) {
        plugin.getSellGUISystem().sellHand(player);
    }

    @Subcommand("auto")
    @CommandPermission("ultrasell.auto")
    public void onAuto(Player player) {
        if (!plugin.getConfigManager().isAutoSellEnabled()) {
            plugin.getMessageUtils().send(player, "auto-sell-disabled-global");
            return;
        }
        boolean now = plugin.getPlayerCache().get(player).stats().toggleAutoSell();
        plugin.getMessageUtils().send(player, now ? "auto-sell-enabled" : "auto-sell-disabled");
    }

    @Subcommand("pickup")
    @CommandPermission("ultrasell.pickup")
    public void onPickup(Player player) {
        if (!plugin.getConfigManager().isAutoPickupEnabled()) {
            plugin.getMessageUtils().send(player, "auto-pickup-disabled-global");
            return;
        }
        boolean now = plugin.getPlayerCache().get(player).stats().toggleAutoPickup();
        plugin.getMessageUtils().send(player, now ? "auto-pickup-enabled" : "auto-pickup-disabled");
    }

    @Subcommand("wand")
    @CommandPermission("ultrasell.wand.give")
    @CommandCompletion("@players @nothing @wandtemplates")
    @Syntax("<player> [uses] [template]")
    public void onWand(CommandSender sender, OnlinePlayer target, @Optional Integer uses, @Optional String template) {
        var cfg = plugin.getConfigManager().getSellWand();
        Player receiver = target.getPlayer();

        if (!cfg.enabled()) {
            if (sender instanceof Player player) {
                plugin.getMessageUtils().send(player, "wand-disabled-global");
            } else {
                sender.sendMessage("Sell wand is disabled in config.yml");
            }
            return;
        }

        if (template != null && !cfg.templates().containsKey(template.toLowerCase(Locale.ROOT))) {
            if (sender instanceof Player player) {
                plugin.getMessageUtils().send(player, "wand-unknown-template",
                        "{template}", plugin.getMessageUtils().escape(template),
                        "{templates}", String.join(", ", cfg.templates().keySet()));
            } else {
                sender.sendMessage("Unknown wand template: " + template
                        + " (available: " + String.join(", ", cfg.templates().keySet()) + ")");
            }
            return;
        }

        int wandUses = uses != null ? uses : cfg.defaultUses();
        if (wandUses == 0 || wandUses < -1) wandUses = cfg.defaultUses();

        var wandTemplate = cfg.template(template);
        ItemStack wand = plugin.getSellWandManager()
                .createWand(wandTemplate.id(), wandUses, wandTemplate.defaultMultiplier());
        Map<Integer, ItemStack> leftovers = receiver.getInventory().addItem(wand);
        for (ItemStack left : leftovers.values()) {
            receiver.getWorld().dropItem(receiver.getLocation(), left);
        }

        String usesText = plugin.getSellWandManager().formatUses(wandUses);
        plugin.getMessageUtils().send(receiver, "wand-received", "{uses}", usesText);
        if (sender instanceof Player player && player != receiver) {
            plugin.getMessageUtils().send(player, "wand-given",
                    "{player}", receiver.getName(), "{uses}", usesText);
        }
    }

    @Subcommand("reload")
    @CommandPermission("ultrasell.reload")
    public void onReload(CommandSender sender) {
        if (!reloading.compareAndSet(false, true)) return;

        SchedulerUtil.runAsync(plugin, () -> {
            try {
                plugin.getConfigManager().reloadFiles();
            } catch (RuntimeException e) {
                reloading.set(false);
                plugin.getLogger().severe("Reload failed while reading the configuration files: " + e.getMessage());
                sender.sendMessage("UltraSell reload failed, check the console.");
                return;
            }
            SchedulerUtil.runSync(plugin, () -> finishReload(sender));
        });
    }

    private void finishReload(CommandSender sender) {
        try {
            plugin.applyReloadedConfig();
        } catch (RuntimeException e) {
            plugin.getLogger().severe("Reload failed while applying the configuration: " + e.getMessage());
            sender.sendMessage("UltraSell reload failed, check the console.");
            return;
        } finally {
            reloading.set(false);
        }

        if (sender instanceof Player player) {
            SchedulerUtil.runForEntity(plugin, player,
                    () -> plugin.getMessageUtils().send(player, "reload-success"), null);
        } else {
            sender.sendMessage("UltraSell configuration reloaded.");
        }
    }
}
