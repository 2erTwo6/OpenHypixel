package net.openhypixel.core.lobby;

import net.openhypixel.api.game.GameFamily;
import net.openhypixel.core.Core;
import net.openhypixel.core.HypixelFormat;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.ArmorStand;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;

/**
 * The lobby leaderboard shown as invisible armour stands with a holographic name tag: one row per line, stacked
 * vertically next to the lobby spawn. The main lobby shows the Bed Wars wins board (or the configured game), a
 * family lobby shows its own game. Rows refresh every interval-seconds; /lb shows the same data in chat.
 */
public final class LeaderboardDisplay {
    private final Core core;
    private final List<ArmorStand> stands = new ArrayList<ArmorStand>();
    private BukkitTask task;

    private boolean enabled = true;
    private int rows = 10;
    private double offsetX = 4.0, offsetZ = 4.0;
    private int intervalSeconds = 60;
    private String game = "bw";

    public LeaderboardDisplay(Core core) { this.core = core; }

    /** core.leaderboard-display section. */
    public void configure(ConfigurationSection c) {
        if (c == null) { enabled = false; return; }
        enabled = c.getBoolean("enabled", enabled);
        rows = Math.max(1, Math.min(20, c.getInt("rows", rows)));
        offsetX = c.getDouble("offset-x", offsetX);
        offsetZ = c.getDouble("offset-z", offsetZ);
        intervalSeconds = Math.max(10, c.getInt("interval-seconds", intervalSeconds));
        game = c.getString("game", game);
    }

    public void start() {
        if (!enabled) return;
        buildAll();
        task = core.plugin.getServer().getScheduler().runTaskTimer(core.plugin, new Runnable() {
            @Override public void run() { refresh(); }
        }, 20L * intervalSeconds, 20L * intervalSeconds);
        refresh();
    }

    public void stop() {
        if (task != null) { task.cancel(); task = null; }
        for (ArmorStand as : new ArrayList<ArmorStand>(stands)) {
            if (as != null && as.isValid()) as.remove();
        }
        stands.clear();
    }

    private void buildAll() {
        for (World w : lobbies()) build(w);
    }

    private List<World> lobbies() {
        List<World> l = new ArrayList<World>();
        World main = core.lobby.lobbyWorld(null);
        if (main != null) l.add(main);
        for (GameFamily f : GameFamily.values()) {
            World w = core.lobby.lobbyWorld(f);
            if (w != null && !l.contains(w)) l.add(w);
        }
        return l;
    }

    private void build(World w) {
        Location base = core.lobby.spawn(w).add(offsetX, 0.3, offsetZ);
        for (int i = 0; i < rows; i++) {
            ArmorStand as = w.spawn(base.clone().add(0, i * 0.25, 0), ArmorStand.class);
            as.setVisible(false);
            as.setMarker(true);
            as.setGravity(false);
            as.setSmall(true);
            as.setCustomNameVisible(true);
            as.setCustomName(blank(i));
            as.setRemoveWhenFarAway(false);
            stands.add(as);
        }
    }

    private String gameFor(World w) {
        GameFamily f = core.lobby.familyOf(w);
        if (f == GameFamily.BEDWARS) return "bw";
        if (f == GameFamily.SKYWARS) return "sw";
        if (f == GameFamily.DUELS) return "duels";
        return game;
    }

    private void refresh() {
        // stands are built per world; rebuild the board for each lobby (top rows first)
        for (World w : lobbies()) {
            List<String[]> top = core.profiles.leaderboard(gameFor(w), "wins", rows);
            int index = 0;
            for (ArmorStand as : stands) {
                if (as == null || !as.isValid() || !as.getWorld().equals(w)) continue;
                String line = index < top.size() ? row(index, top.get(index)) : blank(index);
                as.setCustomName(line);
                index++;
            }
        }
    }

    private static String row(int i, String[] e) {
        ChatColor col = i == 0 ? ChatColor.GOLD : i == 1 ? ChatColor.GRAY : i == 2 ? ChatColor.DARK_AQUA : ChatColor.WHITE;
        return ChatColor.DARK_GRAY + "#" + (i + 1) + " " + col + e[0] + ChatColor.GRAY + " - " + col + e[1];
    }

    private static String blank(int i) {
        return ChatColor.DARK_GRAY + "#" + (i + 1) + " " + ChatColor.GRAY + "---";
    }
}
