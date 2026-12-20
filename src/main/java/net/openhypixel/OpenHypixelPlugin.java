package net.openhypixel;

import net.openhypixel.api.OpenHypixel;
import net.openhypixel.api.Module;
import net.openhypixel.bedwars.BedwarsModule;
import net.openhypixel.bots.BotsModule;
import net.openhypixel.core.CoreModule;
import net.openhypixel.maps.MapsModule;
import net.openhypixel.skywars.SkywarsModule;
import net.openhypixel.watchdog.WatchdogModule;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.logging.Level;

public final class OpenHypixelPlugin extends JavaPlugin {
    private final List<Module> enabled = new ArrayList<>();

    @Override
    public void onEnable() {
        OpenHypixel.init(this);
        saveDefaultConfig();
        List<Module> order = Arrays.asList(
                new CoreModule(), new MapsModule(), new WatchdogModule(),
                new net.openhypixel.friend.FriendModule(),
                new BotsModule(), new net.openhypixel.social.party.PartyModule(),
                new BedwarsModule(), new SkywarsModule(),
                new net.openhypixel.pit.PitModule(), new net.openhypixel.duels.DuelsModule());
        for (Module m : order) {
            try {
                m.enable(this);
                enabled.add(m);
                getLogger().info("Enabled module " + m.name());
            } catch (Throwable t) {
                getLogger().log(Level.SEVERE, "Failed to enable module " + m.name(), t);
            }
        }
    }

    @Override
    public void onDisable() {
        List<Module> rev = new ArrayList<>(enabled);
        Collections.reverse(rev);
        for (Module m : rev) {
            try { m.disable(); } catch (Throwable t) { getLogger().log(Level.SEVERE, "Failed to disable " + m.name(), t); }
        }
        enabled.clear();
    }
}
