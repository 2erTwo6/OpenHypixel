package net.openhypixel.core.actest;

import net.openhypixel.core.Core;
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
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * The anticheat test server: a separate, empty world ("ACTest") that is neither a lobby nor a game. Ops (and any
 * player) teleport there with /actest to try to cheat and see the Watchdog catch them, without touching the normal
 * lobbies or games. The anticheat profile applied is the player's own unified setting, so the test shows exactly
 * what the server would catch in a real match.
 * <p>
 * The platform has a bridging area next to it (reset every {@code reset-seconds}), and a few immobile zombies that
 * only knock back (no damage) as targets. The inventory is cleared on arrival; use /i for a preset kit (diamond
 * sword, golden apples, ...) or /give &lt;item&gt; &lt;amount&gt; for any item. /actest leave returns to the main lobby.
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
    private BukkitTask task;
    private final List<Zombie> zombies = new ArrayList<Zombie>();

    // bridging area (world coords, next to the 21x21 platform), configurable via core.actest
    private int bx0 = 14, bx1 = 46, bz0 = -8, bz1 = 8, by0 = 64, by1 = 80;
    private int resetSeconds = 30;
    private int zombieCount = 2;

    public ACTestService(Core core) { this.core = core; }

    /** core.actest section. */
    public void configure(ConfigurationSection c) {
        if (c == null) return;
        bx0 = c.getInt("bridge-x0", bx0); bx1 = c.getInt("bridge-x1", bx1);
        bz0 = c.getInt("bridge-z0", bz0); bz1 = c.getInt("bridge-z1", bz1);
        by0 = c.getInt("bridge-y0", by0); by1 = c.getInt("bridge-y1", by1);
        resetSeconds = Math.max(10, c.getInt("reset-seconds", resetSeconds));
        zombieCount = Math.max(0, Math.min(10, c.getInt("zombies", zombieCount)));
    }

    public void start() {
        Bukkit.getPluginManager().registerEvents(this, core.plugin);
        task = core.plugin.getServer().getScheduler().runTaskTimer(core.plugin, new Runnable() {
            @Override public void run() {
                resetBridge();
                ensureZombies();
            }
        }, 20L * resetSeconds, 20L * resetSeconds);
    }

    public void stop() {
        if (task != null) { task.cancel(); task = null; }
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
        resetBridge();
        ensureZombies();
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

    /** Teleport a player to the test server, clearing their inventory (independent of lobby/game worlds). */
    public void send(Player p) {
        World w = world();
        if (w == null) {
            p.sendMessage(ChatColor.RED + "Could not create the " + WORLD_NAME + " world.");
            return;
        }
        p.closeInventory();
        p.getInventory().clear();
        p.getInventory().setArmorContents(null);
        p.setItemOnCursor(null);
        Location loc = w.getSpawnLocation().add(0.5, 0, 0.5);
        p.teleport(loc);
        p.setGameMode(GameMode.ADVENTURE);
        p.setFallDistance(0f);
        p.setVelocity(new org.bukkit.util.Vector(0, 0, 0));
        if (!net.openhypixel.core.CoreUtil.isBot(p)) {
            sidebar(p, null, 0);
            core.scoreboards.setTabHeaderFooter(p,
                    ChatColor.GOLD + ChatColor.BOLD.toString() + "ACTest " + ChatColor.RESET + ChatColor.GRAY + "— 反作弊测试服务器",
                    ChatColor.GRAY + "试着作弊，看 Watchdog 是否抓住 · " + ChatColor.YELLOW + "/actest leave");
        }
        p.sendMessage(ChatColor.GOLD + "You are on the " + ChatColor.YELLOW + WORLD_NAME
                + ChatColor.GOLD + " anticheat test server.");
        p.sendMessage(ChatColor.GRAY + "Inventory cleared. " + ChatColor.YELLOW + "/i"
                + ChatColor.GRAY + " gives a preset kit, " + ChatColor.YELLOW + "/give <item> <amount>"
                + ChatColor.GRAY + " any item. Every Watchdog flag and its violation level is shown to you"
                + " live. Try to cheat — leave with " + ChatColor.YELLOW + "/actest leave" + ChatColor.GRAY + ".");
    }

    /** ACTest sidebar: the test server banner, your anticheat profile and the latest Watchdog flag + VL. */
    private void sidebar(Player p, String check, double vl) {
        java.util.List<String> lines = new java.util.ArrayList<String>();
        lines.add(ChatColor.DARK_GRAY + "--------------");
        lines.add(ChatColor.GRAY + "反作弊测试服务器");
        lines.add("");
        lines.add(ChatColor.GRAY + "当前反作弊: " + ChatColor.WHITE + anticheatMode(p));
        lines.add(ChatColor.GRAY + "僵尸: " + ChatColor.WHITE + "只击退");
        lines.add("");
        lines.add(ChatColor.GRAY + "最新 flag: " + (check == null ? ChatColor.WHITE + "-"
                : ChatColor.RED + check + ChatColor.YELLOW + " vl=" + String.format("%.2f", vl)));
        lines.add("");
        lines.add(ChatColor.YELLOW + "/i " + ChatColor.GRAY + "预设物品");
        lines.add(ChatColor.YELLOW + "/give <item> <n> " + ChatColor.GRAY + "任意物品");
        lines.add(ChatColor.YELLOW + "/actest leave " + ChatColor.GRAY + "返回");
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

    /** /i: clear the inventory and hand out the preset test kit. */
    public void giveKit(Player p) {
        if (!isACTest(p.getWorld())) { p.sendMessage(ChatColor.RED + "Only usable on the " + WORLD_NAME + " test server."); return; }
        p.getInventory().clear();
        for (int i = 0; i < KIT.length; i++) {
            p.getInventory().setItem(i, new ItemStack(KIT[i], KIT_COUNT[i]));
        }
        p.sendMessage(ChatColor.GREEN + "Kit given: " + ChatColor.WHITE + "diamond sword, golden apples, bow & arrows,"
                + " ender pearls, blocks, iron, apples.");
    }

    /** /give <item> <amount>: any item, on the test server only. */
    public void giveItem(Player p, String name, int amount) {
        if (!isACTest(p.getWorld())) { p.sendMessage(ChatColor.RED + "Only usable on the " + WORLD_NAME + " test server."); return; }
        Material m = Material.matchMaterial(name);
        if (m == null) { p.sendMessage(ChatColor.RED + "Unknown item: " + name); return; }
        int n = amount <= 0 ? 1 : Math.min(amount, 64 * 9);
        p.getInventory().addItem(new ItemStack(m, n));
        p.sendMessage(ChatColor.GREEN + "Gave " + ChatColor.WHITE + n + "x " + m.name().toLowerCase());
    }

    /** Rebuild the platform (in case someone broke it). */
    public void rebuild() {
        World w = world();
        if (w != null) buildPlatform(w);
    }

    // ------------------------------------------------------------------ bridging area

    /** Clear every block in the bridging area (the road the player built). Players inside are sent back. */
    public void resetBridge() {
        World w = world();
        if (w == null) return;
        for (Player p : w.getPlayers()) {
            if (inBridge(p.getLocation())) p.teleport(w.getSpawnLocation().add(0.5, 0, 0.5));
        }
        for (int x = bx0; x <= bx1; x++) {
            for (int y = by0; y <= by1; y++) {
                for (int z = bz0; z <= bz1; z++) {
                    Block b = w.getBlockAt(x, y, z);
                    if (b.getType() != Material.AIR) b.setType(Material.AIR);
                }
            }
        }
    }

    private boolean inBridge(Location l) {
        return l.getBlockX() >= bx0 && l.getBlockX() <= bx1
                && l.getBlockY() >= by0 - 1 && l.getBlockY() <= by1
                && l.getBlockZ() >= bz0 && l.getBlockZ() <= bz1;
    }

    // ------------------------------------------------------------------ zombie targets

    /** Keep the configured number of immobile zombies near the bridging area (knock-back targets only). */
    private void ensureZombies() {
        World w = world();
        if (w == null) return;
        Iterator<Zombie> it = zombies.iterator();
        while (it.hasNext()) {
            if (!it.next().isValid()) it.remove();
        }
        while (zombies.size() < zombieCount) {
            Location base = w.getSpawnLocation();
            Location loc = new Location(w, base.getX() + 12.0, base.getY(), base.getZ() + (zombies.size() * 4.0 - 2.0));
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

    /** Zombies on the test server only knock back: they deal no damage. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player)) return;
        if (!(e.getDamager() instanceof Zombie)) return;
        if (!isACTest(e.getEntity().getWorld())) return;
        if (e.getDamage() > 0) e.setDamage(0);
    }

    /** Keep test-server zombies from dying to the void after being knocked off (they are meant to stay). */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onZombieDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Zombie)) return;
        if (!zombies.contains(e.getEntity())) return;
        if (e.getCause() == EntityDamageEvent.DamageCause.VOID) {
            e.setCancelled(true);
            Location s = e.getEntity().getWorld().getSpawnLocation();
            e.getEntity().teleport(new Location(e.getEntity().getWorld(), s.getX() + 12.0, s.getY(), s.getZ()));
        }
    }
}
