package net.openhypixel.api.map;

import net.openhypixel.api.game.GameFamily;
import net.openhypixel.api.game.GameType;
import org.bukkit.World;

import java.util.List;

/** Owned by maps. Registered in MapsModule.enable() after templates are generated/loaded. */
public interface MapService {
    List<MapTemplate> templates(GameFamily family);
    /** Templates usable for this type (team count matches). */
    List<MapTemplate> templatesFor(GameType type);
    MapTemplate byName(String name);
    /** The main lobby world and the per-family lobby worlds (generated Hypixel-style hubs). */
    World mainLobby();
    World familyLobby(GameFamily family);
    /** Template an instance world was created from (null if not an instance). */
    MapTemplate templateOf(World w);
}
