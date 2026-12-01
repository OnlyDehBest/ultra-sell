package it.onlynelchilling.ultrasell.gui;

import it.onlynelchilling.ultrasell.UltraSell;
import it.onlynelchilling.ultrasell.config.ConfigManager;
import it.onlynelchilling.ultrasell.config.ConfigManager.DecorationItem;
import it.onlynelchilling.ultrasell.config.ConfigManager.SoundEntry;
import it.onlynelchilling.ultrasell.sell.SellService;
import it.onlynelchilling.ultrasell.utils.MessageUtils;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.ShulkerBox;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public class SellGUISystem {

    private record GuiLayout(String title, int size, ItemStack[] template, Set<Integer> decorationSlots) {}

    private final UltraSell plugin;

    private volatile GuiLayout layout;

    public SellGUISystem(UltraSell plugin) {
        this.plugin = plugin;
        rebuildGUICache();
    }

    public void rebuildGUICache() {
        ConfigManager cfg = plugin.getConfigManager();
        String title = plugin.getMessageUtils().toLegacy(cfg.getGuiTitle());
        int size = cfg.getGuiSize();

        ItemStack[] template = new ItemStack[size];
        HashSet<Integer> decoSlots = new HashSet<>();
        MessageUtils msgUtils = plugin.getMessageUtils();

        for (DecorationItem decoration : cfg.getDecorations()) {
            ItemStack item = new ItemStack(decoration.material());
            ItemMeta meta = item.getItemMeta();

            if (meta != null) {
                meta.setDisplayName(msgUtils.toLegacy(decoration.name()));

                if (!decoration.lore().isEmpty()) {
                    List<String> lore = new ArrayList<>(decoration.lore().size());
                    for (String line : decoration.lore()) lore.add(msgUtils.toLegacy(line));
                    meta.setLore(lore);
                }

                item.setItemMeta(meta);
            }

            for (int slot : decoration.slots()) {
                if (slot >= 0 && slot < size) {
                    template[slot] = item;
                    decoSlots.add(slot);
                }
            }
        }

        layout = new GuiLayout(title, size, template, Set.copyOf(decoSlots));
    }

    public void openSellGUI(Player player) {
        SellInventory gui = new SellInventory(this);
        player.openInventory(gui.getInventory());
    }

    public void handleInventoryClose(Player player, Inventory inventory) {
        SellInventory sellInv = (SellInventory) inventory.getHolder();
        ArrayList<ItemStack> items = new ArrayList<>();

        for (int i = 0; i < inventory.getSize(); i++) {
            if (sellInv != null && sellInv.isDecorationSlot(i)) continue;

            ItemStack item = inventory.getItem(i);

            if (item != null && !item.getType().isAir()) {
                items.add(item.clone());
            }
        }

        inventory.clear();

        if (items.isEmpty()) {
            plugin.getMessageUtils().send(player, "empty");
            return;
        }

        SellResult result = processSellItems(items);

        if (result.totalPrice() <= 0) {
            returnItems(player, result.itemsReturned());
            if (!result.itemsReturned().isEmpty()) {
                notifyNoSellableItems(player, result.itemsReturned().size());
            }
            return;
        }

        SellService sell = plugin.getSellService();
        Optional<SellService.Payment> payment = sell.tryDeposit(player, result.totalPrice(), result.totalItemsSold(), 1.0);
        if (payment.isEmpty()) {
            returnItems(player, items);
            sell.notifyDepositFailed(player);
            return;
        }

        returnItems(player, result.itemsReturned());
        sell.notify(player, payment.get(), "sold-success", true);
        playSound(player, plugin.getConfigManager().getSellSuccessSound());

        if (!result.itemsReturned().isEmpty()) {
            notifyUnsellableItems(player, result.itemsReturned().size());
        }
    }

    public void sellHand(Player player) {
        ItemStack item = player.getInventory().getItemInMainHand();

        if (item.getType().isAir()) {
            plugin.getMessageUtils().send(player, "hand-air");
            return;
        }

        Double price = plugin.getConfigManager().getPrices().get(item.getType());

        if (price == null) {
            plugin.getMessageUtils().send(player, "hand-not-sellable");
            playSound(player, plugin.getConfigManager().getSellFailSound());
            return;
        }

        int amount = item.getAmount();

        SellService sell = plugin.getSellService();
        Optional<SellService.Payment> payment = sell.tryDeposit(player, price * amount, amount, 1.0);
        if (payment.isEmpty()) {
            sell.notifyDepositFailed(player);
            return;
        }

        player.getInventory().setItemInMainHand(null);
        sell.notify(player, payment.get(), "sold-success", true);
        playSound(player, plugin.getConfigManager().getSellSuccessSound());
    }

    private SellResult processSellItems(List<ItemStack> items) {
        Map<Material, Double> prices = plugin.getConfigManager().getPrices();

        double totalPrice = 0.0;
        int totalItemsSold = 0;
        ArrayList<ItemStack> itemsReturned = new ArrayList<>();

        for (ItemStack item : items) {
            if (Tag.SHULKER_BOXES.isTagged(item.getType())) {
                ShulkerResult shulkerResult = processShulkerBox(item, prices);

                totalPrice += shulkerResult.price();
                totalItemsSold += shulkerResult.itemCount();

                if (!shulkerResult.unsellable().isEmpty()) {
                    itemsReturned.addAll(shulkerResult.unsellable());
                }
                continue;
            }

            Double price = prices.get(item.getType());

            if (price != null) {
                totalPrice += price * item.getAmount();
                totalItemsSold += item.getAmount();
            } else {
                itemsReturned.add(item);
            }
        }

        return new SellResult(totalPrice, totalItemsSold, itemsReturned);
    }

    private ShulkerResult processShulkerBox(ItemStack shulkerItem, Map<Material, Double> prices) {
        if (!(shulkerItem.getItemMeta() instanceof BlockStateMeta meta
                && meta.getBlockState() instanceof ShulkerBox shulkerBox)) {
            return new ShulkerResult(0.0, 0, List.of(shulkerItem));
        }

        double price = 0.0;
        int itemCount = 0;
        boolean soldContent = false;
        ArrayList<ItemStack> unsellable = new ArrayList<>();

        Double shulkerPrice = prices.get(shulkerItem.getType());
        if (shulkerPrice != null) {
            price += shulkerPrice;
            itemCount++;
        }

        Inventory contents = shulkerBox.getInventory();
        for (int slot = 0; slot < contents.getSize(); slot++) {
            ItemStack content = contents.getItem(slot);
            if (content == null || content.getType().isAir()) continue;

            Double contentPrice = prices.get(content.getType());

            if (contentPrice != null) {
                price += contentPrice * content.getAmount();
                itemCount += content.getAmount();
                contents.setItem(slot, null);
                soldContent = true;
            } else if (shulkerPrice != null) {
                unsellable.add(content.clone());
            }
        }

        if (shulkerPrice == null) {
            unsellable.add(soldContent ? withContents(shulkerItem, meta, shulkerBox) : shulkerItem);
        }

        return new ShulkerResult(price, itemCount, unsellable);
    }

    private ItemStack withContents(ItemStack shulkerItem, BlockStateMeta meta, ShulkerBox shulkerBox) {
        meta.setBlockState(shulkerBox);
        ItemStack updated = shulkerItem.clone();
        updated.setItemMeta(meta);
        return updated;
    }

    private void returnItems(Player player, List<ItemStack> items) {
        if (items.isEmpty()) return;

        PlayerInventory playerInv = player.getInventory();
        Location playerLoc = player.getLocation();
        World world = player.getWorld();

        for (ItemStack item : items) {
            Map<Integer, ItemStack> leftovers = playerInv.addItem(item);
            for (ItemStack leftover : leftovers.values()) {
                world.dropItem(playerLoc, leftover);
            }
        }
    }

    private void notifyUnsellableItems(Player player, int count) {
        playSound(player, plugin.getConfigManager().getSellFailSound());
        plugin.getMessageUtils().send(player, "unsellable-items", "{count}", count);
    }

    private void notifyNoSellableItems(Player player, int count) {
        playSound(player, plugin.getConfigManager().getSellFailSound());
        plugin.getMessageUtils().send(player, "no-sellable-items", "{count}", count);
    }

    private void playSound(Player player, SoundEntry sound) {
        if (sound != null) sound.play(player);
    }

    private record ShulkerResult(double price, int itemCount, List<ItemStack> unsellable) {}

    private record SellResult(double totalPrice, int totalItemsSold, List<ItemStack> itemsReturned) {}

    public static class SellInventory implements PluginGui {

        private final SellGUISystem system;
        private final Inventory inventory;
        private final Set<Integer> decorationSlots;

        SellInventory(SellGUISystem system) {
            this.system = system;
            GuiLayout current = system.layout;
            this.inventory = Bukkit.createInventory(this, current.size(), current.title());
            this.decorationSlots = current.decorationSlots();

            ItemStack[] template = current.template();
            for (int i = 0; i < template.length; i++) {
                if (template[i] != null) {
                    inventory.setItem(i, template[i]);
                }
            }
        }

        public boolean isDecorationSlot(int slot) {
            return decorationSlots.contains(slot);
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }

        public SellGUISystem getSystem() {
            return system;
        }
    }
}
