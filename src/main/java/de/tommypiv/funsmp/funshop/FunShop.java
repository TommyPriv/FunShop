package de.tommypiv.funsmp.funshop;

import net.milkbowl.vault.economy.Economy;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.NamespacedKey;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.*;

public final class FunShop extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {
    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();
    private final Map<String, Category> categories = new LinkedHashMap<>();
    private final Map<UUID, PendingAmount> pendingAmounts = new HashMap<>();
    private Economy economy;
    private NamespacedKey actionKey;

    private record ShopItem(String id, String category, Material material, String name, List<String> lore,
                            double buyPrice, double sellPrice, boolean buyEnabled, boolean sellEnabled) {}
    private record Category(String id, String name, Material material, int slot, List<ShopItem> items) {}
    private record PendingAmount(String category, String itemId) {}
    private enum MenuType { MAIN, CATEGORY, TRADE }
    private record Action(String type, String category, String itemId, int amount, int page) {}

    private static final class ShopHolder implements InventoryHolder {
        private final MenuType type;
        private final String category;
        private final int page;
        private final Map<Integer, Action> actions = new HashMap<>();
        private Inventory inventory;
        private ShopHolder(MenuType type, String category, int page) {
            this.type = type; this.category = category; this.page = page;
        }
        @Override public Inventory getInventory() { return inventory; }
    }

    @Override public void onEnable() {
        saveDefaultConfig();
        saveResource("messages.yml", false);
        actionKey = new NamespacedKey(this, "shop_action");
        loadShopConfig();
        setupEconomy();
        Objects.requireNonNull(getCommand("shop")).setExecutor(this);
        Objects.requireNonNull(getCommand("shop")).setTabCompleter(this);
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("FunShop enabled with " + categories.size() + " categories.");
    }

    @Override public void onDisable() { pendingAmounts.clear(); }

    private boolean setupEconomy() {
        if (Bukkit.getPluginManager().getPlugin("Vault") == null) { economy = null; return false; }
        RegisteredServiceProvider<Economy> provider = getServer().getServicesManager().getRegistration(Economy.class);
        economy = provider == null ? null : provider.getProvider();
        return economy != null;
    }

    private void loadShopConfig() {
        reloadConfig();
        categories.clear();
        ConfigurationSection root = getConfig().getConfigurationSection("categories");
        if (root == null) { getLogger().severe("Missing categories section in config.yml"); return; }
        for (String id : root.getKeys(false)) {
            ConfigurationSection section = root.getConfigurationSection(id);
            if (section == null || !section.getBoolean("enabled", true)) continue;
            Material icon = material(section.getString("material"));
            if (icon == null) { getLogger().warning("Skipping category '" + id + "': invalid material."); continue; }
            int slot = section.getInt("slot", -1);
            ConfigurationSection itemSection = section.getConfigurationSection("items");
            List<ShopItem> items = new ArrayList<>();
            if (itemSection != null) for (String itemId : itemSection.getKeys(false)) {
                ConfigurationSection item = itemSection.getConfigurationSection(itemId);
                if (item == null || !item.getBoolean("enabled", true)) continue;
                Material mat = material(item.getString("material"));
                double buy = item.getDouble("buy-price", -1), sell = item.getDouble("sell-price", -1);
                if (mat == null || mat.isAir() || !ShopMath.validPrice(buy) || !ShopMath.validPrice(sell)) {
                    getLogger().warning("Skipping invalid shop item '" + id + "." + itemId + "'."); continue;
                }
                List<String> lore = item.getStringList("lore");
                items.add(new ShopItem(itemId, id, mat, item.getString("name", "<white>" + itemId),
                        List.copyOf(lore), buy, sell, item.getBoolean("buy-enabled", true),
                        item.getBoolean("sell-enabled", true)));
            }
            categories.put(id, new Category(id, section.getString("name", id), icon, slot, List.copyOf(items)));
        }
    }

    private Material material(String name) {
        if (name == null) return null;
        return Material.matchMaterial(name.trim().toUpperCase(Locale.ROOT));
    }

    private String message(String key) {
        if (!getDataFolder().exists()) getDataFolder().mkdirs();
        return getConfigText("messages." + key, key);
    }
    private String getConfigText(String path, String fallback) {
        return messages().getString(path, fallback);
    }
    private org.bukkit.configuration.file.FileConfiguration messages() {
        if (!getDataFolder().exists()) getDataFolder().mkdirs();
        if (!new java.io.File(getDataFolder(), "messages.yml").exists()) saveResource("messages.yml", false);
        return org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(new java.io.File(getDataFolder(), "messages.yml"));
    }
    private void send(Player player, String key) { sendRaw(player, message(key)); }
    private void sendRaw(Player player, String text) {
        String prefix = messages().getString("prefix", "<white>Fun</white><aqua>Shop</aqua> <dark_gray>»</dark_gray> <white>");
        player.sendMessage(MM.deserialize(prefix + text));
    }
    private Component component(String text) { return MM.deserialize(text == null ? "" : text); }
    private void play(Player player, String path) {
        String name = getConfig().getString("settings.sounds." + path, "");
        if (name == null || name.isBlank()) return;
        try { player.playSound(player.getLocation(), Sound.valueOf(name.toUpperCase(Locale.ROOT)), 0.7f, 1.1f); }
        catch (IllegalArgumentException ignored) { getLogger().warning("Invalid sound: " + name); }
    }
    private ItemStack icon(Material material, String name, List<String> lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(component(name));
        if (lore != null && !lore.isEmpty()) meta.lore(lore.stream().map(this::component).toList());
        stack.setItemMeta(meta);
        return stack;
    }
    private ItemStack filler() {
        Material mat = material(getConfig().getString("gui.filler.material", "GRAY_STAINED_GLASS_PANE"));
        return icon(mat == null ? Material.GRAY_STAINED_GLASS_PANE : mat,
                getConfig().getString("gui.filler.name", " "), List.of());
    }
    private Inventory create(ShopHolder holder, int size, String title) {
        holder.inventory = Bukkit.createInventory(holder, size, component(title));
        return holder.inventory;
    }
    private void fill(Inventory inv) {
        if (!getConfig().getBoolean("gui.filler.enabled", true)) return;
        ItemStack pane = filler();
        for (int i = 0; i < inv.getSize(); i++) if (inv.getItem(i) == null) inv.setItem(i, pane);
    }
    private void put(ShopHolder holder, int slot, ItemStack stack, Action action) {
        if (slot < 0 || slot >= holder.inventory.getSize()) return;
        holder.inventory.setItem(slot, stack);
        if (action != null) holder.actions.put(slot, action);
    }
    private void openMain(Player player) {
        ShopHolder holder = new ShopHolder(MenuType.MAIN, null, 0);
        int size = validSize(getConfig().getInt("gui.main.size", 27));
        Inventory inv = create(holder, size, getConfig().getString("gui.main.title", "<white>Fun<aqua>Shop"));
        for (Category category : categories.values()) {
            List<Integer> configured = getConfig().getIntegerList("gui.main.category-slots");
            int slot = category.slot() >= 0 ? category.slot() : -1;
            if (slot < 0) {
                int index = new ArrayList<>(categories.values()).indexOf(category);
                slot = index < configured.size() ? configured.get(index) : -1;
            }
            put(holder, slot, icon(category.material(), category.name(),
                    List.of("<gray>" + category.items().size() + " items", "<yellow>Click to browse")),
                    new Action("category", category.id(), null, 0, 0));
        }
        int close = getConfig().getInt("gui.main.close-slot", 22);
        put(holder, close, icon(Material.BARRIER, "<red>Close", List.of()), new Action("close", null, null, 0, 0));
        fill(inv); player.openInventory(inv); play(player, "open");
    }
    private void openCategory(Player player, String categoryId, int page) {
        Category category = categories.get(categoryId);
        if (category == null) { send(player, "invalid-item"); return; }
        ShopHolder holder = new ShopHolder(MenuType.CATEGORY, categoryId, page);
        int size = validSize(getConfig().getInt("gui.category.size", 54));
        Inventory inv = create(holder, size, getConfig().getString("gui.category.title", "<white>{category}")
                .replace("{category}", PLAIN.serialize(component(category.name()))));
        int[] contentSlots = contentSlots(size);
        int perPage = contentSlots.length;
        int pages = Math.max(1, (category.items().size() + perPage - 1) / perPage);
        int safePage = Math.max(0, Math.min(page, pages - 1));
        for (int i = 0; i < perPage; i++) {
            int index = safePage * perPage + i;
            if (index >= category.items().size()) break;
            ShopItem item = category.items().get(index);
            List<String> lore = new ArrayList<>(item.lore());
            lore.add("<gray>Buy: <green>" + money(item.buyPrice()));
            lore.add("<gray>Sell: <gold>" + money(item.sellPrice()));
            lore.add("<yellow>Click to view options");
            put(holder, contentSlots[i], icon(item.material(), item.name(), lore),
                    new Action("trade", categoryId, item.id(), 0, safePage));
        }
        put(holder, getConfig().getInt("gui.category.back-slot", 45),
                icon(Material.ARROW, "<yellow>Back", List.of()), new Action("main", null, null, 0, 0));
        if (safePage > 0) put(holder, getConfig().getInt("gui.category.previous-slot", 48),
                icon(Material.SPECTRAL_ARROW, "<yellow>Previous page", List.of()),
                new Action("page", categoryId, null, 0, safePage - 1));
        if (safePage + 1 < pages) put(holder, getConfig().getInt("gui.category.next-slot", 50),
                icon(Material.SPECTRAL_ARROW, "<yellow>Next page", List.of()),
                new Action("page", categoryId, null, 0, safePage + 1));
        put(holder, getConfig().getInt("gui.category.close-slot", 53),
                icon(Material.BARRIER, "<red>Close", List.of()), new Action("close", null, null, 0, 0));
        fill(inv); player.openInventory(inv);
    }
    private int[] contentSlots(int size) {
        List<Integer> slots = new ArrayList<>();
        int reserved = size - 9;
        for (int i = 0; i < reserved; i++) slots.add(i);
        return slots.stream().mapToInt(Integer::intValue).toArray();
    }
    private void openTrade(Player player, String categoryId, String itemId, int page) {
        ShopItem item = findItem(categoryId, itemId);
        if (item == null) { send(player, "invalid-item"); return; }
        ShopHolder holder = new ShopHolder(MenuType.TRADE, categoryId, page);
        int size = validSize(getConfig().getInt("gui.trade.size", 27));
        Inventory inv = create(holder, size, getConfig().getString("gui.trade.title", "<white>{item}")
                .replace("{item}", PLAIN.serialize(component(item.name()))));
        List<String> lore = new ArrayList<>(item.lore());
        lore.add("<gray>Buy: <green>" + money(item.buyPrice()));
        lore.add("<gray>Sell: <gold>" + money(item.sellPrice()));
        put(holder, size / 2, icon(item.material(), item.name(), lore), null);
        int[] quantities = getConfig().getIntegerList("quantities").stream().filter(n -> n != null && n > 0).mapToInt(Integer::intValue).distinct().limit(4).toArray();
        int[] buySlots = {10, 11, 12, 13}, sellSlots = {14, 15, 16, 17};
        for (int i = 0; i < quantities.length; i++) {
            int amount = quantities[i];
            if (item.buyEnabled()) put(holder, buySlots[i], icon(Material.LIME_DYE, "<green>Buy x" + amount,
                    List.of("<gray>Total: <green>" + money(safeTotal(item.buyPrice(), amount)))), new Action("buy", categoryId, itemId, amount, page));
            if (item.sellEnabled()) put(holder, sellSlots[i], icon(Material.GOLD_INGOT, "<gold>Sell x" + amount,
                    List.of("<gray>Total: <gold>" + money(safeTotal(item.sellPrice(), amount)))), new Action("sell", categoryId, itemId, amount, page));
        }
        put(holder, 22, icon(Material.NAME_TAG, "<aqua>Custom amount", List.of("<yellow>Enter amount in chat")),
                new Action("custom", categoryId, itemId, 0, page));
        put(holder, getConfig().getInt("gui.trade.back-slot", 18), icon(Material.ARROW, "<yellow>Back", List.of()),
                new Action("category", categoryId, null, 0, page));
        put(holder, getConfig().getInt("gui.trade.close-slot", 26), icon(Material.BARRIER, "<red>Close", List.of()),
                new Action("close", null, null, 0, 0));
        fill(inv); player.openInventory(inv);
    }
    private int validSize(int size) { return size >= 9 && size <= 54 && size % 9 == 0 ? size : 27; }
    private double safeTotal(double unit, int amount) {
        try { return ShopMath.total(unit, amount); } catch (IllegalArgumentException ex) { return Double.MAX_VALUE; }
    }
    private String money(double amount) {
        return String.format(Locale.US, "%.2f", amount) + getConfig().getString("settings.currency-symbol", "$");
    }
    private ShopItem findItem(String category, String id) {
        Category c = categories.get(category);
        if (c == null) return null;
        return c.items().stream().filter(i -> i.id().equals(id)).findFirst().orElse(null);
    }

    @Override public boolean onCommand(org.bukkit.command.CommandSender sender, Command command, String label, String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("funshop.admin.reload")) { sender.sendMessage(component("<red>" + message("no-permission"))); return true; }
            loadShopConfig(); setupEconomy();
            sender.sendMessage(component(messages().getString("prefix", "") + message("reloaded")));
            return true;
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("open")) {
            if (!sender.hasPermission("funshop.admin.open")) { sender.sendMessage(component("<red>" + message("no-permission"))); return true; }
            if (args.length != 2) { sender.sendMessage(component("<red>Usage: /shop open <player>")); return true; }
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) { sender.sendMessage(component(message("target-not-found"))); return true; }
            openMain(target); return true;
        }
        if (!(sender instanceof Player player)) { sender.sendMessage("This command can only be used by a player."); return true; }
        if (!player.hasPermission("funshop.use")) { send(player, "no-permission"); return true; }
        if (economy == null && !setupEconomy()) { send(player, "economy-missing"); return true; }
        openMain(player); return true;
    }
    @Override public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) return List.of("reload", "open").stream().filter(s -> s.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
        if (args.length == 2 && args[0].equalsIgnoreCase("open")) return Bukkit.getOnlinePlayers().stream().map(Player::getName).filter(n -> n.toLowerCase(Locale.ROOT).startsWith(args[1].toLowerCase(Locale.ROOT))).toList();
        return List.of();
    }

    @EventHandler public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder(false) instanceof ShopHolder holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player) || event.getClickedInventory() != event.getView().getTopInventory()) return;
        Action action = holder.actions.get(event.getRawSlot());
        if (action == null) return;
        switch (action.type()) {
            case "main" -> openMain(player);
            case "category" -> openCategory(player, action.category(), action.page());
            case "trade" -> openTrade(player, action.category(), action.itemId(), action.page());
            case "page" -> openCategory(player, action.category(), action.page());
            case "close" -> player.closeInventory();
            case "custom" -> {
                pendingAmounts.put(player.getUniqueId(), new PendingAmount(action.category(), action.itemId()));
                player.closeInventory(); send(player, "amount-prompt");
            }
            case "buy", "sell" -> transact(player, action.category(), action.itemId(), action.amount(), action.type(), holder.page);
        }
    }
    @EventHandler public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder(false) instanceof ShopHolder) event.setCancelled(true);
    }
    @EventHandler public void onChat(AsyncPlayerChatEvent event) {
        PendingAmount pending = pendingAmounts.remove(event.getPlayer().getUniqueId());
        if (pending == null) return;
        event.setCancelled(true);
        String input = event.getMessage().trim();
        Bukkit.getScheduler().runTask(this, () -> {
            Player player = event.getPlayer();
            if (input.equalsIgnoreCase("cancel")) { send(player, "cancelled"); return; }
            int max = Math.max(1, getConfig().getInt("settings.max-custom-amount", 2304));
            try {
                int amount = Integer.parseInt(input);
                if (amount < 1 || amount > max) throw new NumberFormatException();
                openCustomTrade(player, pending.category(), pending.itemId(), amount);
            } catch (NumberFormatException ex) { send(player, "invalid-amount"); }
        });
    }
    private void openCustomTrade(Player player, String category, String itemId, int amount) {
        ShopItem item = findItem(category, itemId);
        if (item == null) { send(player, "invalid-item"); return; }
        ShopHolder holder = new ShopHolder(MenuType.TRADE, category, 0);
        Inventory inv = create(holder, 27, getConfig().getString("gui.trade.title", "<white>{item}")
                .replace("{item}", PLAIN.serialize(component(item.name()))));
        put(holder, 11, icon(Material.LIME_DYE, "<green>Buy x" + amount,
                List.of("<gray>Total: <green>" + money(safeTotal(item.buyPrice(), amount)))), new Action("buy", category, itemId, amount, 0));
        put(holder, 15, icon(Material.GOLD_INGOT, "<gold>Sell x" + amount,
                List.of("<gray>Total: <gold>" + money(safeTotal(item.sellPrice(), amount)))), new Action("sell", category, itemId, amount, 0));
        put(holder, 18, icon(Material.ARROW, "<yellow>Back", List.of()), new Action("trade", category, itemId, 0, 0));
        fill(inv); player.openInventory(inv);
    }

    private void transact(Player player, String category, String itemId, int amount, String direction, int page) {
        if (economy == null && !setupEconomy()) { send(player, "economy-missing"); return; }
        ShopItem item = findItem(category, itemId);
        if (item == null || amount < 1 || amount > getConfig().getInt("settings.max-custom-amount", 2304)) { send(player, "invalid-item"); return; }
        boolean buying = direction.equals("buy");
        if (buying && !item.buyEnabled()) { send(player, "buy-disabled"); return; }
        if (!buying && !item.sellEnabled()) { send(player, "sell-disabled"); return; }
        double unit = buying ? item.buyPrice() : item.sellPrice();
        double total;
        try { total = ShopMath.total(unit, amount); } catch (IllegalArgumentException ex) { send(player, "invalid-item"); return; }
        if (total <= 0 || !Double.isFinite(total)) { send(player, "invalid-item"); return; }
        if (buying) {
            if (economy.getBalance(player) + 1.0E-8 < total) { send(player, "insufficient-money"); play(player, "error"); return; }
            ItemStack purchase = new ItemStack(item.material(), amount);
            if (!canFit(player.getInventory(), purchase)) { send(player, "inventory-full"); play(player, "error"); return; }
            var response = economy.withdrawPlayer(player, total);
            if (!response.transactionSuccess()) { send(player, "insufficient-money"); play(player, "error"); return; }
            Map<Integer, ItemStack> overflow = player.getInventory().addItem(purchase.clone());
            if (!overflow.isEmpty()) {
                removeItems(player.getInventory(), item.material(), amount);
                economy.depositPlayer(player, total);
                send(player, "inventory-full"); play(player, "error"); return;
            }
            sendRaw(player, message("transaction-buy").replace("<amount>", String.valueOf(amount))
                    .replace("<item>", PLAIN.serialize(component(item.name()))).replace("<price>", money(total)));
        } else {
            if (countItems(player.getInventory(), item.material()) < amount) { send(player, "not-enough-items"); play(player, "error"); return; }
            var response = economy.depositPlayer(player, total);
            if (!response.transactionSuccess()) { send(player, "invalid-item"); play(player, "error"); return; }
            if (!removeItems(player.getInventory(), item.material(), amount)) {
                economy.withdrawPlayer(player, total);
                send(player, "not-enough-items"); return;
            }
            sendRaw(player, message("transaction-sell").replace("<amount>", String.valueOf(amount))
                    .replace("<item>", PLAIN.serialize(component(item.name()))).replace("<price>", money(total)));
        }
        play(player, "transaction");
        openTrade(player, category, itemId, page);
    }
    private boolean canFit(PlayerInventory inventory, ItemStack item) {
        int capacity = 0;
        int max = item.getMaxStackSize();
        for (ItemStack stack : inventory.getStorageContents()) {
            if (stack == null || stack.getType().isAir()) capacity += max;
            else if (stack.isSimilar(item)) capacity += Math.max(0, max - stack.getAmount());
            if (capacity >= item.getAmount()) return true;
        }
        return false;
    }
    private int countItems(PlayerInventory inventory, Material material) {
        int count = 0;
        for (ItemStack stack : inventory.getStorageContents()) if (stack != null && stack.getType() == material) count += stack.getAmount();
        return count;
    }
    private boolean removeItems(PlayerInventory inventory, Material material, int amount) {
        if (countItems(inventory, material) < amount) return false;
        int remaining = amount;
        ItemStack[] contents = inventory.getStorageContents();
        for (int i = 0; i < contents.length && remaining > 0; i++) {
            ItemStack stack = contents[i];
            if (stack == null || stack.getType() != material) continue;
            int take = Math.min(stack.getAmount(), remaining);
            stack.setAmount(stack.getAmount() - take);
            if (stack.getAmount() <= 0) contents[i] = null;
            remaining -= take;
        }
        inventory.setStorageContents(contents);
        return remaining == 0;
    }
}
