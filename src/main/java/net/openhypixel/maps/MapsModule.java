package net.openhypixel.maps;

import net.openhypixel.api.OpenHypixel;
import net.openhypixel.api.Module;
import net.openhypixel.api.map.MapService;
import org.bukkit.Bukkit;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Maps module: template storage (plugins/OpenHypixel/maps), procedural Hypixel-style Bed Wars / SkyWars maps,
 * hub worlds, and game instance worlds. Generation runs synchronously inside enable() so that MapService is
 * complete (isReady() == true) by the time it is registered and any game is created.
 */
public final class MapsModule implements Module {
    private MapServiceImpl service;
    private Worlds worldListener;

    @Override public String name() { return "maps"; }

    @Override
    public void enable(JavaPlugin plugin) {
        worldListener = new Worlds();
        Bukkit.getPluginManager().registerEvents(worldListener, plugin);
        service = new MapServiceImpl(plugin);
        service.start();
        OpenHypixel.register(MapService.class, service);
    }

    @Override
    public void disable() {
        if (service != null) service.shutdown();
        if (worldListener != null) HandlerList.unregisterAll(worldListener);
        service = null;
        worldListener = null;
    }
}
