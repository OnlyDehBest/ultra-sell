package it.onlynelchilling.ultrasell.sell;

import it.onlynelchilling.ultrasell.UltraSell;
import it.onlynelchilling.ultrasell.config.ConfigManager;
import it.onlynelchilling.ultrasell.utils.MessageUtils;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;

public final class SellService {

    private final UltraSell plugin;

    public SellService(UltraSell plugin) {
        this.plugin = plugin;
    }

    public static double unitPrice(ItemStack item, Map<Material, Double> prices) {
        if (item == null || item.getType().isAir() || item.hasItemMeta()) return 0.0;
        Double price = prices.get(item.getType());
        return price != null ? price : 0.0;
    }

    public Optional<Payment> tryDeposit(Player player, double total, int count, double extraMultiplier) {
        double multiplier = plugin.getPlayerCache().multiplier(player) * extraMultiplier;
        double finalPrice = total * multiplier;

        if (!plugin.getVaultHook().deposit(player, finalPrice)) {
            plugin.getLogger().warning("Economy refused a deposit of " + finalPrice + " for " + player.getName());
            return Optional.empty();
        }
        plugin.getPlayerCache().get(player).stats().add(count, finalPrice);

        return Optional.of(new Payment(finalPrice, multiplier, count));
    }

    @Deprecated(since = "1.2.2")
    public Payment deposit(Player player, double total, int count) {
        return deposit(player, total, count, 1.0);
    }

    @Deprecated(since = "1.2.2")
    public Payment deposit(Player player, double total, int count, double extraMultiplier) {
        double multiplier = plugin.getPlayerCache().multiplier(player) * extraMultiplier;
        return tryDeposit(player, total, count, extraMultiplier).orElse(new Payment(0.0, multiplier, 0));
    }

    public void notifyDepositFailed(Player player) {
        plugin.getMessageUtils().send(player, "deposit-failed");
        ConfigManager.SoundEntry sound = plugin.getConfigManager().getSellFailSound();
        if (sound != null) sound.play(player);
    }

    public void notify(Player player, Payment payment, String baseKey, boolean chat) {
        MessageUtils msg = plugin.getMessageUtils();
        ConfigManager cfg = plugin.getConfigManager();

        String key;
        Object[] replacements;

        if (payment.multiplier() > 1.0) {
            key = baseKey + "-multiplier";
            replacements = new Object[]{
                    "{amount}", payment.count(),
                    "{total}", cfg.formatPrice(payment.finalPrice()),
                    "{currency}", plugin.getVaultHook().getCurrencyName(),
                    "{multiplier}", String.format(Locale.US, "%.1f", payment.multiplier())
            };
        } else {
            key = baseKey;
            replacements = new Object[]{
                    "{amount}", payment.count(),
                    "{total}", cfg.formatPrice(payment.finalPrice()),
                    "{currency}", plugin.getVaultHook().getCurrencyName()
            };
        }

        msg.sendActionBar(player, key, replacements);
        if (chat) msg.send(player, key, replacements);
    }

    public record Payment(double finalPrice, double multiplier, int count) {}
}
