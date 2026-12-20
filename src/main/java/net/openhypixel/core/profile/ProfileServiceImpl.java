package net.openhypixel.core.profile;

import net.openhypixel.api.core.ProfileService;
import net.openhypixel.api.core.Rank;
import net.openhypixel.core.CoreConfig;
import net.openhypixel.core.CoreUtil;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/** Ranks / plus colours / network levels / lobby stats. Humans persisted in plugins/OpenHypixel/profiles.yml. */
public final class ProfileServiceImpl implements ProfileService, Listener {
    /** Called (main thread) after a player's rank or level changed so nametags/boards can refresh. */
    public interface ChangeListener { void profileChanged(Player p); }

    private final JavaPlugin plugin;
    private final CoreConfig config;
    private final File file;
    private final YamlConfiguration yml;
    private final Map<UUID, ProfileData> profiles = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> botFlag = new ConcurrentHashMap<>();
    private volatile ChangeListener changeListener;

    public ProfileServiceImpl(JavaPlugin plugin, CoreConfig config) {
        this.plugin = plugin;
        this.config = config;
        this.file = new File(plugin.getDataFolder(), "profiles.yml");
        this.yml = file.exists() ? YamlConfiguration.loadConfiguration(file) : new YamlConfiguration();
    }

    public void setChangeListener(ChangeListener l) { this.changeListener = l; }

    /** The (possibly freshly created) profile of an online player. Thread-safe. */
    public ProfileData data(Player p) {
        ProfileData d = profiles.get(p.getUniqueId());
        if (d != null) return d;
        // after PlayerQuitEvent (late scheduled tasks, async chat) never re-cache: it would leak and go stale
        if (!p.isOnline()) return create(p);
        synchronized (this) {
            d = profiles.get(p.getUniqueId());
            if (d != null) return d;
            d = create(p);
            botFlag.put(p.getUniqueId(), CoreUtil.isBot(p));
            profiles.put(p.getUniqueId(), d);
            return d;
        }
    }

    private ProfileData create(Player p) {
        ProfileData d = new ProfileData(p.getUniqueId(), p.getName());
        boolean bot = CoreUtil.isBot(p);
        d.lobbyNumber = config.lobbyNumber;
        if (bot) {
            d.rank = Rank.NONE;
            d.networkLevel = 1 + (Math.abs(p.getUniqueId().hashCode()) % 40);
            d.randomizeStats(p.getUniqueId().getMostSignificantBits());
            return d;
        }
        ConfigurationSection s = yml.getConfigurationSection(p.getUniqueId().toString());
        if (s != null) {
            d.load(s);
        } else {
            d.rank = config.defaultRank;
            d.plusColor = config.defaultPlusColor;
            d.networkLevel = Math.max(1, config.defaultLevel);
            d.randomizeStats(p.getUniqueId().getLeastSignificantBits());
            d.lobbyNumber = config.lobbyNumber;
        }
        d.name = p.getName();
        return d;
    }

    public boolean isBotProfile(Player p) {
        Boolean b = botFlag.get(p.getUniqueId());
        return b != null ? b : CoreUtil.isBot(p);
    }

    @Override public Rank rank(Player p) { return data(p).rank; }

    @Override public ChatColor plusColor(Player p) { return data(p).plusColor; }

    @Override
    public void setRank(Player p, Rank rank, ChatColor plusColor) {
        ProfileData d = data(p);
        d.rank = rank == null ? Rank.NONE : rank;
        if (plusColor != null && plusColor.isColor()) d.plusColor = plusColor;
        else if (d.rank == Rank.MVP_PLUS || d.rank == Rank.MVP_PLUS_PLUS) d.plusColor = ChatColor.RED;
        fireChange(p);
    }

    @Override public int networkLevel(Player p) { return data(p).networkLevel; }

    @Override
    public void setNetworkLevel(Player p, int level) {
        ProfileData d = data(p);
        d.networkLevel = Math.max(1, level);
        if (isBotProfile(p)) d.randomizeStats(p.getUniqueId().getMostSignificantBits() ^ level);
        fireChange(p);
    }

    @Override
    public void recordDuelWin(Player p) {
        if (p == null || CoreUtil.isBot(p) || !p.isOnline()) return;
        ProfileData d = data(p);
        d.duelsWins++;
        d.addNetworkExp(150);
    }

    @Override
    public void recordDuelKill(Player p) {
        if (p == null || CoreUtil.isBot(p) || !p.isOnline()) return;
        ProfileData d = data(p);
        d.duelsKills++;
        d.addNetworkExp(20);
    }

    /** Red "* " marker for real players only; empty for bots. */
    public String realPrefix(Player p) {
        if (p == null || CoreUtil.isBot(p)) return "";
        return CoreConfig.color(config.realPlayerPrefix);
    }

    @Override
    public String displayName(Player p) {
        ProfileData d = data(p);
        return d.rank.prefix(d.plusColor) + realPrefix(p) + p.getName();
    }

    /** Name tag prefix (rank prefix + real-player marker, max 16 chars) for lobbies. */
    public String nametagPrefix(Player p) {
        ProfileData d = data(p);
        String pre = d.rank.prefix(d.plusColor) + realPrefix(p);
        return pre.length() > 16 ? pre.substring(0, 16) : pre;
    }

    private void fireChange(final Player p) {
        final ChangeListener l = changeListener;
        if (l == null) return;
        if (Bukkit.isPrimaryThread()) l.profileChanged(p);
        else Bukkit.getScheduler().runTask(plugin, new Runnable() { @Override public void run() { l.profileChanged(p); } });
    }

    // ---- persistence ----

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        ProfileData d = data(p);
        d.name = p.getName();
        if (config.opLocalPlayers && !p.isOp() && !isBotProfile(p) && p.getAddress() != null
                && p.getAddress().getAddress().isLoopbackAddress()) {
            p.setOp(true);
            plugin.getLogger().info("Made " + p.getName() + " op (joined from localhost; core.op-local-players).");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        ProfileData d = profiles.remove(p.getUniqueId());
        Boolean bot = botFlag.remove(p.getUniqueId());
        if (d != null && (bot == null || !bot)) {
            store(d);
            saveFile();
        }
    }

    private void store(ProfileData d) {
        ConfigurationSection s = yml.getConfigurationSection(d.uuid.toString());
        if (s == null) s = yml.createSection(d.uuid.toString());
        d.save(s);
    }

    /** Flush all online humans to disk. */
    public void saveAll() {
        for (ProfileData d : profiles.values()) {
            Boolean bot = botFlag.get(d.uuid);
            if (bot == null || !bot) store(d);
        }
        saveFile();
    }

    private void saveFile() {
        try {
            if (!plugin.getDataFolder().exists()) plugin.getDataFolder().mkdirs();
            yml.save(file);
        } catch (IOException ex) {
            plugin.getLogger().log(Level.WARNING, "Could not save profiles.yml", ex);
        }
    }

    // ---- real-player matching (per-player override; null = server default) ----

    /** Whether this player is matched into games with other real players (personal override, else the default). */
    public boolean matchReal(Player p) {
        ProfileData d = data(p);
        return d.matchRealPlayers != null ? d.matchRealPlayers : config.matchRealPlayers;
    }

    /** Set this player's personal real-player matching override (null = server default) and persist it. */
    public void setMatchReal(Player p, Boolean on) {
        ProfileData d = data(p);
        d.matchRealPlayers = on;
        store(d);
        saveFile();
    }

    /** This player's anti-grief override: true allows switching game modes / modifying the world. */
    public boolean allowModify(Player p) { return data(p).allowModify; }

    /** Set this player's anti-grief override and persist it. */
    public void setAllowModify(Player p, boolean on) {
        ProfileData d = data(p);
        d.allowModify = on;
        store(d);
        saveFile();
    }

    // ---- leaderboard ----

    /**
     * Top n players over every known profile (profiles.yml plus online humans) by a stat of a game.
     * Game: "bw", "sw" or "duels". Stat (bw): wins (default), kills, finalkills, beds, coins, star.
     * Stat (sw): wins (default), kills, coins, level. Stat (duels): wins (default), kills, deaths.
     * Returns [name, value] rows, highest first. Players with real-player matching off (only bots) are excluded.
     */
    public List<String[]> leaderboard(String game, String stat, int n) {
        java.util.Map<UUID, ProfileData> all = new java.util.HashMap<UUID, ProfileData>();
        for (String key : yml.getKeys(false)) {
            ConfigurationSection s = yml.getConfigurationSection(key);
            if (s == null) continue;
            UUID id;
            try { id = UUID.fromString(key); } catch (Throwable t) { continue; }
            ProfileData d = new ProfileData(id, s.getString("name", key));
            d.load(s);
            if (!(d.matchRealPlayers != null ? d.matchRealPlayers : config.matchRealPlayers)) continue;
            all.put(id, d);
        }
        for (ProfileData d : profiles.values()) {
            Boolean bot = botFlag.get(d.uuid);
            if (bot == null || !bot) {
                if (!(d.matchRealPlayers != null ? d.matchRealPlayers : config.matchRealPlayers)) continue;
                all.put(d.uuid, d); // online humans override disk with the latest values
            }
        }
        final boolean bw = "bw".equalsIgnoreCase(game);
        final boolean duels = "duels".equalsIgnoreCase(game);
        final String st = stat == null ? "wins" : stat.toLowerCase(java.util.Locale.ROOT);
        List<ProfileData> list = new java.util.ArrayList<ProfileData>(all.values());
        list.sort(new java.util.Comparator<ProfileData>() {
            @Override public int compare(ProfileData a, ProfileData b) {
                if (duels) return Double.compare(duelsValue(b, st), duelsValue(a, st));
                return Double.compare(value(b, bw, st), value(a, bw, st));
            }
        });
        List<String[]> out = new java.util.ArrayList<String[]>();
        for (int i = 0; i < Math.min(n, list.size()); i++) {
            ProfileData d = list.get(i);
            long v = duels ? Math.round(duelsValue(d, st)) : Math.round(value(d, bw, st));
            out.add(new String[]{ d.name == null ? d.uuid.toString() : d.name, String.valueOf(v) });
        }
        return out;
    }

    private static double value(ProfileData d, boolean bw, String stat) {
        if (bw) {
            switch (stat) {
                case "kills": return d.bwKills;
                case "finalkills": case "final-kills": return d.bwFinalKills;
                case "beds": case "beds-broken": return d.bwBedsBroken;
                case "coins": return d.bwCoins;
                case "star": case "stars": case "score": return d.bwStar;
                default: return d.bwWins;
            }
        } else {
            switch (stat) {
                case "kills": return d.swKills;
                case "coins": return d.swCoins;
                case "level": case "score": return d.swLevel;
                default: return d.swWins;
            }
        }
    }

    /** Duels stat read: wins (default), kills, deaths. */
    private static double duelsValue(ProfileData d, String stat) {
        switch (stat) {
            case "kills": return d.duelsKills;
            case "deaths": return d.duelsDeaths;
            default: return d.duelsWins;
        }
    }
}
