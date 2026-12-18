package net.openhypixel.watchdog.checks.inventory;

import net.openhypixel.api.watchdog.CheckType;
import net.openhypixel.watchdog.WatchdogServiceImpl;
import net.openhypixel.watchdog.framework.Check;
import net.openhypixel.watchdog.framework.PlayerData;
import net.openhypixel.watchdog.framework.Util;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.DoubleChest;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

/**
 * Hypixel2026 Inventory.ChestAura: detects rapid / out-of-reach container opening. The 2026 hack client's
 * ChestAura opens every chest inside a radius (and through walls), and ChestStealer empties them quickly.
 * A vanilla player opens one container at a time within normal interact reach. Only world containers count
 * (custom GUIs and the player inventory are excluded).
 */
public final class ChestAuraCheck extends Check {
    static final long WINDOW_MS = 1000;
    static final int MIN_OPENS = 3;
    /** Vanilla container interact reach (border included). */
    static final double OPEN_REACH = 4.5;
    static final double TOLERANCE = 0.5;

    public ChestAuraCheck(WatchdogServiceImpl service) { super(service, CheckType.INVENTORY_CHESTAURA); }

    /** Main thread (InventoryOpenEvent). @return cancel */
    public boolean onOpen(Player p, PlayerData d, Inventory inv, long now) {
        if (exempt(p)) return false;
        InventoryHolder holder = inv == null ? null : inv.getHolder();
        boolean container = holder instanceof BlockState || holder instanceof DoubleChest;
        if (!container) return false;   // not a world container (custom GUI, player inventory)
        InventoryData id = d.inv;
        id.chestOpen(now);
        int opens = id.chestCount(now);
        boolean cancel = false;
        if (opens >= MIN_OPENS) {
            cancel = flag(p, 1.0, "opens=" + opens + " in " + WINDOW_MS + "ms");
        }
        // Distance: the container must be within normal reach of the eye (single blocks only; a DoubleChest
        // holder is not a BlockState and is covered by the rate check above).
        if (!cancel && holder instanceof BlockState) {
            Block b = ((BlockState) holder).getBlock();
            Location l = p.getLocation();
            double eye = l.getY() + Util.eyeHeight(p.isSneaking());
            double dx = b.getX() + 0.5 - l.getX();
            double dy = b.getY() + 0.5 - eye;
            double dz = b.getZ() + 0.5 - l.getZ();
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (dist > OPEN_REACH + TOLERANCE) {
                cancel = flag(p, (dist - OPEN_REACH) * 10.0, "chest=" + Util.fmt(dist));
            }
        }
        return cancel;
    }
}
