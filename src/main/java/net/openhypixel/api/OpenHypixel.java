package net.openhypixel.api;

import org.bukkit.plugin.java.JavaPlugin;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Tiny service locator shared by every module. Modules register their services in enable(). */
public final class OpenHypixel {
    private static final Map<Class<?>, Object> SERVICES = new ConcurrentHashMap<>();
    private static JavaPlugin plugin;

    private OpenHypixel() {}

    public static void init(JavaPlugin p) { plugin = p; }
    public static JavaPlugin plugin() { return plugin; }

    public static <T> void register(Class<T> type, T impl) { SERVICES.put(type, impl); }

    /** Remove a service (only when the registered impl is exactly this one). */
    public static <T> void unregister(Class<T> type, T impl) { SERVICES.remove(type, impl); }

    /** @throws IllegalStateException if no module registered the service */
    public static <T> T get(Class<T> type) {
        Object o = SERVICES.get(type);
        if (o == null) throw new IllegalStateException("Service not registered: " + type.getName());
        return type.cast(o);
    }

    public static <T> T find(Class<T> type) { return type.cast(SERVICES.get(type)); }
}
