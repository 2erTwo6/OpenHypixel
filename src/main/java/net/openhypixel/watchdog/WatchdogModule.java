package net.openhypixel.watchdog;

import net.openhypixel.api.OpenHypixel;
import net.openhypixel.api.Module;
import net.openhypixel.api.packet.PacketHub;
import net.openhypixel.api.watchdog.WatchdogService;
import net.openhypixel.watchdog.checks.blockbreak.BlockBreakChecks;
import net.openhypixel.watchdog.checks.blockplace.BlockPlaceChecks;
import net.openhypixel.watchdog.checks.fight.FightChecks;
import net.openhypixel.watchdog.checks.inventory.InventoryChecks;
import net.openhypixel.watchdog.checks.moving.MovingChecks;
import net.openhypixel.watchdog.command.ReportCommand;
import net.openhypixel.watchdog.command.WatchdogCommand;
import net.openhypixel.watchdog.framework.PacketRouter;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Watchdog: NoCheatPlus-3.16-style anticheat with OpenHypixel presentation (delayed bans, announcements, reports).
 * Builds the framework, registers the WatchdogService, the combat/block/inventory checks of this module and finally
 * the movement checks of the movement builder.
 */
public final class WatchdogModule implements Module {
    private WatchdogServiceImpl service;
    private PacketRouter router;
    private AnticheatListener acListener;

    @Override public String name() { return "watchdog"; }

    @Override
    public void enable(JavaPlugin plugin) {
        WatchdogConfig config = WatchdogConfig.load(plugin);
        service = new WatchdogServiceImpl(plugin, config);
        service.start();
        OpenHypixel.register(WatchdogService.class, service);

        router = new PacketRouter(service);
        // Order matters: block place/break consume their arm swings before fight sees them.
        BlockPlaceChecks.register(service, router, plugin);
        BlockBreakChecks.register(service, router, plugin);
        FightChecks.register(service, router, plugin);
        InventoryChecks.register(service, router, plugin);
        PacketHub.register(router);

        WatchdogCommand wd = new WatchdogCommand(service);
        PluginCommand c = plugin.getCommand("wd");
        if (c != null) { c.setExecutor(wd); c.setTabCompleter(wd); }
        ReportCommand rc = new ReportCommand(service);
        PluginCommand r = plugin.getCommand("report");
        if (r != null) { r.setExecutor(rc); r.setTabCompleter(rc); }

        AnticheatCommand acCmd = new AnticheatCommand(service.anticheat());
        PluginCommand ac = plugin.getCommand("anticheat");
        if (ac != null) { ac.setExecutor(acCmd); ac.setTabCompleter(acCmd); }
        acListener = new AnticheatListener(plugin, service.anticheat());
        service.registerListener(acListener);
        acListener.start();

        MovingChecks.registerAll(service, plugin);
        plugin.getLogger().info("[anticheat] lobby=" + service.anticheat().modeList(false)
                + " game=" + service.anticheat().modeList(true) + " ban-mode=" + (service.anticheat().banReal() ? "real" : "none")
                + " infinite-health=" + service.anticheat().infiniteHealth());
    }

    @Override
    public void disable() {
        try { if (acListener != null) acListener.stop(); } catch (Throwable ignored) {}
        try { MovingChecks.shutdown(); } catch (Throwable ignored) {}
        if (router != null) PacketHub.unregister(router);
        if (service != null) service.shutdown(); // unregisters only this module's listeners/tasks
    }
}
