package net.openhypixel.watchdog.punish;

import net.openhypixel.api.OpenHypixel;
import net.openhypixel.api.bot.Bot;
import net.openhypixel.api.bot.BotService;
import net.openhypixel.api.watchdog.WatchdogService;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Random ban bot: every so often the Watchdog "catches" one bot and bans it. This makes the network feel alive -
 * real 2020 servers had a ban broadcast roughly every few minutes, and the "A player has been removed from your
 * game." game messages only happen when someone is actually banned. The victim is a random online bot (never a
 * real player), the reason is one of the usual cheat codes. Off by default; ops enable it with
 * /anticheat banbot on and tune the interval with watchdog.random-ban-bots in config.yml.
 */
public final class BanSimulator {
    private static final String[] REASONS = { "KillAura", "KillAura", "Reach", "Fly", "Speed", "Autoclicker", "NoFall", "KillAura" };

    private final WatchdogService service;
    private final JavaPlugin plugin;
    private final Random rnd = new Random();
    private BukkitTask task;
    private long nextBanAt;
    private volatile boolean enabled = false;
    private volatile int minMinutes = 3;
    private volatile int maxMinutes = 10;

    public BanSimulator(WatchdogService service, JavaPlugin plugin) {
        this.service = service;
        this.plugin = plugin;
    }

    /** watchdog.random-ban-bots: {enabled, min-minutes, max-minutes}. */
    public void configure(boolean enabled, int min, int max) {
        this.enabled = enabled;
        setRange(min, max);
    }

    public void setRange(int min, int max) {
        this.minMinutes = Math.max(1, Math.min(60, min));
        this.maxMinutes = Math.max(this.minMinutes, Math.min(120, max));
    }

    public boolean enabled() { return enabled; }
    public void setEnabled(boolean e) { enabled = e; }

    public void start() {
        nextBanAt = System.currentTimeMillis() + delay();
        task = Bukkit.getScheduler().runTaskTimer(plugin, new Runnable() {
            @Override public void run() { tick(); }
        }, 100L, 100L);
    }

    private long delay() {
        int span = Math.max(1, maxMinutes - minMinutes + 1);
        return (minMinutes + rnd.nextInt(span)) * 60000L;
    }

    private void tick() {
        if (!enabled || System.currentTimeMillis() < nextBanAt) return;
        nextBanAt = System.currentTimeMillis() + delay();
        BotService bots = OpenHypixel.find(BotService.class);
        if (bots == null) return;
        List<Player> pool = new ArrayList<Player>();
        for (Bot b : bots.bots()) {
            Player p = b.player();
            if (p != null && p.isOnline() && !p.isDead() && !b.isRemoved()) pool.add(p);
        }
        if (pool.isEmpty()) return;
        Player victim = pool.get(rnd.nextInt(pool.size()));
        try {
            service.ban(victim, REASONS[rnd.nextInt(REASONS.length)]);
        } catch (Throwable t) {
            plugin.getLogger().warning("[watchdog] random ban bot failed: " + t);
        }
    }

    public void stop() {
        if (task != null) { task.cancel(); task = null; }
    }
}
