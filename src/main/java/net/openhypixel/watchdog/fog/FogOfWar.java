package net.openhypixel.watchdog.fog;

import net.minecraft.server.v1_8_R3.Packet;
import net.minecraft.server.v1_8_R3.PacketPlayOutEntity;
import net.minecraft.server.v1_8_R3.PacketPlayOutEntityHeadRotation;
import net.minecraft.server.v1_8_R3.PacketPlayOutEntityTeleport;
import net.openhypixel.api.packet.PacketHub;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.Field;
import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Fog of war (Hypixel-style anticheat visibility). The server only sends a client the POSITION updates of players
 * it can actually SEE: the target must be inside the player's field of view (yaw/pitch vs. the FOV cone) AND have a
 * clear line of sight within a range. Updates of hidden players are dropped, so a client never receives fresh
 * positions of someone behind a wall, far away, or behind its back — this defeats a locally simulated ESP (180° FOV
 * + yaw/pitch-rate prediction), which has nothing to show for a target it never received.
 *
 * <p>EXPERIMENTAL and OFF by default ({@code anticheat.fog-of-war: false}): Hypixel has not applied a fog of war to
 * every mode yet and it may be rolled back. Only the position/rotation/teleport packets are filtered; the spawn
 * packet is kept, so a hidden player is frozen at its last known position rather than removed from the world.
 * Bot clients are NOT fogged (they are the anticheat's own eyes and must see every player); a cheating bot player
 * is still a target and is fogged like any human.
 *
 * <p>The visibility set is recomputed on the MAIN thread every tick (Bukkit API is not thread-safe), and the Netty
 * outbound path only reads the cached set — no cross-thread Bukkit access, which is what made the fog flaky. The
 * entity id is read reflectively from the {@code protected int a} FIELD (there is no {@code a()} accessor in 1.8.8).
 */
public final class FogOfWar implements PacketHub.Listener {
    private static final double RANGE = 64.0;
    private static final double STEP = 0.5;

    private final JavaPlugin plugin;
    private final Map<Integer, Set<Integer>> visible = new ConcurrentHashMap<Integer, Set<Integer>>();

    private volatile boolean enabled;
    /** Horizontal field of view (degrees) used to decide whether the player is actually LOOKING at the target. */
    private volatile double fovDegrees = 180.0;
    private volatile double fovVerticalDegrees = 90.0;

    private volatile int taskId = -1;

    public FogOfWar(JavaPlugin plugin) { this.plugin = plugin; }

    public void setEnabled(boolean e) { this.enabled = e; }
    public boolean enabled() { return enabled; }
    public void setFov(double horizontal, double vertical) {
        this.fovDegrees = Math.max(1, Math.min(360, horizontal));
        this.fovVerticalDegrees = Math.max(1, Math.min(180, vertical));
    }

    /** Start the per-tick visibility recompute on the main thread. */
    public void start() {
        if (taskId == -1 && plugin != null) {
            taskId = plugin.getServer().getScheduler().runTaskTimer(plugin, this::recompute, 1L, 1L).getTaskId();
        }
    }

    public void stop() {
        if (taskId != -1 && plugin != null) {
            plugin.getServer().getScheduler().cancelTask(taskId);
            taskId = -1;
        }
        visible.clear();
    }

    @Override
    public boolean onInbound(Player player, Packet<?> packet) {
        return true; // inbound is not filtered by the fog of war
    }

    @Override
    public boolean onOutbound(Player receiver, Packet<?> packet) {
        if (!enabled || receiver == null || packet == null) return true;
        // Bot clients are NOT fogged: they are the anticheat's own eyes and must see every player.
        if (net.openhypixel.watchdog.framework.Util.isBot(receiver)) return true;
        // only the position/rotation/teleport/head packets carry a hidden-player position the client must not get
        boolean pos = packet instanceof PacketPlayOutEntity
                || packet instanceof PacketPlayOutEntityTeleport
                || packet instanceof PacketPlayOutEntityHeadRotation;
        if (!pos) return true;
        int id = entityId(packet);
        if (id < 0 || id == receiver.getEntityId()) return true;
        // Read the main-thread computed visibility set; if it is not ready yet, be conservative and send.
        Set<Integer> s = visible.get(receiver.getEntityId());
        return s == null || s.contains(id);
    }

    /** Main-thread per-tick recompute of every real client's visible-player set. */
    private void recompute() {
        if (!enabled) {
            if (!visible.isEmpty()) visible.clear();
            return;
        }
        Collection<? extends Player> players = plugin.getServer().getOnlinePlayers();
        for (Player r : players) {
            if (r == null || !r.isOnline() || net.openhypixel.watchdog.framework.Util.isBot(r)) {
                visible.remove(r == null ? -1 : r.getEntityId());
                continue;
            }
            Set<Integer> set = new HashSet<Integer>();
            for (Player t : players) {
                if (t == null || t == r || !t.isOnline() || t.isDead() || !t.isValid()) continue;
                if (canSee(r, t)) set.add(t.getEntityId());
            }
            visible.put(r.getEntityId(), set);
        }
    }

    /** Main-thread only: the target is visible when it is inside the FOV cone AND within range AND line-of-sight clear. */
    private boolean canSee(Player receiver, Player target) {
        World w = receiver.getWorld();
        if (w != target.getWorld()) return false;
        Location from = receiver.getEyeLocation();
        Location to = target.getLocation().add(0, 1.0, 0);
        double dx = to.getX() - from.getX(), dy = to.getY() - from.getY(), dz = to.getZ() - from.getZ();
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dist > RANGE) return false;
        if (dist < 0.01) return true; // same position: always visible
        // The player must actually be LOOKING at the target (yaw + pitch inside the FOV cone) — a player with
        // their back turned does not see the target even with a clear line.
        double yaw = receiver.getLocation().getYaw();
        double pitch = receiver.getLocation().getPitch();
        double targetYaw = Math.toDegrees(Math.atan2(-dx, dz));
        double targetPitch = Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        double dyaw = angleDiff(targetYaw - yaw);
        double dpitch = angleDiff(targetPitch - pitch);
        if (Math.abs(dyaw) > fovDegrees / 2.0) return false;
        if (Math.abs(dpitch) > fovVerticalDegrees / 2.0) return false;
        return lineOfSight(w, from, to, dist);
    }

    /** Normalize an angle difference to [-180, 180]. */
    private static double angleDiff(double a) {
        while (a > 180) a -= 360;
        while (a < -180) a += 360;
        return a;
    }

    private static boolean lineOfSight(World w, Location from, Location to, double dist) {
        int steps = Math.max(1, (int) Math.ceil(dist / STEP));
        double dx = (to.getX() - from.getX()) / steps, dy = (to.getY() - from.getY()) / steps, dz = (to.getZ() - from.getZ()) / steps;
        double x = from.getX(), y = from.getY(), z = from.getZ();
        for (int i = 1; i < steps; i++) {
            x += dx; y += dy; z += dz;
            Block b = w.getBlockAt((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
            if (b.getType().isOccluding()) return false; // an opaque block blocks the view
        }
        return true;
    }

    // ---- entity-id extraction: 1.8.8 keeps the id in a PROTECTED FIELD `a` (no a() accessor) ----

    private static final Map<Class<?>, Field> FIELD_CACHE = new ConcurrentHashMap<Class<?>, Field>();

    private static int entityId(Packet<?> packet) {
        Class<?> c = packet.getClass();
        while (c != null && c != Object.class) {
            Field f = FIELD_CACHE.get(c);
            if (f == null) {
                try {
                    f = c.getDeclaredField("a");
                    f.setAccessible(true);
                    FIELD_CACHE.put(c, f);
                } catch (Throwable t) {
                    FIELD_CACHE.put(c, NO_FIELD);
                    c = c.getSuperclass();
                    continue;
                }
            }
            if (f == NO_FIELD) { c = c.getSuperclass(); continue; }
            try { return f.getInt(packet); } catch (Throwable t) { return -1; }
        }
        return -1;
    }

    private static final Field NO_FIELD;
    static {
        Field nf = null;
        try { nf = Field.class.getDeclaredField("NO_FIELD"); } catch (Throwable ignored) {}
        NO_FIELD = nf; // a sentinel; never actually a real field of a packet class
    }
}
