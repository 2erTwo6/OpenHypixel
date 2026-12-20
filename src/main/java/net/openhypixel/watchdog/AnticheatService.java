package net.openhypixel.watchdog;

import net.openhypixel.api.OpenHypixel;
import net.openhypixel.api.game.Game;
import net.openhypixel.api.game.GameManager;
import net.openhypixel.api.game.GameType;
import net.openhypixel.api.watchdog.CheckType;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Anticheat mode manager.
 * Built-in profiles: none, hypixel2020, openhypixel, hypixel2026, vanilla, vanilla-edit, custom, nopp.
 * There is ONE shared default profile set (no more separate lobby/game scopes); a server-wide default can be
 * overridden per game type (each /play mode, e.g. bedwars_eight_one or solo_normal). Every player has one personal
 * setting of their own (stored in anticheat-players.yml); players without a personal setting use the shared default
 * (or the per-game override of the mode they are currently in). Multiple modes can be combined.
 */
public final class AnticheatService {
    public enum Mode {
        NONE, HYPIXEL2020, OPENHYPIXEL, HYPIXEL2026, VANILLA, VANILLA_EDIT, CUSTOM, NOPP;

        public String id() { return name().toLowerCase(Locale.ROOT); }

        /**
         * Leaderboard weight of a flag in this mode (anticheat leaderboard mechanism): a flag of +vl counts as
         * +vl * multiplier toward the leaderboard. Vanilla runs almost no checks and is the baseline (0x); the
         * weaker/custom modes weigh less; the strict 2026 profile is the reference (1x).
         */
        public double multiplier() {
            switch (this) {
                case NONE: return 0.0;
                case VANILLA: return 0.0;
                case VANILLA_EDIT: return 0.3;
                case NOPP: return 0.35;
                case HYPIXEL2020: return 0.7;
                case HYPIXEL2026: return 1.0;
                default: return 1.0; // OPENHYPIXEL, CUSTOM
            }
        }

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
    /** Shared server-wide default profiles, used by players without a personal setting (and no per-game override). */
    private volatile EnumSet<Mode> defaultModes;
    /** Per-game overrides (GameType.id() -> profiles); empty = use the shared default for that game. */
    private final Map<String, EnumSet<Mode>> defaultByGame = new ConcurrentHashMap<String, EnumSet<Mode>>();
    /** Per-player personal overrides: ONE setting per player (no lobby/game split). */
    private final Map<UUID, EnumSet<Mode>> playerModes = new ConcurrentHashMap<UUID, EnumSet<Mode>>();
    private volatile boolean requirePermission;
    private volatile boolean banReal;
    /** Anticheat leaderboard mechanism: "multiplier" (one weighted board) or "separate" (one board per mode). */
    private volatile String leaderboardMechanism = "multiplier";
    private volatile EnumSet<CheckType> customChecks = EnumSet.noneOf(CheckType.class);
    private volatile boolean customHoverGap, customBhopGap, customVelocityGap, customNoFallGap, customCritsGap;

    public AnticheatService(JavaPlugin plugin) {
        this.plugin = plugin;
        this.playersFile = new File(plugin.getDataFolder(), "anticheat-players.yml");
        this.defaultModes = EnumSet.of(Mode.OPENHYPIXEL);
        this.requirePermission = false;
        this.banReal = true;
        load();
    }

    // ------------------------------------------------------------------ config

    public void load() {
        plugin.reloadConfig(); // pick up on-disk changes (e.g. fog-of-war) before reading the section
        ConfigurationSection s = plugin.getConfig().getConfigurationSection("anticheat");
        if (s != null) {
            this.requirePermission = s.getBoolean("require-permission", requirePermission);
            // One shared default. New key: anticheat.default. Legacy files: anticheat.game, then anticheat.lobby.
            if (s.isList("default")) {
                this.defaultModes = sanitize(parseModes(s.getStringList("default"), defaultModes));
            } else if (s.isList("game")) {
                this.defaultModes = sanitize(parseModes(s.getStringList("game"), defaultModes));
            } else if (s.isList("lobby")) {
                this.defaultModes = sanitize(parseModes(s.getStringList("lobby"), defaultModes));
            }
            // Per-game overrides: anticheat.per-game.<gameId> = [modes].
            ConfigurationSection pg = s.getConfigurationSection("per-game");
            if (pg != null) {
                defaultByGame.clear();
                for (String key : pg.getKeys(false)) {
                    if (!pg.isList(key)) continue;
                    EnumSet<Mode> m = parseModes(pg.getStringList(key), null);
                    if (m != null && !m.isEmpty()) defaultByGame.put(key.toLowerCase(Locale.ROOT), sanitize(m));
                }
            }
            String bm = s.getString("ban-mode", banReal ? "real" : "none");
            this.banReal = !("none".equalsIgnoreCase(bm) || "off".equalsIgnoreCase(bm) || "false".equalsIgnoreCase(bm));
            this.leaderboardMechanism = normalizeLeaderboard(s.getString("leaderboard", leaderboardMechanism));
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
        plugin.getConfig().set("anticheat.default", modeIds(defaultModes));
        plugin.getConfig().set("anticheat.per-game", null);
        ConfigurationSection pg = plugin.getConfig().createSection("anticheat.per-game");
        for (Map.Entry<String, EnumSet<Mode>> e : defaultByGame.entrySet()) {
            pg.set(e.getKey(), modeIds(e.getValue()));
        }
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
        playerModes.clear();
        if (!playersFile.exists()) return;
        try {
            YamlConfiguration y = YamlConfiguration.loadConfiguration(playersFile);
            ConfigurationSection ps = y.getConfigurationSection("players");
            if (ps == null) return;
            for (String key : ps.getKeys(false)) {
                UUID id;
                try { id = UUID.fromString(key); } catch (Throwable t) { continue; }
                List<String> raw = ps.isList(key + ".modes") ? ps.getStringList(key + ".modes") : null;
                // legacy files stored .lobby / .game separately; the game setting wins (it is the one that mattered)
                if ((raw == null || raw.isEmpty()) && ps.isList(key + ".game")) raw = ps.getStringList(key + ".game");
                if ((raw == null || raw.isEmpty()) && ps.isList(key + ".lobby")) raw = ps.getStringList(key + ".lobby");
                if (raw == null || raw.isEmpty()) continue;
                EnumSet<Mode> m = parseModes(raw, null);
                boolean explicitNone = m.contains(Mode.NONE);
                EnumSet<Mode> s = sanitize(m);
                if (explicitNone || !(s.size() == 1 && s.contains(Mode.NONE))) playerModes.put(id, s);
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
            for (Map.Entry<UUID, EnumSet<Mode>> e : playerModes.entrySet()) {
                Player p = Bukkit.getPlayer(e.getKey());
                if (p != null) y.set("players." + e.getKey() + ".name", p.getName());
                y.set("players." + e.getKey() + ".modes", modeIds(e.getValue()));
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

    /** The shared server-wide default profiles. */
    public EnumSet<Mode> defaultModes() {
        return EnumSet.copyOf(defaultModes);
    }

    /** Default profiles for a game type: its per-game override, else the shared default. */
    public EnumSet<Mode> defaultModes(GameType game) {
        if (game != null) {
            EnumSet<Mode> m = defaultByGame.get(game.id().toLowerCase(Locale.ROOT));
            if (m != null) return EnumSet.copyOf(m);
        }
        return defaultModes();
    }

    /** Set the shared default (game == null) or a per-game override. */
    public boolean setDefaultModes(Collection<Mode> modes) {
        this.defaultModes = sanitize(toSet(modes));
        return true;
    }

    public boolean setDefaultModes(GameType game, Collection<Mode> modes) {
        if (game == null) return setDefaultModes(modes);
        EnumSet<Mode> set = sanitize(toSet(modes));
        defaultByGame.put(game.id().toLowerCase(Locale.ROOT), set);
        return true;
    }

    /** Remove a per-game override so the game falls back to the shared default. */
    public boolean resetDefaultGame(GameType game) {
        return game != null && defaultByGame.remove(game.id().toLowerCase(Locale.ROOT)) != null;
    }

    /** Read-only view of the per-game overrides (gameId -> modes). */
    public Map<String, EnumSet<Mode>> perGameDefaults() {
        return Collections.unmodifiableMap(defaultByGame);
    }

    private static EnumSet<Mode> toSet(Collection<Mode> modes) {
        EnumSet<Mode> set = EnumSet.noneOf(Mode.class);
        if (modes != null) set.addAll(modes);
        if (set.isEmpty()) set.add(Mode.NONE);
        return set;
    }

    /** Set a player's personal setting (one setting, not split by lobby/game). */
    public boolean setPlayerModes(Player p, Collection<Mode> modes) {
        if (p == null) return false;
        EnumSet<Mode> set = sanitize(toSet(modes));
        // The external nopp engine is not installed: never silently pick a profile that does nothing. This covers
        // every entry point (command, menu, config reload) because all of them funnel through here.
        if (set.contains(Mode.NOPP) && !net.openhypixel.bots.ai.util.CheatIntel.noppLoaded()) {
            p.sendMessage(ChatColor.RED + "The nopp anticheat engine is not installed, so 'nopp' is unavailable. "
                    + ChatColor.GRAY + "Pick another profile (e.g. openhypixel or hypixel2026).");
            return false;
        }
        playerModes.put(p.getUniqueId(), set);
        savePlayers();
        syncNopp(p);
        return true;
    }

    /** Clear a player's personal setting (back to the shared default / per-game override). */
    public void resetPlayer(Player p) {
        if (p == null) return;
        if (playerModes.remove(p.getUniqueId()) != null) savePlayers();
        syncNopp(p);
    }

    /** Keep the external nopp anticheat's per-player scan flag in line with the player's chosen mode (opt-in). */
    private void syncNopp(Player p) {
        try { net.openhypixel.bots.ai.util.CheatIntel.setNoppScanned(p, usesNopp(p)); } catch (Throwable ignored) {}
    }

    public boolean hasOverride(Player p) {
        return p != null && playerModes.containsKey(p.getUniqueId());
    }

    /** The player's effective modes: personal override, else the current game's override, else the shared default. */
    public EnumSet<Mode> effectiveModes(Player p) {
        if (p != null) {
            EnumSet<Mode> own = playerModes.get(p.getUniqueId());
            if (own != null) return EnumSet.copyOf(own);
        }
        return defaultModes(currentGameType(p));
    }

    /** The game type the player is in right now (null when not in a game / in the anticheat test world). */
    public GameType currentGameType(Player p) {
        if (p == null) return null;
        GameManager gm = OpenHypixel.find(GameManager.class);
        if (gm == null) return null;
        try {
            Game g = gm.gameOf(p);
            return g == null ? null : g.type();
        } catch (Throwable ignored) {
            return null;
        }
    }

    public String modeList() {
        return joinModes(defaultModes());
    }

    public String effectiveModeList(Player p) {
        return joinModes(effectiveModes(p));
    }

    public String modeList(Player p) {
        return joinModes(effectiveModes(p));
    }

    /** The configured leaderboard mechanism: "multiplier" or "separate". */
    public String leaderboardMechanism() { return leaderboardMechanism; }

    /** True when the leaderboard is split into one board per anticheat mode. */
    public boolean leaderboardSeparate() { return "separate".equals(leaderboardMechanism); }

    private static String normalizeLeaderboard(String raw) {
        if (raw == null) return "multiplier";
        String k = raw.trim().toLowerCase(Locale.ROOT);
        return k.equals("separate") || k.equals("per-mode") || k.equals("permode") ? "separate" : "multiplier";
    }

    private static String joinModes(Collection<Mode> modes) {
        StringBuilder sb = new StringBuilder();
        for (Mode m : modes) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(m.id());
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ legacy aliases (lobby/game scope removed)

    /** @deprecated the lobby/game split is gone: both scopes are the single shared default. */
    @Deprecated
    public EnumSet<Mode> defaultModes(boolean gameScope) { return defaultModes(); }

    /** @deprecated use {@link #setDefaultModes(Collection)}. */
    @Deprecated
    public boolean setDefaultModes(boolean gameScope, Collection<Mode> modes) { return setDefaultModes(modes); }

    /** @deprecated use {@link #setPlayerModes(Player, Collection)}. */
    @Deprecated
    public boolean setPlayerModes(Player p, boolean gameScope, Collection<Mode> modes) { return setPlayerModes(p, modes); }

    /** @deprecated use {@link #resetPlayer(Player)}. */
    @Deprecated
    public boolean resetPlayerScope(Player p, boolean gameScope) { resetPlayer(p); return true; }

    /** @deprecated use {@link #hasOverride(Player)}. */
    @Deprecated
    public boolean hasOverride(Player p, boolean gameScope) { return hasOverride(p); }

    /** @deprecated use {@link #effectiveModes(Player)}. */
    @Deprecated
    public EnumSet<Mode> effectiveModes(Player p, boolean gameScope) { return effectiveModes(p); }

    /** @deprecated use {@link #modeList()}. */
    @Deprecated
    public String modeList(boolean gameScope) { return modeList(); }

    /** @deprecated use {@link #modeList(Player)}. */
    @Deprecated
    public String modeList(Player p, boolean gameScope) { return modeList(p); }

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
        // Bots are directly exempt: checking every bot player loads the server, so the anticheat does not run
        // against them at all (their AI, the callouts and the fog-of-war targeting are unaffected).
        if (net.openhypixel.watchdog.framework.Util.isBot(p)) return false;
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

    /**
     * Whether the Watchdog may physically punish this player (setback / kick / ban) on a flag. A player whose only
     * modes are 'none' and/or 'nopp' is still checked (the violation level is recorded, so the bots' suspicion
     * score can see a cheater even when they switched the anticheat off), but is never pulled back, kicked or
     * banned — 'none' means "don't interfere", not "don't look". Any real profile (hypixel2020, openhypixel,
     * hypixel2026, vanilla, vanilla-edit, custom) punishes as usual.
     */
    public boolean punishes(Player p) {
        if (p == null) return true;
        if (net.openhypixel.watchdog.framework.Util.isBot(p)) return false; // bots are exempt, never punished
        EnumSet<Mode> modes = modesFor(p);
        if (modes.isEmpty()) return true;
        for (Mode m : modes) {
            if (m != Mode.NONE && m != Mode.NOPP) return true;
        }
        return false;
    }

    /** Called when a player joins: keep the nopp scan flag in line with their saved (or default) mode. */
    public void playerJoined(Player p) {
        syncNopp(p);
    }

    /** Legacy 2020 gaps apply only when every selected built-in profile that cares enables the gap. */
    public boolean legacyGap(Player p, String gap) {
        EnumSet<Mode> modes = p == null ? defaultModes() : modesFor(p);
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
        if (net.openhypixel.watchdog.framework.Util.isBot(p)) return false; // bots are exempt, flight is theirs
        EnumSet<Mode> modes = modesFor(p);
        return modes.contains(Mode.VANILLA_EDIT) || modes.contains(Mode.HYPIXEL2020)
                || modes.contains(Mode.OPENHYPIXEL) || modes.contains(Mode.HYPIXEL2026);
    }

    public boolean allowsFlight(Player p) {
        if (p == null) return false;
        if (net.openhypixel.watchdog.framework.Util.isBot(p)) return true; // bots are exempt, may fly freely
        EnumSet<Mode> modes = modesFor(p);
        return modes.contains(Mode.VANILLA) && !noFlight(p);
    }
}
