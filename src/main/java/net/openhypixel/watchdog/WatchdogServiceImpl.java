package net.openhypixel.watchdog;

import net.openhypixel.api.watchdog.CheckType;
import net.openhypixel.api.watchdog.WatchdogFlagEvent;
import net.openhypixel.api.watchdog.WatchdogService;
import net.openhypixel.watchdog.alerts.AlertManager;
import net.openhypixel.watchdog.alerts.WatchdogLog;
import net.openhypixel.watchdog.framework.ActionList;
import net.openhypixel.watchdog.framework.CheckSettings;
import net.openhypixel.watchdog.framework.PlayerData;
import net.openhypixel.watchdog.framework.PositionTracker;
import net.openhypixel.watchdog.framework.TickTask;
import net.openhypixel.watchdog.framework.Util;
import net.openhypixel.watchdog.framework.ViolationData;
import net.openhypixel.watchdog.punish.Announcer;
import net.openhypixel.watchdog.punish.BanManager;
import net.openhypixel.watchdog.punish.ReportManager;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The Watchdog framework: per-player per-check violation levels with NCP-style decay, configurable action lists
 * (cancel / log / alert / kick / ban), exemptions with expiry, report priority boost, live debug output and the
 * WatchdogFlagEvent. flag() is thread-safe and may be called from Netty threads.
 */
public final class WatchdogServiceImpl implements WatchdogService, Listener {
    private final JavaPlugin plugin;
    private final WatchdogConfig config;
    private final Map<UUID, PlayerData> players = new ConcurrentHashMap<UUID, PlayerData>();
    /** target -> viewers receiving live debug output */
    private final Map<UUID, Set<UUID>> debugViewers = new ConcurrentHashMap<UUID, Set<UUID>>();
    private final List<Listener> listeners = new ArrayList<Listener>();
    private final List<BukkitTask> tasks = new ArrayList<BukkitTask>();

    private final AlertManager alerts;
    private final WatchdogLog log;
    private final BanManager bans;
    private final Announcer announcer;
    private final ReportManager reports;
    private final PositionTracker tracker = new PositionTracker();
    private final AnticheatService anticheat;

    // ---- all-time violation scoreboard (persisted to watchdog-scores.yml) ----
    // Combined board (multiplier mechanism): one weighted score per player (each flag weighted by the mode's
    // multiplier, using the strongest active mode). Per-mode boards (separate mechanism): one board per anticheat
    // mode, each flag weighted by that mode's multiplier. Both are kept and shown per the configured mechanism.
    private final Map<UUID, Double> totalScore = new ConcurrentHashMap<UUID, Double>();
    private final Map<AnticheatService.Mode, Map<UUID, Double>> modeScores = new ConcurrentHashMap<AnticheatService.Mode, Map<UUID, Double>>();
    private final Map<UUID, String> scoreNames = new ConcurrentHashMap<UUID, String>();
    private final File scoresFile;
    private volatile boolean scoresDirty;

    public WatchdogServiceImpl(JavaPlugin plugin, WatchdogConfig config) {
        this.plugin = plugin;
        this.config = config;
        this.anticheat = new AnticheatService(plugin);
        this.alerts = new AlertManager(plugin, config.consoleAlerts, config.staffAlerts);
        this.log = new WatchdogLog(plugin.getDataFolder());
        this.bans = new BanManager(this);
        this.announcer = new Announcer(this);
        this.reports = new ReportManager(this);
        this.scoresFile = new File(plugin.getDataFolder(), "watchdog-scores.yml");
        loadScores();
    }

    // ------------------------------------------------------------------ lifecycle

    public void start() {
        TickTask.reset();
        tasks.add(Bukkit.getScheduler().runTaskTimer(plugin, new TickTask(), 1L, 1L));
        tasks.add(Bukkit.getScheduler().runTaskTimer(plugin, tracker, 1L, 1L));
        tasks.add(Bukkit.getScheduler().runTaskTimer(plugin, this::cleanup, 600L, 600L));
        tasks.add(Bukkit.getScheduler().runTaskTimer(plugin, this::saveScores, 20L * 300, 20L * 300));
        registerListener(this);
        registerListener(bans);
        announcer.start();
        log.log("START", "Watchdog enabled (ban-humans=" + config.banHumans + ", exempt-admins=" + config.exemptAdmins + ")");
    }

    public void shutdown() {
        for (BukkitTask t : tasks) t.cancel();
        tasks.clear();
        for (Listener l : listeners) HandlerList.unregisterAll(l);
        listeners.clear();
        bans.shutdown();
        announcer.stop();
        saveScores();
        tracker.clear();
        players.clear();
        log.log("STOP", "Watchdog disabled");
        log.close();
    }

    public void registerListener(Listener l) {
        listeners.add(l);
        Bukkit.getPluginManager().registerEvents(l, plugin);
    }

    public void addTask(BukkitTask t) { tasks.add(t); }

    private void cleanup() {
        for (UUID id : new ArrayList<UUID>(players.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p == null || !p.isOnline()) players.remove(id);
        }
        for (UUID id : new ArrayList<UUID>(debugViewers.keySet())) {
            if (Bukkit.getPlayer(id) == null) debugViewers.remove(id);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        players.remove(p.getUniqueId());
        tracker.remove(p);
        debugViewers.remove(p.getUniqueId());
        for (Set<UUID> s : debugViewers.values()) s.remove(p.getUniqueId());
    }

    // ------------------------------------------------------------------ accessors

    public JavaPlugin plugin() { return plugin; }
    public WatchdogConfig config() { return config; }
    public AlertManager alerts() { return alerts; }
    public BanManager bans() { return bans; }
    public Announcer announcer() { return announcer; }
    public ReportManager reports() { return reports; }
    public PositionTracker tracker() { return tracker; }
    public AnticheatService anticheat() { return anticheat; }

    @Override
    public java.util.Set<String> effectiveAnticheatModes(Player p) {
        try {
            java.util.EnumSet<AnticheatService.Mode> modes = anticheat.effectiveModes(p);
            if (modes == null || modes.isEmpty()) return java.util.Collections.emptySet();
            java.util.Set<String> out = new java.util.HashSet<String>();
            for (AnticheatService.Mode m : modes) out.add(m.id());
            return out;
        } catch (Throwable t) {
            return java.util.Collections.emptySet();
        }
    }

    /** True if the active anticheat mode should run this check for this player. */
    public boolean allowsCheck(Player p, CheckType check) {
        return anticheat == null || anticheat.allows(p, check);
    }

    @Override
    public boolean noppActive(Player p) {
        return anticheat != null && anticheat.usesNopp(p);
    }

    /** Dynamic legacy-2020 gap lookup for the selected profile(s). */
    public boolean legacyGap(Player p, String gap) {
        return anticheat != null && anticheat.legacyGap(p, gap);
    }

    /** Ban mode switch: none = no bans/kicks (cheaters allowed to play), real = Watchdog bans enforced. */
    public boolean banEnforced() {
        return anticheat == null ? config.banHumans : anticheat.banReal();
    }

    public void log(String kind, String msg) { log.log(kind, msg); }

    public PlayerData data(Player p) {
        PlayerData d = players.get(p.getUniqueId());
        if (d == null) {
            d = new PlayerData(p.getUniqueId(), p.getName());
            PlayerData prev = players.putIfAbsent(p.getUniqueId(), d);
            if (prev != null) d = prev;
        }
        return d;
    }

    public PlayerData dataIfPresent(UUID id) { return players.get(id); }

    /** Clear all violation levels (after a ban, /wd reset). */
    public void forget(UUID id) {
        PlayerData d = players.get(id);
        if (d != null) d.resetViolations();
    }

    // ------------------------------------------------------------------ WatchdogService

    @Override
    public boolean flag(Player p, CheckType check, double addVl, String details) {
        if (p == null || check == null) return false;
        CheckSettings cs = config.settings(check);
        if (!cs.enabled || isExempt(p, check)) return false;
        if (!allowsCheck(p, check)) return false;
        boolean enforce = banEnforced();
        PlayerData d = data(p);
        long now = System.currentTimeMillis();
        boolean reported = d.reportedUntil > now;
        if (reported && addVl > 0) addVl *= config.reportBoost;

        ViolationData v = d.vl(check);
        boolean cancel = false, doLog = false, doAlert = false, doBan = false, doKick = false;
        double vl;
        synchronized (v) {
            v.decay(now, cs);
            v.add(addVl);
            vl = v.vl();
            v.lastFlag = now;
            v.totalFlags++;
            ActionList.Tier tier = cs.actions.tierFor(vl);
            for (ActionList.Action a : tier.actions) {
                switch (a.kind) {
                    case CANCEL: cancel = true; break;
                    case LOG: if (v.ready(a, cs.actions.actionCount(), now)) doLog = true; break;
                    case ALERT: if (v.ready(a, cs.actions.actionCount(), now)) doAlert = true; break;
                    case KICK: if (v.ready(a, cs.actions.actionCount(), now)) doKick = true; break;
                    case BAN: doBan = true; break;
                    default: break;
                }
            }
        }
        String det = details == null ? "" : details;
        if (addVl > 0) addScore(p, addVl);
        fireFlagEvent(p, check, vl, det);
        if (doLog) {
            log.log("FLAG", p.getName() + " failed " + check.name() + " (vl " + Util.fmt1(vl) + ", +" + Util.fmt(addVl) + ") "
                    + det + " ping=" + Util.ping(p) + (cancel ? " [cancel]" : "") + (reported ? " [reported]" : "")
                    + (Util.isBot(p) ? " [bot]" : ""));
        }
        if (doAlert) alerts.flagAlert(p.getName(), check, vl, det, reported);
        debug(p, check, ChatColor.RED + "FLAG +" + Util.fmt(addVl) + " -> vl " + Util.fmt1(vl) + ChatColor.GRAY + " " + det
                + (cancel ? ChatColor.RED + " [cancel]" : ""));
        if (!enforce) { doBan = false; doKick = false; }
        // A player on 'none' (or pure 'nopp') is still checked — the VL is recorded so the bots' suspicion score
        // catches them — but is never physically punished: no setback/cancel, no kick, no ban. The flag still
        // logs/alerts (the staff see it) and the all-time scoreboard still counts it.
        if (!(anticheat == null || anticheat.punishes(p))) { cancel = false; doBan = false; doKick = false; }
        if (doBan && !bans.isPending(p.getUniqueId())) bans.schedule(p, check.name());
        if (doKick) {
            final Player fp = p;
            // Always on the next tick: flag() may run inside the player's own packet handling (PlayerMoveEvent, a
            // bot's packet flush), and disconnecting mid-handler leaves the connection half processed.
            Runnable kick = () -> { if (fp.isOnline()) fp.kickPlayer(ChatColor.RED + "You have been kicked!"); };
            try { Bukkit.getScheduler().runTask(plugin, kick); } catch (Exception ignored) {} // disabling
        }
        return cancel;
    }

    /** NCP-style reward for a legit action (e.g. reach vl *= 0.95 on a valid hit). */
    public void reward(Player p, CheckType check, double factor) {
        PlayerData d = players.get(p.getUniqueId());
        if (d == null) return;
        ViolationData v = d.vlIfPresent(check);
        if (v == null) return;
        synchronized (v) {
            v.decay(System.currentTimeMillis(), config.settings(check));
            v.multiply(factor);
        }
    }

    // ------------------------------------------------------------------ all-time violation scoreboard

    /**
     * Record a flag toward the leaderboard(s). The combined board (multiplier mechanism) weights the flag by the
     * strongest active mode's multiplier; the per-mode boards (separate mechanism) weight it by each active mode's
     * own multiplier. Vanilla runs almost no checks, so its flags weigh 0 (pure-vanilla flags still show at raw
     * weight on the combined board so the staff see them).
     */
    private void addScore(Player p, double add) {
        if (p == null || add <= 0) return;
        java.util.EnumSet<AnticheatService.Mode> modes = anticheat.effectiveModes(p);
        if (modes == null || modes.isEmpty()) modes = java.util.EnumSet.of(AnticheatService.Mode.OPENHYPIXEL);
        double maxMult = 0;
        for (AnticheatService.Mode m : modes) maxMult = Math.max(maxMult, m.multiplier());
        if (maxMult <= 0) maxMult = 1.0; // pure-vanilla flags still count on the combined board
        totalScore.merge(p.getUniqueId(), add * maxMult, Double::sum);
        for (AnticheatService.Mode m : modes) {
            double mult = m.multiplier();
            if (mult <= 0) continue;
            Map<UUID, Double> board = modeScores.get(m);
            if (board == null) { board = new ConcurrentHashMap<UUID, Double>(); modeScores.put(m, board); }
            board.merge(p.getUniqueId(), add * mult, Double::sum);
        }
        scoreNames.put(p.getUniqueId(), p.getName());
        scoresDirty = true;
    }

    /** Top n entries of the combined (multiplier-mechanism) leaderboard: [name, score]. */
    public List<String[]> topScores(int n) {
        return topScores(null, n);
    }

    /** Top n entries of one leaderboard: the combined board for mode == null, else that mode's own board. */
    public List<String[]> topScores(AnticheatService.Mode mode, int n) {
        Map<UUID, Double> board = mode == null ? totalScore : modeScores.get(mode);
        if (board == null || board.isEmpty()) return new ArrayList<String[]>();
        List<Map.Entry<UUID, Double>> list = new ArrayList<Map.Entry<UUID, Double>>(board.entrySet());
        list.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
        List<String[]> out = new ArrayList<String[]>();
        for (int i = 0; i < Math.min(n, list.size()); i++) {
            Map.Entry<UUID, Double> e = list.get(i);
            out.add(new String[]{ scoreNames.getOrDefault(e.getKey(), e.getKey().toString()),
                    String.valueOf(Math.round(e.getValue() * 10) / 10.0) });
        }
        return out;
    }

    /** Clear every leaderboard (/wd resetleaderboard). */
    public void clearScores() {
        totalScore.clear();
        modeScores.clear();
        scoreNames.clear();
        scoresDirty = true;
        saveScores();
    }

    /** Clear one mode's board (/wd resetleaderboard <mode>), or everything for mode == null. */
    public void clearScores(AnticheatService.Mode mode) {
        if (mode == null) { clearScores(); return; }
        Map<UUID, Double> board = modeScores.get(mode);
        if (board != null) { board.clear(); scoresDirty = true; saveScores(); }
    }

    private void loadScores() {
        try {
            YamlConfiguration cfg = YamlConfiguration.loadConfiguration(scoresFile);
            ConfigurationSection sc = cfg.getConfigurationSection("scores");
            if (sc != null) {
                for (String key : sc.getKeys(false)) {
                    ConfigurationSection e = sc.getConfigurationSection(key);
                    if (e == null) continue;
                    UUID id;
                    try { id = UUID.fromString(key); } catch (IllegalArgumentException ex) { continue; }
                    totalScore.put(id, e.getDouble("score", 0));
                    scoreNames.put(id, e.getString("name", id.toString()));
                }
            }
            ConfigurationSection mc = cfg.getConfigurationSection("modes");
            if (mc != null) {
                for (String mk : mc.getKeys(false)) {
                    AnticheatService.Mode mode = AnticheatService.Mode.parse(mk);
                    if (mode == null) continue;
                    ConfigurationSection ms = mc.getConfigurationSection(mk);
                    if (ms == null) continue;
                    Map<UUID, Double> board = new ConcurrentHashMap<UUID, Double>();
                    for (String key : ms.getKeys(false)) {
                        ConfigurationSection e = ms.getConfigurationSection(key);
                        if (e == null) continue;
                        UUID id;
                        try { id = UUID.fromString(key); } catch (IllegalArgumentException ex) { continue; }
                        board.put(id, e.getDouble("score", 0));
                        scoreNames.put(id, e.getString("name", id.toString()));
                    }
                    if (!board.isEmpty()) modeScores.put(mode, board);
                }
            }
        } catch (Throwable ignored) {}
    }

    private void saveScores() {
        if (!scoresDirty) return;
        try {
            YamlConfiguration cfg = new YamlConfiguration();
            for (Map.Entry<UUID, Double> e : totalScore.entrySet()) {
                ConfigurationSection sec = cfg.createSection("scores." + e.getKey());
                sec.set("name", scoreNames.getOrDefault(e.getKey(), e.getKey().toString()));
                sec.set("score", Math.round(e.getValue() * 10) / 10.0);
            }
            for (Map.Entry<AnticheatService.Mode, Map<UUID, Double>> me : modeScores.entrySet()) {
                if (me.getValue() == null || me.getValue().isEmpty()) continue;
                for (Map.Entry<UUID, Double> e : me.getValue().entrySet()) {
                    ConfigurationSection sec = cfg.createSection("modes." + me.getKey().id() + "." + e.getKey());
                    sec.set("name", scoreNames.getOrDefault(e.getKey(), e.getKey().toString()));
                    sec.set("score", Math.round(e.getValue() * 10) / 10.0);
                }
            }
            cfg.save(scoresFile);
            scoresDirty = false;
        } catch (Throwable ignored) {}
    }

    @Override
    public double violationLevel(Player p, CheckType check) {
        PlayerData d = players.get(p.getUniqueId());
        if (d == null) return 0;
        ViolationData v = d.vlIfPresent(check);
        if (v == null) return 0;
        synchronized (v) { return v.decay(System.currentTimeMillis(), config.settings(check)); }
    }

    @Override
    public void exempt(Player p, CheckType check, long durationMs) {
        if (p == null || check == null) return;
        PlayerData d = data(p);
        long until = System.currentTimeMillis() + durationMs;
        Long cur = d.exemptions().get(check);
        if (cur == null || cur < until) d.exemptions().put(check, until);
    }

    /** Exempt from every check of a group. */
    public void exemptGroup(Player p, CheckType.Group group, long durationMs) {
        for (CheckType t : CheckType.values()) if (t.group == group) exempt(p, t, durationMs);
    }

    public void unexempt(Player p) {
        PlayerData d = players.get(p.getUniqueId());
        if (d != null) d.exemptions().clear();
    }

    @Override
    public boolean isExempt(Player p, CheckType check) {
        if (p == null) return true;
        PlayerData d = players.get(p.getUniqueId());
        if (d == null) return false;
        Long until = d.exemptions().get(check);
        if (until == null) return false;
        if (until > System.currentTimeMillis()) return true;
        d.exemptions().remove(check);
        return false;
    }

    @Override
    public void ban(Player p, String reasonCode) { bans.ban(p, reasonCode == null ? "WATCHDOG" : reasonCode); }

    @Override
    public int bansLast7Days() { return bans.bansSinceBoot(); }

    // ------------------------------------------------------------------ events / debug

    private void fireFlagEvent(final Player p, final CheckType check, final double vl, final String details) {
        if (WatchdogFlagEvent.getHandlerList().getRegisteredListeners().length == 0) return;
        runMain(() -> Bukkit.getPluginManager().callEvent(new WatchdogFlagEvent(p, check, vl, details)));
    }

    public void runMain(Runnable r) {
        if (Bukkit.isPrimaryThread()) { r.run(); return; }
        try { Bukkit.getScheduler().runTask(plugin, r); } catch (Exception ignored) {} // disabling
    }

    /** @return true if debug output is now on */
    public boolean toggleDebug(Player viewer, Player target) {
        Set<UUID> set = debugViewers.get(target.getUniqueId());
        if (set == null) {
            set = ConcurrentHashMap.newKeySet();
            Set<UUID> prev = debugViewers.putIfAbsent(target.getUniqueId(), set);
            if (prev != null) set = prev;
        }
        if (set.remove(viewer.getUniqueId())) return false;
        set.add(viewer.getUniqueId());
        return true;
    }

    public boolean debugging(Player target) {
        Set<UUID> s = debugViewers.get(target.getUniqueId());
        return s != null && !s.isEmpty();
    }

    /** Live per-check output to staff watching this player (/wd debug). Cheap no-op when nobody watches. */
    public void debug(Player target, CheckType check, String message) {
        final Set<UUID> s = debugViewers.get(target.getUniqueId());
        if (s == null || s.isEmpty()) return;
        final String line = ChatColor.DARK_GRAY + "[WD-DBG] " + ChatColor.GRAY + target.getName() + " " + ChatColor.YELLOW
                + check.name() + ChatColor.GRAY + " " + message;
        runMain(() -> {
            for (UUID id : s) {
                Player v = Bukkit.getPlayer(id);
                if (v != null) v.sendMessage(line);
            }
        });
    }
}
