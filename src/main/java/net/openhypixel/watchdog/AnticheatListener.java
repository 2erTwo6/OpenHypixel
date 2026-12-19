package net.openhypixel.watchdog;

import net.openhypixel.api.OpenHypixel;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/**
 * Runtime helpers for the anticheat modes:
 * - flight handling: Vanilla lets players fly, Vanilla (Edit) / full profiles block flight like Hypixel2020.
 */
public final class AnticheatListener implements Listener {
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

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onJoin(PlayerJoinEvent e) {
        ac.playerJoined(e.getPlayer());
    }

    private void tick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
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
