package net.openhypixel.watchdog;

import net.openhypixel.api.game.GameType;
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
import java.util.Map;

/**
 * /anticheat: one shared server default (optionally overridden per game type), one personal setting per player,
 * ban mode and reload. Admins can change the shared/per-game defaults, ban/reload and other players' settings.
 * Whether players need a permission to change their own setting is controlled by anticheat.require-permission.
 */
public final class AnticheatCommand implements CommandExecutor, TabCompleter {
    private static final String P = ChatColor.AQUA + "[AC] " + ChatColor.GRAY;
    private static final List<String> MODES = Arrays.asList(
            "none", "hypixel2020", "openhypixel", "hypixel2026", "vanilla", "vanilla-edit", "custom", "nopp");
    private static final List<String> SUBS = Arrays.asList(
            "status", "list", "reset", "default", "game", "player", "ban", "reload");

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
            sender.sendMessage(P + "Anticheat config reloaded. Default: " + ChatColor.WHITE + ac.modeList());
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
        if (sub.equals("default") || sub.equals("game")) {
            // /anticheat default <modes>            -> set the shared server default
            // /anticheat default <gameType> <modes> -> set a per-game default (overrides the shared one)
            // /anticheat default reset <gameType>   -> remove a per-game override (back to the shared default)
            if (!requireAdmin(sender)) return true;
            if (args.length < 2) {
                sender.sendMessage(P + "Shared default: " + ChatColor.WHITE + ac.modeList());
                sender.sendMessage(P + "Usage: /anticheat default <modes> | default <gameType> <modes> | default reset <gameType>");
                return true;
            }
            if (args[1].equalsIgnoreCase("reset")) {
                GameType g = args.length >= 3 ? GameType.byId(args[2]) : null;
                if (g == null) { sender.sendMessage(P + ChatColor.RED + "Unknown game type. Types: " + gameTypes()); return true; }
                boolean removed = ac.resetDefaultGame(g);
                ac.save();
                sender.sendMessage(P + (removed ? "Per-game default removed for " + g.id() + " (back to shared default)."
                        : "No per-game default was set for " + g.id() + "."));
                return true;
            }
            GameType g = GameType.byId(args[1]);
            if (g == null) {
                // no game type: /anticheat default <modes> (shared default)
                EnumSet<Mode> modes = parseModes(sender, join(args, 1));
                if (modes == null) return true;
                ac.setDefaultModes(modes);
                ac.save();
                sender.sendMessage(P + "Shared default set to " + ChatColor.GREEN + ac.modeList());
                return true;
            }
            if (args.length < 3) { sender.sendMessage(P + "Usage: /anticheat default <gameType> <modes>"); return true; }
            EnumSet<Mode> modes = parseModes(sender, join(args, 2));
            if (modes == null) return true;
            ac.setDefaultModes(g, modes);
            ac.save();
            sender.sendMessage(P + "Default for " + g.id() + " set to " + ChatColor.GREEN + join(modes));
            return true;
        }
        if (sub.equals("player")) {
            if (!requireAdmin(sender)) return true;
            if (args.length < 3) {
                sender.sendMessage(P + "Usage: /anticheat player <player> <modes|reset>");
                return true;
            }
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) { sender.sendMessage(P + ChatColor.RED + "Player not found: " + args[1]); return true; }
            String rest = join(args, 2);
            if (rest.equalsIgnoreCase("reset")) {
                ac.resetPlayer(target);
                sender.sendMessage(P + target.getName() + "'s personal anticheat setting reset to default.");
                return true;
            }
            EnumSet<Mode> modes = parseModes(sender, rest);
            if (modes == null) return true;
            ac.setPlayerModes(target, modes);
            sender.sendMessage(P + target.getName() + "'s personal setting set to " + ChatColor.GREEN + join(modes));
            return true;
        }
        if (sub.equals("reset")) {
            if (!(sender instanceof Player)) { sender.sendMessage(P + ChatColor.RED + "Players only. Use /anticheat default <modes> for the server default."); return true; }
            if (!requireSwitch(sender)) return true;
            Player p = (Player) sender;
            if (blockedInGame(p)) return true;
            ac.resetPlayer(p);
            sender.sendMessage(P + "Your personal anticheat setting was reset. Now using: " + ChatColor.GREEN + ac.effectiveModeList(p));
            return true;
        }
        if (!(sender instanceof Player)) {
            sender.sendMessage(P + ChatColor.RED + "Console: /anticheat default [gameType] <modes> | player <player> ... | ban | reload");
            return true;
        }
        if (!requireSwitch(sender)) return true;
        Player p = (Player) sender;
        if (blockedInGame(p)) return true;
        EnumSet<Mode> modes = parseModes(sender, join(args, 0));
        if (modes == null) return true;
        ac.setPlayerModes(p, modes);
        sender.sendMessage(P + "Your personal anticheat mode set to " + ChatColor.GREEN + join(modes)
                + ChatColor.GRAY + " (personal setting; shared/per-game defaults still apply to others).");
        return true;
    }

    /**
     * The anticheat profile must be chosen in the lobby: inside a match it is frozen, so a player cannot switch to
     * "none" (or any other profile) mid-fight to fly/cheat. A game counts as "in progress" while the player is in
     * any running game instance (not the lobby worlds / anticheat test server).
     */
    private boolean blockedInGame(Player p) {
        GameType gt = ac.currentGameType(p);
        if (gt == null) return false;
        p.sendMessage(P + ChatColor.RED + "You can only change your anticheat mode in the lobby, not during a game."
                + ChatColor.GRAY + " Leave the game first, or an admin can change it via /anticheat player <you> <modes>.");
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
        if (modes.contains(Mode.NOPP) && !net.openhypixel.bots.ai.util.CheatIntel.noppLoaded()) {
            s.sendMessage(P + ChatColor.RED + "Nopp anticheat is not installed or not loaded. Download it here: "
                    + ChatColor.YELLOW + "https://github.com/848488489-ff/Nopp-AntiCheat");
            return null;
        }
        return modes;
    }

    private static String join(EnumSet<Mode> modes) {
        StringBuilder sb = new StringBuilder();
        for (Mode m : modes) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(m.id());
        }
        return sb.toString();
    }

    private static String gameTypes() {
        StringBuilder sb = new StringBuilder();
        for (GameType g : GameType.values()) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(g.id());
        }
        return sb.toString();
    }

    private void status(CommandSender s) {
        s.sendMessage(ChatColor.GOLD + "Anticheat status:");
        s.sendMessage(P + "Shared default: " + ChatColor.WHITE + ac.modeList());
        Map<String, EnumSet<Mode>> pg = ac.perGameDefaults();
        if (pg.isEmpty()) {
            s.sendMessage(P + ChatColor.GRAY + "Per-game defaults: none (every mode uses the shared default).");
        } else {
            s.sendMessage(P + "Per-game defaults: " + ChatColor.WHITE + join(pg));
        }
        s.sendMessage(P + "Setting permission: " + (ac.requirePermission()
                ? ChatColor.YELLOW + "required (" + AnticheatService.SWITCH_PERMISSION + ")"
                : ChatColor.GREEN + "open (any player can change their own mode)"));
        s.sendMessage(P + "Ban mode: " + (ac.banReal() ? ChatColor.GREEN + "real" : ChatColor.YELLOW + "none"));
        if (s instanceof Player) {
            Player p = (Player) s;
            GameType gt = ac.currentGameType(p);
            s.sendMessage(P + "You (" + (gt != null ? gt.id() : "not in a game") + "): " + ChatColor.WHITE + ac.effectiveModeList(p)
                    + ChatColor.GRAY + (ac.hasOverride(p) ? " (personal)" : " (default)"));
        }
        s.sendMessage(ChatColor.GRAY + "/anticheat <modes> | reset | status");
        if (ac.isAdmin(s)) {
            s.sendMessage(ChatColor.GRAY + "/anticheat default <modes> | default <gameType> <modes> | default reset <gameType>");
            s.sendMessage(ChatColor.GRAY + "/anticheat player <player> <modes|reset> | ban <none|real> | reload");
        }
    }

    private static String join(Map<String, EnumSet<Mode>> pg) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, EnumSet<Mode>> e : pg.entrySet()) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(e.getKey()).append("=").append(join(e.getValue()));
        }
        return sb.toString();
    }

    private void list(CommandSender s) {
        s.sendMessage(ChatColor.GOLD + "Anticheat modes (combine with , or +):");
        s.sendMessage(P + "none" + ChatColor.DARK_GRAY + " - no physical punishment (recorded; a player on 'none' is still checked, never pulled back/kicked)");
        s.sendMessage(P + "hypixel2020" + ChatColor.DARK_GRAY + " - 2020 Watchdog profile (all checks, legacy gaps, no anti-knockback)");
        s.sendMessage(P + "openhypixel" + ChatColor.DARK_GRAY + " - strict profile (all checks incl. anti-knockback / Velocity)");
        s.sendMessage(P + "hypixel2026" + ChatColor.DARK_GRAY + " - Hypixel2026 profile: rebuilt from a 2026 hack client (HitBox, BackTrack, multi-target KillAura, GhostHand, Nuker, ChestAura)");
        s.sendMessage(P + "vanilla" + ChatColor.DARK_GRAY + " - vanilla checks only (flight, creative fly, no fall); flight allowed");
        s.sendMessage(P + "vanilla-edit" + ChatColor.DARK_GRAY + " - vanilla checks, flight blocked (same flight handling as Hypixel2020)");
        s.sendMessage(P + "custom" + ChatColor.DARK_GRAY + " - check list from anticheat.custom.checks");
        s.sendMessage(P + "nopp" + ChatColor.DARK_GRAY + " - external nopp anticheat (opt-in; our checks still run and stay the suspicion score basis; needs Nopp 1.0.3+)");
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
        } else if (args.length == 2 && args[0].equalsIgnoreCase("ban")) {
            for (String x : Arrays.asList("none", "real")) if (x.startsWith(args[1].toLowerCase(Locale.ROOT))) out.add(x);
        } else if (args.length == 2 && (args[0].equalsIgnoreCase("default") || args[0].equalsIgnoreCase("game"))) {
            for (String x : gameTypeIds()) if (x.startsWith(args[1].toLowerCase(Locale.ROOT))) out.add(x);
            for (String x : MODES) if (x.startsWith(args[1].toLowerCase(Locale.ROOT))) out.add(x);
            if ("reset".startsWith(args[1].toLowerCase(Locale.ROOT))) out.add("reset");
        } else if (args.length == 3 && args[0].equalsIgnoreCase("default")) {
            for (String x : MODES) if (x.startsWith(args[2].toLowerCase(Locale.ROOT))) out.add(x);
        } else if (args.length == 3 && args[0].equalsIgnoreCase("game")) {
            for (String x : gameTypeIds()) if (x.startsWith(args[2].toLowerCase(Locale.ROOT))) out.add(x);
            for (String x : MODES) if (x.startsWith(args[2].toLowerCase(Locale.ROOT))) out.add(x);
            if ("reset".startsWith(args[2].toLowerCase(Locale.ROOT))) out.add("reset");
        } else if (args.length == 2 && args[0].equalsIgnoreCase("player")) {
            for (Player p : Bukkit.getOnlinePlayers()) if (p.getName().toLowerCase(Locale.ROOT).startsWith(args[1].toLowerCase(Locale.ROOT))) out.add(p.getName());
        } else if (args.length >= 3 && args[0].equalsIgnoreCase("player")) {
            List<String> opts = new ArrayList<String>(MODES);
            opts.add("reset");
            for (String o : opts) if (o.startsWith(args[args.length - 1].toLowerCase(Locale.ROOT))) out.add(o);
        } else {
            List<String> opts = new ArrayList<String>(MODES);
            for (String o : opts) if (o.startsWith(args[args.length - 1].toLowerCase(Locale.ROOT))) out.add(o);
        }
        return out;
    }

    private static List<String> gameTypeIds() {
        List<String> out = new ArrayList<String>();
        for (GameType g : GameType.values()) out.add(g.id());
        return out;
    }
}
