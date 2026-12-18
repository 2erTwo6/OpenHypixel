package net.openhypixel.watchdog.checks.blockbreak;

import net.openhypixel.api.watchdog.CheckType;
import net.openhypixel.watchdog.WatchdogServiceImpl;
import net.openhypixel.watchdog.framework.Check;
import net.openhypixel.watchdog.framework.PlayerData;
import org.bukkit.entity.Player;

/**
 * Hypixel2026 BlockBreak.Nuker: detects a Nuker-style multi-block miner. The 2026 hack client's Nuker breaks
 * every block inside a radius in all directions at once, so several distinct blocks finish inside one second.
 * A vanilla player breaks at most a single block per second (one target at a time).
 */
public final class NukerCheck extends Check {
    static final long WINDOW_MS = 1000;
    static final int MIN_BREAKS = 4;

    public NukerCheck(WatchdogServiceImpl service) { super(service, CheckType.BLOCKBREAK_NUKER); }

    /** Main thread (BlockBreakEvent). @return cancel */
    public boolean onBreak(Player p, PlayerData d, int x, int y, int z, long now) {
        if (exempt(p)) return false;
        BlockBreakData bd = d.dig;
        bd.nuker(x, y, z, now);
        int count = 0, distinct = 0;
        int lx = Integer.MIN_VALUE, ly = 0, lz = 0;
        boolean first = true;
        for (int i = 0; i < bd.nukerCount; i++) {
            int idx = (bd.nukerHead - 1 - i + BlockBreakData.NUKER_SIZE) % BlockBreakData.NUKER_SIZE;
            if (now - bd.nukerMs[idx] > WINDOW_MS) break;
            count++;
            if (first || bd.nukerX[idx] != lx || bd.nukerY[idx] != ly || bd.nukerZ[idx] != lz) {
                distinct++;
                lx = bd.nukerX[idx]; ly = bd.nukerY[idx]; lz = bd.nukerZ[idx];
                first = false;
            }
        }
        if (count >= MIN_BREAKS && distinct >= MIN_BREAKS) {
            return flag(p, 1.0, "breaks=" + count + " distinct=" + distinct + " in " + WINDOW_MS + "ms");
        }
        return false;
    }
}
