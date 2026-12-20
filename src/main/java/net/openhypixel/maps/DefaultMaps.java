package net.openhypixel.maps;

import net.openhypixel.api.game.GameFamily;
import net.openhypixel.maps.gen.BedwarsGenerator;
import net.openhypixel.maps.gen.DuelArenaGenerator;
import net.openhypixel.maps.gen.GeneratedMap;
import net.openhypixel.maps.gen.SkywarsGenerator;
import net.openhypixel.maps.gen.Themes;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The built-in procedural map rotation (original names, Hypixel-like themes). */
public final class DefaultMaps {
    /** Bump when generator output changes: generated templates with an older version are rebuilt on start. */
    public static final int VERSION = 1;

    public static final class Def {
        public final String name, theme;
        public final GameFamily family;
        public final int teams;
        /** Duels only: the arena mode key (classic/boxing/nodebuff/bridge); null for other families. */
        public final String duelsMode;

        Def(String name, GameFamily family, int teams, String theme) {
            this(name, family, teams, theme, null);
        }

        Def(String name, GameFamily family, int teams, String theme, String duelsMode) {
            this.name = name; this.family = family; this.teams = teams; this.theme = theme; this.duelsMode = duelsMode;
        }

        public String folder() { return name.toLowerCase().replaceAll("[^a-z0-9]+", "_"); }

        /** Keeps the exact seed salt of the original generator (as a number, so existing built-in maps stay bit-identical). */
        private static final int SEED_SALT_HASH = -1269879978;

        private static int pow31(int n) {
            int p = 1;
            for (int i = 0; i < n; i++) p *= 31;
            return p;
        }

        public long seed() {
            int h = SEED_SALT_HASH * pow31(name.length()) + name.hashCode();
            return ((long) (h << 16)) ^ (teams * 7919L) ^ VERSION;
        }

        public GeneratedMap generate() {
            if (family == GameFamily.BEDWARS) return BedwarsGenerator.generate(name, Themes.byId(theme), teams, seed());
            if (family == GameFamily.DUELS) return DuelArenaGenerator.generate(name, duelsMode, seed());
            return SkywarsGenerator.generate(name, Themes.byId(theme), teams, seed());
        }
    }

    private static final List<Def> ALL;

    static {
        List<Def> l = new ArrayList<Def>();
        // Bed Wars 8 teams (Solo / Doubles)
        l.add(new Def("Beacon Point", GameFamily.BEDWARS, 8, "coastal"));
        l.add(new Def("Deepwater", GameFamily.BEDWARS, 8, "aquarium"));
        l.add(new Def("Verdance", GameFamily.BEDWARS, 8, "jungle"));
        l.add(new Def("Cinderforge", GameFamily.BEDWARS, 8, "nether"));
        // Bed Wars 4 teams (3v3v3v3 / 4v4v4v4)
        l.add(new Def("Saltmarsh", GameFamily.BEDWARS, 4, "coastal"));
        l.add(new Def("Glasshaven", GameFamily.BEDWARS, 4, "aquarium"));
        l.add(new Def("Overgrowth", GameFamily.BEDWARS, 4, "jungle"));
        l.add(new Def("Brimstone", GameFamily.BEDWARS, 4, "nether"));
        // SkyWars solo (12 islands)
        l.add(new Def("Mistvale", GameFamily.SKYWARS, 12, "meadow"));
        l.add(new Def("Sandspire", GameFamily.SKYWARS, 12, "desert"));
        l.add(new Def("Frostpeak", GameFamily.SKYWARS, 12, "snow"));
        // SkyWars teams (8 islands, cages for 2)
        l.add(new Def("Cobbleshire", GameFamily.SKYWARS, 8, "shire"));
        l.add(new Def("Driftwood", GameFamily.SKYWARS, 8, "coastal"));
        // Duels: one baked arena template per mode (blocks are pre-generated at startup, matches just copy the world)
        l.add(new Def("Classic Duel", GameFamily.DUELS, 2, "plain", "classic"));
        l.add(new Def("Boxing Duel", GameFamily.DUELS, 2, "plain", "boxing"));
        l.add(new Def("NoDebuff Duel", GameFamily.DUELS, 2, "plain", "nodebuff"));
        l.add(new Def("Bridge Duel", GameFamily.DUELS, 2, "plain", "bridge"));
        l.add(new Def("Sumo Duel", GameFamily.DUELS, 2, "plain", "sumo"));
        l.add(new Def("UHC Duel", GameFamily.DUELS, 2, "plain", "uhc"));
        l.add(new Def("Blitz Duel", GameFamily.DUELS, 2, "plain", "blitz"));
        l.add(new Def("OP Duel", GameFamily.DUELS, 2, "plain", "op"));
        l.add(new Def("Fist Duel", GameFamily.DUELS, 2, "plain", "fist"));
        l.add(new Def("Arena Duel", GameFamily.DUELS, 2, "plain", "arena"));
        l.add(new Def("Bow Duel", GameFamily.DUELS, 2, "plain", "bow"));
        l.add(new Def("Combo Duel", GameFamily.DUELS, 2, "plain", "combo"));
        l.add(new Def("Parkour Duel", GameFamily.DUELS, 2, "plain", "parkour"));
        l.add(new Def("TNT Duel", GameFamily.DUELS, 2, "plain", "tnt"));
        ALL = Collections.unmodifiableList(l);
    }

    private DefaultMaps() {}

    public static List<Def> all() { return ALL; }

    public static Def byName(String name) {
        for (Def d : ALL) if (d.name.equalsIgnoreCase(name)) return d;
        return null;
    }
}
