package net.openhypixel.watchdog;

import net.openhypixel.watchdog.AnticheatService.Mode;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;

/**
 * /anticheat: per-player anticheat mode switching (independent setting per player), server defaults, ban mode,
 * infinite health and reload. Admins can change defaults/ban/health/reload and other players' modes.
 * Whether players need a permission to change their own mode is controlled by anticheat.require-permission.
 */
public final class AnticheatCommand implements CommandExecutor, TabCompleter {
    private static final String P = ChatColor.AQUA + "[AC] " + ChatColor.GRAY;
    private static final List<String> MODES = Arrays.asList(
            "none", "hypixel2020", "openhypixel", "vanilla", "vanilla-edit", "custom");
    private static final List<String> SUBS = Arrays.asList(
            "status", "list", "reset", "lobby", "game", "default", "player", "ban", "health", "reload");

    private final AnticheatService ac;

    public AnticheatCommand(AnticheatService ac) { this.ac = ac; }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("status")) {
            status(sender);
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("list")) { list(sender); return true; }
        if (sub.equals("reload")) {
            if (!requireAdmin(sender)) return true;
            ac.load();
            sender.sendMessage(P + "Anticheat config reloaded. Default lobby: " + ChatColor.WHITE + ac.modeList(false)
                    + ChatColor.GRAY + " | Default game: " + ChatColor.WHITE + ac.modeList(true));
            return true;
        }
        if (sub.equals("ban")) {
            if (!requireAdmin(sender)) return true;
            if (args.length < 2) { sender.sendMessage(P + "Usage: /anticheat ban <none|real>"); return true; }
            String v = args[1].toLowerCase(Locale.ROOT);
            if (v.equals("none") || v.equals("off") || v.equals("false")) {
                ac.setBanReal(false);
                sender.sendMessage(P + "Ban mode: " + ChatColor.YELLOW + "none" + ChatColor.GRAY + " (no bans, cheaters allowed to play).");
            } else if (v.equals("real") || v.equals("on") || v.equals("true")) {
                ac.setBanReal(true);
                sender.sendMessage(P + "Ban mode: " + ChatColor.GREEN + "real" + ChatColor.GRAY + " (Watchdog bans are enforced).");
            } else {
                sender.sendMessage(P + "Usage: /anticheat ban <none|real>");
                return true;
            }
            ac.save();
            return true;
        }
        if (sub.equals("health")) {
            if (!requireAdmin(sender)) return true;
            if (args.length < 2) { sender.sendMessage(P + "Infinite health: " + (ac.infiniteHealth() ? ChatColor.GREEN + "on" : ChatColor.RED + "off")); return true; }
            String v = args[1].toLowerCase(Locale.ROOT);
            boolean on = v.equals("on") || v.equals("true") || v.equals("1");
            ac.setInfiniteHealth(on);
            ac.save();
            sender.sendMessage(P + "Infinite health: " + (on ? ChatColor.GREEN + "on" : ChatColor.RED + "off"));
            return true;
        }
        if (sub.equals("default")) {
            if (!requireAdmin(sender)) return true;
            if (args.length < 3) {
                sender.sendMessage(P + "Default lobby: " + ChatColor.WHITE + ac.modeList(false));
                sender.sendMessage(P + "Default game: " + ChatColor.WHITE + ac.modeList(true));
                sender.sendMessage(P + "Usage: /anticheat default <lobby|game> <modes>");
                return true;
            }
            int sc = scopeOf(args[1]);
            if (sc < 0) { sender.sendMessage(P + "Usage: /anticheat default <lobby|game> <modes>"); return true; }
            boolean gameScope = sc == 1;
            EnumSet<Mode> modes = parseModes(sender, join(args, 2));
            if (modes == null) return true;
            ac.setDefaultModes(gameScope, modes);
            ac.save();
            sender.sendMessage(P + "Default " + (gameScope ? "game" : "lobby") + " mode set to " + ChatColor.GREEN + ac.modeList(gameScope));
            return true;
        }
        if (sub.equals("player")) {
            if (!requireAdmin(sender)) return true;
            if (args.length < 4) {
                sender.sendMessage(P + "Usage: /anticheat player <player> <lobby|game|auto> <modes|reset>");
                return true;
            }
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) { sender.sendMessage(P + ChatColor.RED + "Player not found: " + args[1]); return true; }
            String sc = args[2].toLowerCase(Locale.ROOT);
            boolean auto = sc.equals("auto") || sc.equals("current");
            int scv = auto ? 0 : scopeOf(sc);
            if (!auto && scv < 0) { sender.sendMessage(P + "Usage: /anticheat player <player> <lobby|game|auto> <modes|reset>"); return true; }
            boolean gameScope = auto ? ac.inGame(target) : scv == 1;
            String rest = join(args, 3);
            if (rest.equalsIgnoreCase("reset")) {
                if (auto) ac.resetPlayer(target); else ac.resetPlayerScope(target, gameScope);
                sender.sendMessage(P + target.getName() + "'s " + (auto ? "" : (gameScope ? "game " : "lobby ")) + "anticheat reset to default.");
                return true;
            }
            EnumSet<Mode> modes = parseModes(sender, rest);
            if (modes == null) return true;
            ac.setPlayerModes(target, gameScope, modes);
            sender.sendMessage(P + target.getName() + "'s " + (gameScope ? "game" : "lobby") + " mode set to " + ChatColor.GREEN + ac.modeList(target, gameScope));
            return true;
        }
        if (sub.equals("reset")) {
            if (!(sender instanceof Player)) { sender.sendMessage(P + ChatColor.RED + "Players only. Use /anticheat default <lobby|game> <modes> for server defaults."); return true; }
            if (!requireSwitch(sender)) return true;
            Player p = (Player) sender;
            ac.resetPlayer(p);
            sender.sendMessage(P + "Your personal anticheat setting was reset. Now using default: " + ChatColor.GREEN + ac.effectiveModeList(p));
            return true;
        }
        if (sub.equals("lobby") || sub.equals("game")) {
            boolean gameScope = sub.equals("game");
            if (args.length < 2) {
                if (sender instanceof Player) {
                    Player p = (Player) sender;
                    sender.sendMessage(P + "Your " + sub + " mode: " + ChatColor.WHITE + ac.modeList(p, gameScope)
                            + ChatColor.GRAY + (ac.hasOverride(p, gameScope) ? " (personal)" : " (default)"));
                } else {
                    sender.sendMessage(P + "Default " + sub + " mode: " + ChatColor.WHITE + ac.modeList(gameScope));
                }
                return true;
            }
            if (!(sender instanceof Player)) { sender.sendMessage(P + ChatColor.RED + "Console: use /anticheat default " + sub + " <modes>"); return true; }
            if (!requireSwitch(sender)) return true;
            Player p = (Player) sender;
            String rest = join(args, 1);
            if (rest.equalsIgnoreCase("reset")) {
                ac.resetPlayerScope(p, gameScope);
                sender.sendMessage(P + "Your " + sub + " anticheat setting was reset to default: " + ChatColor.GREEN + ac.modeList(p, gameScope));
                return true;
            }
            EnumSet<Mode> modes = parseModes(sender, rest);
            if (modes == null) return true;
            ac.setPlayerModes(p, gameScope, modes);
            sender.sendMessage(P + "Your " + sub + " anticheat mode set to " + ChatColor.GREEN + ac.modeList(p, gameScope));
            return true;
        }
        if (!(sender instanceof Player)) {
            sender.sendMessage(P + ChatColor.RED + "Console: /anticheat default <lobby|game> <modes> | player <player> ... | ban | health | reload");
            return true;
        }
        if (!requireSwitch(sender)) return true;
        Player p = (Player) sender;
        boolean gameScope = ac.inGame(p);
        EnumSet<Mode> modes = parseModes(sender, join(args, 0));
        if (modes == null) return true;
        ac.setPlayerModes(p, gameScope, modes);
        sender.sendMessage(P + "Your " + (gameScope ? "game" : "lobby") + " anticheat mode set to " + ChatColor.GREEN + ac.modeList(p, gameScope)
                + ChatColor.GRAY + " (personal setting).");
        return true;
    }

    private boolean requireAdmin(CommandSender s) {
        if (ac.isAdmin(s)) return true;
        s.sendMessage(P + ChatColor.RED + "You do not have permission to change anticheat settings.");
        return false;
    }

    private boolean requireSwitch(CommandSender s) {
        if (ac.canSwitch(s)) return true;
        s.sendMessage(P + ChatColor.RED + "You do not have permission to change your anticheat mode (requires "
                + AnticheatService.SWITCH_PERMISSION + " or anticheat.require-permission: false).");
        return false;
    }

    /** 1 = game, 0 = lobby, -1 = invalid. */
    private static int scopeOf(String s) {
        if (s.equalsIgnoreCase("game") || s.equalsIgnoreCase("in-game")) return 1;
        if (s.equalsIgnoreCase("lobby")) return 0;
        return -1;
    }

    /** Parse a comma/plus/space separated mode list. Returns null after reporting an error. */
    private EnumSet<Mode> parseModes(CommandSender s, String raw) {
        EnumSet<Mode> modes = EnumSet.noneOf(Mode.class);
        for (String part : raw.split("[,+ ]+")) {
            if (part.trim().isEmpty()) continue;
            Mode m = Mode.parse(part);
            if (m == null) {
                s.sendMessage(P + ChatColor.RED + "Unknown mode: " + part + ". Modes: " + String.join(", ", MODES));
                return null;
            }
            modes.add(m);
        }
        if (modes.isEmpty()) {
            s.sendMessage(P + "Modes: " + String.join(", ", MODES));
            return null;
        }
        if (modes.contains(Mode.NONE) && modes.size() > 1) {
            s.sendMessage(P + ChatColor.RED + "'none' cannot be combined with other modes.");
            return null;
        }
        return modes;
    }

    private void status(CommandSender s) {
        s.sendMessage(ChatColor.GOLD + "Anticheat status:");
        s.sendMessage(P + "Default lobby: " + ChatColor.WHITE + ac.modeList(false)
                + ChatColor.GRAY + " | Default game: " + ChatColor.WHITE + ac.modeList(true));
        s.sendMessage(P + "Setting permission: " + (ac.requirePermission()
                ? ChatColor.YELLOW + "required (" + AnticheatService.SWITCH_PERMISSION + ")"
                : ChatColor.GREEN + "open (any player can change their own mode)"));
        s.sendMessage(P + "Ban mode: " + (ac.banReal() ? ChatColor.GREEN + "real" : ChatColor.YELLOW + "none")
                + ChatColor.GRAY + " | Infinite health: " + (ac.infiniteHealth() ? ChatColor.GREEN + "on" : ChatColor.RED + "off"));
        if (s instanceof Player) {
            Player p = (Player) s;
            s.sendMessage(P + "You (" + (ac.inGame(p) ? "game" : "lobby") + "): " + ChatColor.WHITE + ac.effectiveModeList(p)
                    + ChatColor.GRAY + (ac.hasOverride(p, ac.inGame(p)) ? " (personal)" : " (default)"));
        }
        s.sendMessage(ChatColor.GRAY + "/anticheat <modes> | lobby <modes|reset> | game <modes|reset> | reset");
        if (ac.isAdmin(s)) {
            s.sendMessage(ChatColor.GRAY + "/anticheat default <lobby|game> <modes> | player <player> <lobby|game|auto> <modes|reset>");
            s.sendMessage(ChatColor.GRAY + "/anticheat ban <none|real> | health <on|off> | reload");
        }
    }

    private void list(CommandSender s) {
        s.sendMessage(ChatColor.GOLD + "Anticheat modes (combine with , or +):");
        s.sendMessage(P + "none" + ChatColor.DARK_GRAY + " - no checks");
        s.sendMessage(P + "hypixel2020" + ChatColor.DARK_GRAY + " - 2020 Watchdog profile (all checks, legacy gaps, no anti-knockback)");
        s.sendMessage(P + "openhypixel" + ChatColor.DARK_GRAY + " - strict profile (all checks incl. anti-knockback / Velocity)");
        s.sendMessage(P + "vanilla" + ChatColor.DARK_GRAY + " - vanilla checks only (flight, creative fly, no fall); flight allowed");
        s.sendMessage(P + "vanilla-edit" + ChatColor.DARK_GRAY + " - vanilla checks, flight blocked (same flight handling as Hypixel2020)");
        s.sendMessage(P + "custom" + ChatColor.DARK_GRAY + " - check list from anticheat.custom.checks");
    }

    private static String join(String[] a, int from) {
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < a.length; i++) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(a[i]);
        }
        return sb.toString();
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<String>();
        if (args.length == 1) {
            List<String> opts = new ArrayList<String>(SUBS);
            opts.addAll(MODES);
            for (String o : opts) if (o.startsWith(args[0].toLowerCase(Locale.ROOT))) out.add(o);
        } else if (args.length == 2 && (args[0].equalsIgnoreCase("ban"))) {
            for (String x : Arrays.asList("none", "real")) if (x.startsWith(args[1].toLowerCase(Locale.ROOT))) out.add(x);
        } else if (args.length == 2 && args[0].equalsIgnoreCase("health")) {
            for (String x : Arrays.asList("on", "off")) if (x.startsWith(args[1].toLowerCase(Locale.ROOT))) out.add(x);
        } else if (args.length == 2 && args[0].equalsIgnoreCase("default")) {
            for (String x : Arrays.asList("lobby", "game")) if (x.startsWith(args[1].toLowerCase(Locale.ROOT))) out.add(x);
        } else if (args.length == 2 && args[0].equalsIgnoreCase("player")) {
            for (Player p : Bukkit.getOnlinePlayers()) if (p.getName().toLowerCase(Locale.ROOT).startsWith(args[1].toLowerCase(Locale.ROOT))) out.add(p.getName());
        } else if (args.length == 3 && args[0].equalsIgnoreCase("player")) {
            for (String x : Arrays.asList("lobby", "game", "auto", "reset")) if (x.startsWith(args[2].toLowerCase(Locale.ROOT))) out.add(x);
        } else if ((args.length == 2 && (args[0].equalsIgnoreCase("lobby") || args[0].equalsIgnoreCase("game")))
                || args.length > 2) {
            List<String> opts = new ArrayList<String>(MODES);
            opts.add("reset");
            for (String o : opts) if (o.startsWith(args[args.length - 1].toLowerCase(Locale.ROOT))) out.add(o);
        }
        return out;
    }
}
