package com.icy.soup.leaderboard;

import com.icy.soup.Soup;
import com.icy.soup.data.PlayerData;
import com.icy.soup.hook.FlareHook;
import com.icy.soup.hook.ShardHook;
import com.icy.soup.util.CC;
import com.icy.soup.util.ConfigFile;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/** leaderboards.yml: top playtime, kills and killstreak as Shard holograms that every player can page through alone. */
public final class LeaderboardManager implements Listener {

    private static final double RANGE = 48;
    private static final double REACH = 8;
    /** Blocks per pixel of nametag text. */
    private static final double PIXEL = 0.0266667;
    private static final int PAGE = 10;
    /** Offline players' rank colours are looked up this often. */
    private static final long COLOR_TIME = 600_000;

    private static final class Place {
        final String world;
        final double x;
        final double y;
        final double z;

        Place(String world, double x, double y, double z) {
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
        }

        Location in(World w) {
            return new Location(w, x, y, z);
        }

        boolean isNear(Location l) {
            double dx = l.getX() - x;
            double dy = l.getY() - y;
            double dz = l.getZ() - z;
            return l.getWorld().getName().equals(world) && dx * dx + dy * dy + dz * dz <= RANGE * RANGE;
        }
    }

    /** What one player has chosen on one board: 0 = top 5, 1 = top 10, 2 and up = pages with buttons. */
    private static final class Choice {
        int mode;

        int first() {
            return mode < 2 ? 1 : (mode - 2) * PAGE + 1;
        }

        int count() {
            return mode == 0 ? 5 : PAGE;
        }
    }

    private static final class View {
        final ShardHook.Hologram hologram;
        final Place place;
        List<String> lines = Collections.emptyList();
        /** Where the buttons are in lines, -1 without. */
        int buttons = -1;

        View(ShardHook.Hologram hologram, Place place) {
            this.hologram = hologram;
            this.place = place;
        }
    }

    private static final class Color {
        final String code;
        final long until;

        Color(String code, long until) {
            this.code = code;
            this.until = until;
        }
    }

    private final Soup plugin;
    private final ConfigFile file;
    private final ConfigFile placed;
    private final Map<Stat, Place> places = new EnumMap<>(Stat.class);
    private volatile Map<Stat, List<Standing>> standings = new EnumMap<>(Stat.class);
    /** Used from the background too. */
    private final Map<UUID, Color> colors = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<UUID, Map<Stat, Choice>> choices = new HashMap<>();
    private final Map<UUID, Map<Stat, View>> views = new HashMap<>();
    /** The client swings all the time while the button is held on a block; that is one punch. */
    private final Map<UUID, Long> lastSwing = new HashMap<>();
    private long nextRefresh;
    private boolean refreshing;
    private String timer = "";
    private boolean failed;

    public LeaderboardManager(Soup plugin) {
        this.plugin = plugin;
        this.file = new ConfigFile(plugin, "leaderboards.yml", true);
        this.placed = new ConfigFile(plugin, "leaderboard-locations.yml");
        readPlaces();
    }

    public void start() {
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 5L, 5L);
    }

    public void stop() {
        for (Player p : Bukkit.getOnlinePlayers()) hideAll(p, true);
        views.clear();
        ShardHook.stop();
    }

    public void load() {
        file.reload();
        placed.reload();
        readPlaces();
        for (Player p : Bukkit.getOnlinePlayers()) hideAll(p, true);
        nextRefresh = 0;
    }

    private void readPlaces() {
        places.clear();
        YamlConfiguration y = placed.get();
        for (Stat s : Stat.values()) {
            String world = y.getString(s.id() + ".world");
            if (world != null) places.put(s, new Place(world, y.getDouble(s.id() + ".x"), y.getDouble(s.id() + ".y"), y.getDouble(s.id() + ".z")));
        }
    }

    // ------------------------------------------------------------------ /leaderboard

    /** @param at the feet of whoever places it; null removes it. False when there was nothing to remove. */
    public boolean place(Stat stat, Location at) {
        Place before = places.remove(stat);
        placed.get().set(stat.id(), null);
        if (at != null) {
            Place now = new Place(at.getWorld().getName(), at.getBlockX() + 0.5, at.getY() + 0.6, at.getBlockZ() + 0.5);
            places.put(stat, now);
            placed.get().set(stat.id() + ".world", now.world);
            placed.get().set(stat.id() + ".x", now.x);
            placed.get().set(stat.id() + ".y", now.y);
            placed.get().set(stat.id() + ".z", now.z);
            if (!standings.containsKey(stat)) nextRefresh = 0;
        }
        placed.save();
        return before != null || at != null;
    }


    // ------------------------------------------------------------------ data

    private void refresh() {
        refreshing = true;
        int limit = Math.max(PAGE, file.get().getInt("players", 100));
        List<Stat> wanted = new ArrayList<>(places.keySet());
        Set<UUID> online = new HashSet<>();
        long now = System.currentTimeMillis();
        for (Player p : Bukkit.getOnlinePlayers()) {
            online.add(p.getUniqueId());
            colors.put(p.getUniqueId(), new Color(FlareHook.rankColor(p), now + COLOR_TIME));
        }
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            Map<Stat, List<Standing>> saved = null;
            try {
                saved = plugin.database().top(wanted, limit);
                for (List<Standing> list : saved.values()) for (Standing s : list) {
                    Color known = colors.get(s.uuid);
                    if (online.contains(s.uuid) || (known != null && known.until > now)) continue;
                    colors.put(s.uuid, new Color(FlareHook.offlineRankColor(s.uuid), now + COLOR_TIME));
                }
                failed = false;
            } catch (Exception e) {
                if (!failed) plugin.getLogger().log(Level.WARNING, "Could not load the leaderboards", e); // once, not every minute
                failed = true;
            }
            Map<Stat, List<Standing>> found = saved;
            if (!plugin.isEnabled()) return;
            Bukkit.getScheduler().runTask(plugin, () -> {
                refreshing = false;
                if (found != null) finish(found, limit);
            });
        });
    }

    /** Those who are online may be ahead of what is saved. */
    private void finish(Map<Stat, List<Standing>> saved, int limit) {
        Map<Stat, List<Standing>> out = new EnumMap<>(Stat.class);
        for (Map.Entry<Stat, List<Standing>> e : saved.entrySet()) {
            Stat stat = e.getKey();
            Map<UUID, Standing> all = new HashMap<>();
            for (Standing s : e.getValue()) all.put(s.uuid, s);
            for (Player p : Bukkit.getOnlinePlayers()) {
                PlayerData d = plugin.data().getOnline(p.getUniqueId());
                if (d != null) all.put(d.uuid, new Standing(d.uuid, d.name, stat.live.applyAsLong(d)));
            }
            List<Standing> list = new ArrayList<>(all.values());
            list.removeIf(s -> s.value < stat.least);
            list.sort((a, b) -> a.value != b.value ? Long.compare(b.value, a.value) : a.name.compareToIgnoreCase(b.name));
            out.put(stat, list.size() > limit ? new ArrayList<>(list.subList(0, limit)) : list);
        }
        standings = out;
        timer = ""; // draws them right away
    }

    // ------------------------------------------------------------------ showing

    private void tick() {
        if (places.isEmpty() && views.isEmpty()) return;
        if (!ShardHook.isReady()) {
            views.clear();
            return;
        }
        long now = System.currentTimeMillis();
        if (now >= nextRefresh && !refreshing) {
            nextRefresh = now + Math.max(5, file.get().getInt("refresh-seconds", 60)) * 1000L;
            refresh();
        }
        long seconds = Math.max(0, (nextRefresh - now + 999) / 1000);
        String time = seconds / 60 + (seconds % 60 < 10 ? ":0" : ":") + seconds % 60;
        boolean redraw = !time.equals(timer);
        timer = time;
        for (Player p : Bukkit.getOnlinePlayers()) if (!p.isDead()) show(p, redraw);
    }

    private void show(Player player, boolean redraw) {
        Map<Stat, View> has = views.get(player.getUniqueId());
        Location at = player.getLocation();
        for (Stat stat : Stat.values()) {
            Place place = places.get(stat);
            View view = has == null ? null : has.get(stat);
            if (view != null && (view.place != place || !place.isNear(at))) {
                view.hologram.hide(player, true);
                has.remove(stat);
                view = null;
            }
            if (place == null || !place.isNear(at)) continue;
            try {
                if (view == null) {
                    view = new View(new ShardHook.Hologram(place.in(player.getWorld())), place);
                    if (has == null) views.put(player.getUniqueId(), has = new EnumMap<>(Stat.class));
                    has.put(stat, view);
                    draw(player, stat, view);
                    view.hologram.show(player);
                } else if (redraw) {
                    draw(player, stat, view);
                }
            } catch (ReflectiveOperationException e) {
                if (!failed) plugin.getLogger().log(Level.WARNING, "Could not show a leaderboard", e);
                failed = true;
            }
        }
    }

    private void draw(Player player, Stat stat, View view) throws ReflectiveOperationException {
        YamlConfiguration y = file.get();
        Choice choice = choice(player, stat);
        choice.mode = Math.min(choice.mode, 1 + pages());
        String key = "boards." + stat.id();
        List<String> out = new ArrayList<>();
        view.buttons = -1;
        for (String line : y.getStringList("lines")) {
            if (line.contains("%players%")) {
                addPlayers(out, y, stat, choice);
            } else if (line.contains("%buttons%")) {
                if (choice.mode < 2) continue;
                view.buttons = out.size();
                out.add(line.replace("%buttons%", text(y, "buttons")));
            } else {
                out.add(line.replace("%title%", text(y, key + ".title")).replace("%timer%", timer));
            }
        }
        view.lines = out;
        List<String> raw = new ArrayList<>();
        for (int i = 0; i < out.size(); i++) {
            int line = i;
            raw.add(out.get(i).trim().isEmpty() ? "" : ShardHook.placeholder("soup_" + stat.id() + "_" + i, p -> line(p, stat, line)));
        }
        view.hologram.lines(raw);
    }

    private String line(Player player, Stat stat, int line) {
        Map<Stat, View> has = views.get(player.getUniqueId());
        View view = has == null ? null : has.get(stat);
        return view == null || line >= view.lines.size() ? "" : view.lines.get(line);
    }

    private void addPlayers(List<String> out, YamlConfiguration y, Stat stat, Choice choice) {
        List<Standing> list = standings.getOrDefault(stat, Collections.emptyList());
        String someone = text(y, "boards." + stat.id() + ".player");
        String nobody = text(y, "nobody");
        for (int i = choice.first(); i < choice.first() + choice.count(); i++) {
            String line = (i <= list.size() ? someone : nobody).replace("%position%", String.valueOf(i));
            if (i <= list.size()) {
                Standing s = list.get(i - 1);
                Color color = colors.get(s.uuid);
                line = line.replace("%rank_color%", color == null ? "&f" : color.code).replace("%player%", s.name).replace("%value%", stat.format(s.value));
            }
            out.add(line);
        }
    }

    private static String text(YamlConfiguration y, String path) {
        String s = y.getString(path);
        return s == null ? "" : s;
    }

    /** Also the ones nobody is on yet: otherwise the buttons do nothing on a new server. */
    private int pages() {
        return Math.max(1, (file.get().getInt("players", 100) + PAGE - 1) / PAGE);
    }

    private Choice choice(Player player, Stat stat) {
        return choices.computeIfAbsent(player.getUniqueId(), u -> new EnumMap<>(Stat.class)).computeIfAbsent(stat, s -> new Choice());
    }

    private void hideAll(Player player, boolean send) {
        Map<Stat, View> has = views.remove(player.getUniqueId());
        if (has != null) for (View v : has.values()) v.hologram.hide(player, send);
    }

    // ------------------------------------------------------------------ punching

    private static final class Target {
        final Stat stat;
        /** -1 on the previous button, 1 on the next one, 0 on the rest of the board. */
        final int turn;

        Target(Stat stat, int turn) {
            this.stat = stat;
            this.turn = turn;
        }
    }

    @EventHandler
    public void onSwing(PlayerAnimationEvent event) {
        punch(event.getPlayer());
    }

    private void punch(Player player) {
        if (!views.containsKey(player.getUniqueId()) || !isNewClick(player)) return;
        Target target = target(player);
        if (target != null) punch(player, target.stat, target.turn);
    }

    /** A punch again, as some servers don't always pass on the swing, and the buttons can be right clicked too. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(PlayerInteractEvent event) {
        if (event.getAction() == Action.LEFT_CLICK_AIR || event.getAction() == Action.LEFT_CLICK_BLOCK) punch(event.getPlayer());
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player player = event.getPlayer();
        if (!isOnButton(player)) return;
        event.setCancelled(true);
        Target target = target(player);
        if (isNewClick(player)) punch(player, target.stat, target.turn);
    }

    /** Then a right click is for the button, not for the item in their hand. Never while they fight: that is for soup. */
    public boolean isOnButton(Player player) {
        if (!views.containsKey(player.getUniqueId()) || plugin.abilities().isFighting(player)) return false;
        Target target = target(player);
        return target != null && target.turn != 0;
    }

    private boolean isNewClick(Player player) {
        long now = System.currentTimeMillis();
        Long last = lastSwing.put(player.getUniqueId(), now);
        return last == null || now - last >= 200;
    }

    /** Holograms have no hitbox, so this works out which line the player is looking at. Null for none. */
    private Target target(Player player) {
        Map<Stat, View> has = views.get(player.getUniqueId());
        if (has == null || has.isEmpty() || plugin.profiles().isOpen(player)) return null;
        Location eye = player.getEyeLocation();
        Vector look = eye.getDirection();
        Vector right = new Vector(-Math.cos(Math.toRadians(eye.getYaw())), 0, -Math.sin(Math.toRadians(eye.getYaw())));
        double height = ShardHook.lineHeight();
        double nearest = REACH;
        Stat hit = null;
        int turn = 0;
        for (Map.Entry<Stat, View> e : has.entrySet()) {
            View view = e.getValue();
            double half = 0;
            for (String line : view.lines) half = Math.max(half, width(line) * PIXEL / 2);
            double best = height / 2 + 0.03;
            for (int i = 0; i < view.lines.size(); i++) {
                // text always faces the camera: from the middle of the line to where the look passes it
                Vector to = new Vector(view.place.x, view.place.y + (view.lines.size() - 1 - i) * height - 0.107, view.place.z).subtract(eye.toVector());
                double distance = to.dot(look);
                if (distance <= 0 || distance > nearest) continue;
                Vector off = look.clone().multiply(distance).subtract(to);
                double side = off.dot(right);
                double up = Math.sqrt(Math.max(0, off.lengthSquared() - side * side));
                if (i == view.buttons && up <= height * 1.5 && Math.abs(side) <= half + 0.5) {
                    // a bit off still counts, so that a near miss doesn't close the pages
                    hit = e.getKey();
                    turn = side < divider(view.lines.get(i)) ? -1 : 1;
                    break;
                }
                if (up > best || Math.abs(side) > half + 0.1) continue;
                best = up;
                hit = e.getKey();
                turn = 0;
            }
            if (hit == e.getKey()) nearest = view.place.in(player.getWorld()).toVector().subtract(eye.toVector()).dot(look);
        }
        return hit == null || isBehindBlock(eye, look, nearest) ? null : new Target(hit, turn);
    }

    private static boolean isBehindBlock(Location eye, Vector look, double distance) {
        for (double d = 0.25; d < distance; d += 0.25) {
            if (eye.clone().add(look.clone().multiply(d)).getBlock().getType().isOccluding()) return true;
        }
        return false;
    }

    /** @param turn -1 for the previous page, 1 for the next one, 0 for a punch on the rest of the board */
    private void punch(Player player, Stat stat, int turn) {
        Choice choice = choice(player, stat);
        if (turn != 0) choice.mode = 2 + Math.floorMod(choice.mode - 2 + turn, pages()); // after the last one comes the first
        else choice.mode = choice.mode >= 2 ? 0 : choice.mode + 1;
        try {
            draw(player, stat, views.get(player.getUniqueId()).get(stat));
        } catch (ReflectiveOperationException e) {
            plugin.getLogger().log(Level.WARNING, "Could not update a leaderboard", e);
        }
        plugin.send(player, "Leaderboard-Top", "%amount%", String.valueOf(choice.first() + choice.count() - 1));
    }

    /** How far right of the middle of the line the | between the buttons is. */
    private static double divider(String line) {
        int at = line.indexOf('|');
        return at < 0 ? 0 : (width(line.substring(0, at)) + 1 - width(line) / 2.0) * PIXEL;
    }

    /** In pixels, with & colours. Close enough for anything that isn't a plain letter. */
    static int width(String text) {
        int w = 0;
        boolean bold = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '&' && i + 1 < text.length()) {
                char code = Character.toLowerCase(text.charAt(i + 1));
                if ("0123456789abcdefklmnor".indexOf(code) >= 0) {
                    if (code == 'l') bold = true;
                    else if ("kmno".indexOf(code) < 0) bold = false;
                    i++;
                    continue;
                }
            }
            w += ("i!.,:;|'".indexOf(c) >= 0 ? 2 : c == 'l' || c == '`' ? 3 : "It[] ".indexOf(c) >= 0 ? 4 : "fk\"()*<>{}".indexOf(c) >= 0 ? 5 : 6) + (bold ? 1 : 0);
        }
        return w;
    }

    // ------------------------------------------------------------------ their client forgets it

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        hideAll(event.getPlayer(), false);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        hideAll(event.getPlayer(), false);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        hideAll(event.getPlayer(), false);
        choices.remove(event.getPlayer().getUniqueId());
        lastSwing.remove(event.getPlayer().getUniqueId());
    }
}
