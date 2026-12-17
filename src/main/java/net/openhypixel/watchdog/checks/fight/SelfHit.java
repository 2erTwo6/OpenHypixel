package net.openhypixel.watchdog.checks.fight;

import net.openhypixel.api.watchdog.CheckType;
import net.openhypixel.watchdog.WatchdogServiceImpl;
import net.openhypixel.watchdog.framework.Check;
import org.bukkit.entity.Player;

/** NCP Fight.SelfHit: attacking your own entity id (C02) or damaging yourself by melee. Always cancelled. */
public final class SelfHit extends Check {
    public SelfHit(WatchdogServiceImpl service) { super(service, CheckType.FIGHT_SELFHIT); }

    public boolean check(Player p, String how) {
        if (exempt(p)) return false;
        flag(p, 1.0, how);
        return true;
    }
}
