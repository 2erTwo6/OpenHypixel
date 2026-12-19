package net.openhypixel.bots.ai.util;

import net.openhypixel.api.OpenHypixel;
import net.openhypixel.api.watchdog.CheckType;
import net.openhypixel.api.watchdog.WatchdogService;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;

/**
 * Cross-engine anticheat intelligence for the bots. Reads the plugin's own Watchdog violation levels across every
 * available check and reduces them to a rough "how suspicious is this player right now" figure that the AI uses to
 * react (call out a suspected hacker, defend earlier against a high-VL enemy). nopp is deliberately not read: the
 * external anticheat is unstable and covers few checks, so it is never trusted here. Missing engines return 0.
 */
public final class CheatIntel {
    /** A player at or above this score is treated as a suspected cheater by the AI. */
    public static final double SUSPICIOUS = 40;

    private static Class<?> noppClass;
    private static Method noppGet, noppData, noppSetScanned;
    private static boolean noppProbed;

    private CheatIntel() {}

    /**
     * Total suspicion 0..+ for a player: the highest violation level across EVERY available check of the plugin's
     * own Watchdog. It reads whatever the player's selected anticheat mode actually runs (a full profile, vanilla,
     * custom or even 'none' — 'none' is not a bypass, so our checks keep running and the player is still scored),
     * so a cheater is caught no matter which mode they pick. nopp is deliberately excluded: the external anticheat
     * is unstable and covers few checks, so it is never trusted for the suspicion score.
     */
    public static double score(Player p) {
        if (p == null) return 0;
        double s = 0;
        WatchdogService wd = OpenHypixel.find(WatchdogService.class);
        if (wd != null) {
            for (CheckType t : CheckType.values()) {
                double v = wd.violationLevel(p, t);
                if (v > s) s = v;
            }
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

    /** Reflectively locate the nopp service classes used by {@link #noppLoaded()} and {@link #setNoppScanned()}. */
    private static boolean probeNopp() {
        if (noppProbed) return noppClass != null;
        noppProbed = true;
        try {
            noppClass = Class.forName("net.nopp.ac.Nopp");
            noppGet = noppClass.getMethod("get");
            noppData = noppClass.getMethod("data");
            // DataManager.setScanned(Player, boolean)
            noppSetScanned = noppData.getReturnType().getMethod("setScanned", Player.class, boolean.class);
            return noppSetScanned != null;
        } catch (Throwable t) {
            noppClass = null;
            return false;
        }
    }
}
