package com.icy.soup.command;

import com.icy.soup.Soup;
import com.icy.soup.bounty.BountyManager;
import com.icy.soup.claim.Claim;
import com.icy.soup.data.PlayerData;
import com.icy.soup.hook.ShardHook;
import com.icy.soup.kit.Kit;
import com.icy.soup.leaderboard.Stat;
import com.icy.soup.util.CC;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** /spawn /setspawn /bounty /killstreak /levels /level /credits /leaderboard /claim /soup */
public final class Commands implements TabExecutor {

    private static final List<String> ACTIONS = Arrays.asList("set", "add", "remove");
    private static final int PROGRESS = 10;
    private static final String BAR = "----------";

    private final Soup plugin;

    public Commands(Soup plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String name = command.getName().toLowerCase(Locale.ROOT);
        if (name.equals("soup")) {
            soup(sender, args);
            return true;
        }
        if (name.equals("credits") || (name.equals("level") && args.length > 0)) {
            change(sender, name, args);
            return true;
        }
        if (!(sender instanceof Player)) {
            plugin.send(sender, "Players-Only");
            return true;
        }
        Player player = (Player) sender;
        switch (name) {
            case "spawn":
                plugin.spawn().startWarmup(player);
                break;
            case "setspawn":
                if (denied(player, "soup.setspawn")) break;
                plugin.spawn().setLocation(player.getLocation());
                plugin.send(player, "Spawn-Set");
                break;
            case "bounty":
                if (args.length == 0) plugin.bounties().open(player, 0);
                else if (args.length == 3 && args[0].equalsIgnoreCase("add")) plugin.bounties().add(player, args[1], args[2]);
                else if (args.length == 2 && !args[0].equalsIgnoreCase("add")) plugin.bounties().add(player, args[0], args[1]);
                else plugin.send(player, "Bounty-Usage");
                break;
            case "killstreak":
                plugin.streaks().open(player);
                break;
            case "leaderboard":
                if (!denied(player, "soup.leaderboard")) leaderboard(player, args);
                break;
            case "level":
            case "levels":
                level(player);
                break;
            case "claim":
                if (!denied(player, "soup.claim")) claim(player, args);
                break;
            default:
                break;
        }
        return true;
    }

    private boolean denied(CommandSender sender, String permission) {
        if (sender.hasPermission(permission)) return false;
        plugin.send(sender, "No-Permission");
        return true;
    }

    // ------------------------------------------------------------------ /claim

    private void claim(Player player, String[] args) {
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "wand":
                player.getInventory().addItem(plugin.claims().wand());
                plugin.send(player, "Claim-Wand");
                break;
            case "spawn":
            case "warzone": {
                String faction = sub.equals("spawn") ? "Spawn" : "Warzone";
                if (plugin.claims().find(faction) == null) {
                    plugin.claims().create(faction, sub.equals("spawn") ? Claim.Type.SAFEZONE : Claim.Type.WARZONE);
                }
                Claim claim = plugin.claims().selection(player, plugin.claims().find(faction));
                if (claim == null) {
                    plugin.send(player, "Claim-No-Selection");
                    break;
                }
                plugin.claims().add(claim);
                plugin.claims().clearSelection(player);
                plugin.send(player, "Claim-Created", "%claim%", plugin.claims().display(claim));
                break;
            }
            case "remove": {
                Claim here = plugin.claims().at(player.getLocation());
                if (here == null) {
                    plugin.send(player, "Claim-None-Here");
                    break;
                }
                plugin.claims().remove(here);
                plugin.send(player, "Claim-Removed", "%claim%", plugin.claims().display(here));
                break;
            }
            case "list":
                if (plugin.claims().all().isEmpty()) plugin.send(player, "Claim-List-Empty");
                for (Claim c : plugin.claims().all()) CC.send(player, plugin.claims().display(c) + " &7" + c.pretty());
                break;
            default:
                plugin.send(player, "Claim-Usage");
                break;
        }
    }

    // ------------------------------------------------------------------ /soup

    private void soup(CommandSender sender, String[] args) {
        if (denied(sender, "soup.admin")) return;
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("reload")) {
            plugin.reloadFiles();
            plugin.send(sender, "Reloaded");
        } else if (sub.equals("kit") && args.length == 3 && args[1].equalsIgnoreCase("create")) {
            if (!(sender instanceof Player)) {
                plugin.send(sender, "Players-Only");
            } else if (!args[2].matches("[A-Za-z0-9_-]{1,32}")) {
                plugin.send(sender, "Kit-Bad-Name");
            } else {
                plugin.kits().create((Player) sender, args[2]);
                plugin.send(sender, "Kit-Created", "%kit%", args[2]);
            }
        } else if (sub.equals("kit") && args.length == 3 && args[1].equalsIgnoreCase("delete")) {
            plugin.send(sender, plugin.kits().delete(args[2]) ? "Kit-Deleted" : "Kit-Not-Found", "%kit%", args[2]);
        } else {
            plugin.send(sender, "Soup-Usage");
        }
    }

    // ------------------------------------------------------------------ /leaderboard

    private void leaderboard(Player player, String[] args) {
        Stat stat = args.length == 2 ? Stat.of(args[1]) : null;
        boolean set = args.length > 0 && args[0].equalsIgnoreCase("set");
        if (stat == null || (!set && !args[0].equalsIgnoreCase("remove"))) {
            plugin.send(player, "Leaderboard-Usage");
        } else if (set && !ShardHook.isReady()) {
            plugin.send(player, "Leaderboard-No-Shard");
        } else if (plugin.leaderboards().place(stat, set ? player.getLocation() : null)) {
            plugin.send(player, set ? "Leaderboard-Placed" : "Leaderboard-Removed", "%leaderboard%", stat.id());
        } else {
            plugin.send(player, "Leaderboard-Not-Placed", "%leaderboard%", stat.id());
        }
    }

    // ------------------------------------------------------------------ /levels /level /credits

    private void level(Player player) {
        PlayerData data = plugin.data().get(player);
        int level = plugin.levels().of(data);
        int done = plugin.levels().progress(data, PROGRESS);
        plugin.send(player, "Levels", "%level%", CC.number(level), "%star_level%", plugin.levels().display(level),
                "%done%", BAR.substring(0, done), "%left%", BAR.substring(done), "%kills_to_next%", CC.number(plugin.levels().left(data)));
    }

    /** soup.level gives all three, soup.level.set only one. */
    private static boolean may(CommandSender sender, String command, String action) {
        return sender.hasPermission("soup." + command) || sender.hasPermission("soup." + command + "." + action);
    }

    private static List<String> allowed(CommandSender sender, String command) {
        List<String> out = new ArrayList<>(ACTIONS);
        out.removeIf(action -> !may(sender, command, action));
        return out;
    }

    /** /level and /credits: set, add or remove, also for players who are offline. */
    private void change(CommandSender sender, String command, String[] args) {
        String action = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (ACTIONS.contains(action) ? !may(sender, command, action) : allowed(sender, command).isEmpty()) {
            plugin.send(sender, "No-Permission");
            return;
        }
        boolean credits = command.equals("credits");
        if (!ACTIONS.contains(action) || args.length != 3) {
            plugin.send(sender, credits ? "Credits-Usage" : "Level-Usage");
            return;
        }
        String name = args[1];
        String amountText = args[2];
        long amount;
        try {
            amount = CC.amount(amountText);
            if (amount < (credits ? 0 : 1)) throw new NumberFormatException();
        } catch (NumberFormatException e) {
            plugin.send(sender, "Invalid-Amount");
            return;
        }
        plugin.findPlayer(name, target -> {
            if (target == null) {
                plugin.send(sender, "Player-Not-Found", "%player%", name);
                return;
            }
            // they may have joined during an offline lookup
            PlayerData live = plugin.data().getOnline(target.uuid);
            PlayerData data = live == null ? target : live;
            long before = credits ? data.credits : plugin.levels().of(data);
            long now = action.equals("set") ? amount : action.equals("remove") ? Math.max(0, before - amount)
                    : before > Long.MAX_VALUE - amount ? Long.MAX_VALUE : before + amount;
            if (credits) data.credits = now;
            else plugin.levels().set(data, now);
            if (live == null) plugin.database().saveOffline(data);
            if (credits) plugin.send(sender, "Credits-Changed", "%player%", data.name, "%credits%", CC.number(data.credits));
            else plugin.send(sender, "Level-Changed", "%player%", data.name, "%level%", plugin.levels().display(plugin.levels().of(data)));
        });
    }

    // ------------------------------------------------------------------ tab completion

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> options = new ArrayList<>();
        String last = args[args.length - 1];
        switch (command.getName().toLowerCase(Locale.ROOT)) {
            case "bounty":
                if (args.length == 1) {
                    options.add("add");
                    options.addAll(BountyManager.onlineNames(last, sender instanceof Player ? (Player) sender : null));
                } else if (args.length == 2 && args[0].equalsIgnoreCase("add")) return BountyManager.onlineNames(last, sender instanceof Player ? (Player) sender : null);
                break;
            case "leaderboard":
                if (!sender.hasPermission("soup.leaderboard")) break;
                if (args.length == 1) options.addAll(Arrays.asList("set", "remove"));
                else if (args.length == 2) for (Stat s : Stat.values()) options.add(s.id());
                break;
            case "claim":
                if (args.length == 1 && sender.hasPermission("soup.claim")) options.addAll(Arrays.asList("wand", "spawn", "warzone", "remove", "list"));
                break;
            case "level":
            case "credits": {
                List<String> allowed = allowed(sender, command.getName().toLowerCase(Locale.ROOT));
                if (args.length == 1) options.addAll(allowed);
                else if (args.length == 2 && allowed.contains(args[0].toLowerCase(Locale.ROOT))) return BountyManager.onlineNames(last, null);
                break;
            }
            case "soup":
                if (!sender.hasPermission("soup.admin")) break;
                if (args.length == 1) options.addAll(Arrays.asList("reload", "kit"));
                else if (args.length == 2 && args[0].equalsIgnoreCase("kit")) options.addAll(Arrays.asList("create", "delete"));
                else if (args.length == 3 && args[0].equalsIgnoreCase("kit")) for (Kit k : plugin.kits().all()) options.add(k.id);
                break;
            default:
                return Collections.emptyList();
        }
        options.removeIf(o -> !o.toLowerCase(Locale.ROOT).startsWith(last.toLowerCase(Locale.ROOT)));
        return options;
    }
}
