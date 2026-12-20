package net.openhypixel.api.game;

/** OpenHypixel queue modes. id() matches Hypixel's /play ids. */
public enum GameType {
    BEDWARS_SOLO(GameFamily.BEDWARS, "bedwars_eight_one", "Solo", 1, 8),
    BEDWARS_DOUBLES(GameFamily.BEDWARS, "bedwars_eight_two", "Doubles", 2, 8),
    BEDWARS_3V3V3V3(GameFamily.BEDWARS, "bedwars_four_three", "3v3v3v3", 3, 4),
    BEDWARS_4V4V4V4(GameFamily.BEDWARS, "bedwars_four_four", "4v4v4v4", 4, 4),
    SKYWARS_SOLO_NORMAL(GameFamily.SKYWARS, "solo_normal", "Solo Normal", 1, 12),
    SKYWARS_SOLO_INSANE(GameFamily.SKYWARS, "solo_insane", "Solo Insane", 1, 12),
    SKYWARS_TEAMS_NORMAL(GameFamily.SKYWARS, "teams_normal", "Teams Normal", 2, 8),
    SKYWARS_TEAMS_INSANE(GameFamily.SKYWARS, "teams_insane", "Teams Insane", 2, 8),
    DUELS_CLASSIC(GameFamily.DUELS, "duels_classic_duel", "Classic Duel", 1, 2),
    DUELS_BOXING(GameFamily.DUELS, "duels_boxing_duel", "Boxing Duel", 1, 2),
    DUELS_NODEBUFF(GameFamily.DUELS, "duels_potion_duel", "NoDebuff Duel", 1, 2),
    DUELS_BRIDGE(GameFamily.DUELS, "duels_bridge_duel", "Bridge Duel", 1, 2),
    DUELS_SUMO(GameFamily.DUELS, "duels_sumo_duel", "Sumo Duel", 1, 2),
    DUELS_UHC(GameFamily.DUELS, "duels_uhc_duel", "UHC Duel", 1, 2),
    DUELS_BLITZ(GameFamily.DUELS, "duels_blitz_duel", "Blitz Duel", 1, 2),
    DUELS_OP(GameFamily.DUELS, "duels_op_duel", "OP Duel", 1, 2),
    DUELS_FIST(GameFamily.DUELS, "duels_fist_duel", "Fist Duel", 1, 2),
    DUELS_ARENA(GameFamily.DUELS, "duels_arena_duel", "Arena Duel", 1, 2),
    DUELS_BOW(GameFamily.DUELS, "duels_bow_duel", "Bow Duel", 1, 2),
    DUELS_COMBO(GameFamily.DUELS, "duels_combo_duel", "Combo Duel", 1, 2),
    DUELS_PARKOUR(GameFamily.DUELS, "duels_parkour_duel", "Parkour Duel", 1, 2),
    DUELS_TNT(GameFamily.DUELS, "duels_tnt_duel", "TNT Duel", 1, 2);

    public final GameFamily family;
    private final String id;
    public final String displayName;
    public final int teamSize;
    public final int teams;

    GameType(GameFamily family, String id, String displayName, int teamSize, int teams) {
        this.family = family; this.id = id; this.displayName = displayName; this.teamSize = teamSize; this.teams = teams;
    }

    public String id() { return id; }
    public int maxPlayers() { return teamSize * teams; }
    public boolean insane() { return this == SKYWARS_SOLO_INSANE || this == SKYWARS_TEAMS_INSANE; }

    public static GameType byId(String id) {
        for (GameType t : values()) if (t.id.equalsIgnoreCase(id) || t.name().equalsIgnoreCase(id)) return t;
        return null;
    }
}
