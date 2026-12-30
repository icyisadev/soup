package com.icy.soup.hook;

import com.icy.soup.util.Reflect;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Field;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** Reads from the Events plugin which event is about to start. */
public final class EventsHook {

    /** Whether each event was hosted by an admin: looked up once, as the host may leave or lose their rank after. */
    private static final Map<Object, Boolean> BY_ADMIN = new WeakHashMap<>();
    private static boolean warned;

    private EventsHook() {
    }

    /** An event that people can still join. */
    public static final class Upcoming {
        public final String name;
        public final String id;
        public final int seconds;
        public final int players;
        public final int max;

        private Upcoming(String name, String id, int seconds, int players, int max) {
            this.name = name;
            this.id = id;
            this.seconds = seconds;
            this.players = players;
            this.max = max;
        }
    }

    /** The one hosted by an admin that starts first, or null. */
    public static Upcoming next() {
        Plugin events = Bukkit.getPluginManager().getPlugin("Events");
        if (events == null || !events.isEnabled() || !events.getClass().getName().startsWith("com.icy.events.")) return null;
        try {
            Upcoming first = null;
            for (Object event : (Collection<?>) Reflect.call(Reflect.call(events, "getEvents"), "all")) {
                if (!BY_ADMIN.computeIfAbsent(event, EventsHook::isByAdmin)) continue;
                if (!Reflect.call(event, "getPhase").toString().equals("WAITING")) continue;
                int seconds = Math.max(0, (int) field(event, "timer"));
                if (first != null && first.seconds <= seconds) continue;
                String type = event.getClass().getSimpleName(); // SumoEvent
                first = new Upcoming(type.endsWith("Event") ? type.substring(0, type.length() - 5) : type,
                        String.valueOf(Reflect.call(event, "getId")), seconds,
                        ((Collection<?>) field(event, "alive")).size(), (int) Reflect.call(event, "getMaxPlayers"));
            }
            return first;
        } catch (Exception | LinkageError e) {
            if (!warned) Bukkit.getLogger().warning("[Soup] Can't show events of this version of Events on the scoreboard (" + e + ")");
            warned = true;
            return null;
        }
    }

    /** The same as who can host without a cooldown in Events. */
    private static boolean isByAdmin(Object event) {
        Player host;
        try {
            host = Bukkit.getPlayer((UUID) field(event, "host"));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        return host != null && (host.isOp() || host.hasPermission("event.host.admin") || host.hasPermission("event.*")
                || host.hasPermission("events.*") || host.hasPermission("*"));
    }

    private static Object field(Object owner, String name) throws ReflectiveOperationException {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }
}
