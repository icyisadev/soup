package com.icy.soup.kit;

import com.icy.soup.Soup;
import com.icy.soup.ability.Ability;
import com.icy.soup.data.PlayerData;
import com.icy.soup.menu.Menu;
import com.icy.soup.util.CC;
import com.icy.soup.util.ConfigFile;
import com.icy.soup.util.Items;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.configuration.Configuration;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** kits.yml, the Kit Selector menu and equipping. */
public final class KitManager {

    private final Soup plugin;
    private final ConfigFile file;
    /** What is new in version 3 of kits.yml. */
    private static final List<String> NEW_IN_3 = Arrays.asList("viper", "snail", "dracula", "anchor", "berserker", "magnet", "warden",
            "ghost", "medic", "gambler", "pvp", "knight", "scout", "lumberjack", "frog");

    private final Map<String, Kit> kits = new LinkedHashMap<>();
    /** The kits.yml inside the jar. */
    private Configuration builtIn;

    public KitManager(Soup plugin) {
        this.plugin = plugin;
        this.file = new ConfigFile(plugin, "kits.yml");
        file.upgrade(2, y -> {
            // the first Soup came with a plain Archer: make room for the real one unless it was edited
            if (y.getStringList("kits.archer.items").equals(Arrays.asList("IRON_SWORD sharpness:1", "BOW power:2 infinity:1", "ARROW 1"))) {
                y.set("kits.archer", null);
            }
            if (!y.isSet("rarities")) file.copyDefault("rarities");
            for (String id : y.getDefaults().getConfigurationSection("kits").getKeys(false)) {
                if (!y.isSet("kits." + id)) file.copyDefault("kits." + id);
            }
        });
        file.upgrade(3, y -> {
            Configuration built = y.getDefaults();
            if (!y.isSet("menu")) file.copyDefault("menu");
            for (String id : built.getConfigurationSection("kits").getKeys(false)) {
                String path = "kits." + id;
                if (!y.isSet(path)) {
                    if (NEW_IN_3.contains(id)) file.copyDefault(path);
                    continue;
                }
                // a description that lists the gear would be wrong for a kit with other gear
                boolean fits = built.isSet(path + ".abilities") || sameGear(y, built, path);
                if (!y.isSet(path + ".description") && fits) y.set(path + ".description", built.getString(path + ".description"));
                if (fits) y.set(path + ".lore", null); // had the same text
            }
        });
        file.upgrade(4, y -> { // the mottos are gone, and descriptions are italic
            List<String> lore = new ArrayList<>(y.getStringList("menu.lore"));
            for (int i = lore.size() - 1; i >= 0; i--) {
                if (lore.get(i).equals("&7%description%")) lore.set(i, "&7&o%description%");
                if (!lore.get(i).contains("%motto%")) continue;
                lore.remove(i);
                if (i < lore.size() && lore.get(i).isEmpty()) lore.remove(i);
            }
            if (!lore.isEmpty()) y.set("menu.lore", lore);
            if (y.getInt("menu.line-length") == 46) y.set("menu.line-length", 40);
            ConfigurationSection all = y.getConfigurationSection("kits");
            if (all != null) for (String id : all.getKeys(false)) y.set("kits." + id + ".motto", null);
        });
        load();
    }

    private static boolean sameGear(ConfigurationSection a, ConfigurationSection b, String path) {
        for (String key : new String[]{"armor.helmet", "armor.chestplate", "armor.leggings", "armor.boots", "items", "effects"}) {
            if (!String.valueOf(a.get(path + "." + key, "")).equals(String.valueOf(b.get(path + "." + key, "")))) return false;
        }
        return true;
    }

    public void load() {
        file.reload();
        builtIn = file.get().getDefaults();
        // built-in kits must not come back after they are deleted from the file
        file.get().setDefaults(new org.bukkit.configuration.file.YamlConfiguration());
        kits.clear();
        ConfigurationSection root = file.get().getConfigurationSection("kits");
        if (root == null) return;
        for (String id : root.getKeys(false)) {
            ConfigurationSection c = root.getConfigurationSection(id);
            if (c == null) continue;
            try {
                Kit kit = new Kit(id.toLowerCase());
                kit.name = c.getString("name", id);
                kit.permission = c.getString("permission", "");
                kit.description = c.getString("description", "");
                if (kit.description.isEmpty()) kit.description = String.join(" ", c.getStringList("lore")); // from before there was one
                kit.helmet = Items.parse(c.getString("armor.helmet"));
                kit.chestplate = Items.parse(c.getString("armor.chestplate"));
                kit.leggings = Items.parse(c.getString("armor.leggings"));
                kit.boots = Items.parse(c.getString("armor.boots"));
                kit.items = new ArrayList<>();
                for (String line : c.getStringList("items")) {
                    ItemStack item = Items.parse(line);
                    if (item != null) kit.items.add(item);
                }
                if (kit.description.isEmpty() && c.getConfigurationSection("abilities") != null) { // also from before
                    List<String> texts = new ArrayList<>();
                    for (String key : c.getConfigurationSection("abilities").getKeys(false)) {
                        String text = c.getString("abilities." + key + ".text", "");
                        if (!text.isEmpty()) texts.add(text + ".");
                    }
                    kit.description = String.join(" ", texts);
                }
                kit.effects = new ArrayList<>();
                for (String line : c.getStringList("effects")) {
                    String[] p = line.trim().split("\\s+");
                    PotionEffectType type = PotionEffectType.getByName(p[0].toUpperCase());
                    if (type == null) throw new IllegalArgumentException("unknown effect '" + p[0] + "'");
                    kit.effects.add(new PotionEffect(type, Integer.MAX_VALUE, p.length > 1 ? Integer.parseInt(p[1]) - 1 : 0, true));
                }
                kit.price = Math.max(0, c.getLong("price", 0));
                kit.rarity = c.getString("rarity", "");
                kit.abilities = new ArrayList<>();
                ConfigurationSection list = c.getConfigurationSection("abilities");
                if (list != null) for (String key : list.getKeys(false)) kit.abilities.add(ability(key, list.getConfigurationSection(key)));
                kit.fillSoup = c.getBoolean("fill-soup", true);
                kit.icon = Items.parse(c.getString("icon", "DIAMOND_SWORD"));
                if (kit.icon == null) kit.icon = new ItemStack(Material.DIAMOND_SWORD);
                org.bukkit.inventory.meta.ItemMeta meta = kit.icon.getItemMeta();
                meta.setDisplayName(CC.t(color(kit) + kit.name));
                kit.icon.setItemMeta(meta);
                kits.put(kit.id, kit);
            } catch (RuntimeException e) {
                plugin.getLogger().warning("kits.yml: kit '" + id + "' was skipped: " + e.getMessage());
            }
        }
    }

    private static Ability ability(String id, ConfigurationSection c) {
        Ability.Type type = Ability.Type.of(id);
        if (c == null) throw new IllegalArgumentException("ability '" + id + "' has no settings");
        String name = c.getString("name", id);
        ItemStack item = Items.parse(c.getString("item"));
        if (item != null && !type.isPassive()) {
            org.bukkit.inventory.meta.ItemMeta meta = item.getItemMeta();
            meta.setDisplayName(CC.t(name));
            item.setItemMeta(meta);
        }
        return new Ability(type, name, item, c.getLong("cooldown", 0), c);
    }

    /** The colour of the kit's rarity. */
    private String color(Kit kit) {
        return kit.rarity.isEmpty() ? "&b" : file.get().getString("rarities." + kit.rarity, "&b");
    }

    /** The text under the name in the Kit Selector, as written under "menu:" in kits.yml. */
    private List<String> lore(Kit kit, String state) {
        List<String> effects = new ArrayList<>();
        for (PotionEffect e : kit.effects) effects.add(effectName(e.getType()) + " " + roman(e.getAmplifier() + 1));
        Map<String, String> values = new LinkedHashMap<>();
        values.put("%status%", menuText("status." + state));
        values.put("%click%", menuText("click." + state));
        values.put("%description%", kit.description);
        values.put("%effects%", String.join(", ", effects));
        values.put("%name%", kit.name);
        values.put("%rarity%", kit.rarity.isEmpty() ? "" : color(kit) + kit.rarity);
        values.put("%price%", CC.number(kit.price)); // last, because %click% has it too

        List<String> template = file.get().isSet("menu.lore") ? file.get().getStringList("menu.lore") : builtIn.getStringList("menu.lore");
        int width = Math.max(10, file.get().getInt("menu.line-length", builtIn.getInt("menu.line-length")));
        List<String> out = new ArrayList<>();
        for (String line : template) {
            boolean empty = false;
            boolean description = line.contains("%description%");
            for (Map.Entry<String, String> e : values.entrySet()) {
                if (!line.contains(e.getKey())) continue;
                empty |= e.getValue().isEmpty();
                line = line.replace(e.getKey(), e.getValue());
            }
            if (empty) { // together with the blank line above it
                if (!out.isEmpty() && out.get(out.size() - 1).isEmpty()) out.remove(out.size() - 1);
                continue;
            }
            if (line.isEmpty() && !out.isEmpty() && out.get(out.size() - 1).isEmpty()) continue; // what was between them is left out
            if (description) wrap(CC.t(line), width, out);
            else out.add(CC.t(line));
        }
        return out;
    }

    /** Continues in the same colour on the next line. */
    private static void wrap(String text, int width, List<String> out) {
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            if (line.length() > 0 && CC.strip(line + " " + word).length() > width) {
                out.add(line.toString());
                line = new StringBuilder(ChatColor.getLastColors(line.toString())).append(word);
            } else {
                line.append(line.length() == 0 ? "" : " ").append(word);
            }
        }
        out.add(line.toString());
    }

    private String menuText(String key) {
        return file.get().getString("menu." + key, builtIn.getString("menu." + key, ""));
    }

    private static String roman(int level) {
        String[] numerals = {"I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
        return level >= 1 && level <= numerals.length ? numerals[level - 1] : String.valueOf(level);
    }

    public static String effectName(PotionEffectType type) {
        switch (type.getName()) {
            case "INCREASE_DAMAGE": return "Strength";
            case "DAMAGE_RESISTANCE": return "Resistance";
            case "SLOW": return "Slowness";
            case "JUMP": return "Jump Boost";
            default:
                StringBuilder sb = new StringBuilder();
                for (String w : type.getName().toLowerCase().split("_")) {
                    sb.append(sb.length() == 0 ? "" : " ").append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
                }
                return sb.toString();
        }
    }

    public Collection<Kit> all() {
        return kits.values();
    }

    public Kit get(String id) {
        return id == null ? null : kits.get(id.toLowerCase());
    }

    public boolean canUse(Player player, Kit kit) {
        return hasPermission(player, kit) && isOwned(player, kit);
    }

    private static boolean hasPermission(Player player, Kit kit) {
        return kit.permission.isEmpty() || player.hasPermission(kit.permission);
    }

    private boolean isOwned(Player player, Kit kit) {
        return kit.price <= 0 || plugin.data().get(player).ownedKits.contains(kit.id);
    }

    /** The selected kit, else the default from kits.yml, else the first one they may use. */
    public Kit selected(Player player) {
        Kit kit = get(plugin.data().get(player).kit);
        if (kit != null && canUse(player, kit)) return kit;
        kit = get(file.get().getString("default-kit", ""));
        if (kit != null && canUse(player, kit)) return kit;
        for (Kit k : kits.values()) if (canUse(player, k)) return k;
        return null;
    }

    public void select(Player player, Kit kit) {
        if (!canUse(player, kit)) {
            plugin.send(player, "No-Permission");
            return;
        }
        PlayerData data = plugin.data().get(player);
        Kit current = selected(player);
        if (current != kit && current != null) data.previousKit = current.id;
        data.kit = kit.id;
        plugin.send(player, "Kit-Selected", "%kit%", kit.name);
    }

    public void selectPrevious(Player player) {
        Kit previous = get(plugin.data().get(player).previousKit);
        if (previous == null) plugin.send(player, "No-Previous-Kit");
        else select(player, previous);
    }

    /** Replaces the inventory with the selected kit. */
    public void equip(Player player) {
        Kit kit = selected(player);
        PlayerInventory inv = player.getInventory();
        inv.clear();
        inv.setArmorContents(new ItemStack[4]);
        for (PotionEffect e : new java.util.ArrayList<>(player.getActivePotionEffects())) player.removePotionEffect(e.getType());
        if (kit == null) {
            player.updateInventory();
            return;
        }
        inv.setHelmet(copy(kit.helmet));
        inv.setChestplate(copy(kit.chestplate));
        inv.setLeggings(copy(kit.leggings));
        inv.setBoots(copy(kit.boots));
        ItemStack[] items = contents(kit);
        for (int i = 0; i < 36; i++) inv.setItem(i, items[i]);
        plugin.abilities().setKit(player, kit);
        for (PotionEffect e : kit.effects) player.addPotionEffect(e, true);
        plugin.perks().onEquip(player);
        inv.setHeldItemSlot(0);
        player.updateInventory();
        plugin.send(player, "Kit-Equipped", "%kit%", kit.name);
    }

    /** What goes into the 36 slots: the first item, the ability items, everything else, then soup. */
    private static ItemStack[] contents(Kit kit) {
        List<ItemStack> items = new ArrayList<>(kit.items);
        int at = Math.min(1, items.size());
        for (Ability a : kit.abilities) if (a.item != null && !a.type.isPassive()) items.add(at++, a.item);
        ItemStack[] out = new ItemStack[36];
        for (int i = 0; i < 36; i++) {
            if (i < items.size()) out[i] = items.get(i).clone();
            else if (kit.fillSoup) out[i] = new ItemStack(Material.MUSHROOM_SOUP);
        }
        return out;
    }

    private static ItemStack copy(ItemStack item) {
        return item == null ? null : item.clone();
    }

    public void openMenu(Player player) {
        int rows = Math.max(1, Math.min(6, (kits.size() + 8) / 9));
        Menu menu = new Menu(plugin.config().getString("spawn-items.kit-selector.menu-title", "&8Kit Selector"), rows * 9);
        Kit selected = selected(player);
        int slot = 0;
        for (Kit kit : kits.values()) {
            if (slot >= rows * 9) break;
            boolean allowed = hasPermission(player, kit);
            boolean owned = isOwned(player, kit);
            ItemStack icon = kit.icon.clone();
            org.bukkit.inventory.meta.ItemMeta meta = icon.getItemMeta();
            meta.setLore(kit.lore.computeIfAbsent(!allowed ? "no-permission" : !owned ? "not-bought" : kit == selected ? "selected" : "unlocked",
                    state -> lore(kit, state)));
            icon.setItemMeta(meta);
            if (kit == selected) Items.glow(icon);
            Items.onlyLore(icon);
            menu.set(slot++, icon, e -> {
                if (e.isRightClick()) {
                    openPreview(player, kit);
                } else if (allowed && !owned) {
                    openPurchase(player, kit);
                } else {
                    select(player, kit);
                    if (allowed) player.closeInventory();
                }
            });
        }
        menu.open(player);
    }

    /** The kit as it will look in the inventory: hotbar at the bottom, armor under it. */
    private void openPreview(Player player, Kit kit) {
        Menu menu = new Menu("&8Preview: " + kit.name, 54);
        ItemStack[] items = contents(kit);
        for (int i = 0; i < 36; i++) if (items[i] != null) menu.set(i < 9 ? i + 27 : i - 9, items[i], null);
        ItemStack[] armor = {kit.helmet, kit.chestplate, kit.leggings, kit.boots};
        for (int i = 0; i < 4; i++) if (armor[i] != null) menu.set(45 + i, armor[i].clone(), null);
        menu.set(53, Items.of(Material.ARROW, 0, "&eBack", null), e -> openMenu(player));
        menu.open(player);
    }

    private void openPurchase(Player player, Kit kit) {
        PlayerData data = plugin.data().get(player);
        Menu menu = new Menu("&8Buy " + kit.name + "?", 9);
        menu.set(1, Items.of(Material.WOOL, 5, "&aConfirm Purchase", Arrays.asList("",
                "&eCredits Required: &f" + CC.number(kit.price), "&eYour Credits: &f" + CC.number(data.credits))), e -> {
            if (get(kit.id) != kit || isOwned(player, kit)) {
                openMenu(player); // changed in the meantime
            } else if (data.credits < kit.price) {
                plugin.send(player, "Not-Enough-Credits");
            } else {
                data.credits -= kit.price;
                data.ownedKits.add(kit.id);
                plugin.send(player, "Kit-Bought", "%kit%", kit.name, "%price%", CC.number(kit.price));
                select(player, kit);
                player.closeInventory();
            }
        });
        menu.set(7, Items.of(Material.WOOL, 14, "&cCancel", null), e -> openMenu(player));
        menu.open(player);
    }

    // ------------------------------------------------------------------ /soup kit

    /** Saves what the player is carrying as a kit. */
    public void create(Player player, String id) {
        PlayerInventory inv = player.getInventory();
        String path = "kits." + id.toLowerCase();
        List<String> items = new ArrayList<>();
        ItemStack first = null;
        for (int i = 0; i < 36; i++) {
            ItemStack item = inv.getItem(i);
            if (Items.isEmpty(item) || item.getType() == Material.MUSHROOM_SOUP) continue;
            if (first == null) first = item;
            if (isAbilityItem(get(id), item)) continue;
            items.add(Items.format(item));
        }
        ConfigurationSection c = file.get().getConfigurationSection(path);
        if (c == null) {
            c = file.get().createSection(path);
            c.set("name", id);
            c.set("icon", first == null ? "MUSHROOM_SOUP" : first.getType().name());
            c.set("description", "");
            c.set("permission", "");
        }
        c.set("armor.helmet", armor(inv.getHelmet()));
        c.set("armor.chestplate", armor(inv.getChestplate()));
        c.set("armor.leggings", armor(inv.getLeggings()));
        c.set("armor.boots", armor(inv.getBoots()));
        c.set("items", items);
        List<String> effects = new ArrayList<>();
        for (PotionEffect e : player.getActivePotionEffects()) effects.add(e.getType().getName() + " " + (e.getAmplifier() + 1));
        c.set("effects", effects);
        c.set("fill-soup", true);
        file.save();
        load();
    }

    /** Those stay under "abilities:" and must not be saved as a normal item too. */
    private static boolean isAbilityItem(Kit kit, ItemStack item) {
        if (kit != null) for (Ability a : kit.abilities) if (a.item != null && !a.type.isPassive() && a.item.isSimilar(item)) return true;
        return false;
    }

    private static String armor(ItemStack item) {
        return Items.isEmpty(item) ? "" : Items.format(item);
    }

    public boolean delete(String id) {
        if (get(id) == null) return false;
        ConfigurationSection root = file.get().getConfigurationSection("kits");
        for (String key : root.getKeys(false)) if (key.equalsIgnoreCase(id)) root.set(key, null);
        file.save();
        load();
        return true;
    }
}
