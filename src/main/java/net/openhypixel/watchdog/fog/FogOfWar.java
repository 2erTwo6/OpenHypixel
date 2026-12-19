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

import java.lang.reflect.Method;

/**
 * Fog of war (Hypixel-style anticheat visibility). The server only sends a client the POSITION updates of players
 * it can actually see (clear line of sight within a range); updates for hidden players are dropped, so a client
 * never receives fresh positions of someone behind a wall / far away. This is deliberately EXPERIMENTAL and OFF by
 * default (anticheat.fog-of-war: false): Hypixel has not applied a fog of war to every mode yet and it may be rolled
 * back. It only filters the position/rotation/teleport packets — the spawn packet is kept, so a hidden player is
 * frozen at its last known position rather than removed from the client's world.
 */
public final class FogOfWar implements PacketHub.Listener {
    private static final double RANGE = 64.0;
    private static final double STEP = 0.5;

    private volatile boolean enabled;
    /** Horizontal field of view (degrees) used to decide whether the player is actually LOOKING at the target. */
    private volatile double fovDegrees = 180.0;
    private volatile double fovVerticalDegrees = 90.0;

    public void setEnabled(boolean e) { this.enabled = e; }
    public boolean enabled() { return enabled; }
    public void setFov(double horizontal, double vertical) {
        this.fovDegrees = Math.max(1, Math.min(360, horizontal));
        this.fovVerticalDegrees = Math.max(1, Math.min(180, vertical));
    }

    @Override
    public boolean onInbound(Player player, Packet<?> packet) {
        return true; // inbound is not filtered by the fog of war
    }

    @Override
    public boolean onOutbound(Player receiver, Packet<?> packet) {
        if (!enabled || receiver == null || packet == null) return true;
        // Bot clients are NOT fogged: they are the anticheat's own eyes and must see every player. Only real
        // clients (and through them a cheater's ESP) are limited to what they can actually see. A cheating BOT
        // player is still a TARGET and is fogged like any human — its ESP gets nothing it cannot see either.
        if (net.openhypixel.watchdog.framework.Util.isBot(receiver)) return true;
        // only the position/rotation/teleport/head packets carry a hidden-player position the client must not get
        boolean pos;
        int id;
        if (packet instanceof PacketPlayOutEntity) {
            id = reflectEntityId(packet, entityIdMethod);
            pos = id >= 0;
        } else if (packet instanceof PacketPlayOutEntityTeleport) {
            id = reflectEntityId(packet, entityTeleportIdMethod);
            pos = id >= 0;
        } else if (packet instanceof PacketPlayOutEntityHeadRotation) {
            id = reflectEntityId(packet, headRotationIdMethod);
            pos = id >= 0;
        } else {
            return true;
        }
        if (!pos || id == receiver.getEntityId()) return true;
        return canSee(receiver, id);
    }

    /** Line of sight from the receiver's eyes to the target entity (opaque blocks block the view). */
    private boolean canSee(Player receiver, int entityId) {
        World w = receiver.getWorld();
        net.minecraft.server.v1_8_R3.Entity nms = nmsEntity(w, entityId);
        if (nms == null) return true; // unknown/missing: don't hide
        org.bukkit.entity.Entity target = nms.getBukkitEntity();
        if (!(target instanceof Player)) return true; // only hide other players
        Location from = receiver.getEyeLocation();
        Location to = target.getLocation().add(0, 1.0, 0);
        double dx = to.getX() - from.getX(), dy = to.getY() - from.getY(), dz = to.getZ() - from.getZ();
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dist > RANGE) return false;
        if (dist < 0.01) return true; // same position: always visible
        // The player must actually be LOOKING at the target (yaw + pitch inside the FOV cone) — a player with
        // their back turned does not see the target even with a clear line. This is what defeats a locally
        // simulated ESP (180° FOV + yaw/pitch-rate prediction): the server only sends what the player can see.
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

    /** Look an entity up by its network id through the world's entitiesById map (reflective, 1.8.x-safe). */
    private static net.minecraft.server.v1_8_R3.Entity nmsEntity(World w, int id) {
        if (ENTITIES_BY_ID == null) return null;
        try {
            Object map = ENTITIES_BY_ID.get(((org.bukkit.craftbukkit.v1_8_R3.CraftWorld) w).getHandle());
            if (map == null) return null;
            Object e = entitiesByIdGet.invoke(map, id);
            return e instanceof net.minecraft.server.v1_8_R3.Entity ? (net.minecraft.server.v1_8_R3.Entity) e : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static final java.lang.reflect.Field ENTITIES_BY_ID = findEntitiesById();
    private static final java.lang.reflect.Method entitiesByIdGet = findGet();

    private static java.lang.reflect.Field findEntitiesById() {
        try {
            java.lang.reflect.Field f = net.minecraft.server.v1_8_R3.World.class.getDeclaredField("entitiesById");
            f.setAccessible(true);
            return f;
        } catch (Throwable t) {
            return null;
        }
    }

    private static java.lang.reflect.Method findGet() {
        try {
            Class<?> map = net.minecraft.server.v1_8_R3.World.class.getDeclaredField("entitiesById").getType();
            return map.getMethod("get", int.class);
        } catch (Throwable t) {
            return null;
        }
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

    // ---- entity-id extraction, reflective and safe (method names differ across 1.8.x NMS) ----

    private static final Method entityIdMethod = findId(PacketPlayOutEntity.class);
    private static final Method entityTeleportIdMethod = findId(PacketPlayOutEntityTeleport.class);
    private static final Method headRotationIdMethod = findId(PacketPlayOutEntityHeadRotation.class);

    private static Method findId(Class<?> c) {
        for (Method m : c.getMethods()) {
            if (m.getName().equals("a") && m.getParameterTypes().length == 0 && m.getReturnType() == int.class) return m;
        }
        return null;
    }

    private static int reflectEntityId(Packet<?> packet, Method m) {
        if (m == null) return -1;
        try {
            Object id = m.invoke(packet);
            return id instanceof Number ? ((Number) id).intValue() : -1;
        } catch (Throwable t) {
            return -1;
        }
    }
}
