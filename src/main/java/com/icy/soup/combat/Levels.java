package com.icy.soup.combat;

import com.icy.soup.Soup;
import com.icy.soup.data.PlayerData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.List;

/** Levels come from kills, and every level needs more kills than the one before; the star colour comes from levels.colors in config.yml. */
public final class Levels {

    private final Soup plugin;

    public Levels(Soup plugin) {
        this.plugin = plugin;
    }

    private int first() {
        return Math.max(1, plugin.config().getInt("levels.first-level-kills", 5));
    }

    private double harder() {
        return Math.max(0, plugin.config().getDouble("levels.harder-per-level", 0.8));
    }

    private int max() {
        return Math.max(1, plugin.config().getInt("levels.max", 1001));
    }

    /** Total kills needed to be this level: with 5 and 0.8 that is 5 + 9 + 13 + 17 ... */
    static long killsFor(int level, int first, double harder) {
        long n = level - 1;
        return n * first + Math.round(first * harder * (n * (n - 1) / 2));
    }

    static int levelAt(long kills, int first, double harder, int max) {
        int low = 1;
        int high = max;
        while (low < high) {
            int mid = (low + high + 1) >>> 1;
            if (killsFor(mid, first, harder) <= kills) low = mid;
            else high = mid - 1;
        }
        return low;
    }

    public int of(PlayerData data) {
        return levelAt(data.kills + data.levelBonus, first(), harder(), max());
    }

    /** Kills left until the next level, 0 at the highest one. */
    public long left(PlayerData data) {
        int level = of(data);
        return level >= max() ? 0 : killsFor(level + 1, first(), harder()) - data.kills - data.levelBonus;
    }

    /** Puts them at the start of a level. Their kills stay what they are. */
    public void set(PlayerData data, long level) {
        int to = (int) Math.max(1, Math.min(max(), level));
        data.levelBonus = killsFor(to, first(), harder()) - data.kills;
    }

    /** How many of this many steps towards the next level are done. */
    public int progress(PlayerData data, int steps) {
        int level = of(data);
        if (level >= max()) return steps;
        long from = killsFor(level, first(), harder());
        long need = killsFor(level + 1, first(), harder()) - from;
        return (int) (steps * (data.kills + data.levelBonus - from) / need);
    }

    /** 12 -> "&e12" plus a star, with the colour of its range */
    public String display(int level) {
        return color(level) + plugin.config().getString("levels.format", "%level%\u272b").replace("%level%", String.valueOf(level));
    }

    private static final class Range {
        final int from;
        final int to;
        final String color;

        Range(int from, int to, String color) {
            this.from = from;
            this.to = to;
            this.color = color;
        }
    }

    /** levels.colors, read once per load of config.yml. Chat uses this from other threads. */
    private static final class Colors {
        final YamlConfiguration from;
        final List<Range> ranges = new ArrayList<>();

        Colors(YamlConfiguration from) {
            this.from = from;
        }
    }

    private volatile Colors colors;

    private String color(int level) {
        YamlConfiguration config = plugin.config();
        Colors current = colors;
        if (current == null || current.from != config) colors = current = read(config);
        for (Range r : current.ranges) if (level >= r.from && level <= r.to) return r.color;
        return "&7";
    }

    private static Colors read(YamlConfiguration config) {
        Colors out = new Colors(config);
        ConfigurationSection c = config.getConfigurationSection("levels.colors");
        if (c != null) {
            for (String range : c.getKeys(false)) {
                if (!c.isSet(range)) continue; // a built-in range the admin replaced
                String[] p = range.split("-");
                try {
                    int from = Integer.parseInt(p[0].trim());
                    int to = p.length > 1 ? Integer.parseInt(p[1].trim()) : from;
                    out.ranges.add(new Range(from, to, c.getString(range)));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return out;
    }
}
