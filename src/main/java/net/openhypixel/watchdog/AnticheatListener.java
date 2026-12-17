package net.openhypixel.watchdog;

import net.openhypixel.api.OpenHypixel;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Runtime helpers for the anticheat modes:
 * - infinite health: players take no damage, stay at full health and are rescued from the void;
 * - flight handling: Vanilla lets players fly, Vanilla (Edit) / full profiles block flight like Hypixel2020.
 */
public final class AnticheatListener implements Listener {
    /** Last grounded, above-void location per player; used to rescue players with infinite health. */
    private static final Map<UUID, Location> LAST_SAFE = new ConcurrentHashMap<UUID, Location>();

    private final JavaPlugin plugin;
    private final AnticheatService ac;
    private BukkitTask task;

    public AnticheatListener(JavaPlugin plugin, AnticheatService ac) {
        this.plugin = plugin;
        this.ac = ac;
    }

    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, new Runnable() {
            @Override public void run() { tick(); }
        }, 20L, 20L);
    }

    public void stop() {
        if (task != null) task.cancel();
        task = null;
    }

    /** Static lookup for game code: true while infinite health is enabled. */
    public static boolean infiniteHealth() {
        try {
            net.openhypixel.api.watchdog.WatchdogService ws = OpenHypixel.find(net.openhypixel.api.watchdog.WatchdogService.class);
            if (ws instanceof WatchdogServiceImpl) return ((WatchdogServiceImpl) ws).anticheat().infiniteHealth();
        } catch (Throwable ignored) {}
        return false;
    }

    /** Teleport a player back to their last safe (grounded) location. Main thread only. */
    public static void rescue(Player p) {
        if (p == null || !p.isOnline()) return;
        Location safe = LAST_SAFE.get(p.getUniqueId());
        if (safe == null || safe.getWorld() == null || !safe.getWorld().equals(p.getWorld())) {
            safe = p.getWorld().getSpawnLocation().clone().add(0.5, 1.0, 0.5);
        }
        p.setFallDistance(0);
        try { p.teleport(safe); } catch (Throwable ignored) {}
        p.setFallDistance(0);
        try { if (p.getHealth() > 0 && p.getHealth() < p.getMaxHealth()) p.setHealth(p.getMaxHealth()); } catch (Throwable ignored) {}
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!ac.infiniteHealth()) return;
        if (!(e.getEntity() instanceof Player)) return;
        Player p = (Player) e.getEntity();
        if (e.getCause() == EntityDamageEvent.DamageCause.VOID) rescue(p);
        e.setCancelled(true);
        e.setDamage(0.0);
        if (p.getHealth() > 0) {
            try { p.setHealth(p.getMaxHealth()); } catch (Throwable ignored) {}
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Player p = e.getPlayer();
        Location to = e.getTo();
        if (to == null) return;
        if (p.isOnGround() && !p.isFlying() && to.getY() > 0) {
            Location prev = LAST_SAFE.get(p.getUniqueId());
            if (prev == null || prev.getWorld() != to.getWorld() || prev.distanceSquared(to) > 0.04) LAST_SAFE.put(p.getUniqueId(), to.clone());
        }
        if (ac.infiniteHealth() && to.getY() < -2) rescue(p);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        LAST_SAFE.remove(e.getPlayer().getUniqueId());
    }

    /** True if the player is currently a spectator inside a running game (games give them flight). */
    private boolean spectating(Player p) {
        try {
            net.openhypixel.api.game.GameManager gm = OpenHypixel.find(net.openhypixel.api.game.GameManager.class);
            if (gm != null) {
                net.openhypixel.api.game.Game g = gm.gameOf(p);
                if (g != null && g.isSpectator(p)) return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onToggleFlight(PlayerToggleFlightEvent e) {
        Player p = e.getPlayer();
        if (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR) return;
        if (ac.allowsFlight(p)) return;
        if (spectating(p)) return;
        if (ac.noFlight(p)) {
            e.setCancelled(true);
            p.setFlying(false);
            p.setAllowFlight(false);
        }
    }

    private void tick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (ac.infiniteHealth()) {
                if (!p.isDead() && p.getHealth() > 0 && p.getHealth() < p.getMaxHealth()) {
                    try { p.setHealth(p.getMaxHealth()); } catch (Throwable ignored) {}
                }
                if (p.getLocation().getY() < -2) rescue(p);
            }
            GameMode gm = p.getGameMode();
            if (gm == GameMode.CREATIVE || gm == GameMode.SPECTATOR) continue;
            if (ac.allowsFlight(p)) {
                if (!p.getAllowFlight()) p.setAllowFlight(true);
            } else if (ac.noFlight(p) && !spectating(p)) {
                // Game spectators keep their flight; ops keep flight in the lobby build mode.
                if (!ac.inGame(p) && p.isOp()) continue;
                // Also clears leftover flight from a previously selected Vanilla mode (fixes the
                // "Flying is not enabled on this server" kick when the mode is switched back to none).
                if (p.getAllowFlight() || p.isFlying()) {
                    p.setFlying(false);
                    p.setAllowFlight(false);
                }
            }
        }
    }
}
