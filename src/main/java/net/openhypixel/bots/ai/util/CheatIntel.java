package net.openhypixel.bots.ai.util;

import net.openhypixel.api.OpenHypixel;
import net.openhypixel.api.watchdog.CheckType;
import net.openhypixel.api.watchdog.WatchdogService;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.Map;

/**
 * Cross-engine anticheat intelligence for the bots. Reads the plugin's own Watchdog violation levels and, when the
 * optional nopp anticheat is installed (a third-party plugin this server integrates with), its per-check VLs too.
 * The score is a rough "how suspicious is this player right now" figure that the AI uses to react (call out a
 * suspected hacker, defend earlier against a high-VL enemy). Missing engines return 0, never throw.
 */
public final class CheatIntel {
    /** The plugin's own Watchdog checks that matter for "is this player cheating right now". */
    private static final CheckType[] WATCHDOG = {
            CheckType.MOVING_SURVIVALFLY, CheckType.MOVING_NOFALL, CheckType.MOVING_VELOCITY,
            CheckType.FIGHT_REACH, CheckType.FIGHT_ANGLE, CheckType.FIGHT_SPEED,
            CheckType.FIGHT_HITBOX, CheckType.FIGHT_BACKTRACK, CheckType.FIGHT_MULTITARGET,
            CheckType.FIGHT_GHOSTHAND, CheckType.BLOCKBREAK_NUKER, CheckType.BLOCKBREAK_XRAY,
            CheckType.INVENTORY_CHESTAURA, CheckType.BLOCKPLACE_SCAFFOLD,
    };
    /** A player at or above this score is treated as a suspected cheater by the AI. */
    public static final double SUSPICIOUS = 40;

    private static Class<?> noppClass;
    private static Method noppGet, noppData, noppPlayerData, noppChecks, noppVl, noppSetScanned;
    private static boolean noppProbed;

    private CheatIntel() {}

    /** Total suspicion 0..+ for a player: max of our Watchdog checks plus (when the player opted into nopp) nopp VLs. */
    public static double score(Player p) {
        if (p == null) return 0;
        double s = 0;
        WatchdogService wd = OpenHypixel.find(WatchdogService.class);
        if (wd != null) {
            for (CheckType t : WATCHDOG) {
                double v = wd.violationLevel(p, t);
                if (v > s) s = v;
            }
            // nopp is opt-in: only a player who chose /anticheat nopp is scanned by it (default disabled).
            if (wd.noppActive(p)) s += noppScore(p);
        }
        return s;
    }

    /** True when the player is a suspected cheater (score at/above SUSPICIOUS). */
    public static boolean suspicious(Player p) { return score(p) >= SUSPICIOUS; }

    /**
     * Whether the external nopp anticheat is actually installed and enabled (its Nopp service instance exists).
     * Reflective, safe: false when absent.
     */
    public static boolean noppLoaded() {
        if (!probeNopp()) return false;
        try {
            return noppGet.invoke(null) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Turn nopp's per-player scanning on/off. Called when a player switches anticheat modes: choosing the nopp mode
     * makes nopp track them (they were not scanned by default), anything else turns it back off. Reflective, safe.
     */
    public static void setNoppScanned(Player p, boolean scanned) {
        if (p == null || !probeNopp()) return;
        try {
            Object n = noppGet.invoke(null);
            if (n == null) return;
            Object data = noppData.invoke(n);
            noppSetScanned.invoke(data, p, scanned);
        } catch (Throwable ignored) {
        }
    }

    /** Sum of every enabled nopp check's VL for the player (0 when nopp is absent). Reflective, never throws. */
    private static double noppScore(Player p) {
        if (!probeNopp()) return 0;
        try {
            Object n = noppGet.invoke(null);
            if (n == null) return 0;
            Object data = noppData.invoke(n);
            Object pd = noppPlayerData.invoke(data, p);
            if (pd == null) return 0;
            Object checks = noppChecks.invoke(pd);
            if (!(checks instanceof Map)) return 0;
            double sum = 0;
            for (Object c : ((Map<?, ?>) checks).values()) {
                if (c == null) continue;
                Object v = noppVl.invoke(c);
                if (v instanceof Number) sum += ((Number) v).doubleValue();
            }
            return sum;
        } catch (Throwable t) {
            return 0;
        }
    }

    private static boolean probeNopp() {
        if (noppProbed) return noppClass != null;
        noppProbed = true;
        try {
            noppClass = Class.forName("net.nopp.ac.Nopp");
            noppGet = noppClass.getMethod("get");
            noppData = noppClass.getMethod("data");
            // DataManager.get(Player) -> PlayerData; PlayerData.checks() -> Map<String,Check>; Check.vl() -> double
            noppPlayerData = noppData.getReturnType().getMethod("get", Player.class);
            noppChecks = noppPlayerData.getReturnType().getMethod("checks");
            noppVl = Class.forName("net.nopp.ac.check.Check").getMethod("vl");
            noppSetScanned = noppData.getReturnType().getMethod("setScanned", Player.class, boolean.class);
            return noppVl != null && noppSetScanned != null;
        } catch (Throwable t) {
            noppClass = null;
            return false;
        }
    }
}
