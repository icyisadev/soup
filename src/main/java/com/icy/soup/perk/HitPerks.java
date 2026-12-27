package com.icy.soup.perk;

import com.icy.soup.Soup;
import com.icy.soup.claim.ClaimListener;
import org.bukkit.Bukkit;
import org.bukkit.Effect;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/** The perks that change a hit: Ninja, Combo, Life Support and Teleport. Registered after the abilities, which go first. */
public final class HitPerks implements Listener {

    private static final Random RANDOM = new Random();

    private static final class Combo {
        final UUID victim;
        final int hits;
        final long at;

        Combo(UUID victim, int hits, long at) {
            this.victim = victim;
            this.hits = hits;
            this.at = at;
        }
    }

    private final Soup plugin;
    private final Map<UUID, Combo> combos = new HashMap<>();
    /** player + perk -> when it can happen again */
    private final Map<String, Long> resting = new HashMap<>();

    public HitPerks(Soup plugin) {
        this.plugin = plugin;
    }

    /** Switched on, rested, and lucky this time. */
    private boolean happens(Player player, String perk, double chance) {
        if (!plugin.perks().has(player, perk) || !plugin.abilities().isFighting(player)) return false;
        String key = player.getUniqueId() + perk;
        long now = System.currentTimeMillis();
        if (resting.getOrDefault(key, 0L) > now || RANDOM.nextDouble() * 100 >= plugin.perks().number(perk, "value", chance)) return false;
        long rest = (long) (plugin.perks().number(perk, "cooldown", 0) * 1000);
        if (rest > 0) resting.put(key, now + rest);
        return true;
    }

    /** Ninja, then Combo. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player) || plugin.streaks().isNuking()) return;
        Player victim = (Player) event.getEntity();
        Player attacker = ClaimListener.source(event.getDamager());
        if (attacker == null || attacker == victim) return;
        if (happens(victim, "ninja", 10)) {
            event.setCancelled(true);
            plugin.combat().hit(victim, attacker); // still a fight
            victim.getWorld().playEffect(victim.getLocation().add(0, 1, 0), Effect.SMOKE, 4);
            sound(victim.getLocation(), "BAT_TAKEOFF", 1.6f);
            return;
        }
        combos.remove(victim.getUniqueId()); // being hit ends their own combo
        if (event.getDamager() != attacker || plugin.abilities().isDealing() || !plugin.perks().has(attacker, "combo")) return;
        long now = System.currentTimeMillis();
        Combo c = combos.get(attacker.getUniqueId());
        int before = c != null && c.victim.equals(victim.getUniqueId()) && now - c.at < 3000 ? c.hits : 0;
        if (before > 0) event.setDamage(event.getDamage() * (1 + before * plugin.perks().number("combo", "value", 10) / 100));
        int max = (int) plugin.perks().number("combo", "max-hits", 3);
        combos.put(attacker.getUniqueId(), new Combo(victim.getUniqueId(), Math.min(max, before + 1), now));
    }

    /** Life Support. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFatal(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player) || event.getCause() == EntityDamageEvent.DamageCause.VOID
                || event.getCause() == EntityDamageEvent.DamageCause.SUICIDE || plugin.streaks().isNuking()) return;
        Player player = (Player) event.getEntity();
        if (event.getFinalDamage() < player.getHealth() || !happens(player, "life-support", 20)) return;
        event.setDamage(0);
        player.setHealth(Math.min(player.getMaxHealth(), Math.max(1, plugin.perks().number("life-support", "health", 10))));
        plugin.abilities().effect(player, PotionEffectType.ABSORPTION, (int) (plugin.perks().number("life-support", "absorption-seconds", 10) * 20), 0);
        plugin.send(player, "Life-Support");
        player.getWorld().playEffect(player.getLocation(), Effect.MOBSPAWNER_FLAMES, 0);
        sound(player.getLocation(), "LEVEL_UP", 0.8f);
    }

    /** Teleport. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHurt(EntityDamageByEntityEvent event) {
        Entity damager = event.getDamager();
        if (!(event.getEntity() instanceof Player) || !(damager instanceof Player) || damager == event.getEntity() || plugin.abilities().isDealing()) return;
        Player player = (Player) event.getEntity();
        Player attacker = (Player) damager;
        if (event.getFinalDamage() >= player.getHealth() || !happens(player, "teleport", 10)) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline() || !attacker.isOnline() || !plugin.abilities().isFighting(player)) return;
            Location to = attacker.getLocation();
            Vector back = to.getDirection().setY(0);
            if (back.lengthSquared() < 0.01) return;
            to.subtract(back.normalize().multiply(1.5));
            if (to.getBlock().getType().isSolid() || to.getBlock().getRelative(0, 1, 0).getType().isSolid() || plugin.claims().isSpawn(to)) return;
            to.setPitch(0f);
            player.setFallDistance(0f);
            player.teleport(to);
            sound(to, "ENDERMAN_TELEPORT", 1f);
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        combos.remove(event.getPlayer().getUniqueId());
        String uuid = event.getPlayer().getUniqueId().toString();
        long now = System.currentTimeMillis();
        resting.entrySet().removeIf(e -> e.getValue() <= now && e.getKey().startsWith(uuid));
    }

    private static void sound(Location at, String name, float pitch) {
        try {
            at.getWorld().playSound(at, Sound.valueOf(name), 1f, pitch);
        } catch (IllegalArgumentException ignored) {
            // named differently on newer versions
        }
    }
}
