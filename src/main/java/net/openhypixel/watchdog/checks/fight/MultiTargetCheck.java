package net.openhypixel.watchdog.checks.fight;

import net.openhypixel.api.watchdog.CheckType;
import net.openhypixel.watchdog.WatchdogServiceImpl;
import net.openhypixel.watchdog.framework.Check;
import net.openhypixel.watchdog.framework.PlayerData;
import org.bukkit.entity.Player;

/**
 * Hypixel2026 Fight.MultiTarget: detects a KillAura attacking several different entities inside one short window.
 * A vanilla 1.8 client can only swing once per tick (50ms); a multi-target aura issues attacks against distinct
 * targets within that window. The check counts distinct entity ids attacked inside 60ms and flags the burst.
 */
public final class MultiTargetCheck extends Check {
    /** A 1.8 client tick (50ms) plus slack. */
    static final long WINDOW_MS = 60;

    public MultiTargetCheck(WatchdogServiceImpl service) { super(service, CheckType.FIGHT_MULTITARGET); }

    /** Packet thread (flag is thread-safe). @return false to drop the attack packet */
    public boolean onAttack(Player p, PlayerData d, int target, long now) {
        if (exempt(p)) return true;
        FightData fd = d.fight;
        if (now - fd.multiTargetLastMs <= WINDOW_MS && target != fd.multiTargetLast
                && fd.multiTargetLast >= 0 && target >= 0) {
            fd.multiTargetCount++;
            if (fd.multiTargetCount >= 2) {
                boolean cancel = flag(p, 1.0, "targets=" + (fd.multiTargetCount + 1) + " in " + WINDOW_MS + "ms");
                return !cancel;
            }
        } else {
            fd.multiTargetCount = 0;
        }
        fd.multiTargetLastMs = now;
        fd.multiTargetLast = target;
        return true;
    }
}
