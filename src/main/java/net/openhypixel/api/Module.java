package net.openhypixel.api;

import org.bukkit.plugin.java.JavaPlugin;

/**
 * A feature module. Enabled in this order by OpenHypixelPlugin:
 * core, maps, watchdog, bots, bedwars, skywars. Disabled in reverse.
 * Register services in enable(); look up other modules' services lazily (at game time), not in enable().
 */
public interface Module {
    String name();
    void enable(JavaPlugin plugin);
    void disable();
}
