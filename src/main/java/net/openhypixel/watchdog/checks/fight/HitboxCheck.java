package net.openhypixel.watchdog.checks.fight;

import net.openhypixel.api.watchdog.CheckType;
import net.openhypixel.watchdog.WatchdogServiceImpl;
import net.openhypixel.watchdog.framework.Box;
import net.openhypixel.watchdog.framework.Check;
import net.openhypixel.watchdog.framework.Geometry;
import net.openhypixel.watchdog.framework.Hitboxes;
import net.openhypixel.watchdog.framework.PlayerData;
import net.openhypixel.watchdog.framework.Util;
import org.bukkit.craftbukkit.v1_8_R3.entity.CraftEntity;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.util.List;

/**
 * Hypixel2026 Fight.HitBox: detects an expanded entity hitbox. The 2026 hack client's HitBox module grows the
 * target box by up to 1.0 block, so a melee hit registers while the look ray passes well beside the vanilla box.
 * Vanilla 1.8 ray trace already tolerates a 0.1 collision border; anything beyond that is an expanded box.
 */
public final class HitboxCheck extends Check {
    static final double BORDER = Hitboxes.BORDER;   // 0.1 vanilla collision border
    static final double TOLERANCE = 0.06;           // measurement slack
    static final double MAX_T = 8.0;                // ray length >= creative reach + max expand

    public HitboxCheck(WatchdogServiceImpl service) { super(service, CheckType.FIGHT_HITBOX); }

    /** Main thread, d locked. @return cancel */
    public boolean check(Player attacker, PlayerData d, Entity victim, long now) {
        if (exempt(attacker)) return false;
        Box raw;
        try {
            raw = Box.of(((CraftEntity) victim).getHandle().getBoundingBox());
        } catch (Throwable t) {
            return false;
        }
        List<double[]> eyes = Hitboxes.eyes(attacker, d);
        List<double[]> looks = Hitboxes.looks(attacker, d, 4);
        double minOff = Double.MAX_VALUE;
        for (double[] e : eyes) {
            for (double[] l : looks) {
                minOff = Math.min(minOff, Geometry.rayOffset(e[0], e[1], e[2], l[0], l[1], l[2], raw, MAX_T));
            }
        }
        if (minOff == Double.MAX_VALUE) return false;
        double excess = minOff - BORDER;
        FightData fd = d.fight;
        if (excess > TOLERANCE) {
            fd.hitboxBuffer += excess;
            if (fd.hitboxBuffer >= 0.2 || excess > 0.30) {
                return flag(attacker, excess * 20.0, "offset=" + Util.fmt(minOff) + " ping=" + Util.ping(attacker));
            }
            debug(attacker, "hitbox offset=" + Util.fmt(minOff) + " (buffer " + Util.fmt1(fd.hitboxBuffer) + ")");
            return false;
        }
        fd.hitboxBuffer = Math.max(0, fd.hitboxBuffer - 0.1);
        reward(attacker, 0.95);
        return false;
    }
}
