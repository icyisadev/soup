package com.icy.soup.leaderboard;

import com.icy.soup.data.PlayerData;
import com.icy.soup.util.CC;

import java.util.Locale;
import java.util.function.ToLongFunction;

/** What there is a leaderboard for. */
public enum Stat {

    PLAYTIME("playtime", 60_000, d -> d.playtime, PlayerData::totalPlaytime),
    KILLS("kills", 1, d -> d.kills, d -> d.kills),
    KILLSTREAK("best_streak", 1, d -> d.bestStreak, d -> d.bestStreak);

    /** In the players table. */
    public final String column;
    /** Below this they aren't on it. */
    public final long least;
    public final ToLongFunction<PlayerData> saved;
    /** For someone who is online now. */
    public final ToLongFunction<PlayerData> live;

    Stat(String column, long least, ToLongFunction<PlayerData> saved, ToLongFunction<PlayerData> live) {
        this.column = column;
        this.least = least;
        this.saved = saved;
        this.live = live;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Stat of(String id) {
        for (Stat s : values()) if (s.id().equalsIgnoreCase(id)) return s;
        return null;
    }

    /** 3d 4h, 5h 12m or 12m for playtime. */
    public String format(long value) {
        if (this != PLAYTIME) return CC.number(value);
        long minutes = value / 60_000;
        long hours = minutes / 60;
        long days = hours / 24;
        if (days > 0) return CC.number(days) + "d " + hours % 24 + "h";
        return hours > 0 ? hours + "h " + minutes % 60 + "m" : minutes + "m";
    }
}
