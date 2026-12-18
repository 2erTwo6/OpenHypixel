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
 * Hypixel2026 Fight.BackTrack: detects position rewinding. The 2026 hack client's BackTrack / FakeLag / LagRange
 * modules hold back or replay the target's older positions, so a hit lands against the target's past boxes while
 * its current server box is already out of reach. NCP's Reach is lenient (tested against the ping window); this
 * check compares the current box against the historical window and flags the difference.
 */
public final class BacktrackCheck extends Check {
    static final double SURVIVAL = 3.0, CREATIVE = 6.0;
    /** Latest-position slack above the reach limit before it counts as a rewind. */
    static final double TOLERANCE = 0.30;

    public BacktrackCheck(WatchdogServiceImpl service) { super(service, CheckType.FIGHT_BACKTRACK); }

    /** Main thread, d locked. @return cancel */
    public boolean check(Player attacker, PlayerData d, Entity victim, long now) {
        if (exempt(attacker)) return false;
        double limit = attacker.getGameMode() == GameMode.CREATIVE ? CREATIVE : SURVIVAL;
        List<Box> boxes = Hitboxes.targetBoxes(service, victim, attacker, now);
        if (boxes.isEmpty()) return false;
        Box latest = boxes.get(boxes.size() - 1);   // the current server box (appended last)
        List<double[]> eyes = Hitboxes.eyes(attacker, d);
        double latestDist = Double.MAX_VALUE, histDist = Double.MAX_VALUE;
        for (double[] e : eyes) {
            latestDist = Math.min(latestDist, Geometry.distanceToBox(e[0], e[1], e[2], latest));
            for (Box b : boxes) {
                histDist = Math.min(histDist, Geometry.distanceToBox(e[0], e[1], e[2], b));
            }
        }
        if (latestDist == Double.MAX_VALUE) return false;
        double excess = latestDist - limit;
        FightData fd = d.fight;
        if (excess > TOLERANCE && histDist <= limit + TOLERANCE) {
            fd.backtrackBuffer += 1.0;
            if (fd.backtrackBuffer >= 2.0 || excess > 0.9) {
                return flag(attacker, excess * 10.0,
                        "latest=" + Util.fmt(latestDist) + " hist=" + Util.fmt(histDist) + " ping=" + Util.ping(attacker));
            }
            debug(attacker, "backtrack latest=" + Util.fmt(latestDist) + " hist=" + Util.fmt(histDist));
            return false;
        }
        fd.backtrackBuffer = Math.max(0, fd.backtrackBuffer - 0.25);
        reward(attacker, 0.95);
        return false;
    }
}
