/*
 * Ported from discursion/hypixel2020 (FSOracle/ProjectLegacy) under the MIT License.
 * Copyright (c) 2026 discursion.
 */
package net.openhypixel.maps.gen;

import net.openhypixel.api.game.GameFamily;
import net.openhypixel.api.game.GameType;
import net.openhypixel.api.map.MapKeys;
import org.bukkit.Material;
import org.bukkit.block.Biome;

import java.util.Random;

/**
 * Duels arenas, one baked template per mode. Ported from ProjectLegacy's DuelArena but painting into a
 * {@link BlockCanvas} at startup (bake) instead of placing blocks into a live world per match, so a match only
 * copies the pre-generated world folder via {@code MapTemplate.createInstance} - much faster than regenerating
 * the arena every game.
 */
public final class DuelArenaGenerator {
    public static final int FLOOR = 64;

    /** Static arena geometry (no World dependency) so the runtime {@code duels.DuelArena} and the baked template agree. */
    public static final class Layout {
        public final String name;
        /** 2 x {x,y,z,yaw}. */
        public final double[][] spawns;
        /** 2 x {x1,y1,z1,x2,y2,z2}, or null entries when the mode has no goal (only Bridge). */
        public final int[][] goals;
        /** {x1,y1,z1,x2,y2,z2} bridge build box, or null. */
        public final int[] build;
        public final double voidY;

        Layout(String name, double[][] spawns, int[][] goals, int[] build, double voidY) {
            this.name = name; this.spawns = spawns; this.goals = goals; this.build = build; this.voidY = voidY;
        }
    }

    private DuelArenaGenerator() {}

    public static String mode(GameType t) {
        switch (t) {
            case DUELS_BOXING: return "boxing";
            case DUELS_NODEBUFF: return "nodebuff";
            case DUELS_BRIDGE: return "bridge";
            case DUELS_SUMO: return "sumo";
            case DUELS_UHC: return "uhc";
            case DUELS_BLITZ: return "blitz";
            case DUELS_OP: return "op";
            case DUELS_FIST: return "fist";
            case DUELS_ARENA: return "arena";
            case DUELS_BOW: return "bow";
            case DUELS_COMBO: return "combo";
            case DUELS_PARKOUR: return "parkour";
            case DUELS_TNT: return "tnt";
            default: return "classic";
        }
    }

    public static Layout layout(String mode) {
        switch (mode) {
            case "boxing":
                return new Layout("Ring", new double[][]{{-4.5, FLOOR + 1, 0.5, -90}, {5.5, FLOOR + 1, 0.5, 90}},
                        new int[2][], null, FLOOR - 10);
            case "nodebuff":
                return new Layout("Nether Keep", new double[][]{{-12.5, FLOOR + 1, 0.5, -90}, {13.5, FLOOR + 1, 0.5, 90}},
                        new int[2][], null, FLOOR - 10);
            case "bridge":
                return new Layout("Urban", new double[][]{{-20.5, FLOOR + 1, 0.5, -90}, {21.5, FLOOR + 1, 0.5, 90}},
                        new int[][]{{-26, FLOOR - 3, -1, -28, FLOOR, 1}, {26, FLOOR - 3, -1, 28, FLOOR, 1}},
                        new int[]{-32, FLOOR - 6, -14, 32, FLOOR + 8, 14}, FLOOR - 14);
            case "sumo":
                // small circular ring; step off the edge and you fall into the void
                return new Layout("The Dojo", new double[][]{{-4.5, FLOOR + 1, 0.5, -90}, {5.5, FLOOR + 1, 0.5, 90}},
                        new int[2][], null, FLOOR - 4);
            case "uhc":
                return new Layout("Meadow", new double[][]{{-10.5, FLOOR + 1, 0.5, -90}, {11.5, FLOOR + 1, 0.5, 90}},
                        new int[2][], null, FLOOR - 10);
            case "blitz":
                return new Layout("Overgrown", new double[][]{{-8.5, FLOOR + 1, 0.5, -90}, {9.5, FLOOR + 1, 0.5, 90}},
                        new int[2][], null, FLOOR - 10);
            case "op":
                return new Layout("Obsidian Temple", new double[][]{{-12.5, FLOOR + 1, 0.5, -90}, {13.5, FLOOR + 1, 0.5, 90}},
                        new int[2][], null, FLOOR - 10);
            case "fist":
                return new Layout("The Yard", new double[][]{{-5.5, FLOOR + 1, 0.5, -90}, {6.5, FLOOR + 1, 0.5, 90}},
                        new int[2][], null, FLOOR - 4);
            case "arena":
                return new Layout("Colosseum", new double[][]{{-12.5, FLOOR + 1, 0.5, -90}, {13.5, FLOOR + 1, 0.5, 90}},
                        new int[2][], null, FLOOR - 10);
            case "bow":
                return new Layout("Archery Range", new double[][]{{-14.5, FLOOR + 1, 0.5, -90}, {15.5, FLOOR + 1, 0.5, 90}},
                        new int[2][], null, FLOOR - 10);
            case "combo":
                return new Layout("Combo Ring", new double[][]{{-5.5, FLOOR + 1, 0.5, -90}, {6.5, FLOOR + 1, 0.5, 90}},
                        new int[2][], null, FLOOR - 6);
            case "parkour":
                // two start pads at x=-18, a straight course of floating platforms at z=0 to a shared gold finish pad
                return new Layout("Parkour Course", new double[][]{{-18.5, FLOOR + 1, -2.5, -90}, {-18.5, FLOOR + 1, 2.5, -90}},
                        new int[][]{{22, FLOOR - 1, -3, 25, FLOOR + 3, 3}, null}, null, FLOOR - 5);
            case "tnt":
                return new Layout("TNT Pit", new double[][]{{-8.5, FLOOR + 1, 0.5, -90}, {9.5, FLOOR + 1, 0.5, 90}},
                        new int[2][], null, FLOOR - 10);
            default:
                return new Layout("Ruins", new double[][]{{-10.5, FLOOR + 1, 0.5, -90}, {11.5, FLOOR + 1, 0.5, 90}},
                        new int[2][], null, FLOOR - 10);
        }
    }

    public static GeneratedMap generate(String name, String mode, long seed) {
        GeneratedMap gm = new GeneratedMap(name, GameFamily.DUELS);
        gm.teamCounts.add(2);
        gm.biome = "nodebuff".equals(mode) ? Biome.HELL : Biome.PLAINS;
        gm.buildLimitY = 255;
        paint(gm.canvas, mode, seed);
        Layout lay = layout(mode);
        // preload anchors: the instance loader preloads chunks near WAITING_LOBBY / MID points
        gm.point(MapKeys.WAITING_LOBBY, lay.spawns[0][0], lay.spawns[0][1], lay.spawns[0][2], (float) lay.spawns[0][3]);
        for (double[] s : lay.spawns) gm.point(MapKeys.MID, s[0], s[1], s[2], (float) s[3]);
        gm.spawn = new double[]{lay.spawns[0][0], lay.spawns[0][1], lay.spawns[0][2], lay.spawns[0][3]};
        gm.boundsFromCanvas(8);
        gm.meta.put("mode", mode);
        return gm;
    }

    private static void paint(BlockCanvas c, String mode, long seed) {
        if ("boxing".equals(mode)) { boxing(c); return; }
        if ("nodebuff".equals(mode)) { nodebuff(c, seed); return; }
        if ("bridge".equals(mode)) { bridge(c); return; }
        if ("sumo".equals(mode)) { sumo(c); return; }
        if ("uhc".equals(mode)) { uhc(c, seed); return; }
        if ("blitz".equals(mode)) { blitz(c, seed); return; }
        if ("op".equals(mode)) { op(c); return; }
        if ("fist".equals(mode)) { fist(c); return; }
        if ("arena".equals(mode)) { arena(c, seed); return; }
        if ("bow".equals(mode)) { bow(c, seed); return; }
        if ("combo".equals(mode)) { combo(c); return; }
        if ("parkour".equals(mode)) { parkour(c); return; }
        if ("tnt".equals(mode)) { tnt(c); return; }
        classic(c, seed);
    }

    // ------------------------------------------------------------------ the four arenas

    /** Ruined courtyard: grass and cobble floor, mossy stone-brick walls, log pillars for cover. */
    private static void classic(BlockCanvas c, long seed) {
        Random r = new Random(seed);
        int R = 16;
        for (int x = -R; x <= R; x++) for (int z = -R; z <= R; z++) {
            set(c, x, FLOOR - 1, z, Material.DIRT);
            double n = r.nextDouble();
            set(c, x, FLOOR, z, n < 0.12 ? Material.COBBLESTONE : n < 0.18 ? Material.GRAVEL : Material.GRASS);
            if (Math.abs(x) == R || Math.abs(z) == R)
                for (int y = FLOOR + 1; y <= FLOOR + 7; y++) {
                    double m = r.nextDouble();
                    set(c, x, y, z, Material.SMOOTH_BRICK, m < 0.25 ? 1 : m < 0.4 ? 2 : 0);
                }
        }
        int[][] pillars = {{-5, -8}, {5, -8}, {-5, 8}, {5, 8}, {0, -12}, {0, 12}};
        for (int[] p : pillars) for (int y = FLOOR + 1; y <= FLOOR + 4; y++) set(c, p[0], y, p[1], Material.LOG);
        for (int[] p : pillars) set(c, p[0], FLOOR + 5, p[1], Material.LEAVES);
        for (int x = -R; x <= R; x++) for (int z = -R; z <= R; z++)
            if (Math.abs(x) == R || Math.abs(z) == R) set(c, x, FLOOR + 8, z, Material.BARRIER);
    }

    /** Boxing ring: checkered canvas, red and blue corners, fence ropes and a glass cage. */
    private static void boxing(BlockCanvas c) {
        int R = 10;
        for (int x = -R; x <= R; x++) for (int z = -R; z <= R; z++) {
            set(c, x, FLOOR - 1, z, Material.QUARTZ_BLOCK);
            boolean edge = Math.abs(x) == R || Math.abs(z) == R;
            set(c, x, FLOOR, z, Material.WOOL, edge ? 15 : ((x + z) & 1) == 0 ? 0 : 8);
            if (edge) {
                set(c, x, FLOOR + 1, z, Material.FENCE);
                set(c, x, FLOOR + 2, z, Material.FENCE);
                for (int y = FLOOR + 3; y <= FLOOR + 6; y++) set(c, x, y, z, Material.GLASS);
            }
        }
        for (int s = -1; s <= 1; s += 2) for (int t = -1; t <= 1; t += 2) {
            int x = s * (R - 1), z = t * (R - 1);
            for (int y = FLOOR + 1; y <= FLOOR + 3; y++) set(c, x, y, z, Material.WOOL, s < 0 ? 14 : 11);
            set(c, x, FLOOR + 4, z, Material.GLOWSTONE);
        }
    }

    /** Nether keep: nether-brick court, netherrack walls with fence battlements, glowstone braziers. */
    private static void nodebuff(BlockCanvas c, long seed) {
        Random r = new Random(seed);
        int R = 18;
        for (int x = -R; x <= R; x++) for (int z = -R; z <= R; z++) {
            set(c, x, FLOOR - 1, z, Material.NETHERRACK);
            set(c, x, FLOOR, z, (Math.abs(x) % 6 == 0 || Math.abs(z) % 6 == 0) ? Material.NETHER_BRICK
                    : (r.nextDouble() < 0.1 ? Material.SOUL_SAND : Material.NETHERRACK));
            if (Math.abs(x) == R || Math.abs(z) == R) {
                for (int y = FLOOR + 1; y <= FLOOR + 6; y++) set(c, x, y, z, y % 3 == 0 ? Material.NETHER_BRICK : Material.NETHERRACK);
                set(c, x, FLOOR + 7, z, Material.NETHER_FENCE);
                set(c, x, FLOOR + 8, z, Material.BARRIER);
            }
        }
        // soul sand slows players: keep the fighting lanes clean
        for (int x = -R + 1; x < R; x++) for (int z = -2; z <= 2; z++) set(c, x, FLOOR, z, Material.NETHER_BRICK);
        int[][] braziers = {{-12, -12}, {12, -12}, {-12, 12}, {12, 12}};
        for (int[] b : braziers) {
            for (int y = FLOOR + 1; y <= FLOOR + 3; y++) set(c, b[0], y, b[1], Material.NETHER_BRICK);
            set(c, b[0], FLOOR + 4, b[1], Material.GLOWSTONE);
        }
    }

    /**
     * Bridge "Urban": red island (x &lt; 0) and blue island (x &gt; 0) joined by a 5-wide bridge with a mid platform.
     * Each island has its goal portal (3x3 pit lined with team glass and an end-portal-coloured floor) behind its
     * spawn. Below the islands is the void.
     */
    private static void bridge(BlockCanvas c) {
        for (int side = 0; side < 2; side++) {
            int dir = side == 0 ? -1 : 1, color = side == 0 ? 14 : 11;
            for (int ax = 18; ax <= 31; ax++) for (int z = -7; z <= 7; z++) {
                int x = dir * ax;
                set(c, x, FLOOR - 2, z, Material.STAINED_CLAY, 15);
                set(c, x, FLOOR - 1, z, Material.STAINED_CLAY, color);
                set(c, x, FLOOR, z, Material.STAINED_CLAY, (Math.abs(z) == 7 || ax == 31) ? 0 : color);
            }
            // goal pit at |x| 26..28, z -1..1, 3 deep
            for (int ax = 25; ax <= 29; ax++) for (int z = -2; z <= 2; z++) {
                int x = dir * ax;
                boolean inner = ax >= 26 && ax <= 28 && Math.abs(z) <= 1;
                for (int y = FLOOR - 4; y <= FLOOR; y++) {
                    if (inner) set(c, x, y, z, y == FLOOR - 4 ? Material.OBSIDIAN : Material.AIR);
                    else set(c, x, y, z, Material.STAINED_GLASS, color);
                }
            }
            // spawn hut posts
            for (int z = -3; z <= 3; z += 6) for (int y = FLOOR + 1; y <= FLOOR + 3; y++) set(c, dir * 20, y, z, Material.STAINED_CLAY, color);
        }
        // bridge deck
        for (int x = -17; x <= 17; x++) for (int z = -2; z <= 2; z++) {
            set(c, x, FLOOR, z, Material.STAINED_CLAY, Math.abs(z) == 2 ? 8 : 0);
        }
        for (int x = -4; x <= 4; x++) for (int z = -5; z <= 5; z++) set(c, x, FLOOR, z, Material.STAINED_CLAY, Math.abs(x) == 4 || Math.abs(z) == 5 ? 7 : 0);
        set(c, 0, FLOOR + 1, 0, Material.AIR);
    }

    /** Sumo "The Dojo": a small circular quartz ring; step off the edge and you are out. */
    private static void sumo(BlockCanvas c) {
        int R = 7;
        for (int x = -R; x <= R; x++) for (int z = -R; z <= R; z++) {
            double d = Math.sqrt(x * x + z * z);
            if (d > R + 0.3) continue;
            set(c, x, FLOOR - 1, z, Material.COBBLESTONE);
            set(c, x, FLOOR, z, d > R - 1.2 ? Material.WOOL : Material.QUARTZ_BLOCK, d > R - 1.2 ? 8 : 0);
        }
        for (int x = -R - 2; x <= R + 2; x++) for (int z = -R - 2; z <= R + 2; z++)
            if (Math.sqrt(x * x + z * z) > R + 0.3 && Math.sqrt(x * x + z * z) <= R + 2.3) {
                set(c, x, FLOOR - 1, z, Material.COBBLESTONE); // a short lip beyond the ring, then void
            }
    }

    /** UHC "Meadow": a grassy plains clearing with a few oaks; cobble ring and no regen. */
    private static void uhc(BlockCanvas c, long seed) {
        Random r = new Random(seed);
        int R = 14;
        for (int x = -R; x <= R; x++) for (int z = -R; z <= R; z++) {
            double d = Math.sqrt(x * x + z * z);
            if (d > R + 0.3) continue;
            set(c, x, FLOOR - 1, z, Material.DIRT);
            set(c, x, FLOOR, z, Math.abs(x) == R || Math.abs(z) == R ? Material.COBBLESTONE : Material.GRASS);
        }
        int[][] trees = {{-6, -5}, {7, 4}, {-4, 8}, {8, -8}};
        for (int[] t : trees) {
            for (int y = FLOOR + 1; y <= FLOOR + 4; y++) set(c, t[0], y, t[1], Material.LOG);
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) set(c, t[0] + dx, FLOOR + 5, t[1] + dz, Material.LEAVES);
            set(c, t[0], FLOOR + 6, t[1], Material.LEAVES);
        }
        for (int x = -R; x <= R; x++) for (int z = -R; z <= R; z++)
            if (Math.abs(x) == R || Math.abs(z) == R) set(c, x, FLOOR + 6, z, Material.BARRIER);
    }

    /** Blitz "Overgrown": a small courtyard of smooth brick with log pillars and a mossy floor. */
    private static void blitz(BlockCanvas c, long seed) {
        Random r = new Random(seed);
        int R = 11;
        for (int x = -R; x <= R; x++) for (int z = -R; z <= R; z++) {
            set(c, x, FLOOR - 1, z, Material.DIRT);
            double n = r.nextDouble();
            set(c, x, FLOOR, z, n < 0.1 ? Material.MOSSY_COBBLESTONE : Material.SMOOTH_BRICK);
            if (Math.abs(x) == R || Math.abs(z) == R)
                for (int y = FLOOR + 1; y <= FLOOR + 5; y++) set(c, x, y, z, Material.SMOOTH_BRICK, y == FLOOR + 5 ? 2 : 0);
        }
        int[][] pillars = {{-6, -6}, {6, -6}, {-6, 6}, {6, 6}};
        for (int[] p : pillars) for (int y = FLOOR + 1; y <= FLOOR + 4; y++) set(c, p[0], y, p[1], Material.LOG);
        for (int x = -R; x <= R; x++) for (int z = -R; z <= R; z++)
            if (Math.abs(x) == R || Math.abs(z) == R) set(c, x, FLOOR + 6, z, Material.BARRIER);
    }

    /** OP "Obsidian Temple": stone-brick court with obsidian pillars and glowstone braziers. */
    private static void op(BlockCanvas c) {
        int R = 16;
        for (int x = -R; x <= R; x++) for (int z = -R; z <= R; z++) {
            set(c, x, FLOOR - 1, z, Material.SMOOTH_BRICK);
            set(c, x, FLOOR, z, (Math.abs(x) % 8 == 0 || Math.abs(z) % 8 == 0) ? Material.OBSIDIAN : Material.SMOOTH_BRICK);
            if (Math.abs(x) == R || Math.abs(z) == R)
                for (int y = FLOOR + 1; y <= FLOOR + 6; y++) set(c, x, y, z, Material.OBSIDIAN);
        }
        int[][] braziers = {{-10, -10}, {10, -10}, {-10, 10}, {10, 10}};
        for (int[] b : braziers) {
            for (int y = FLOOR + 1; y <= FLOOR + 3; y++) set(c, b[0], y, b[1], Material.OBSIDIAN);
            set(c, b[0], FLOOR + 4, b[1], Material.GLOWSTONE);
        }
        for (int x = -R; x <= R; x++) for (int z = -R; z <= R; z++)
            if (Math.abs(x) == R || Math.abs(z) == R) set(c, x, FLOOR + 7, z, Material.BARRIER);
    }

    /** Fist "The Yard": a square wooden platform; punches only, step off and you are out. */
    private static void fist(BlockCanvas c) {
        int R = 8;
        for (int x = -R; x <= R; x++) for (int z = -R; z <= R; z++) {
            set(c, x, FLOOR - 1, z, Material.DIRT);
            boolean edge = Math.abs(x) == R || Math.abs(z) == R;
            set(c, x, FLOOR, z, edge ? Material.WOOL : Material.WOOD, edge ? 12 : 0);
            if (edge) for (int y = FLOOR + 1; y <= FLOOR + 1; y++) set(c, x, y, z, Material.WOOD_STEP, 0);
        }
    }

    /** Arena "Colosseum": an open sandy court with a low sandstone wall and corner pillars. */
    private static void arena(BlockCanvas c, long seed) {
        Random r = new Random(seed);
        int R = 15;
        for (int x = -R; x <= R; x++) for (int z = -R; z <= R; z++) {
            set(c, x, FLOOR - 1, z, Material.SANDSTONE);
            double n = r.nextDouble();
            set(c, x, FLOOR, z, n < 0.08 ? Material.GRAVEL : Material.SAND);
            if (Math.abs(x) == R || Math.abs(z) == R)
                for (int y = FLOOR + 1; y <= FLOOR + 3; y++) set(c, x, y, z, Material.SANDSTONE);
        }
        int[][] pillars = {{-10, -10}, {10, -10}, {-10, 10}, {10, 10}};
        for (int[] p : pillars) for (int y = FLOOR + 4; y <= FLOOR + 6; y++) set(c, p[0], y, p[1], Material.SANDSTONE, 2);
        for (int x = -R; x <= R; x++) for (int z = -R; z <= R; z++)
            if (Math.abs(x) == R || Math.abs(z) == R) set(c, x, FLOOR + 4, z, Material.BARRIER);
    }

    /** Bow "Archery Range": a long flat grass field with a few cover pillars; nothing blocks the sightlines. */
    private static void bow(BlockCanvas c, long seed) {
        Random r = new Random(seed);
        int R = 18;
        for (int x = -R; x <= R; x++) for (int z = -R; z <= R; z++) {
            set(c, x, FLOOR - 1, z, Material.DIRT);
            set(c, x, FLOOR, z, r.nextDouble() < 0.05 ? Material.COBBLESTONE : Material.GRASS);
        }
        int[][] pillars = {{-8, -4}, {8, -4}, {-8, 4}, {8, 4}, {0, -8}, {0, 8}};
        for (int[] p : pillars) for (int y = FLOOR + 1; y <= FLOOR + 3; y++) set(c, p[0], y, p[1], Material.LOG);
        for (int x = -R; x <= R; x++) for (int z = -R; z <= R; z++)
            if (Math.abs(x) == R || Math.abs(z) == R) set(c, x, FLOOR + 4, z, Material.BARRIER);
    }

    /** Combo "Combo Ring": a small quartz ring like Sumo but with a low rim to bounce off; combo knockouts. */
    private static void combo(BlockCanvas c) {
        int R = 8;
        for (int x = -R; x <= R; x++) for (int z = -R; z <= R; z++) {
            double d = Math.sqrt(x * x + z * z);
            if (d > R + 0.3) continue;
            set(c, x, FLOOR - 1, z, Material.COBBLESTONE);
            set(c, x, FLOOR, z, Material.QUARTZ_BLOCK);
            if (d > R - 1.2) for (int y = FLOOR + 1; y <= FLOOR + 1; y++) set(c, x, y, z, Material.QUARTZ_STAIRS, 0);
        }
    }

    /**
     * Parkour "Parkour Course": two start pads at x=-18, a straight lane of floating platforms (3 wide, 1-block gaps,
     * small height steps) across the void to a gold finish pad at x=22 (goals[0] is the finish box). Falling off the
     * course (below FLOOR-5) loses. The lane is straight at z=0 so bots can run it too.
     */
    private static void parkour(BlockCanvas c) {
        // start pads
        for (int z = -3; z <= -1; z++) { set(c, -18, FLOOR, z, Material.WOOL, 14); set(c, -19, FLOOR, z, Material.STAINED_CLAY, 14); }
        for (int z = 1; z <= 3; z++) { set(c, -18, FLOOR, z, Material.WOOL, 11); set(c, -19, FLOOR, z, Material.STAINED_CLAY, 11); }
        // straight course: platforms every 4 blocks at z=0, 3 wide, alternate a half-block step
        for (int i = 0; i < 9; i++) {
            int x = -14 + i * 4;
            int y = FLOOR + (i % 2);
            for (int dx = 0; dx < 3; dx++) for (int dz = -1; dz <= 1; dz++) set(c, x + dx, y, dz, Material.QUARTZ_BLOCK);
        }
        // finish pad
        for (int x = 22; x <= 25; x++) for (int z = -3; z <= 3; z++) {
            set(c, x, FLOOR, z, Material.GOLD_BLOCK);
            set(c, x, FLOOR + 1, z, Material.GLASS);
        }
    }

    /** TNT "TNT Pit": a flat stone court; you get TNT and a flint in your kit, no natural regeneration. */
    private static void tnt(BlockCanvas c) {
        int R = 12;
        for (int x = -R; x <= R; x++) for (int z = -R; z <= R; z++) {
            set(c, x, FLOOR - 1, z, Material.STONE);
            set(c, x, FLOOR, z, Material.SMOOTH_BRICK, 1);
            if (Math.abs(x) == R || Math.abs(z) == R)
                for (int y = FLOOR + 1; y <= FLOOR + 3; y++) set(c, x, y, z, Material.SMOOTH_BRICK);
        }
        for (int x = -R; x <= R; x++) for (int z = -R; z <= R; z++)
            if (Math.abs(x) == R || Math.abs(z) == R) set(c, x, FLOOR + 4, z, Material.BARRIER);
    }

    @SuppressWarnings("deprecation")
    private static void set(BlockCanvas c, int x, int y, int z, Material m, int data) {
        c.set(x, y, z, m.getId(), data);
    }

    private static void set(BlockCanvas c, int x, int y, int z, Material m) { set(c, x, y, z, m, 0); }
}
