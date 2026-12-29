package com.icy.soup.hook;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * Shard's holograms, without registering them in Shard: that way each player can have one of their own, and Shard
 * doesn't save them.
 */
public final class ShardHook {

    private static ClassLoader loader;
    private static Constructor<?> hologram;
    private static Method position;
    private static Method setLines;
    private static Method spawn;
    private static Method despawn;
    private static Method register;
    private static Method unregister;
    private static final Set<String> PLACEHOLDERS = new HashSet<>();

    private ShardHook() {
    }

    /** False without Shard, or when it turned itself off because MongoDB isn't there. */
    public static boolean isReady() {
        Plugin shard = Bukkit.getPluginManager().getPlugin("Shard");
        if (shard == null || !shard.isEnabled()) return false;
        ClassLoader now = shard.getClass().getClassLoader();
        if (now != loader) {
            loader = now;
            hologram = null;
            PLACEHOLDERS.clear();
            try {
                Class<?> at = Class.forName("cc.fyre.shard.entity.Position", true, now);
                Class<?> type = Class.forName("cc.fyre.shard.entity.hologram.Hologram", true, now);
                position = at.getMethod("of", Location.class);
                setLines = type.getMethod("setLines", List.class);
                spawn = type.getMethod("spawnAttached", Player.class);
                despawn = type.getMethod("despawnAttached", Player.class, boolean.class);
                register = Class.forName("cc.fyre.shard.util.Placeholders", true, now).getMethod("register", String.class, Function.class);
                unregister = register.getDeclaringClass().getMethod("unregister", String.class);
                hologram = type.getConstructor(UUID.class, String.class, at);
            } catch (ReflectiveOperationException | LinkageError e) {
                Bukkit.getLogger().warning("[Soup] Leaderboards don't work with this version of Shard (" + e + ")");
            }
        }
        return hologram != null;
    }

    /**
     * What to put in a line whose text changes: Shard only sends new text to those who already see a hologram when it
     * comes from a placeholder.
     */
    public static String placeholder(String key, Function<Player, String> text) throws ReflectiveOperationException {
        if (PLACEHOLDERS.add(key)) register.invoke(null, key, text);
        return "{" + key + "}";
    }

    public static void stop() {
        try {
            for (String key : PLACEHOLDERS) unregister.invoke(null, key);
        } catch (ReflectiveOperationException ignored) {
            // Shard went first
        }
        PLACEHOLDERS.clear();
        loader = null;
    }

    /** One hologram. The location is where its lowest line goes. */
    public static final class Hologram {

        private final Object handle;

        public Hologram(Location at) throws ReflectiveOperationException {
            handle = hologram.newInstance(UUID.randomUUID(), "soup-leaderboard", position.invoke(null, at));
        }

        /** Sends what changed. */
        public void lines(List<String> lines) throws ReflectiveOperationException {
            setLines.invoke(handle, lines);
        }

        public void show(Player player) throws ReflectiveOperationException {
            spawn.invoke(handle, player);
        }

        /** @param send false when their client has already forgotten it */
        public void hide(Player player, boolean send) {
            try {
                despawn.invoke(handle, player, send);
            } catch (IllegalAccessException | InvocationTargetException ignored) {
                // Shard went first
            }
        }
    }

    /** Blocks between two lines, from Shard's config. */
    public static double lineHeight() {
        try {
            Object shard = Class.forName("cc.fyre.shard.Shard", true, loader).getMethod("get").invoke(null);
            Object settings = shard.getClass().getMethod("settings").invoke(shard);
            return (double) settings.getClass().getMethod("lineHeight").invoke(settings);
        } catch (Exception e) {
            return 0.25;
        }
    }
}
