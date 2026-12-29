package com.icy.soup.leaderboard;

import java.util.UUID;

/** One player on a leaderboard. */
public final class Standing {

    public final UUID uuid;
    public final String name;
    public final long value;

    public Standing(UUID uuid, String name, long value) {
        this.uuid = uuid;
        this.name = name;
        this.value = value;
    }
}
