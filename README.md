# Soup

SoupPvP core for PvPTown. Made by [Icy](https://github.com/icyisadev). Java 21+, 1.7 - 1.8 (built for a 1.8.8 server that also lets 1.7 clients in).

- **Needs:** Bolt
- **Uses if installed:** Shard (leaderboards), Events (upcoming admin events on the scoreboard), Flare (rank / chat colours, rank info), Apollo-Bukkit (Lunar nametags; the Lunar border and cooldown timers work without it)

## Build

`./gradlew build` -> `build/libs/Soup-1.0.0.jar`

## First setup

1. Stand at spawn and run `/setspawn`.
2. `/f wand`, left click one corner and right click the other, then `/f claimfor Spawn`.
3. Select the fighting area the same way and run `/f claimfor Warzone`.
4. Write `[Refill]` on a sign.

To build inside a claim you need creative mode and `soup.claim.bypass`.

## Commands

| Command | Permission | |
| --- | --- | --- |
| `/spawn` | | Teleport after 5 seconds, cancelled by moving |
| `/killstreak`, `/streak` | | Your killstreak and the rewards for 3 to 100 kills (`killstreaks.yml`) |
| `/bounty`, `/bounty <player> <amount>` | | Bounty List, or add one with credits. The amount shows above their nametag until it is claimed (`bounty.nametag`) |
| `/levels` | | Your level and the progress to the next one |
| `/level set / add / remove <player> <amount>` | `soup.level`, or `soup.level.set` `soup.level.add` `soup.level.remove` (op) | Works offline too. Their kills stay the same |
| `/credits set / add / remove <player> <amount>` | `soup.credits`, or `soup.credits.set` `soup.credits.add` `soup.credits.remove` (op) | Works offline too |
| `/leaderboard set / remove <playtime / kills / killstreak>` | `soup.leaderboard` (op) | Places a floating leaderboard where you stand (`leaderboards.yml`, needs Shard). Also `/lb` |
| `/setspawn` | `soup.setspawn` (op) | |
| `/f show <faction>`, `/f list`, `/f map` | | Look at claimed land |
| `/f editor` | `soup.claim` (op) | Menu for everything below: create, rename, type, land, disband |
| `/f wand`, `/f createsystem <name> <SAFEZONE / WARZONE>`, `/f claimfor <faction>`, `/f unclaim`, `/f forcedisband <faction>` | `soup.claim` (op) | Edit land, same as in Mage. Also `/faction` `/t` `/team` `/fac` |
| `/claim wand / spawn / warzone / remove / list` | `soup.claim` (op) | `remove` removes the claim you stand in |
| `/soup reload` | `soup.admin` (op) | |
| `/soup kit create / delete <name>` | `soup.admin` | `create` saves your inventory, armor and effects |

## Kits and perks

40 kits, all in `kits.yml`: description, gear, effects, price, rarity, ability items, cooldowns and strengths.
`menu:` at the top of that file is the text players see when they hover over a kit. Left click in the Kit Selector equips (or buys) a kit, right click previews it. A kit with `price: 0` is free.
Abilities don't work in spawn and never hit anyone there. Blocks they make replace only air and disappear again.

Sponge blocks in Spawn and Warzone claims are launch pads: stepping on one throws you straight up, without fall damage (`sponge:` in `config.yml`).

`perks.yml` has 19 perks. `max-active` is how many a player can have on at once.

Updating from an older Soup adds the new kits, perks and scoreboard lines to your files once; nothing you changed is touched.

## Saving

Stats, credits, kits, perks and bounties are saved within seconds of a change, and when a player leaves. If the database can't
start, Soup saves to `plugins/Soup/players` instead and moves everything over by itself once the database works again.

## Files

`config.yml` `messages.yml` `scoreboard.yml` `tab.yml` `kits.yml` `perks.yml` `killstreaks.yml` `leaderboards.yml`. `claims.yml`, `spawn.yml` and `leaderboard-locations.yml` are written by the commands.

The profile panel uses the Montserrat font (SIL Open Font License, see `panel-font-LICENSE.txt`).
