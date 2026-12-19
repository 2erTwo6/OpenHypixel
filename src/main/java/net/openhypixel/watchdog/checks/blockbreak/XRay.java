package net.openhypixel.watchdog.checks.blockbreak;

import net.openhypixel.api.watchdog.CheckType;
import net.openhypixel.watchdog.WatchdogServiceImpl;
import net.openhypixel.watchdog.framework.Check;
import net.openhypixel.watchdog.framework.PlayerData;
import org.bukkit.GameMode;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/**
 * Hypixel2026 BlockBreak.XRay: a player may only break a block/bed that is inside their line of sight. Mining
 * through a wall (e.g. ignoring the obsidian around a defended bed and breaking the bed behind it, or nuking an
 * ore through stone) means the eye-to-block ray crosses another solid block first. This is exactly how X-Ray / wall
 * hacks mine a hidden target. A small depth tolerance keeps corner/edge grazing (a block in a nook) from firing.
 * The ray is a fine point sample (0.1 block step): one-block-thick walls always catch it, no CraftWorld cast needed.
 */
public final class XRay extends Check {
    /** An intermediate block this much closer to the player than the target is a real wall, not a graze. */
    private static final double WALL_MARGIN = 0.7;
    private static final double MAX_DIST = 6.0;
    private static final double STEP = 0.1;

    public XRay(WatchdogServiceImpl service) { super(service, CheckType.BLOCKBREAK_XRAY); }

    /** Main thread (BlockBreakEvent). @return cancel */
    public boolean onBreak(Player p, PlayerData d, Block b) {
        if (exempt(p)) return false;
        if (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR) return false;
        Vector eye = p.getEyeLocation().toVector();
        Vector target = b.getLocation().add(0.5, 0.5, 0.5).toVector();
        Vector dir = target.clone().subtract(eye);
        double dist = dir.length();
        if (dist < 0.5 || dist > MAX_DIST) return false;
        Vector step = dir.normalize().multiply(STEP);
        // start just past the player's own head and stop just short of the target block itself
        for (double t = 0.4; t < dist - 0.1; t += STEP) {
            Vector pt = eye.clone().add(step.clone().multiply(t));
            Block hit = p.getWorld().getBlockAt(pt.getBlockX(), pt.getBlockY(), pt.getBlockZ());
            if (hit.equals(b) || !hit.getType().isSolid()) continue;
            double hitDist = eye.distance(pt);
            // a genuinely blocking wall sits clearly in front of the target; grazes (an adjacent block's edge) do not
            if (hitDist < dist - WALL_MARGIN) {
                return flag(p, 1.0, "mined " + b.getType().name().toLowerCase() + " through " + hit.getType().name().toLowerCase()
                        + " at " + hit.getX() + "," + hit.getY() + "," + hit.getZ());
            }
            return false;
        }
        return false;
    }
}
