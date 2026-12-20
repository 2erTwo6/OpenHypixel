/*
 * Ported from discursion/hypixel2020 (FSOracle/ProjectLegacy) under the MIT License.
 * Copyright (c) 2026 discursion.
 */
package net.openhypixel.duels;

import net.openhypixel.api.game.GameType;
import net.openhypixel.maps.gen.DuelArenaGenerator;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;

/**
 * Runtime view of a baked Duels arena. The blocks come from the pre-generated map template (a copy of the world
 * folder made by {@code MapTemplate.createInstance}); this only holds the static layout (spawns, goals, build box,
 * void height) for the mode, so it agrees with the baked template by construction.
 */
final class DuelArena {
    /** Arena floor block Y; matches DuelArenaGenerator.FLOOR. */
    static final int FLOOR = 64;
    final String name;
    private final World world;
    private final Location[] spawns = new Location[2];
    final Box[] goals = new Box[2];
    Box build;
    final double voidY;

    static final class Box {
        final int x1, y1, z1, x2, y2, z2;
        Box(int x1, int y1, int z1, int x2, int y2, int z2) {
            this.x1 = Math.min(x1, x2); this.y1 = Math.min(y1, y2); this.z1 = Math.min(z1, z2);
            this.x2 = Math.max(x1, x2); this.y2 = Math.max(y1, y2); this.z2 = Math.max(z1, z2);
        }
        boolean contains(Location l) {
            return l.getX() >= x1 && l.getX() < x2 + 1 && l.getY() >= y1 && l.getY() < y2 + 1 && l.getZ() >= z1 && l.getZ() < z2 + 1;
        }
        boolean contains(Block b) {
            return b.getX() >= x1 && b.getX() <= x2 && b.getY() >= y1 && b.getY() <= y2 && b.getZ() >= z1 && b.getZ() <= z2;
        }
        Location center(World w) { return new Location(w, (x1 + x2 + 1) / 2.0, y1, (z1 + z2 + 1) / 2.0); }
    }

    DuelArena(World w, GameType type) {
        this.world = w;
        DuelArenaGenerator.Layout lay = DuelArenaGenerator.layout(DuelArenaGenerator.mode(type));
        this.name = lay.name;
        this.voidY = lay.voidY;
        for (int i = 0; i < 2; i++) {
            double[] s = lay.spawns[i];
            spawns[i] = new Location(w, s[0], s[1], s[2], (float) s[3], 0f);
            int[] g = lay.goals[i];
            if (g != null) goals[i] = new Box(g[0], g[1], g[2], g[3], g[4], g[5]);
        }
        if (lay.build != null) { int[] b = lay.build; build = new Box(b[0], b[1], b[2], b[3], b[4], b[5]); }
    }

    Location spawn(int side) { return spawns[side == 1 ? 1 : 0].clone(); }

    Location goalCenter(int side) { return goals[side].center(world).add(0, 4, 0); }
}
