package net.openhypixel.watchdog.checks.moving;

import net.openhypixel.watchdog.framework.LegacyCritBurst;
import net.openhypixel.watchdog.checks.net.PacketClock;
import net.openhypixel.watchdog.framework.Util;
import net.minecraft.server.v1_8_R3.EntityPlayer;
import net.minecraft.server.v1_8_R3.GenericAttributes;
import net.minecraft.server.v1_8_R3.WorldServer;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.craftbukkit.v1_8_R3.CraftWorld;
import org.bukkit.craftbukkit.v1_8_R3.entity.CraftPlayer;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * Evaluates queued client ticks on the main thread, in order, after the server processed them. Each tick runs
 * Velocity -> SurvivalFly/CreativeFly -> NoFall -> Passable and then commits the new position and physics chain.
 * The first set-back request ends the batch (the remaining ticks precede the teleport confirmation anyway).
 */
final class MoveProcessor {
    private static final double SQRT2 = Math.sqrt(2.0);

    private final MovingEngine eng;

    MoveProcessor(MovingEngine eng) { this.eng = eng; }

    /** @return the set-back location to apply, or null. */
    Location process(Player p, MovingData d, List<FlyingEntry> batch, boolean liveLast) {
        if (batch.isEmpty()) return null;
        EntityPlayer h = ((CraftPlayer) p).getHandle();
        WorldServer w = ((CraftWorld) p.getWorld()).getHandle();
        long now = System.currentTimeMillis();
        for (int i = 0; i < batch.size(); i++) {
            FlyingEntry e = batch.get(i);
            boolean live = liveLast && i == batch.size() - 1;
            Location sb;
            try {
                sb = processEntry(p, h, w, d, e, live, now);
            } catch (Throwable t) {
                eng.logError("moving check failed for " + p.getName(), t);
                resync(p, h, d, 3);
                return null;
            }
            if (sb != null) return sb;
        }
        return null;
    }

    void resync(Player p, EntityPlayer h, MovingData d, int lenient) {
        d.resetPhysics(p.getWorld().getName(), h.locX, h.locY, h.locZ);
        d.awaitTeleport = false;
        d.leniencyTicks = Math.max(d.leniencyTicks, lenient);
    }

    private Location processEntry(Player p, EntityPlayer h, WorldServer w, MovingData d, FlyingEntry e, boolean live, long now) {
        if (e.ignored) return null;
        String worldName = p.getWorld().getName();
        if (e.confirm) {
            d.resetPhysics(worldName, e.x, e.y, e.z);
            d.awaitTeleport = false;
            // The client's first ticks after a teleport may be merged/unreported (motion was zeroed, moves < 0.03),
            // so skip the motion prediction briefly instead of setting back again (would loop forever).
            d.leniencyTicks = Math.max(d.leniencyTicks, 3);
            return null;
        }
        int ping = Math.max(0, Math.min(1000, h.ping));
        if (d.awaitTeleport) {
            if (now - d.awaitSince > Math.min(8000L, 3000L + 3L * ping)) resync(p, h, d, 3);
            else return null;
        }
        if (!d.hasPos || !worldName.equals(d.world)) resync(p, h, d, 3);
        if (p.isDead() || h.dead || p.isInsideVehicle() || p.isSleeping()) {
            resync(p, h, d, 5);
            return null;
        }
        if (e.critOffset && legacyCritSkip(w, h, d, e)) return null;

        MoveContext c = new MoveContext();
        c.player = p;
        c.handle = h;
        c.world = w;
        c.data = d;
        c.entry = e;
        c.live = live;
        c.now = now;
        c.ping = ping;
        c.fromX = d.x; c.fromY = d.y; c.fromZ = d.z;
        c.hasPos = e.hasPos;
        c.toX = e.hasPos ? e.x : d.x;
        c.toY = e.hasPos ? e.y : d.y;
        c.toZ = e.hasPos ? e.z : d.z;
        c.dx = c.toX - c.fromX;
        c.dy = c.toY - c.fromY;
        c.dz = c.toZ - c.fromZ;
        c.hDist = Math.sqrt(c.dx * c.dx + c.dz * c.dz);

        long tick = PacketClock.serverTicks();
        PosInfo last = d.lastInfo;
        if (last != null && d.lastInfoTick == tick && last.x == c.fromX && last.y == c.fromY && last.z == c.fromZ) {
            c.from = last;
        } else {
            c.from = Collisions.info(w, h, c.fromX, c.fromY, c.fromZ, d.ghosts, e.time);
        }
        // The client landed less than 0.03 below its last reported position and so never reported it (step-up jump
        // peaking at +1.0156): it stands on that ground, so judge the move from it as a ground move.
        if (!c.from.ground && d.unreported && d.prevClientGround
                && Collisions.groundWithin(w, h, c.fromX, c.fromY, c.fromZ, SurvivalFly.UNREPORTED, d.ghosts, e.time)) {
            c.from.ground = true;
            c.from.nearGround = true;
        }
        c.to = e.hasPos ? Collisions.info(w, h, c.toX, c.toY, c.toZ, d.ghosts, e.time) : c.from;

        // ------------------------------------------------------------------ modifiers
        GameMode gm = p.getGameMode();
        c.spectator = gm == GameMode.SPECTATOR;
        c.creativeLike = c.spectator || gm == GameMode.CREATIVE;
        c.flyingMode = c.creativeLike || h.abilities.isFlying || now < d.flyGraceUntil;
        c.sprinting = h.isSprinting() || d.sprintPrev;
        boolean sneakingNow = p.isSneaking();
        boolean blockingNow = p.isBlocking();
        c.sneaking = sneakingNow && d.sneakTicks >= 2;
        c.blocking = blockingNow && d.blockTicks >= 3;
        // Sneaking/using an item stops sprinting client-side in the same tick: no sprint grace then.
        if (c.sneaking || c.blocking) c.sprinting = h.isSprinting();
        double inputFactor = (c.sneaking ? 0.3 : 1.0) * (c.blocking ? 0.2 : 1.0);
        c.inputMag = Math.min(1.0, 0.98 * SQRT2 * inputFactor);
        double base = d.walkBase;
        try {
            base = Math.max(base, h.getAttributeInstance(GenericAttributes.MOVEMENT_SPEED).b());
        } catch (Throwable ignored) {
            // attribute map not ready
        }
        double speed = base * (d.speedAmp >= 0 ? 1.0 + 0.2 * (d.speedAmp + 1) : 1.0);
        if (c.sprinting) speed *= 1.3;
        c.moveSpeed = speed;
        c.jumpAmp = d.jumpAmp;
        c.jumpMotion = 0.42 + (d.jumpAmp >= 0 ? 0.1 * (d.jumpAmp + 1) : 0.0);
        c.push = push(p, d, tick);
        c.depthStrider = depthStrider(p);
        c.attacked = d.attackedIn(e.seq);
        c.velocities = d.velocity.usable(e.seq, 20L + 2L * (ping / 50));

        // ------------------------------------------------------------------ checks
        // TEMP DEBUG (remove after test): why is a real player's flight not being pulled back?
        if (!Util.isBot(c.player) && (c.flyingMode || (!c.from.ground && !c.to.ground))
                && (c.flyingMode || d.hoverTicks % 20 == 0)) {
            org.bukkit.Bukkit.getLogger().info("[WD-DBG] " + c.player.getName()
                    + " fly=" + c.flyingMode + " noFly=" + eng.noFlight(c.player)
                    + " creat=" + c.creativeLike + " isFly=" + h.abilities.isFlying
                    + " active=" + eng.active(c.player, net.openhypixel.api.watchdog.CheckType.MOVING_SURVIVALFLY)
                    + " hover=" + d.hoverTicks + " len=" + d.leniencyTicks + " hasPos=" + c.hasPos
                    + " dy=" + String.format("%.3f", c.dy) + " h=" + String.format("%.3f", c.hDist)
                    + " amp=" + d.speedAmp + " vel=" + c.velocities.size()
                    + " spd=" + String.format("%.3f", c.moveSpeed)
                    + " ground=" + c.from.ground + "->" + c.to.ground);
        }
        c.legacyHover = eng.legacy(c.player, "hover") && legacyHoverPattern(c, d);
        if (!eng.spectator(c.player)) {
            VelocityCheck.check(eng, c);
            if (c.flyingMode && !c.creativeLike && eng.noFlight(c.player) && !eng.spectator(c.player)) {
                // Flying where the profile forbids it (survival/adventure flight, e.g. a fly hack or leftover op
                // flight): flag the flight itself — SurvivalFly's speed model would accept a slow vertical/hover
                // flight (dy 0.375 < jump 0.42), so the mere act of flying in a no-flight profile is a violation.
                if (h.abilities.isFlying && eng.active(c.player, net.openhypixel.api.watchdog.CheckType.MOVING_SURVIVALFLY)) {
                    boolean cancel = eng.flag(c.player, net.openhypixel.api.watchdog.CheckType.MOVING_SURVIVALFLY, 5.0,
                            "forbidden flight (no-flight profile)");
                    if (cancel) c.requestSetback(c.fromLocation());
                }
                SurvivalFly.check(eng, c);
            } else if (c.flyingMode) CreativeFly.check(eng, c);
            else {
                SurvivalFly.check(eng, c);
                // A no-flight profile must also catch a fly hack that never set isFlying (allowFlight stays false,
                // so flyingMode is false): the client hovers in the air and SurvivalFly's speed model accepts the slow
                // motion, so it was never flagged — the "can fly" hole. Flag the sustained hover directly.
                if (!c.creativeLike && eng.noFlight(c.player)
                        && eng.active(c.player, net.openhypixel.api.watchdog.CheckType.MOVING_SURVIVALFLY)) {
                    checkHover(eng, c, d);
                }
            }
            NoFall.check(eng, c);
            if (!c.spectator) Passable.check(eng, c);
        }
        // A real spectator (games give them flight) is not a cheating target: the movement checks are skipped
        // entirely so normal spectator flight is not flagged, but the position is still committed below.

        // ------------------------------------------------------------------ commit
        if (c.hasPos) {
            d.x = c.toX; d.y = c.toY; d.z = c.toZ;
            d.lastHDist = c.hDist;
            d.lastDy = c.dy;
            d.unreported = false;
            if (d.leniencyTicks > 0) d.leniencyTicks--;
        } else {
            d.unreported = true;
        }
        d.lastInfo = c.to;
        d.lastInfoTick = tick;
        d.prevClientGround = e.ground;
        d.sprintPrev = h.isSprinting();
        d.sneakTicks = sneakingNow ? Math.min(100, d.sneakTicks + 1) : 0;
        d.blockTicks = blockingNow ? Math.min(100, d.blockTicks + 1) : 0;
        if (d.debug && c.hasPos) eng.debugMove(p, c);

        if (c.setback != null) {
            Location sb = c.setback.clone();
            if (sb.getWorld() == null || !sb.getWorld().equals(p.getWorld())) sb = c.fromLocation();
            sb.setYaw(e.hasLook ? e.yaw : p.getLocation().getYaw());
            sb.setPitch(e.hasLook ? e.pitch : p.getLocation().getPitch());
            eng.prepareSetback(d, sb, now);
            return sb;
        }
        if (c.hasPos && !c.violated && (c.flyingMode || c.to.ground || c.to.liquid != 0 || c.to.climbable)) {
            d.setBack = new Location(p.getWorld(), c.toX, c.toY, c.toZ);
        }
        return null;
    }

    /**
     * legacy-2020-crits-gap: a packet of a confirmed 2020 packet-crit burst (MovingPacketListener.onCritAttack) is not
     * a client tick - the client never left the spot - so it is left out of the physics chain entirely: the next real
     * tick is judged from the ground position before the burst. Re-validated against the main-thread state: the
     * previous tick claimed ground at exactly this x/z, really stands on the ground, and the offset is <= 0.07.
     */
    private static boolean legacyCritSkip(WorldServer w, EntityPlayer h, MovingData d, FlyingEntry e) {
        if (!e.hasPos || e.ground || !d.prevClientGround) return false;
        if (e.x != d.x || e.z != d.z) return false;
        double off = e.y - d.y;
        if (off < 0.0 || off > LegacyCritBurst.MAX_OFFSET) return false;
        PosInfo base = Collisions.info(w, h, d.x, d.y, d.z, d.ghosts, e.time);
        return base.loaded && base.ground && base.liquid == 0 && !base.climbable && !base.web;
    }

    /**
     * The 2020 hover fly: Y alternates around a fixed height in steps of 1/16 (+-0.0625 entering, then +-0.125),
     * never claiming ground. Matches only that exact rhythm so ordinary play is still fully checked.
     */
    private static boolean legacyHoverPattern(MoveContext c, MovingData d) {
        if (!c.hasPos || c.entry.ground || c.from.liquid != 0 || c.from.climbable) return false;
        double ady = Math.abs(c.dy);
        boolean step = Math.abs(ady - 0.125) < 0.004 || Math.abs(ady - 0.0625) < 0.004;
        if (!step) return false;
        if (Math.abs(d.lastDy) < 1.0E-4) return true;                  // first oscillation after lift-off
        return Math.signum(c.dy) != Math.signum(d.lastDy) && Math.abs(c.dy + d.lastDy) < 0.07;
    }

    /** Client-side entity pushing (EntityLivingBase.collideWithNearbyEntities): up to ~0.07 per entity. */
    private static double push(Player p, MovingData d, long tick) {
        if (d.pushTick == tick) return d.pushValue;
        int n = 0;
        for (Entity o : p.getNearbyEntities(0.9, 0.6, 0.9)) {
            if (o instanceof LivingEntity && !(o instanceof ArmorStand)) {
                if (o instanceof Player && ((Player) o).getGameMode() == GameMode.SPECTATOR) continue;
                if (++n >= 3) break;
            }
        }
        d.pushTick = tick;
        d.pushValue = n * 0.075;
        return d.pushValue;
    }

    private static int depthStrider(Player p) {
        ItemStack boots = p.getInventory().getBoots();
        if (boots == null) return 0;
        try {
            return boots.getEnchantmentLevel(Enchantment.DEPTH_STRIDER);
        } catch (Throwable t) {
            return 0;
        }
    }

    /**
     * No-flight profile, player is not in flyingMode (the client fly hack never set isFlying): a sustained airborne
     * hover with almost no motion is a violation — the player is flying without the server knowing. ~40 ticks (2 s)
     * of hovering in place, with no knockback / liquid / ladder / web support, flags forbidden flight.
     */
    private static void checkHover(MovingEngine eng, MoveContext c, MovingData d) {
        boolean air = !c.from.ground && !c.to.ground
                && !c.from.climbable && !c.to.climbable
                && !c.from.liquidLoose && !c.to.liquidLoose
                && !c.from.web && !c.to.web
                && c.velocities.isEmpty() && d.leniencyTicks == 0;
        if (air && c.hasPos && Math.abs(c.dy) < 0.04 && c.hDist < 0.06) {
            d.hoverTicks++;
            if (d.hoverTicks >= 40) {
                d.hoverTicks = 0;
                // TEMP DEBUG (remove after test)
                org.bukkit.Bukkit.getLogger().info("[WD-DBG] " + c.player.getName() + " HOVER TRIGGER forbidden flight");
                boolean cancel = eng.flag(c.player, net.openhypixel.api.watchdog.CheckType.MOVING_SURVIVALFLY, 5.0,
                        "forbidden flight (sustained hover, no-flight profile)");
                if (cancel) c.requestSetback(c.fromLocation());
            }
        } else {
            d.hoverTicks = 0;
        }
    }
}
