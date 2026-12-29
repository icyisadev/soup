package com.icy.soup.bounty;

import com.icy.soup.Soup;
import com.icy.soup.board.Nms;
import com.icy.soup.util.CC;
import com.icy.soup.util.ClientVersion;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;

/**
 * "Bounty: 500" above the nametag. 1.8 nametags have no line above the name, so this is the name of an invisible
 * marker armor stand that only exists on the clients of those who look. Markers have no hitbox: they can't block a hit.
 */
public final class BountyTags implements Listener {

    /** Apart from the ids of the profile panel, and far above the server's. */
    private static final AtomicInteger ENTITY_IDS = new AtomicInteger(1_700_000_000);
    private static final int ARMOR_STAND = 30;
    private static final double RANGE = 48;
    /** Where a player's own name is drawn, minus the 0.5 that a marker's name floats above it. */
    private static final double NAME = 1.8;
    /** One line of nametag text. */
    private static final double LINE = 0.276;
    /** The hearts under the name are only drawn this close, and push the name up by a line. */
    private static final double HEARTS_RANGE = 10;

    private static final class Shown {
        final int id = ENTITY_IDS.incrementAndGet();
        String text;
        int x;
        int y;
        int z;
    }

    private static final class Target {
        final Player player;
        final Location at;
        final String text;

        Target(Player player, String text) {
            this.player = player;
            this.at = player.getLocation();
            this.text = text;
        }
    }

    private final Soup plugin;
    /** viewer -> player with a bounty -> what the viewer's client has */
    private final Map<UUID, Map<UUID, Shown>> shown = new HashMap<>();
    private final Map<UUID, Boolean> canSeeTags = new HashMap<>();

    private Constructor<?> spawn;
    private Constructor<?> watcher;
    private Method watch;
    private Constructor<?> metadata;
    private Constructor<?> teleport;
    private Constructor<?> destroy;
    private boolean works;

    public BountyTags(Soup plugin) {
        this.plugin = plugin;
    }

    public void start() {
        try {
            Class<?> watcherType = Nms.type("DataWatcher");
            watcher = watcherType.getConstructor(Nms.type("Entity"));
            watch = watcherType.getMethod("a", int.class, Object.class);
            spawn = Nms.type("PacketPlayOutSpawnEntityLiving").getConstructor();
            metadata = Nms.type("PacketPlayOutEntityMetadata").getConstructor(int.class, watcherType, boolean.class);
            teleport = Nms.type("PacketPlayOutEntityTeleport").getConstructor(int.class, int.class, int.class, int.class,
                    byte.class, byte.class, boolean.class);
            destroy = Nms.type("PacketPlayOutEntityDestroy").getConstructor(int[].class);
            works = true;
        } catch (ReflectiveOperationException | LinkageError e) {
            plugin.getLogger().warning("Bounties above nametags need a 1.8 server (" + e + ")");
            return;
        }
        // as often as the server tells clients where other players are, so that it stays right above them
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 2L, 2L);
    }

    public void stop() {
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            Map<UUID, Shown> has = shown.remove(viewer.getUniqueId());
            if (has != null) for (Shown s : has.values()) send(viewer, s, null, null);
        }
        shown.clear();
    }

    private void tick() {
        if (!works) return;
        List<Target> targets = targets();
        if (targets.isEmpty() && shown.isEmpty()) return;
        boolean hearts = plugin.boards().showsHearts();
        double extra = plugin.config().getDouble("bounty.nametag.height", 0);
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            Map<UUID, Shown> has = shown.get(viewer.getUniqueId());
            Location eye = targets.isEmpty() ? null : viewer.getLocation();
            for (Target t : targets) {
                if (t.player == viewer || t.at.getWorld() != eye.getWorld()) continue;
                double distance = t.at.distanceSquared(eye);
                if (distance > RANGE * RANGE || !viewer.canSee(t.player) || !canSeeTags(viewer)) continue;
                if (has == null) shown.put(viewer.getUniqueId(), has = new HashMap<>());
                int lines = hearts && distance < HEARTS_RANGE * HEARTS_RANGE ? 2 : 1;
                show(viewer, has.computeIfAbsent(t.player.getUniqueId(), u -> new Shown()), t, t.at.getY() + NAME + lines * LINE + extra);
            }
            if (has == null) continue;
            for (Iterator<Map.Entry<UUID, Shown>> it = has.entrySet().iterator(); it.hasNext(); ) {
                Map.Entry<UUID, Shown> e = it.next();
                if (isWanted(viewer, e.getKey(), targets)) continue;
                send(viewer, e.getValue(), null, null);
                it.remove();
            }
            if (has.isEmpty()) shown.remove(viewer.getUniqueId());
        }
    }

    private List<Target> targets() {
        List<Target> out = new ArrayList<>();
        if (!plugin.config().getBoolean("bounty.nametag.enabled", true) || plugin.bounties().isEmpty()) return out;
        String format = plugin.config().getString("bounty.nametag.text", "&fBounty: &e%amount%");
        for (Player p : Bukkit.getOnlinePlayers()) {
            long amount = plugin.bounties().get(p.getUniqueId());
            if (amount <= 0 || p.getHealth() <= 0 || isInvisible(p) || p.getGameMode().name().equals("SPECTATOR")) continue;
            out.add(new Target(p, CC.t(format.replace("%amount%", CC.number(amount)).replace("%player_name%", p.getName()))));
        }
        return out;
    }

    private static boolean isInvisible(Player p) {
        for (PotionEffect e : p.getActivePotionEffects()) if (e.getType().equals(PotionEffectType.INVISIBILITY)) return true;
        return false;
    }

    private static boolean isWanted(Player viewer, UUID target, List<Target> targets) {
        for (Target t : targets) {
            if (!t.player.getUniqueId().equals(target)) continue;
            return t.at.getWorld() == viewer.getWorld() && viewer.canSee(t.player) && t.at.distanceSquared(viewer.getLocation()) <= RANGE * RANGE;
        }
        return false;
    }

    /** 1.7 has no armor stands; ViaRewind turns them into something it does have. */
    private boolean canSeeTags(Player viewer) {
        return canSeeTags.computeIfAbsent(viewer.getUniqueId(),
                u -> !ClientVersion.isLegacy(viewer) || Bukkit.getPluginManager().isPluginEnabled("ViaRewind"));
    }

    private void show(Player viewer, Shown s, Target t, double height) {
        int x = (int) Math.floor(t.at.getX() * 32);
        int y = (int) Math.floor(height * 32);
        int z = (int) Math.floor(t.at.getZ() * 32);
        boolean isNew = s.text == null;
        boolean moved = x != s.x || y != s.y || z != s.z;
        boolean changed = !t.text.equals(s.text);
        if (!isNew && !moved && !changed) return;
        s.x = x;
        s.y = y;
        s.z = z;
        s.text = t.text;
        send(viewer, s, isNew, changed);
    }

    /** isNew null = take it away. */
    private void send(Player viewer, Shown s, Boolean isNew, Boolean changed) {
        try {
            if (isNew == null) {
                Nms.send(viewer, destroy.newInstance((Object) new int[]{s.id}));
            } else if (isNew) {
                Object p = spawn.newInstance();
                Object[] values = {s.id, ARMOR_STAND, s.x, s.y, s.z, 0, 0, 0, (byte) 0, (byte) 0, (byte) 0, data(s)};
                for (int i = 0; i < values.length; i++) Nms.field(p.getClass(), String.valueOf((char) ('a' + i))).set(p, values[i]);
                Nms.send(viewer, p);
            } else {
                Nms.send(viewer, teleport.newInstance(s.id, s.x, s.y, s.z, (byte) 0, (byte) 0, false));
                if (changed) Nms.send(viewer, metadata.newInstance(s.id, data(s), true));
            }
        } catch (Exception e) {
            if (works) plugin.getLogger().log(Level.WARNING, "Bounties above nametags do not work on this server", e);
            works = false;
        }
    }

    private Object data(Shown s) throws ReflectiveOperationException {
        Object data = watcher.newInstance((Object) null);
        watch.invoke(data, 0, (byte) 0x20); // invisible
        watch.invoke(data, 2, s.text);
        watch.invoke(data, 3, (byte) 1); // name always visible
        watch.invoke(data, 10, (byte) 0x10); // marker
        return data;
    }

    /** These clear every entity on the client. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        shown.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorld(PlayerChangedWorldEvent event) {
        shown.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        shown.remove(event.getPlayer().getUniqueId());
        canSeeTags.remove(event.getPlayer().getUniqueId());
    }
}
