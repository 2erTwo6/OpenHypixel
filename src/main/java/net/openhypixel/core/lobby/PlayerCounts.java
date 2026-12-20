package net.openhypixel.core.lobby;

import net.openhypixel.api.game.GameFamily;
import net.openhypixel.api.game.GameType;
import net.openhypixel.core.CoreConfig;
import net.openhypixel.core.game.GameManagerImpl;
import org.bukkit.Bukkit;

/**
 * Player counts for NPC holograms, menus and scoreboards. Real counts from GameManager by default; with
 * fake-player-counts the values look like a summer-2020 evening on Hypixel (slowly drifting, plus real players).
 */
public final class PlayerCounts {
    private final CoreConfig config;
    private final GameManagerImpl games;

    public PlayerCounts(CoreConfig config, GameManagerImpl games) { this.config = config; this.games = games; }

    private static double drift(long salt) {
        double t = System.currentTimeMillis() / 1000.0;
        return 1.0 + 0.04 * Math.sin(t / 97.0 + salt) + 0.015 * Math.sin(t / 13.0 + salt * 3);
    }

    private static int fakeBase(GameType t) {
        switch (t) {
            case BEDWARS_SOLO: return 9800;
            case BEDWARS_DOUBLES: return 13400;
            case BEDWARS_3V3V3V3: return 6900;
            case BEDWARS_4V4V4V4: return 8700;
            case SKYWARS_SOLO_NORMAL: return 4100;
            case SKYWARS_SOLO_INSANE: return 6300;
            case SKYWARS_TEAMS_NORMAL: return 1200;
            case SKYWARS_TEAMS_INSANE: return 2400;
            default: return 1000;
        }
    }

    private boolean fake() { return "fake".equals(config.countMode) || config.fakePlayerCounts; }
    private boolean fixed() { return "fixed".equals(config.countMode); }

    public int count(GameType type) {
        int real = games.playing(type);
        if (!fake()) return real;
        return (int) (fakeBase(type) * drift(type.ordinal())) + real;
    }

    public int count(GameFamily family) {
        int real = games.playing(family);
        if (!fake()) return real;
        int sum = 0;
        for (GameType t : GameType.values()) if (t.family == family) sum += fakeBase(t);
        // lobbies hold ~8% on top of the in-game players
        return (int) (sum * 1.08 * drift(family.ordinal() + 11)) + real;
    }

    /** "Players" line on the main lobby scoreboard: the whole network. */
    public int network() {
        int real = Bukkit.getOnlinePlayers().size();
        if (fixed()) return config.fixedCount;
        if (!fake()) return real;
        int base = config.fakeCount > 0 ? config.fakeCount : 98500;
        return (int) (base * drift(42)) + real;
    }

    /** The Pit: one persistent world, still shown with the fake summer-2020 count when fake-player-counts is on. */
    public int countPit() {
        int real = 0;
        org.bukkit.World pit = Bukkit.getWorld(net.openhypixel.pit.PitWorld.NAME);
        if (pit != null) real = pit.getPlayers().size();
        if (!fake()) return real;
        return (int) (2700 * drift(14)) + real;
    }

    /** Count shown for games this server does not run (Game Menu decoration). */
    public int decorative(int base, int salt) {
        if (!fake()) return 0;
        return (int) (base * drift(salt));
    }
}
