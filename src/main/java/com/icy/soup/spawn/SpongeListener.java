package com.icy.soup.spawn;

import com.icy.soup.Soup;
import com.icy.soup.hook.BoltHook;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Sponges in Spawn and Warzone claims throw whoever steps on them straight up, and the landing doesn't hurt. */
public final class SpongeListener implements Listener {

    private final Soup plugin;
    /** Players in the air because of a sponge -> when it threw them. */
    private final Map<UUID, Long> launched = new HashMap<>();

    public SpongeListener(Soup plugin) {
        this.plugin = plugin;
    }

    private boolean isOn() {
        return plugin.config().getBoolean("sponge.enabled", true);
    }

    /** Also finds it through a carpet or a pressure plate. */
    private boolean isOnSponge(Location feet) {
        return isSponge(feet) && plugin.claims().at(feet) != null;
    }

    private static boolean isSponge(Location feet) {
        return feet.getWorld().getBlockAt(feet.getBlockX(), Location.locToBlock(feet.getY() - 0.2), feet.getBlockZ()).getType() == Material.SPONGE;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (event instanceof PlayerTeleportEvent || !isOn()) return;
        Location from = event.getFrom();
        Location to = event.getTo();
        if (from.getX() == to.getX() && from.getY() == to.getY() && from.getZ() == to.getZ()) return; // only looking around
        Player player = event.getPlayer();
        Long since = launched.get(player.getUniqueId());
        long now = System.currentTimeMillis();
        if (!isOnSponge(to)) {
            // back on the ground; not right away, because with a high ping they are still about to take off
            if (since != null && now - since > 1000 && player.isOnGround()) launched.remove(player.getUniqueId());
            return;
        }
        if ((since != null && now - since < 300) || player.isFlying() || player.isInsideVehicle() || BoltHook.isFrozen(player)) return;
        launched.put(player.getUniqueId(), now);
        player.setFallDistance(0f);
        // Minecraft doesn't send more than 3.9
        player.setVelocity(new Vector(0, Math.max(0, Math.min(3.9, plugin.config().getDouble("sponge.power", 1.5))), 0));
        try {
            player.getWorld().playSound(to, Sound.valueOf("SLIME_WALK"), 1f, 1.2f);
        } catch (IllegalArgumentException ignored) {
            // named differently on newer versions
        }
    }

    /** Before the other fall listeners, so that a Stomper can't use it to stomp. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onFall(EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.FALL || !(event.getEntity() instanceof Player) || !isOn()) return;
        Player player = (Player) event.getEntity();
        if (launched.containsKey(player.getUniqueId()) || isOnSponge(player.getLocation())) event.setCancelled(true);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        launched.remove(event.getEntity().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        launched.remove(event.getPlayer().getUniqueId());
    }
}
