package net.openhypixel.core.actest;

import net.openhypixel.core.Core;
import net.openhypixel.core.gui.ItemBuilder;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.WorldType;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The anticheat test server: a separate, empty world ("ACTest") that is neither a lobby nor a game, reached from
 * the main menu's "Anticheat Test" game. The player's own anticheat profile applies there, so a cheat attempt
 * shows exactly what the server would catch in a real match. The inventory is cleared on arrival and filled with
 * a preset test kit; a few immobile zombies stand on the platform permanently (knock-back only, never die) as
 * targets. Dying respawns on the platform and falling off pulls the player back. Right-clicking the
 * "Return to Main Lobby" bed leaves the test server. Joining cancels any matchmaking queue so a starting game
 * can never pull the player out of ACTest.
 */
public final class ACTestService implements Listener {
    public static final String WORLD_NAME = "ACTest";

    private static final Material[] KIT = {
            Material.DIAMOND_SWORD, Material.GOLDEN_APPLE, Material.BOW, Material.ARROW, Material.ENDER_PEARL,
            Material.STONE, Material.IRON_INGOT, Material.APPLE
    };
    private static final int[] KIT_COUNT = { 1, 8, 1, 16, 4, 64, 32, 16 };

    private final Core core;
    private World world;
    private final List<Zombie> zombies = new ArrayList<Zombie>();

    /** Platform floor is y=63; falling below this (off the plate) pulls the player back onto it. */
    private static final int FALL_PULL_Y = 56;
    private int zombieCount = 2;

    public ACTestService(Core core) { this.core = core; }

    /** core.actest section (only the zombie count remains; the bridging area was removed). */
    public void configure(ConfigurationSection c) {
        if (c == null) return;
        zombieCount = Math.max(0, Math.min(10, c.getInt("zombies", zombieCount)));
    }

    public void start() {
        Bukkit.getPluginManager().registerEvents(this, core.plugin);
    }

    public void stop() {
        for (Zombie z : new ArrayList<Zombie>(zombies)) {
            if (z != null && z.isValid()) z.remove();
        }
        zombies.clear();
        HandlerList.unregisterAll(this);
    }

    /** The ACTest world, created as a void platform on first use. */
    public synchronized World world() {
        if (world == null) world = Bukkit.getWorld(WORLD_NAME);
        if (world == null) world = create();
        return world;
    }

    public boolean isACTest(World w) {
        return w != null && w.getName().equalsIgnoreCase(WORLD_NAME);
    }

    private World create() {
        WorldCreator wc = new WorldCreator(WORLD_NAME);
        wc.environment(World.Environment.NORMAL);
        wc.type(WorldType.NORMAL);
        wc.generateStructures(false);
        wc.generator(new ChunkGenerator() {
            @Override public byte[] generate(World w, Random r, int x, int z) {
                return new byte[32768]; // void: we lay the test platform ourselves
            }
        });
        World w = Bukkit.createWorld(wc);
        if (w == null) return null;
        w.setSpawnFlags(false, false);          // no mob spawning
        w.setStorm(false);
        w.setThundering(false);
        w.setTime(6000);
        w.setGameRuleValue("doDaylightCycle", "false");
        w.setGameRuleValue("doMobSpawning", "false");
        w.setGameRuleValue("keepInventory", "true");
        w.setGameRuleValue("doWeatherCycle", "false");
        buildPlatform(w);
        placeZombies(w);
        return w;
    }

    /** A flat 21x21 stone platform at y=64 with a raised rim and the spawn in the middle. */
    private void buildPlatform(World w) {
        int cx = 0, cz = 0, y = 63;
        for (int dx = -10; dx <= 10; dx++) {
            for (int dz = -10; dz <= 10; dz++) {
                w.getBlockAt(cx + dx, y, cz + dz).setType(Material.STONE);
            }
        }
        for (int dx = -10; dx <= 10; dx++) {
            w.getBlockAt(cx + dx, y + 1, cz - 10).setType(Material.COBBLESTONE);
            w.getBlockAt(cx + dx, y + 1, cz + 10).setType(Material.COBBLESTONE);
        }
        for (int dz = -10; dz <= 10; dz++) {
            w.getBlockAt(cx - 10, y + 1, cz + dz).setType(Material.COBBLESTONE);
            w.getBlockAt(cx + 10, y + 1, cz + dz).setType(Material.COBBLESTONE);
        }
        w.setSpawnLocation(cx, y + 1, cz);
    }

    /** Teleport a player to the test server, leaving any waiting/starting match and giving them the test kit. */
    public void send(Player p) {
        World w = world();
        if (w == null) {
            p.sendMessage(ChatColor.RED + "Could not create the " + WORLD_NAME + " world.");
            return;
        }
        // The test server is a standalone "game": leaving any matchmaking queue so a starting game cannot pull
        // the player out of ACTest when the match begins.
        try {
            net.openhypixel.api.game.Game g = core.games.gameOf(p);
            if (g != null && g.state() != net.openhypixel.api.game.GameState.ENDING) core.games.leaveGame(p, g);
        } catch (Throwable ignored) {}
        p.closeInventory();
        kit(p);                                       // clears the inventory, then the preset test kit
        p.getInventory().setItem(8, returnItem());    // the one way out: right-click the bed
        p.setItemOnCursor(null);
        Location loc = w.getSpawnLocation().add(0.5, 0, 0.5);
        p.teleport(loc);
        p.setGameMode(GameMode.ADVENTURE);
        p.setFallDistance(0f);
        p.setVelocity(new org.bukkit.util.Vector(0, 0, 0));
        if (!net.openhypixel.core.CoreUtil.isBot(p)) {
            sidebar(p, null, 0);
            core.scoreboards.setTabHeaderFooter(p,
                    ChatColor.GOLD + ChatColor.BOLD.toString() + "ACTest " + ChatColor.RESET + ChatColor.GRAY + "- anticheat test server",
                    ChatColor.GRAY + "Try to cheat and watch the Watchdog · " + ChatColor.YELLOW + "right-click the bed to leave");
        }
        p.sendMessage(ChatColor.GOLD + "You are on the " + ChatColor.YELLOW + WORLD_NAME
                + ChatColor.GOLD + " anticheat test server.");
        p.sendMessage(ChatColor.GRAY + "Every Watchdog flag and its violation level is shown to you live."
                + " Try to cheat! Right-click the " + ChatColor.YELLOW + "Return to Main Lobby"
                + ChatColor.GRAY + " bed to go back.");
    }

    /** The one interactive item on the test server: right-click it to return to the main lobby. */
    private ItemStack returnItem() {
        return new ItemBuilder(Material.BED)
                .name(ChatColor.GREEN + "Return to Main Lobby" + ChatColor.GRAY + " (Right Click)")
                .lore(ChatColor.GRAY + "Leave the test server and go", ChatColor.GRAY + "back to the main lobby.")
                .hideAll().build();
    }

    /** Right-clicking the return bed on the test server sends the player back to the main lobby. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(org.bukkit.event.player.PlayerInteractEvent e) {
        Player p = e.getPlayer();
        if (!isACTest(p.getWorld())) return;
        org.bukkit.event.block.Action act = e.getAction();
        if (act != org.bukkit.event.block.Action.RIGHT_CLICK_AIR && act != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK) return;
        org.bukkit.inventory.ItemStack item = e.getItem();
        if (item == null || item.getType() != Material.BED || !item.hasItemMeta()
                || !item.getItemMeta().hasDisplayName()
                || item.getItemMeta().getDisplayName() == null
                || !item.getItemMeta().getDisplayName().contains("Return to Main Lobby")) return;
        e.setCancelled(true);
        core.games.sendToLobby(p, null);
    }

    /** ACTest sidebar: the test server banner, your anticheat profile and the latest Watchdog flag + VL. */
    private void sidebar(Player p, String check, double vl) {
        java.util.List<String> lines = new java.util.ArrayList<String>();
        lines.add(ChatColor.DARK_GRAY + "--------------");
        lines.add(ChatColor.GRAY + "Anticheat test server");
        lines.add("");
        lines.add(ChatColor.GRAY + "Profile: " + ChatColor.WHITE + anticheatMode(p));
        lines.add(ChatColor.GRAY + "Zombies: " + ChatColor.WHITE + "knock-back only");
        lines.add("");
        lines.add(ChatColor.GRAY + "Last flag: " + (check == null ? ChatColor.WHITE + "-"
                : ChatColor.RED + check + ChatColor.YELLOW + " vl=" + String.format("%.2f", vl)));
        lines.add("");
        lines.add(ChatColor.YELLOW + "Bed " + ChatColor.GRAY + "= leave");
        lines.add(ChatColor.DARK_GRAY + "--------------");
        core.scoreboards.setSidebar(p, ChatColor.GOLD + ChatColor.BOLD.toString() + "ACTest", lines);
    }

    /** ACTest players see every Watchdog flag on themselves: the check, the total VL and the detail. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onFlag(net.openhypixel.api.watchdog.WatchdogFlagEvent e) {
        Player p = e.player();
        if (p == null || !p.isOnline() || !isACTest(p.getWorld())) return;
        p.sendMessage(ChatColor.RED + "[WD-ACTest] " + ChatColor.GRAY + e.check().name()
                + ChatColor.YELLOW + " vl=" + String.format("%.2f", e.totalVl())
                + ChatColor.GRAY + (e.details() == null || e.details().isEmpty() ? "" : " " + e.details()));
        sidebar(p, e.check().name(), e.totalVl());
    }

    private static String anticheatMode(Player p) {
        try {
            net.openhypixel.api.watchdog.WatchdogService ws = net.openhypixel.api.OpenHypixel.find(net.openhypixel.api.watchdog.WatchdogService.class);
            if (ws instanceof net.openhypixel.watchdog.WatchdogServiceImpl) {
                return ((net.openhypixel.watchdog.WatchdogServiceImpl) ws).anticheat().effectiveModeList(p);
            }
        } catch (Throwable ignored) {}
        return "?";
    }

    /** Hand out the preset test kit (clears the inventory first). Used on arrival, so no world check here. */
    private void kit(Player p) {
        p.getInventory().clear();
        p.getInventory().setArmorContents(null);
        for (int i = 0; i < KIT.length; i++) {
            p.getInventory().setItem(i, new ItemStack(KIT[i], KIT_COUNT[i]));
        }
    }

    // ------------------------------------------------------------------ death / respawn

    /** Players on the test server die cleanly: no drops, no message, and a respawn back on the platform. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        if (!isACTest(p.getWorld())) return;
        e.getDrops().clear();
        e.setDroppedExp(0);
        e.setDeathMessage(null);
    }

    /** Force a test-server respawn onto the platform so a death never dumps the player into the main world. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        if (!isACTest(p.getWorld())) return;
        World w = world();
        if (w != null) {
            e.setRespawnLocation(w.getSpawnLocation().add(0.5, 0, 0.5));
            p.teleport(w.getSpawnLocation().add(0.5, 0, 0.5));
        }
    }

    /** Falling off the test platform never kills: pull the player back onto it instead of dropping into the void. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Player p = e.getPlayer();
        if (!isACTest(p.getWorld())) return;
        Location to = e.getTo();
        if (to == null) return;
        if (to.getBlockY() < FALL_PULL_Y) {
            World w = world();
            if (w != null) p.teleport(w.getSpawnLocation().add(0.5, 0, 0.5));
        }
    }

    /** Rebuild the platform and re-place the zombies (in case someone broke them). */
    public void rebuild() {
        World w = world();
        if (w != null) {
            buildPlatform(w);
            placeZombies(w);
        }
    }

    // ------------------------------------------------------------------ zombie targets

    /** Place the configured number of immobile zombies standing on the platform (knock-back targets only). */
    private void placeZombies(World w) {
        for (Zombie z : new ArrayList<Zombie>(zombies)) {
            if (z != null && z.isValid()) z.remove();
        }
        zombies.clear();
        if (w == null || zombieCount <= 0) return;
        Location base = w.getSpawnLocation();
        for (int i = 0; i < zombieCount; i++) {
            Location loc = new Location(w, base.getX() + 6.0, base.getY(), base.getZ() + (i * 3.0 - 1.5));
            Zombie z = (Zombie) w.spawnEntity(loc, EntityType.ZOMBIE);
            z.setRemoveWhenFarAway(false);
            z.setCanPickupItems(false);
            z.setCustomName(ChatColor.YELLOW + "Target" + ChatColor.GRAY + " (knock-back only)");
            z.setCustomNameVisible(true);
            try {
                z.setTarget(null);
                // 1.8.8 has no Bukkit setAI: stop the NMS AI so the zombie stands still (knock-back target).
                Object handle = ((org.bukkit.craftbukkit.v1_8_R3.entity.CraftZombie) z).getHandle();
                handle.getClass().getMethod("setNoAI", boolean.class).invoke(handle, true);
            } catch (Throwable ignored) {}
            zombies.add(z);
        }
    }

    /** Zombies on the test server only knock back: a zombie never hurts a player and never dies (stays standing). */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        if (!isACTest(e.getEntity().getWorld())) return;
        if (e.getEntity() instanceof Player && e.getDamager() instanceof Zombie) {
            if (e.getDamage() > 0) e.setDamage(0);      // zombie -> player: knock-back only
            return;
        }
        if (e.getEntity() instanceof Zombie && zombies.contains(e.getEntity())) {
            if (e.getDamage() > 0) e.setDamage(0);      // player -> zombie: it is a permanent target
        }
    }

    /** Keep test-server zombies from dying to the void after being knocked off (they are meant to stay). */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onZombieDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Zombie)) return;
        if (!zombies.contains(e.getEntity())) return;
        if (e.getCause() == EntityDamageEvent.DamageCause.VOID) {
            e.setCancelled(true);
            Location s = e.getEntity().getWorld().getSpawnLocation();
            e.getEntity().teleport(new Location(e.getEntity().getWorld(), s.getX() + 6.0, s.getY(), s.getZ()));
        }
    }
}
