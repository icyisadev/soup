package com.icy.soup.util;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.function.Consumer;
import java.util.logging.Level;

/** A .yml in the plugin folder, always read and written as UTF-8 (1.7/1.8 use the system charset otherwise). */
public final class ConfigFile {

    private final JavaPlugin plugin;
    private final String name;
    private final File file;
    private final boolean cached;
    private YamlConfiguration yaml = new YamlConfiguration();
    private boolean broken;

    public ConfigFile(JavaPlugin plugin, String name) {
        this(plugin, name, false);
    }

    /** cached: for files that are read all the time, see {@link CachedYaml} */
    public ConfigFile(JavaPlugin plugin, String name, boolean cached) {
        this.plugin = plugin;
        this.cached = cached;
        this.name = name;
        this.file = new File(plugin.getDataFolder(), name);
        reload();
    }

    /** @return false when the file has a YAML mistake; the previous values are kept in that case. */
    public boolean reload() {
        YamlConfiguration loaded = cached ? new CachedYaml() : new YamlConfiguration();
        boolean ok = true;
        try {
            if (!file.exists() && plugin.getResource(name) != null) plugin.saveResource(name, false);
            if (file.exists()) loaded.loadFromString(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().log(Level.SEVERE, name + " could not be read, keeping the previous values: " + e.getMessage());
            loaded = yaml;
            ok = false;
        }
        InputStream in = plugin.getResource(name);
        if (in != null) {
            try (InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                StringBuilder sb = new StringBuilder();
                char[] buf = new char[4096];
                for (int n; (n = reader.read(buf)) > 0; ) sb.append(buf, 0, n);
                YamlConfiguration defaults = new YamlConfiguration();
                defaults.loadFromString(sb.toString());
                loaded.setDefaults(defaults);
            } catch (IOException | InvalidConfigurationException e) {
                plugin.getLogger().log(Level.WARNING, "Broken built-in " + name, e);
            }
        }
        yaml = loaded;
        broken = !ok;
        return ok;
    }

    /** Adds the built-in keys a file from an older Soup doesn't have at its end, so that they can be edited too. */
    public void addMissing() {
        InputStream in = plugin.getResource(name);
        if (broken || in == null || !file.exists()) return;
        StringBuilder add = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            boolean missing = false;
            for (String line; (line = reader.readLine()) != null; ) {
                if (line.isEmpty() || line.startsWith("#")) missing = false;
                else if (line.charAt(0) != ' ') missing = !yaml.isSet(line.substring(0, line.indexOf(':')));
                if (missing) add.append(line).append('\n');
            }
            if (add.length() == 0) return;
            String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            Files.write(file.toPath(), (text + (text.isEmpty() || text.endsWith("\n") ? "" : "\n") + "\n# New\n" + add).getBytes(StandardCharsets.UTF_8));
            reload();
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Could not update " + name, e);
        }
    }

    /** Swaps a built-in line that was never changed for its new version; comments and everything else stay as they are. */
    public void replaceLine(String old, String now) {
        if (broken || !file.exists()) return;
        try {
            String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            if (!text.contains(old)) return;
            Files.write(file.toPath(), text.replace(old, now).getBytes(StandardCharsets.UTF_8));
            reload();
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Could not update " + name, e);
        }
    }

    /**
     * Runs once on a file from an older Soup ("file-version" is missing or lower), so that new kits and perks
     * reach servers that already have the file without bringing back what was deleted from it later.
     */
    public void upgrade(int version, Consumer<YamlConfiguration> change) {
        if (broken || (yaml.isSet("file-version") && yaml.getInt("file-version") >= version)) return;
        change.accept(yaml);
        yaml.set("file-version", version);
        save();
        plugin.getLogger().info("Added what is new to " + name + ".");
    }

    /** Copies a part of the built-in file into this one. */
    public void copyDefault(String path) {
        ConfigurationSection from = yaml.getDefaults() == null ? null : yaml.getDefaults().getConfigurationSection(path);
        if (from == null) return;
        yaml.set(path, null);
        for (String key : from.getKeys(true)) if (!from.isConfigurationSection(key)) yaml.set(path + "." + key, from.get(key));
    }

    public void save() {
        try {
            plugin.getDataFolder().mkdirs();
            Files.write(file.toPath(), yaml.saveToString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not save " + name, e);
        }
    }

    public YamlConfiguration get() {
        return yaml;
    }
}
