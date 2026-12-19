package net.openhypixel.core.command;

import net.openhypixel.api.OpenHypixel;
import net.openhypixel.api.bot.BotService;
import net.openhypixel.api.core.Rank;
import net.openhypixel.api.game.Game;
import net.openhypixel.api.game.GameState;
import net.openhypixel.api.game.GameType;
import net.openhypixel.api.map.MapService;
import net.openhypixel.api.map.MapTemplate;
import net.openhypixel.core.Core;
import net.openhypixel.core.CoreConfig;
import net.openhypixel.core.CoreUtil;
import net.openhypixel.core.HypixelFormat;
import net.openhypixel.core.lobby.npc.NpcManager;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/** /openhypixel — admin and video tools. */
public final class AdminCommand implements TabExecutor {
    private static final Pattern DATE = Pattern.compile("\\d{2}/\\d{2}/\\d{2}");
    private static final List<String> SUBS = Arrays.asList("games", "create", "start", "fill", "bots", "watch", "reload", "date",
            "rank", "level", "build", "setspawn", "npc", "cheaters", "fillspeed", "background",
            "store", "anticheat", "banmode", "health", "countmode", "rotation", "givecoins", "join", "match", "faketab");
    private final Core core;

    public AdminCommand(Core core) { this.core = core; }

    private static String g(String s) { return ChatColor.GREEN + s; }
    private static String r(String s) { return ChatColor.RED + s; }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        if (a.length == 0 || a[0].equalsIgnoreCase("help")) { help(s); return true; }
        String sub = a[0].toLowerCase();
        switch (sub) {
            case "games": games(s); return true;
            case "create": {
                if (a.length < 2) { s.sendMessage(r("/openhypixel create <type> [map]")); return true; }
                GameType t = GameType.byId(a[1]);
                if (t == null) { s.sendMessage(r("Unknown type " + a[1])); return true; }
                Game game;
                if (a.length >= 3) {
                    MapService ms = OpenHypixel.find(MapService.class);
                    MapTemplate m = ms == null ? null : ms.byName(a[2]);
                    if (m == null) { s.sendMessage(r("Unknown map " + a[2])); return true; }
                    game = core.games.create(t, m);
                } else game = core.games.createRandom(t);
                s.sendMessage(game == null ? r("Could not create a " + t.id() + " game (provider/maps missing?)")
                        : g("Created " + game.id() + " (" + t.id() + " on " + game.mapName() + ")"));
                return true;
            }
            case "start": {
                if (a.length < 2) { s.sendMessage(r("/openhypixel start <gameId>")); return true; }
                Game game = core.games.byId(a[1]);
                if (game == null) { s.sendMessage(r("No game " + a[1])); return true; }
                if (game.state() != GameState.WAITING && game.state() != GameState.STARTING) { s.sendMessage(r(game.id() + " already started.")); return true; }
                if (OpenHypixel.find(BotService.class) == null) { s.sendMessage(r("Bots module not loaded.")); return true; }
                int n = core.filler.fillNow(game, Integer.MAX_VALUE);
                s.sendMessage(g("Filling " + game.id() + " with " + n + " bots; it starts when full."));
                return true;
            }
            case "fill": {
                if (a.length < 2) { s.sendMessage(r("/openhypixel fill <type> [count]")); return true; }
                GameType t = GameType.byId(a[1]);
                if (t == null) { s.sendMessage(r("Unknown type " + a[1])); return true; }
                Game game = core.games.findJoinable(t);
                if (game == null) game = core.games.createRandom(t);
                if (game == null) { s.sendMessage(r("Could not create a " + t.id() + " game.")); return true; }
                int count = a.length >= 3 ? parseInt(a[2], Integer.MAX_VALUE) : Integer.MAX_VALUE;
                int n = core.filler.fillNow(game, count);
                s.sendMessage(g("Added " + n + " bots to " + game.id() + " (" + game.mapName() + ")."));
                return true;
            }
            case "join": {
                // put any online player (human or bot) into a game of that type, e.g. for recording or testing
                if (a.length < 3) { s.sendMessage(r("/openhypixel join <player> <type>")); return true; }
                Player target = Bukkit.getPlayerExact(a[1]);
                GameType t = GameType.byId(a[2]);
                if (target == null || t == null) { s.sendMessage(r("Unknown player or type.")); return true; }
                Game game = core.games.queue(target, t);
                s.sendMessage(game == null ? r("Could not queue " + target.getName() + ".")
                        : g("Queued " + target.getName() + " into " + game.id() + " (" + game.mapName() + ")."));
                return true;
            }
            case "bots": {
                if (a.length < 2) { s.sendMessage(r("/openhypixel bots <n> [main|bedwars|skywars]")); return true; }
                int n = Math.max(0, parseInt(a[1], -1));
                World w;
                if (a.length >= 3) w = core.lobby.lobbyWorld(family(a[2]));
                else if (s instanceof Player && core.lobby.isLobby(((Player) s).getWorld())) w = ((Player) s).getWorld();
                else w = core.lobby.lobbyWorld(null);
                int diff = core.lobbyBots.setCount(w, n);
                s.sendMessage(g("Lobby " + w.getName() + ": " + (diff >= 0 ? "+" : "") + diff + " bots (target " + n + ")."));
                return true;
            }
            case "watch": {
                if (!(s instanceof Player)) return true;
                if (a.length < 2) { s.sendMessage(r("/openhypixel watch <gameId>")); return true; }
                Game game = core.games.byId(a[1]);
                if (game == null) { s.sendMessage(r("No game " + a[1])); return true; }
                Player p = (Player) s;
                Game cur = core.games.gameOf(p);
                if (cur != null) core.games.leaveGame(p, cur);
                core.lobby.leaving(p);
                core.scoreboards.clearSidebar(p);
                p.getInventory().clear();
                p.setGameMode(GameMode.SPECTATOR);
                Location to = game.spectatorSpawn();
                p.teleport(to != null ? to : game.world().getSpawnLocation());
                p.sendMessage(g("You are now spectating " + game.id() + " (" + game.mapName() + "). Use /lobby to leave."));
                return true;
            }
            case "reload": {
                core.plugin.reloadConfig();
                core.config.load(core.plugin);
                net.openhypixel.core.CoreModule.applyDate(core.config.date);
                if (core.npcs != null) core.npcs.rebuild();
                core.store.load();
                try {
                    net.openhypixel.api.watchdog.WatchdogService ws = OpenHypixel.find(net.openhypixel.api.watchdog.WatchdogService.class);
                    if (ws instanceof net.openhypixel.watchdog.WatchdogServiceImpl) ((net.openhypixel.watchdog.WatchdogServiceImpl) ws).anticheat().load();
                } catch (Throwable ignored) {}
                for (Player p : Bukkit.getOnlinePlayers()) if (!CoreUtil.isBot(p)) core.scoreboards.setTabHeaderFooter(p, core.config.tabHeader, core.config.tabFooter);
                s.sendMessage(g("OpenHypixel core config reloaded."));
                return true;
            }
            case "store": {
                if (s instanceof Player) {
                    new net.openhypixel.core.store.StoreMenu(core.store).open((Player) s);
                } else {
                    s.sendMessage(g("Store: " + core.store.products().size() + " products."));
                }
                return true;
            }
            case "anticheat": {
                StringBuilder sb = new StringBuilder("anticheat");
                for (int i = 1; i < a.length; i++) sb.append(' ').append(a[i]);
                Bukkit.dispatchCommand(s, sb.toString());
                return true;
            }
            case "banmode": {
                net.openhypixel.watchdog.AnticheatService ac = anticheat();
                if (ac == null) { s.sendMessage(r("Watchdog module not loaded.")); return true; }
                if (a.length < 2) { s.sendMessage(g("Ban mode: " + (ac.banReal() ? "real" : "none"))); return true; }
                boolean real = !(a[1].equalsIgnoreCase("none") || a[1].equalsIgnoreCase("off"));
                ac.setBanReal(real);
                ac.save();
                s.sendMessage(g("Ban mode set to " + (real ? "real" : "none")));
                return true;
            }
            case "countmode": {
                if (a.length < 2) { s.sendMessage(g("Player count mode: " + core.config.countMode + " (fixed=" + core.config.fixedCount + ", fake=" + core.config.fakeCount + ")")); return true; }
                String mode = a[1].toLowerCase(java.util.Locale.ROOT);
                if (!mode.equals("fixed") && !mode.equals("dynamic") && !mode.equals("fake")) { s.sendMessage(r("Usage: /openhypixel countmode <fixed|dynamic|fake> [count]")); return true; }
                core.config.countMode = mode;
                core.plugin.getConfig().set("players.count-mode", mode);
                if (a.length >= 3) {
                    int n = parseInt(a[2], -1);
                    if (n >= 0) {
                        if (mode.equals("fixed")) { core.config.fixedCount = n; core.plugin.getConfig().set("players.fixed-count", n); }
                        else if (mode.equals("fake")) { core.config.fakeCount = n; core.plugin.getConfig().set("players.fake-count", n); }
                    }
                }
                core.plugin.saveConfig();
                s.sendMessage(g("Player count mode set to " + mode));
                return true;
            }
            case "rotation": {
                if (a.length < 2) { s.sendMessage(g("Map rotation: " + (core.config.mapRotation ? "on" : "off"))); return true; }
                boolean on = a[1].equalsIgnoreCase("on") || a[1].equalsIgnoreCase("true");
                core.config.mapRotation = on;
                core.plugin.getConfig().set("maps.rotation", on);
                core.plugin.saveConfig();
                s.sendMessage(g("Map rotation " + (on ? "enabled" : "disabled")));
                return true;
            }
            case "givecoins": {
                if (a.length < 4) { s.sendMessage(r("/openhypixel givecoins <player> <bw|sw> <amount>")); return true; }
                Player t = Bukkit.getPlayerExact(a[1]);
                int n = parseInt(a[3], 0);
                if (t == null || n == 0) { s.sendMessage(r("Unknown player or amount.")); return true; }
                net.openhypixel.core.profile.ProfileData d = core.profiles.data(t);
                if (a[2].equalsIgnoreCase("sw")) d.swCoins += n; else d.bwCoins += n;
                s.sendMessage(g("Gave " + n + " " + a[2].toLowerCase() + " coins to " + t.getName()));
                return true;
            }
            case "date": {
                if (a.length < 2) { s.sendMessage(g("Scoreboard date: " + HypixelFormat.date())); return true; }
                if (a[1].equalsIgnoreCase("2020")) a[1] = "2020";                     // back to the 2020 look (07/14/20)
                if (a[1].equalsIgnoreCase("today") || a[1].equalsIgnoreCase("real")) a[1] = "real"; // follows the real date
                else if (!a[1].equals("2020") && !DATE.matcher(a[1]).matches()) { s.sendMessage(r("Format: real, 2020 or MM/dd/yy (e.g. 07/14/20)")); return true; }
                core.config.saveDate(a[1]);
                net.openhypixel.core.CoreModule.applyDate(a[1]);
                s.sendMessage(g("Scoreboard date set to " + a[1] + " (" + HypixelFormat.date() + "). New games use it; the lobby updates now."));
                return true;
            }
            case "rank": {
                if (a.length < 3) { s.sendMessage(r("/openhypixel rank <player> <rank> [plusColor]")); return true; }
                Player t = Bukkit.getPlayerExact(a[1]);
                Rank rank = CoreConfig.parseEnum(Rank.class, a[2]);
                if (t == null || rank == null) { s.sendMessage(r("Unknown player or rank. Ranks: " + Arrays.toString(Rank.values()))); return true; }
                ChatColor plus = a.length >= 4 ? CoreConfig.parseEnum(ChatColor.class, a[3]) : null;
                core.profiles.setRank(t, rank, plus);
                s.sendMessage(g("Set " + t.getName() + " to ") + core.profiles.displayName(t));
                return true;
            }
            case "level": {
                if (a.length < 3) { s.sendMessage(r("/openhypixel level <player> <level>")); return true; }
                Player t = Bukkit.getPlayerExact(a[1]);
                int lvl = parseInt(a[2], -1);
                if (t == null || lvl < 1) { s.sendMessage(r("Unknown player or bad level.")); return true; }
                core.profiles.setNetworkLevel(t, lvl);
                s.sendMessage(g("Set " + t.getName() + "'s network level to " + lvl));
                return true;
            }
            case "build": {
                if (!(s instanceof Player)) return true;
                Player p = (Player) s;
                boolean on = core.lobby.toggleBuild(p);
                if (on) { p.setGameMode(GameMode.CREATIVE); p.getInventory().clear(); }
                else core.games.sendToLobby(p, core.lobby.familyOf(p.getWorld()));
                s.sendMessage(on ? g("Lobby build mode enabled.") : r("Lobby build mode disabled."));
                return true;
            }
            case "setspawn": {
                if (!(s instanceof Player)) return true;
                Player p = (Player) s;
                if (!core.lobby.isLobby(p.getWorld())) { s.sendMessage(r("Stand in a lobby world.")); return true; }
                core.lobby.setSpawn(p.getLocation());
                if (core.npcs != null) core.npcs.rebuild();
                s.sendMessage(g("Lobby spawn for " + p.getWorld().getName() + " set."));
                return true;
            }
            case "npc": {
                if (!(s instanceof Player)) return true;
                if (a.length < 2) { s.sendMessage(r("/openhypixel npc <id>  ids: " + NpcManager.ids())); return true; }
                boolean ok = core.npcs != null && core.npcs.move(a[1], ((Player) s).getLocation());
                s.sendMessage(ok ? g("NPC " + a[1] + " moved here.") : r("Unknown NPC. ids: " + NpcManager.ids()));
                return true;
            }
            case "cheaters": {
                if (a.length < 2) { s.sendMessage(g("Cheater %: " + core.config.cheaterPercent)); return true; }
                core.config.cheaterPercent = Math.max(0, Math.min(100, parseDouble(a[1], 0)));
                core.plugin.getConfig().set("core.bot-fill.cheater-percent", core.config.cheaterPercent);
                core.plugin.saveConfig();
                s.sendMessage(g("Queue-filler cheater percentage set to " + core.config.cheaterPercent + "%"));
                return true;
            }
            case "fillspeed": {
                if (a.length < 2) { s.sendMessage(g("Fill speed: " + core.config.fillSpeed)); return true; }
                core.config.fillSpeed = Math.max(0.05, parseDouble(a[1], 1));
                core.plugin.getConfig().set("core.bot-fill.speed", core.config.fillSpeed);
                core.plugin.saveConfig();
                s.sendMessage(g("Bot fill speed set to x" + core.config.fillSpeed));
                return true;
            }
            case "background": {
                if (a.length < 2) { s.sendMessage(g("Background games: " + core.config.backgroundGames)); return true; }
                core.config.backgroundGames = Math.max(0, parseInt(a[1], 0));
                core.plugin.getConfig().set("core.background-games", core.config.backgroundGames);
                core.plugin.saveConfig();
                s.sendMessage(g("Background bot-only games set to " + core.config.backgroundGames));
                return true;
            }
            case "match": {
                if (a.length < 2) { s.sendMessage(g("Real-player matching: " + (core.config.matchRealPlayers ? "on" : "off"))); return true; }
                boolean on = a[1].equalsIgnoreCase("on") || a[1].equalsIgnoreCase("true");
                core.config.matchRealPlayers = on;
                core.plugin.getConfig().set("core.match-real-players", on);
                core.plugin.saveConfig();
                s.sendMessage(g("Real-player matching " + (on ? "enabled" : "disabled") + " (humans "
                        + (on ? "match each other" : "only ever play with bots") + ")"));
                return true;
            }
            case "faketab": {
                if (a.length < 2) {
                    s.sendMessage(g("Lobby fake tab: " + core.config.lobbyFakeTab
                            + (core.config.lobbyFakeTab > 0 ? " (padded; real bots load only in games)" : " (real lobby bots in lobbies)")));
                    return true;
                }
                int n = Math.max(0, parseInt(a[1], -1));
                core.config.lobbyFakeTab = n;
                core.plugin.getConfig().set("core.lobby-fake-tab", n);
                core.plugin.saveConfig();
                if (core.tabList != null) {
                    core.tabList.setLobbyFakeTab(n);
                    for (Player p : Bukkit.getOnlinePlayers()) {
                        if (!CoreUtil.isBot(p)) core.tabList.syncNow(p);
                    }
                }
                if (n <= 0 && core.lobbyBots != null) {
                    // fake padding is off: the real lobby bots return to the configured count in every lobby
                    core.lobbyBots.setCount(core.lobby.lobbyWorld(null), core.config.lobbyBots);
                    for (net.openhypixel.api.game.GameFamily f : net.openhypixel.api.game.GameFamily.values()) {
                        core.lobbyBots.setCount(core.lobby.lobbyWorld(f), core.config.lobbyBots);
                    }
                }
                s.sendMessage(g("Lobby fake tab set to " + n
                        + (n > 0 ? " (lobby tab padded; real bots load only in games)" : " (real lobby bots active)")));
                return true;
            }
            default:
                help(s);
                return true;
        }
    }

    private net.openhypixel.watchdog.AnticheatService anticheat() {
        try {
            net.openhypixel.api.watchdog.WatchdogService ws = OpenHypixel.find(net.openhypixel.api.watchdog.WatchdogService.class);
            if (ws instanceof net.openhypixel.watchdog.WatchdogServiceImpl) return ((net.openhypixel.watchdog.WatchdogServiceImpl) ws).anticheat();
        } catch (Throwable ignored) {}
        return null;
    }

    private void games(CommandSender s) {
        if (core.games.games().isEmpty()) { s.sendMessage(ChatColor.GRAY + "No running games."); return; }
        s.sendMessage(ChatColor.GOLD + "Running games:");
        for (Game game : core.games.games()) {
            int bots = 0;
            for (Player p : game.players()) if (CoreUtil.isBot(p)) bots++;
            int start = game.secondsUntilStart();
            s.sendMessage(ChatColor.YELLOW + game.id() + ChatColor.GRAY + " " + game.type().id() + " " + ChatColor.WHITE + game.mapName()
                    + ChatColor.GRAY + " [" + game.state() + (start >= 0 ? " " + start + "s" : "") + "] "
                    + ChatColor.GREEN + game.players().size() + "/" + game.type().maxPlayers()
                    + ChatColor.GRAY + " (" + bots + " bots, " + game.alivePlayers().size() + " alive)");
        }
    }

    private static void help(CommandSender s) {
        s.sendMessage(ChatColor.GOLD + "OpenHypixel admin:");
        s.sendMessage(ChatColor.YELLOW + "/openhypixel games" + ChatColor.GRAY + " - list running games");
        s.sendMessage(ChatColor.YELLOW + "/openhypixel create <type> [map]" + ChatColor.GRAY + " - create a game");
        s.sendMessage(ChatColor.YELLOW + "/openhypixel start <gameId>" + ChatColor.GRAY + " - fill with bots so it starts");
        s.sendMessage(ChatColor.YELLOW + "/openhypixel fill <type> [n]" + ChatColor.GRAY + " - add bots to the fullest waiting game");
        s.sendMessage(ChatColor.YELLOW + "/openhypixel join <player> <type>" + ChatColor.GRAY + " - queue a player or bot into a game");
        s.sendMessage(ChatColor.YELLOW + "/openhypixel bots <n> [lobby]" + ChatColor.GRAY + " - idle bots in a lobby");
        s.sendMessage(ChatColor.YELLOW + "/openhypixel watch <gameId>" + ChatColor.GRAY + " - spectate a game");
        s.sendMessage(ChatColor.YELLOW + "/openhypixel date [MM/dd/yy|today|2020]" + ChatColor.GRAY + " - scoreboard date");
        s.sendMessage(ChatColor.YELLOW + "/openhypixel rank <player> <rank> [color] | level <player> <n>");
        s.sendMessage(ChatColor.YELLOW + "/openhypixel cheaters <%> | fillspeed <x> | background <n>");
        s.sendMessage(ChatColor.YELLOW + "/openhypixel store | anticheat [args] | banmode <none|real> | health <on|off>");
        s.sendMessage(ChatColor.YELLOW + "/openhypixel countmode <fixed|dynamic|fake> [n] | rotation <on|off>");
        s.sendMessage(ChatColor.YELLOW + "/openhypixel match <on|off>" + ChatColor.GRAY + " - match real players together (off = humans only play with bots)");
        s.sendMessage(ChatColor.YELLOW + "/openhypixel faketab <n>" + ChatColor.GRAY + " - fake players padded into each lobby tab (0 = real lobby bots)");
        s.sendMessage(ChatColor.YELLOW + "/openhypixel build | setspawn | npc <id> | reload");
    }

    private static Integer parseInt(String s, int def) {
        try { return Integer.parseInt(s); } catch (NumberFormatException e) { return def; }
    }

    private static double parseDouble(String s, double def) {
        try { return Double.parseDouble(s); } catch (NumberFormatException e) { return def; }
    }

    private static net.openhypixel.api.game.GameFamily family(String s) {
        String a = s.toLowerCase();
        if (a.startsWith("b")) return net.openhypixel.api.game.GameFamily.BEDWARS;
        if (a.startsWith("s")) return net.openhypixel.api.game.GameFamily.SKYWARS;
        return null;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String label, String[] a) {
        List<String> out = new ArrayList<>();
        if (a.length == 1) {
            for (String x : SUBS) if (x.startsWith(a[0].toLowerCase())) out.add(x);
        } else if (a.length == 2) {
            String sub = a[0].toLowerCase();
            if (sub.equals("create") || sub.equals("fill")) {
                for (GameType t : GameType.values()) if (t.id().startsWith(a[1].toLowerCase())) out.add(t.id());
            } else if (sub.equals("start") || sub.equals("watch")) {
                for (Game game : core.games.games()) if (game.id().toLowerCase().startsWith(a[1].toLowerCase())) out.add(game.id());
            } else if (sub.equals("npc")) {
                for (String id : NpcManager.ids()) if (id.startsWith(a[1].toLowerCase())) out.add(id);
            } else if (sub.equals("rank") || sub.equals("level") || sub.equals("givecoins")) {
                for (Player p : Bukkit.getOnlinePlayers()) if (p.getName().toLowerCase().startsWith(a[1].toLowerCase())) out.add(p.getName());
            } else if (sub.equals("store")) {
                for (String x : Arrays.asList("mode", "infinite", "real")) if (x.startsWith(a[1].toLowerCase())) out.add(x);
            } else if (sub.equals("banmode")) {
                for (String x : Arrays.asList("none", "real")) if (x.startsWith(a[1].toLowerCase())) out.add(x);
            } else if (sub.equals("health")) {
                for (String x : Arrays.asList("on", "off")) if (x.startsWith(a[1].toLowerCase())) out.add(x);
            } else if (sub.equals("countmode")) {
                for (String x : Arrays.asList("fixed", "dynamic", "fake")) if (x.startsWith(a[1].toLowerCase())) out.add(x);
            } else if (sub.equals("rotation")) {
                for (String x : Arrays.asList("on", "off")) if (x.startsWith(a[1].toLowerCase())) out.add(x);
            } else if (sub.equals("match")) {
                for (String x : Arrays.asList("on", "off")) if (x.startsWith(a[1].toLowerCase())) out.add(x);
            } else if (sub.equals("anticheat")) {
                for (String x : Arrays.asList("status", "list", "reset", "lobby", "game", "default", "player", "ban", "health", "reload", "none", "hypixel2020", "openhypixel", "vanilla", "vanilla-edit", "custom")) if (x.startsWith(a[1].toLowerCase())) out.add(x);
            }
        } else if (a.length == 3 && a[0].equalsIgnoreCase("rank")) {
            for (Rank rk : Rank.values()) if (rk.name().toLowerCase().startsWith(a[2].toLowerCase())) out.add(rk.name());
        }
        return out;
    }
}
