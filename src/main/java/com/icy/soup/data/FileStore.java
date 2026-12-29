package com.icy.soup.data;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * plugins/Soup/players/: one file per player, for when the database can't be used. Moved into the database once
 * that works again. Only used on the database thread.
 */
final class FileStore {

    private final File folder;
    private final File bounties;

    FileStore(File pluginFolder) {
        this.folder = new File(pluginFolder, "players");
        this.bounties = new File(folder, "bounties.yml");
    }

    boolean exists() {
        return folder.isDirectory();
    }

    /** Fails right away when the folder can't be written. */
    void prepare() throws IOException {
        Files.createDirectories(folder.toPath());
        write(new File(folder, "test.tmp"), "ok");
        Files.delete(new File(folder, "test.tmp").toPath());
    }

    private File file(UUID uuid) {
        return new File(folder, uuid + ".yml");
    }

    PlayerData load(UUID uuid) throws IOException {
        File file = file(uuid);
        return file.exists() ? read(file, uuid) : null;
    }

    private static PlayerData read(File file, UUID uuid) throws IOException {
        YamlConfiguration y = yaml(file);
        PlayerData d = new PlayerData(uuid, y.getString("name", ""));
        d.kills = y.getInt("kills");
        d.levelBonus = y.getLong("level-bonus");
        d.deaths = y.getInt("deaths");
        d.killstreak = y.getInt("killstreak");
        d.bestStreak = y.getInt("best-streak");
        d.credits = y.getLong("credits");
        d.kit = y.getString("kit", "");
        d.previousKit = y.getString("previous-kit", "");
        d.ownedKits.addAll(y.getStringList("owned-kits"));
        d.ownedPerks.addAll(y.getStringList("owned-perks"));
        d.activePerks.addAll(y.getStringList("active-perks"));
        d.firstLogin = y.getLong("first-login");
        d.lastLogin = y.getLong("last-login");
        d.playtime = y.getLong("playtime");
        return d;
    }

    void save(PlayerData d) throws IOException {
        YamlConfiguration y = new YamlConfiguration();
        y.set("name", d.name);
        y.set("kills", d.kills);
        y.set("level-bonus", d.levelBonus);
        y.set("deaths", d.deaths);
        y.set("killstreak", d.killstreak);
        y.set("best-streak", d.bestStreak);
        y.set("credits", d.credits);
        y.set("kit", d.kit);
        y.set("previous-kit", d.previousKit);
        y.set("owned-kits", new ArrayList<>(d.ownedKits));
        y.set("owned-perks", new ArrayList<>(d.ownedPerks));
        y.set("active-perks", new ArrayList<>(d.activePerks));
        y.set("first-login", d.firstLogin);
        y.set("last-login", d.lastLogin);
        y.set("playtime", d.playtime);
        write(file(d.uuid), y.saveToString());
    }

    List<PlayerData> all() throws IOException {
        List<PlayerData> out = new ArrayList<>();
        File[] files = folder.listFiles((dir, name) -> name.length() == 40 && name.endsWith(".yml"));
        if (files != null) for (File file : files) {
            try {
                out.add(read(file, UUID.fromString(file.getName().substring(0, 36))));
            } catch (IllegalArgumentException ignored) {
                // not one of ours
            }
        }
        return out;
    }

    /** The one who was on last, like the database does it. */
    PlayerData findByName(String name) throws IOException {
        PlayerData found = null;
        for (PlayerData d : all()) if (d.name.equalsIgnoreCase(name) && (found == null || d.lastLogin > found.lastLogin)) found = d;
        return found;
    }

    /** uuid -> {name, amount} */
    Map<UUID, Object[]> loadBounties() throws IOException {
        Map<UUID, Object[]> out = new LinkedHashMap<>();
        if (!bounties.exists()) return out;
        YamlConfiguration y = yaml(bounties);
        for (String key : y.getKeys(false)) out.put(UUID.fromString(key), new Object[]{y.getString(key + ".name", ""), y.getLong(key + ".amount")});
        return out;
    }

    void saveBounty(UUID uuid, String name, long amount) throws IOException {
        YamlConfiguration y = bounties.exists() ? yaml(bounties) : new YamlConfiguration();
        y.set(uuid.toString(), null);
        if (amount > 0) {
            y.set(uuid + ".name", name);
            y.set(uuid + ".amount", amount);
        }
        write(bounties, y.saveToString());
    }

    /** Kept under another name, never deleted. */
    void retire() throws IOException {
        Files.move(folder.toPath(), new File(folder.getParentFile(), "players-moved-" + System.currentTimeMillis()).toPath());
    }

    private static YamlConfiguration yaml(File file) throws IOException {
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.loadFromString(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
        } catch (InvalidConfigurationException e) {
            throw new IOException(file.getName() + " is damaged", e); // never treat it as a new player
        }
        return y;
    }

    /** Written next to it first, so a crash can't leave half a file. */
    private static void write(File file, String text) throws IOException {
        Path temp = new File(file.getParentFile(), file.getName() + ".new").toPath();
        Files.write(temp, text.getBytes(StandardCharsets.UTF_8));
        try {
            Files.move(temp, file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
