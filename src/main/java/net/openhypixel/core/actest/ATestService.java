package net.openhypixel.core.actest;

import net.openhypixel.core.Core;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.WorldType;
import org.bukkit.entity.Player;
import org.bukkit.generator.ChunkGenerator;

import java.util.Random;

/**
 * The anticheat test server: a separate, empty world ("ACTest") that is neither a lobby nor a game. Ops (and any
 * player) teleport there with /actest to try to cheat and see the Watchdog catch them, without touching the normal
 * lobbies or games. The anticheat profile applied is the player's own unified setting, so the test shows exactly
 * what the server would catch in a real match. /actest leave returns to the main lobby.
 */
public final class ATestService {
    public static final String WORLD_NAME = "ACTest";

    private final Core core;
    private World world;

    public ATestService(Core core) { this.core = core; }

    /** The ATest world, created as a void platform on first use. */
    public synchronized World world() {
        if (world == null) world = Bukkit.getWorld(WORLD_NAME);
        if (world == null) world = create();
        return world;
    }

    public boolean isATest(World w) {
        return w != null && w.getName().equalsIgnoreCase(WORLD_NAME);
    }

    private World create() {
        WorldCreator wc = new WorldCreator(WORLD_NAME);
        wc.environment(World.Environment.NORMAL);
        wc.type(WorldType.NORMAL);
        wc.generateStructures(false);
        wc.generator(new ChunkGenerator() {
            @Override public byte[] generate(World w, Random r, int x, int z) {
                return new byte[32768]; // void: we lay the test platform ourselves
            }
        });
        World w = Bukkit.createWorld(wc);
        if (w == null) return null;
        w.setSpawnFlags(false, false);          // no mob spawning
        w.setStorm(false);
        w.setThundering(false);
        w.setTime(6000);
        w.setGameRuleValue("doDaylightCycle", "false");
        w.setGameRuleValue("doMobSpawning", "false");
        w.setGameRuleValue("keepInventory", "true");
        w.setGameRuleValue("doWeatherCycle", "false");
        buildPlatform(w);
        return w;
    }

    /** A flat 21x21 stone platform at y=64 with a raised rim and the spawn in the middle. */
    private void buildPlatform(World w) {
        int cx = 0, cz = 0, y = 63;
        for (int dx = -10; dx <= 10; dx++) {
            for (int dz = -10; dz <= 10; dz++) {
                w.getBlockAt(cx + dx, y, cz + dz).setType(Material.STONE);
            }
        }
        for (int dx = -10; dx <= 10; dx++) {
            w.getBlockAt(cx + dx, y + 1, cz - 10).setType(Material.COBBLESTONE);
            w.getBlockAt(cx + dx, y + 1, cz + 10).setType(Material.COBBLESTONE);
        }
        for (int dz = -10; dz <= 10; dz++) {
            w.getBlockAt(cx - 10, y + 1, cz + dz).setType(Material.COBBLESTONE);
            w.getBlockAt(cx + 10, y + 1, cz + dz).setType(Material.COBBLESTONE);
        }
        w.setSpawnLocation(cx, y + 1, cz);
    }

    /** Teleport a player to the test server (independent of lobby/game worlds). */
    public void send(Player p) {
        World w = world();
        if (w == null) {
            p.sendMessage(ChatColor.RED + "Could not create the " + WORLD_NAME + " world.");
            return;
        }
        Location loc = w.getSpawnLocation().add(0.5, 0, 0.5);
        p.teleport(loc);
        p.setGameMode(GameMode.ADVENTURE);
        p.setFallDistance(0f);
        p.setVelocity(new org.bukkit.util.Vector(0, 0, 0));
        p.sendMessage(ChatColor.GOLD + "You are on the " + ChatColor.YELLOW + WORLD_NAME
                + ChatColor.GOLD + " anticheat test server.");
        p.sendMessage(ChatColor.GRAY + "Try to cheat (fly, kill aura, ...) — your anticheat profile catches it here"
                + " exactly like in a real match. Leave with " + ChatColor.YELLOW + "/actest leave" + ChatColor.GRAY + ".");
    }

    /** Rebuild the platform (in case someone broke it). */
    public void rebuild() {
        World w = world();
        if (w != null) buildPlatform(w);
    }
}
