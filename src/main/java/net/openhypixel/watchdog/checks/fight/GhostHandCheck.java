package net.openhypixel.watchdog.checks.fight;

import net.openhypixel.api.watchdog.CheckType;
import net.openhypixel.watchdog.WatchdogServiceImpl;
import net.openhypixel.watchdog.framework.Box;
import net.openhypixel.watchdog.framework.Check;
import net.openhypixel.watchdog.framework.Geometry;
import net.openhypixel.watchdog.framework.Hitboxes;
import net.openhypixel.watchdog.framework.PlayerData;
import net.openhypixel.watchdog.framework.Util;
import org.bukkit.GameMode;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.util.List;

/**
 * Hypixel2026 Fight.GhostHand: detects entity interactions from beyond arm's reach. The 2026 hack client's
 * GhostHand / FreeCam modules let a player use entities (and, via ChestAura, containers) that are further away
 * than vanilla allows or behind a wall. This check tests the interaction distance against the survival reach.
 */
public final class GhostHandCheck extends Check {
    static final double INTERACT = 4.5;   // vanilla survival entity interact reach (border included)
    static final double TOLERANCE = 0.4;

    public GhostHandCheck(WatchdogServiceImpl service) { super(service, CheckType.FIGHT_GHOSTHAND); }

    /** Main thread, d locked. @return true to cancel the interaction */
    public boolean check(Player p, PlayerData d, Entity target, long now) {
        if (exempt(p)) return false;
        double limit = p.getGameMode() == GameMode.CREATIVE ? 6.0 : INTERACT;
        List<Box> boxes = Hitboxes.targetBoxes(service, target, p, now);
        if (boxes.isEmpty()) return false;
        List<double[]> eyes = Hitboxes.eyes(p, d);
        double min = Double.MAX_VALUE;
        for (double[] e : eyes) {
            for (Box b : boxes) {
                min = Math.min(min, Geometry.distanceToBox(e[0], e[1], e[2], b));
            }
        }
        if (min > limit + TOLERANCE) {
            return flag(p, (min - limit) * 10.0, "interact=" + Util.fmt(min) + " ping=" + Util.ping(p));
        }
        reward(p, 0.95);
        return false;
    }
}
