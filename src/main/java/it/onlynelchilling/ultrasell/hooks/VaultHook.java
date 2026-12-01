package it.onlynelchilling.ultrasell.hooks;

import it.onlynelchilling.ultrasell.UltraSell;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.RegisteredServiceProvider;

public class VaultHook {

    private final UltraSell plugin;
    private volatile Economy economy;
    private volatile String currencyName = "";

    public VaultHook(UltraSell plugin) {
        this.plugin = plugin;
    }

    public boolean setup() {
        if (plugin.getServer().getPluginManager().getPlugin("Vault") == null) {
            return false;
        }

        RegisteredServiceProvider<Economy> rsp =
                plugin.getServer().getServicesManager().getRegistration(Economy.class);

        if (rsp == null) {
            return false;
        }

        economy = rsp.getProvider();
        refreshCurrencyName();
        return true;
    }

    public boolean deposit(OfflinePlayer player, double amount) {
        Economy provider = economy;
        if (provider == null) return false;
        EconomyResponse response = provider.depositPlayer(player, amount);
        return response != null && response.transactionSuccess();
    }

    public void depositPlayer(Player player, double amount) {
        deposit(player, amount);
    }

    public void refreshCurrencyName() {
        Economy provider = economy;
        String name = provider != null ? provider.currencyNamePlural() : null;
        currencyName = name != null ? name : "";
    }

    public String getCurrencyName() {
        return currencyName;
    }
}
