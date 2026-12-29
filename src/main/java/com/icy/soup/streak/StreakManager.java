package com.icy.soup.streak;

import com.icy.soup.Soup;
import com.icy.soup.ability.AbilityManager;
import com.icy.soup.data.PlayerData;
import com.icy.soup.menu.Menu;
import com.icy.soup.util.CC;
import com.icy.soup.util.ConfigFile;
import com.icy.soup.util.Items;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Effect;
import org.bukkit.FireworkEffect;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Horse;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** killstreaks.yml: the /killstreak menu and its rewards. */
public final class StreakManager implements Listener {

    private static final class Mount {
        final Horse horse;
        final long until;

        Mount(Horse horse, long until) {
            this.horse = horse;
            this.until = until;
        }
    }

    private final Soup plugin;
    private final ConfigFile file;
    private final Map<UUID, Mount> horses = new HashMap<>();
    private final Set<UUID> trails = new HashSet<>();
    private final Set<UUID> celebrating = new HashSet<>();
    private boolean nuking;

    public StreakManager(Soup plugin) {
        this.plugin = plugin;
        this.file = new ConfigFile(plugin, "killstreaks.yml", true);
        file.upgrade(2, y -> {
            for (String path : new String[]{"rewards.full-repair-1", "rewards.golden-blessing", "rewards.strong-will", "rewards.golden-blessing-2"}) {
                file.copyDefault(path);
            }
            if (y.isSet("rewards.tactical-nuke")) file.copyDefault("rewards.tactical-nuke");
            for (String path : new String[]{"title", "head.lore"}) y.set(path, y.getDefaults().get(path));
            y.set("info", null);
        });
        load();
    }

    public void load() {
        file.reload();
        // a reward that was deleted from the file must not come back from the built-in one
        file.get().setDefaults(new org.bukkit.configuration.file.YamlConfiguration());
    }

    public void start() {
        Bukkit.getScheduler().runTaskTimer(plugin, this::tickHorses, 20L, 20L);
        Bukkit.getScheduler().runTaskTimer(plugin, this::tickTrails, 3L, 3L);
    }

    public void stop() {
        for (Mount m : horses.values()) m.horse.remove();
        horses.clear();
    }

    /** True while the nuke goes off: nothing saves anyone from it. */
    public boolean isNuking() {
        return nuking;
    }

    // ------------------------------------------------------------------ menu

    public void open(Player player) {
        PlayerData data = plugin.data().get(player);
        Menu menu = new Menu(file.get().getString("title", "&8Killstreak Rewards"), 36);
        ItemStack pane = Items.of(Material.STAINED_GLASS_PANE, 7, " ", null);
        for (int i = 0; i < 36; i++) menu.set(i, pane, null);
        menu.set(4, Items.head(player.getName(), fill(file.get().getString("head.name", "&9%player_name%"), player, data, 0),
                fill(file.get().getStringList("head.lore"), player, data, 0)), null);
        List<ConfigurationSection> rewards = rewards();
        for (int i = 0; i < Math.min(rewards.size(), 14); i++) {
            ConfigurationSection c = rewards.get(i);
            int kills = c.getInt("kills");
            ItemStack icon = icon(c, player, data, kills);
            if (data.killstreak >= kills) Items.glow(icon);
            Items.onlyLore(icon);
            menu.set(i < 7 ? row(10, i, rewards.size()) : row(19, i - 7, rewards.size() - 7), icon, null);
        }
        menu.open(player);
    }

    /** Slot of one of the icons in a row of 7 between the panes, which stay in the middle; an even number leaves the centre free. */
    private static int row(int first, int index, int count) {
        if (count >= 7) return first + index;
        int slot = first + 3 - count / 2 + index;
        return count % 2 == 0 && index >= count / 2 ? slot + 1 : slot;
    }

    /** Lowest killstreak first. */
    private List<ConfigurationSection> rewards() {
        List<ConfigurationSection> out = new ArrayList<>();
        ConfigurationSection root = file.get().getConfigurationSection("rewards");
        if (root != null) for (String id : root.getKeys(false)) {
            ConfigurationSection c = root.getConfigurationSection(id);
            if (c != null && c.getInt("kills") > 0) out.add(c);
        }
        out.sort(java.util.Comparator.comparingInt(c -> c.getInt("kills")));
        return out;
    }

    private static ItemStack icon(ConfigurationSection c, Player player, PlayerData data, int kills) {
        ItemStack item = null;
        try {
            item = Items.parse(c.getString("icon", "PAPER"));
        } catch (IllegalArgumentException ignored) {
            // a typo: still show the text
        }
        return Items.of(item == null ? Material.PAPER : item.getType(), item == null ? 0 : item.getDurability(),
                fill(c.getString("name", c.getName()), player, data, kills), fill(c.getStringList("lore"), player, data, kills));
    }

    private static List<String> fill(List<String> lines, Player player, PlayerData data, int kills) {
        List<String> out = new ArrayList<>();
        for (String line : lines) out.add(fill(line, player, data, kills));
        return out;
    }

    private static String fill(String s, Player player, PlayerData data, int kills) {
        return s.replace("%killstreak%", CC.number(data.killstreak)).replace("%best_killstreak%", CC.number(data.bestStreak))
                .replace("%player_name%", player.getName()).replace("%kills%", CC.number(kills));
    }

    // ------------------------------------------------------------------ rewards

    /** A tick later, so that nothing here can get in the way of the kill itself. */
    public void onKill(Player killer, int streak) {
        for (ConfigurationSection c : rewards()) {
            if (c.getInt("kills") != streak) continue;
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!killer.isOnline() || !plugin.abilities().isFighting(killer)) return;
                try {
                    give(killer, c);
                } catch (IllegalArgumentException e) {
                    plugin.getLogger().warning("killstreaks.yml: '" + c.getName() + "' could not be given: " + e.getMessage());
                    return;
                }
                plugin.send(killer, "Killstreak-Reward", "%killstreak%", CC.number(streak), "%reward%", c.getString("name", c.getName()));
                sound(killer.getLocation(), "LEVEL_UP", 1.2f);
            });
        }
    }

    private void give(Player player, ConfigurationSection c) {
        String type = c.getString("type", "").toLowerCase();
        int ticks = c.getInt("seconds", 120) * 20;
        switch (type) {
            case "repair":
                for (ItemStack item : player.getInventory().getArmorContents()) repair(item);
                for (ItemStack item : player.getInventory().getContents()) repair(item);
                player.updateInventory();
                break;
            case "item":
                ItemStack item = Items.parse(c.getString("item"));
                if (item != null) add(player, item);
                break;
            case "effect":
                String[] p = c.getString("effect", "").trim().split("\\s+");
                PotionEffectType effect = PotionEffectType.getByName(p[0].toUpperCase());
                if (effect == null) throw new IllegalArgumentException("unknown effect '" + p[0] + "'");
                plugin.abilities().effect(player, effect, ticks, p.length > 1 ? Integer.parseInt(p[1]) - 1 : 0);
                break;
            case "guard":
                plugin.abilities().summonGuard(player, c.getString("name", "&9Security Guard"), Math.max(1, c.getDouble("health", 40)), ticks);
                break;
            case "horse":
                ride(player, ticks);
                break;
            case "nuke":
                nuke(player, c.getDouble("radius", 25), Math.max(0, c.getInt("delay", 3)));
                break;
            case "celebration":
                celebrate(player, c.getLong("credits", 1000), Math.max(1, c.getInt("seconds", 5)));
                break;
            default:
                throw new IllegalArgumentException("unknown type '" + type + "'");
        }
    }

    private static void repair(ItemStack item) {
        if (!Items.isEmpty(item) && item.getType().getMaxDurability() > 0) item.setDurability((short) 0);
    }

    /** The inventory is usually full of soup: takes a free slot, else a bowl's, else the last soup's. */
    private static void add(Player player, ItemStack item) {
        int slot = player.getInventory().firstEmpty();
        for (int i = 0; i < 36 && slot < 0; i++) if (player.getInventory().getItem(i).getType() == Material.BOWL) slot = i;
        for (int i = 35; i >= 0 && slot < 0; i--) if (player.getInventory().getItem(i).getType() == Material.MUSHROOM_SOUP) slot = i;
        if (slot >= 0) player.getInventory().setItem(slot, item);
        player.updateInventory();
    }

    // ------------------------------------------------------------------ horse

    private void ride(Player player, int ticks) {
        Mount old = horses.remove(player.getUniqueId());
        if (old != null) old.horse.remove();
        Horse horse = player.getWorld().spawn(player.getLocation(), Horse.class);
        horse.setMetadata(AbilityManager.OWNER, new FixedMetadataValue(plugin, player.getUniqueId()));
        horse.setAdult();
        horse.setTamed(true);
        horse.setOwner(player);
        horse.setJumpStrength(0.8);
        horse.getInventory().setSaddle(new ItemStack(Material.SADDLE));
        horses.put(player.getUniqueId(), new Mount(horse, System.currentTimeMillis() + ticks * 50L));
        horse.setPassenger(player);
    }

    private void tickHorses() {
        horses.entrySet().removeIf(e -> {
            Player owner = Bukkit.getPlayer(e.getKey());
            Mount m = e.getValue();
            if (owner != null && plugin.abilities().isFighting(owner) && !m.horse.isDead() && System.currentTimeMillis() < m.until) return false;
            m.horse.remove();
            return true;
        });
    }

    private boolean isReward(Entity e) {
        if (!(e instanceof Horse)) return false;
        for (Mount m : horses.values()) if (m.horse.equals(e)) return true;
        return false;
    }

    /** Only its owner rides it ... */
    @EventHandler(ignoreCancelled = true)
    public void onMount(VehicleEnterEvent event) {
        if (!isReward(event.getVehicle())) return;
        Mount own = horses.get(event.getEntered().getUniqueId());
        if (own == null || !own.horse.equals(event.getVehicle())) event.setCancelled(true);
    }

    /** ... and nobody takes the saddle. */
    @EventHandler(ignoreCancelled = true)
    public void onHorseInventory(InventoryOpenEvent event) {
        if (event.getInventory().getHolder() instanceof Horse && isReward((Horse) event.getInventory().getHolder())) event.setCancelled(true);
    }

    @EventHandler
    public void onHorseDeath(EntityDeathEvent event) {
        if (!isReward(event.getEntity())) return;
        event.getDrops().clear();
        event.setDroppedExp(0);
    }

    @EventHandler
    public void onUnload(ChunkUnloadEvent event) {
        if (horses.isEmpty()) return;
        for (Entity e : event.getChunk().getEntities()) if (isReward(e)) e.remove();
    }

    // ------------------------------------------------------------------ nuke

    private void nuke(Player player, double radius, int delay) {
        trails.add(player.getUniqueId());
        for (Player p : plugin.abilities().enemies(player, player.getLocation(), radius)) {
            plugin.send(p, "Nuke-Warning", "%player%", player.getName(), "%time%", delay + "s");
        }
        for (int i = 0; i < delay; i++) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline()) sound(player.getLocation(), "NOTE_PLING", 2f);
            }, i * 20L);
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline() || !plugin.abilities().isFighting(player)) return; // died or left in time
            Location at = player.getLocation();
            at.getWorld().createExplosion(at.getX(), at.getY(), at.getZ(), 0f, false, false); // only for show
            nuking = true;
            try {
                for (Player p : plugin.abilities().enemies(player, at, radius)) {
                    p.setNoDamageTicks(0);
                    plugin.abilities().hurt(p, 10_000, player);
                }
            } finally {
                nuking = false;
            }
        }, delay * 20L);
    }

    private void tickTrails() {
        trails.removeIf(uuid -> {
            Player player = Bukkit.getPlayer(uuid);
            if (player == null || !plugin.abilities().isFighting(player)) return true;
            Effect effect;
            try {
                effect = Effect.valueOf("LAVA_POP");
            } catch (IllegalArgumentException e) {
                effect = Effect.MOBSPAWNER_FLAMES;
            }
            player.getWorld().playEffect(player.getLocation(), effect, 0);
            return false;
        });
    }

    // ------------------------------------------------------------------ celebration

    private void celebrate(Player player, long credits, int seconds) {
        plugin.data().get(player).credits += credits;
        plugin.data().save(player);
        plugin.broadcast("Killstreak-Celebration", "%player%", player.getName(), "%credits%", CC.number(credits));
        UUID uuid = player.getUniqueId();
        celebrating.add(uuid);
        player.leaveVehicle();
        for (int i = 0; i < seconds * 20; i += 10) {
            int step = i / 10;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!player.isOnline() || !celebrating.contains(uuid)) return;
                double turn = Math.PI * step / 2;
                player.setVelocity(new Vector(Math.cos(turn) * 0.35, step == 0 ? 1.1 : 0.55, Math.sin(turn) * 0.35));
                firework(player.getLocation(), step);
            }, i);
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!celebrating.remove(uuid) || !player.isOnline() || player.isDead()) return;
            player.setFallDistance(0f);
            plugin.combat().untag(player);
            plugin.spawn().teleport(player);
        }, seconds * 20L);
    }

    private static void firework(Location at, int step) {
        Color[] colors = {Color.AQUA, Color.FUCHSIA, Color.YELLOW, Color.LIME};
        Firework firework = at.getWorld().spawn(at, Firework.class);
        FireworkMeta meta = firework.getFireworkMeta();
        meta.addEffect(FireworkEffect.builder().withColor(colors[step % colors.length]).with(FireworkEffect.Type.BALL_LARGE).build());
        firework.setFireworkMeta(meta);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (celebrating.contains(event.getEntity().getUniqueId()) && event.getCause() != EntityDamageEvent.DamageCause.VOID) event.setCancelled(true);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        forget(event.getEntity());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        forget(event.getPlayer());
    }

    private void forget(Player player) {
        celebrating.remove(player.getUniqueId());
        trails.remove(player.getUniqueId());
        Mount m = horses.remove(player.getUniqueId());
        if (m != null) m.horse.remove();
    }

    private static void sound(Location at, String name, float pitch) {
        try {
            at.getWorld().playSound(at, Sound.valueOf(name), 1f, pitch);
        } catch (IllegalArgumentException ignored) {
            // named differently on newer versions
        }
    }
}
