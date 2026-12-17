package net.openhypixel.api.game;

import net.openhypixel.api.map.MapTemplate;

/** Registered by the bedwars and skywars modules into GameManager during enable(). */
public interface GameProvider {
    GameFamily family();
    /** Create a new game instance (world copied from the template). Called on the main thread. */
    Game create(GameType type, MapTemplate map, String gameId);
}
