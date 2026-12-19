package net.openhypixel.watchdog;

import net.openhypixel.api.OpenHypixel;
import net.openhypixel.api.game.Game;
import net.openhypixel.api.game.GameManager;
import net.openhypixel.api.watchdog.CheckType;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Anticheat mode manager.
 * Built-in profiles: none, hypixel2020, openhypixel, vanilla, vanilla-edit, custom.
 * Every player has their own independent setting (lobby and game scope, stored in anticheat-players.yml); players
 * without a personal setting use the configured defaults. Multiple modes can be combined for one scope.
 */
public final class AnticheatService {
    public enum Mode {
        NONE, HYPIXEL2020, OPENHYPIXEL, HYPIXEL2026, VANILLA, VANILLA_EDIT, CUSTOM, NOPP;

        public String id() { return name().toLowerCase(Locale.ROOT); }

        public static Mode parse(String raw) {
            if (raw == null) return null;
            String k = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
            if (k.equals("VANILLAEDIT") || k.equals("VANILLA_FAST")) k = "VANILLA_EDIT";
            if (k.equals("WATCHDOG") || k.equals("2020") || k.equals("HYPIXEL_2020")) k = "HYPIXEL2020";
            if (k.equals("H26") || k.equals("2026") || k.equals("HYPIXEL_2026")) k = "HYPIXEL2026";
            if (k.equals("STRICT") || k.equals("1_8_9") || k.equals("189")) k = "OPENHYPIXEL";
            if (k.equals("OFF") || k.equals("DISABLED")) k = "NONE";
            for (Mode m : values()) if (m.name().equals(k)) return m;
            return null;
        }
    }

    public static final String ADMIN_PERMISSION = "openhypixel.admin";
    public static final String SWITCH_PERMISSION = "openhypixel.anticheat";

    /** Built-in strict/full profiles that provide every check (Hypixel2026 also includes the rebuilt 2026 checks). */
    private static final EnumSet<Mode> FULL = EnumSet.of(Mode.HYPIXEL2020, Mode.OPENHYPIXEL, Mode.HYPIXEL2026);
    /** Vanilla profiles: only the basic movement checks (flying, creative fly, no fall). */
    private static final EnumSet<CheckType> VANILLA_CHECKS = EnumSet.of(
            CheckType.MOVING_SURVIVALFLY, CheckType.MOVING_CREATIVEFLY, CheckType.MOVING_NOFALL);
    /** Hypixel2026 checks: detect the cheats of a 2026 hack client (HitBox, BackTrack, multi-target KillAura,
     * GhostHand, Nuker and ChestAura), rebuilt from the client's own behaviour. They run whenever a full profile
     * is active: hypixel2026 itself (and, through FULL, hypixel2020 and openhypixel). */
    private static final EnumSet<CheckType> H26_CHECKS = EnumSet.of(
            CheckType.FIGHT_HITBOX, CheckType.FIGHT_BACKTRACK, CheckType.FIGHT_MULTITARGET,
            CheckType.FIGHT_GHOSTHAND, CheckType.BLOCKBREAK_NUKER, CheckType.INVENTORY_CHESTAURA);
    /**
     * Checks deliberately removed from the Hypixel2026 profile (a deliberate weakening): the InvManager ("backpack
     * sorter") and ChestStealer modules act through fast container clicks, so FastClick and ChestAura are disabled
     * only for hypixel2026. Every other profile (hypixel2020, openhypixel, vanilla, custom) keeps them.
     */
    private static final EnumSet<CheckType> H26_REMOVED_CHECKS = EnumSet.of(
            CheckType.INVENTORY_FASTCLICK, CheckType.INVENTORY_CHESTAURA);

    private final JavaPlugin plugin;
    private final File playersFile;
    /** Default (server-wide) profiles used by players without a personal setting. */
    private volatile EnumSet<Mode> defaultLobbyModes;
    private volatile EnumSet<Mode> defaultGameModes;
    /** Per-player independent overrides. */
    private final Map<UUID, EnumSet<Mode>> playerLobby = new ConcurrentHashMap<UUID, EnumSet<Mode>>();
    private final Map<UUID, EnumSet<Mode>> playerGame = new ConcurrentHashMap<UUID, EnumSet<Mode>>();
    private volatile boolean requirePermission;
    private volatile boolean banReal;
    private volatile EnumSet<CheckType> customChecks = EnumSet.noneOf(CheckType.class);
    private volatile boolean customHoverGap, customBhopGap, customVelocityGap, customNoFallGap, customCritsGap;

    public AnticheatService(JavaPlugin plugin) {
        this.plugin = plugin;
        this.playersFile = new File(plugin.getDataFolder(), "anticheat-players.yml");
        // Defaults are the same for the lobby and every game; they can still be changed per scope later.
        this.defaultLobbyModes = EnumSet.of(Mode.OPENHYPIXEL);
        this.defaultGameModes = EnumSet.of(Mode.OPENHYPIXEL);
        this.requirePermission = false;
        this.banReal = true;
        load();
    }

    // ------------------------------------------------------------------ config

    public void load() {
        ConfigurationSection s = plugin.getConfig().getConfigurationSection("anticheat");
        if (s != null) {
            this.requirePermission = s.getBoolean("require-permission", requirePermission);
            EnumSet<Mode> lm = parseModes(s.getStringList("lobby"), defaultLobbyModes);
            EnumSet<Mode> gm = parseModes(s.getStringList("game"), defaultGameModes);
            this.defaultLobbyModes = sanitize(lm);
            // The lobby and the games start with the same default; an explicit `anticheat.game` overrides it.
            this.defaultGameModes = sanitize(gm);
            String bm = s.getString("ban-mode", banReal ? "real" : "none");
            this.banReal = !("none".equalsIgnoreCase(bm) || "off".equalsIgnoreCase(bm) || "false".equalsIgnoreCase(bm));
            ConfigurationSection c = s.getConfigurationSection("custom");
            if (c != null) {
                EnumSet<CheckType> checks = EnumSet.noneOf(CheckType.class);
                for (String name : c.getStringList("checks")) {
                    CheckType t = parseCheck(name);
                    if (t != null) checks.add(t);
                }
                if (!checks.isEmpty()) customChecks = checks;
                customHoverGap = c.getBoolean("legacy-hover-gap", customHoverGap);
                customBhopGap = c.getBoolean("legacy-bhop-gap", customBhopGap);
                customVelocityGap = c.getBoolean("legacy-velocity-gap", customVelocityGap);
                customNoFallGap = c.getBoolean("legacy-nofall-gap", customNoFallGap);
                customCritsGap = c.getBoolean("legacy-crits-gap", customCritsGap);
            }
        }
        loadPlayers();
    }

    private static CheckType parseCheck(String s) {
        if (s == null) return null;
        String k = s.trim().toUpperCase(Locale.ROOT);
        for (CheckType t : CheckType.values()) {
            if (t.name().equals(k) || t.name().endsWith("_" + k)) return t;
        }
        return null;
    }

    private EnumSet<Mode> parseModes(List<String> raw, EnumSet<Mode> fallback) {
        if (raw == null || raw.isEmpty()) {
            if (fallback == null) return EnumSet.noneOf(Mode.class);
            return EnumSet.copyOf(fallback);
        }
        EnumSet<Mode> out = EnumSet.noneOf(Mode.class);
        for (String entry : raw) {
            if (entry == null) continue;
            for (String part : entry.split("[,+ ]+")) {
                if (part.trim().isEmpty()) continue;
                Mode m = Mode.parse(part);
                if (m != null) out.add(m);
            }
        }
        if (out.isEmpty()) out.add(Mode.NONE);
        return out;
    }

    /** Normalise a mode set: "none" stands alone and an empty set falls back to "none". */
    private EnumSet<Mode> sanitize(EnumSet<Mode> modes) {
        EnumSet<Mode> out = EnumSet.noneOf(Mode.class);
        if (modes != null) out.addAll(modes);
        if (out.contains(Mode.NONE) || out.isEmpty()) {
            out.clear();
            out.add(Mode.NONE);
        }
        return out;
    }

    public boolean save() {
        plugin.getConfig().set("anticheat.lobby", modeIds(defaultLobbyModes));
        plugin.getConfig().set("anticheat.game", modeIds(defaultGameModes));
        plugin.getConfig().set("anticheat.require-permission", requirePermission);
        plugin.getConfig().set("anticheat.ban-mode", banReal ? "real" : "none");
        try { plugin.saveConfig(); } catch (Throwable ignored) { return false; }
        return true;
    }

    private static List<String> modeIds(Collection<Mode> modes) {
        List<String> out = new ArrayList<String>();
        for (Mode m : modes) out.add(m.id());
        return out;
    }

    // ------------------------------------------------------------------ per-player persistence

    private void loadPlayers() {
        playerLobby.clear();
        playerGame.clear();
        if (!playersFile.exists()) return;
        try {
            YamlConfiguration y = YamlConfiguration.loadConfiguration(playersFile);
            ConfigurationSection ps = y.getConfigurationSection("players");
            if (ps == null) return;
            for (String key : ps.getKeys(false)) {
                UUID id;
                try { id = UUID.fromString(key); } catch (Throwable t) { continue; }
                List<String> rawLobby = ps.isList(key + ".lobby") ? ps.getStringList(key + ".lobby") : null;
                if (rawLobby != null && !rawLobby.isEmpty()) {
                    EnumSet<Mode> m = parseModes(rawLobby, null);
                    boolean explicitNone = m.contains(Mode.NONE);
                    EnumSet<Mode> s = sanitize(m);
                    if (explicitNone || !(s.size() == 1 && s.contains(Mode.NONE))) playerLobby.put(id, s);
                }
                List<String> rawGame = ps.isList(key + ".game") ? ps.getStringList(key + ".game") : null;
                if (rawGame != null && !rawGame.isEmpty()) {
                    EnumSet<Mode> m = parseModes(rawGame, null);
                    boolean explicitNone = m.contains(Mode.NONE);
                    EnumSet<Mode> s = sanitize(m);
                    if (explicitNone || !(s.size() == 1 && s.contains(Mode.NONE))) playerGame.put(id, s);
                }
            }
        } catch (Throwable t) {
            plugin.getLogger().warning("[anticheat] Failed to read anticheat-players.yml: " + t.getMessage());
        }
    }

    private void savePlayers() {
        try {
            File dir = playersFile.getParentFile();
            if (dir != null && !dir.exists()) dir.mkdirs();
            YamlConfiguration y = new YamlConfiguration();
            java.util.Set<UUID> ids = new java.util.HashSet<UUID>();
            ids.addAll(playerLobby.keySet());
            ids.addAll(playerGame.keySet());
            for (UUID id : ids) {
                EnumSet<Mode> l = playerLobby.get(id);
                EnumSet<Mode> g = playerGame.get(id);
                Player p = Bukkit.getPlayer(id);
                if (p != null) y.set("players." + id + ".name", p.getName());
                if (l != null) y.set("players." + id + ".lobby", modeIds(l));
                if (g != null) y.set("players." + id + ".game", modeIds(g));
            }
            y.save(playersFile);
        } catch (Throwable t) {
            plugin.getLogger().warning("[anticheat] Failed to save anticheat-players.yml: " + t.getMessage());
        }
    }

    // ------------------------------------------------------------------ state

    public boolean requirePermission() { return requirePermission; }
    public void setRequirePermission(boolean v) { this.requirePermission = v; }
    public boolean banReal() { return banReal; }
    public void setBanReal(boolean real) { this.banReal = real; }

    /** True if this sender may change their own anticheat mode (admin, or any player when require-permission is off). */
    public boolean canSwitch(CommandSender sender) {
        if (sender == null) return false;
        if (!(sender instanceof Player)) return true;
        if (isAdmin(sender)) return true;
        if (!requirePermission) return true;
        return sender.hasPermission(SWITCH_PERMISSION);
    }

    /** True if this sender may change defaults, ban mode, infinite health, reload or other players' modes. */
    public boolean isAdmin(CommandSender sender) {
        if (sender == null) return false;
        if (!(sender instanceof Player)) return true;
        return sender.isOp() || sender.hasPermission(ADMIN_PERMISSION);
    }

    /** Server default profiles for one scope. The lobby and game defaults start out identical. */
    public EnumSet<Mode> defaultModes(boolean gameScope) {
        return EnumSet.copyOf(gameScope ? defaultGameModes : defaultLobbyModes);
    }

    public boolean setDefaultModes(boolean gameScope, Collection<Mode> modes) {
        EnumSet<Mode> set = EnumSet.noneOf(Mode.class);
        if (modes != null) set.addAll(modes);
        if (set.isEmpty()) set.add(Mode.NONE);
        set = sanitize(set);
        if (gameScope) defaultGameModes = set; else defaultLobbyModes = set;
        return true;
    }

    /** Personal independent setting for one scope (lobby or game). */
    public boolean setPlayerModes(Player p, boolean gameScope, Collection<Mode> modes) {
        if (p == null) return false;
        EnumSet<Mode> set = EnumSet.noneOf(Mode.class);
        if (modes != null) set.addAll(modes);
        if (set.isEmpty()) set.add(Mode.NONE);
        set = sanitize(set);
        if (gameScope) playerGame.put(p.getUniqueId(), set); else playerLobby.put(p.getUniqueId(), set);
        savePlayers();
        syncNopp(p);
        return true;
    }

    /** Clear a player's personal override for one scope (back to the server default). */
    public boolean resetPlayerScope(Player p, boolean gameScope) {
        if (p == null) return false;
        boolean removed = gameScope ? playerGame.remove(p.getUniqueId()) != null : playerLobby.remove(p.getUniqueId()) != null;
        if (removed) savePlayers();
        syncNopp(p);
        return removed;
    }

    /** Clear both personal overrides for a player. */
    public void resetPlayer(Player p) {
        if (p == null) return;
        boolean a = playerLobby.remove(p.getUniqueId()) != null;
        boolean b = playerGame.remove(p.getUniqueId()) != null;
        if (a || b) savePlayers();
        syncNopp(p);
    }

    /** Keep the external nopp anticheat's per-player scan flag in line with the player's chosen mode (opt-in). */
    private void syncNopp(Player p) {
        try { net.openhypixel.bots.ai.util.CheatIntel.setNoppScanned(p, usesNopp(p)); } catch (Throwable ignored) {}
    }

    public boolean hasOverride(Player p, boolean gameScope) {
        if (p == null) return false;
        return (gameScope ? playerGame : playerLobby).containsKey(p.getUniqueId());
    }

    /** The player's effective modes for the requested scope: personal override, else the server default. */
    public EnumSet<Mode> effectiveModes(Player p, boolean gameScope) {
        if (p != null) {
            EnumSet<Mode> own = (gameScope ? playerGame : playerLobby).get(p.getUniqueId());
            if (own != null) return EnumSet.copyOf(own);
        }
        return defaultModes(gameScope);
    }

    /** The player's effective modes for the scope they are currently in. */
    public EnumSet<Mode> effectiveModes(Player p) {
        return effectiveModes(p, p != null && inGame(p));
    }

    public String modeList(boolean gameScope) {
        return joinModes(defaultModes(gameScope));
    }

    public String effectiveModeList(Player p) {
        return joinModes(effectiveModes(p));
    }

    public String modeList(Player p, boolean gameScope) {
        return joinModes(effectiveModes(p, gameScope));
    }

    private static String joinModes(Collection<Mode> modes) {
        StringBuilder sb = new StringBuilder();
        for (Mode m : modes) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(m.id());
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ scope lookup

    public boolean inGame(Player p) {
        if (p == null || p.getWorld() == null) return false;
        // The anticheat test server is a "game" scope too: it must apply the full profile (no lobby/op flight
        // exemption), exactly like a real match would.
        if (p.getWorld().getName().equalsIgnoreCase(net.openhypixel.core.actest.ACTestService.WORLD_NAME)) return true;
        GameManager gm = OpenHypixel.find(GameManager.class);
        if (gm == null) return false;
        try {
            // Thread-safe world lookup: the moving checks call allowsCheck()/inGame() from Netty threads, where
            // gameOf() iterates a non-concurrent map and can fail (which would silently fall back to the lobby
            // scope and make an in-game /anticheat switch appear to "not work"). The world map is concurrent.
            if (gm instanceof net.openhypixel.core.game.GameManagerImpl) {
                net.openhypixel.core.game.GameManagerImpl gmi = (net.openhypixel.core.game.GameManagerImpl) gm;
                if (gmi.gameByWorld(p.getWorld()) != null) return true;
                // A shared pre-game waiting world is not the game's own world: the viewer is still in the game
                // scope, so flight (and the rest of the profile) applies there too.
                return gmi.gameOf(p) != null;
            }
            return gm.gameOf(p) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private EnumSet<Mode> modesFor(Player p) {
        return effectiveModes(p);
    }

    // ------------------------------------------------------------------ check filter

    /** True if the internal framework should run this check for this player right now. */
    public boolean allows(Player p, CheckType t) {
        if (p == null || t == null) return true;
        EnumSet<Mode> modes = modesFor(p);
        for (Mode m : modes) {
            // 'none' is NOT a bypass: turning the anticheat off must not stop our own checks, or a player who
            // switches to none is simply never flagged (the bot score would read 0 and never call them out).
            // Same for nopp: the external anticheat is unreliable and covers few checks, so our own checks keep
            // running and the suspicion score is built from them alone (nopp is not added to the score).
            if (m == Mode.NONE || m == Mode.NOPP) return true;
            // Hypixel2026 is deliberately weakened: the InvManager / ChestStealer container-click checks are off.
            if (m == Mode.HYPIXEL2026 && H26_REMOVED_CHECKS.contains(t)) continue;
            if (FULL.contains(m)) return true;
            if (m == Mode.VANILLA || m == Mode.VANILLA_EDIT) {
                if (VANILLA_CHECKS.contains(t)) return true;
            } else if (m == Mode.CUSTOM) {
                if (customChecks.contains(t)) return true;
            }
        }
        return false;
    }

    /** True when the player has opted into the external nopp anticheat (OpenHypixel /anticheat nopp). */
    public boolean usesNopp(Player p) {
        return p != null && modesFor(p).contains(Mode.NOPP);
    }

    /** Called when a player joins: keep the nopp scan flag in line with their saved (or default) mode. */
    public void playerJoined(Player p) {
        syncNopp(p);
    }

    /** Legacy 2020 gaps apply only when every selected built-in profile that cares enables the gap. */
    public boolean legacyGap(Player p, String gap) {
        EnumSet<Mode> modes = p == null ? defaultGameModes : modesFor(p);
        boolean any = false;
        for (Mode m : modes) {
            Boolean v = gapFor(m, gap);
            if (v == null) continue;
            if (!v) return false;
            any = true;
        }
        return any;
    }

    private Boolean gapFor(Mode m, String gap) {
        switch (m) {
            case HYPIXEL2020: return Boolean.TRUE;
            case OPENHYPIXEL: case HYPIXEL2026: case VANILLA: case VANILLA_EDIT: return Boolean.FALSE;
            case CUSTOM:
                if ("hover".equals(gap)) return customHoverGap;
                if ("bhop".equals(gap)) return customBhopGap;
                if ("velocity".equals(gap)) return customVelocityGap;
                if ("nofall".equals(gap)) return customNoFallGap;
                if ("crits".equals(gap)) return customCritsGap;
                return null;
            default: return null;
        }
    }

    /** Vanilla (Edit), Hypixel2026 and the full profiles forbid flight; plain Vanilla lets players fly. */
    public boolean noFlight(Player p) {
        if (p == null) return false;
        EnumSet<Mode> modes = modesFor(p);
        return modes.contains(Mode.VANILLA_EDIT) || modes.contains(Mode.HYPIXEL2020)
                || modes.contains(Mode.OPENHYPIXEL) || modes.contains(Mode.HYPIXEL2026);
    }

    public boolean allowsFlight(Player p) {
        if (p == null) return false;
        EnumSet<Mode> modes = modesFor(p);
        return modes.contains(Mode.VANILLA) && !noFlight(p);
    }
}
