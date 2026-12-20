package net.openhypixel.core.scoreboard;

import net.minecraft.server.v1_8_R3.EntityPlayer;
import net.minecraft.server.v1_8_R3.PacketPlayOutPlayerInfo;
import net.openhypixel.api.game.Game;
import net.openhypixel.api.game.GameManager;
import net.openhypixel.api.game.GameTeam;
import net.openhypixel.api.game.TeamColor;
import net.openhypixel.bedwars.BedwarsGame;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import com.mojang.authlib.GameProfile;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Per-world Tab list isolation and the red "*" marker for real players.
 * Vanilla 1.8 sends every online player to every client's tab list across worlds; this keeps only players in the
 * same world in a viewer's tab list (world/game isolation) and prefixes real player entries with a red "*"
 * (bots stay plain). Real player names in chat, nametags and scoreboards get the same marker elsewhere.
 * In lobbies the list is padded with {@code lobbyFakeTab} fake entries (stable names, no real entities) so the
 * server looks busy without the cost of hundreds of bots: real bots are only loaded when a game starts.
 */
public final class TabListService implements Listener {
    private static final String[] FAKE_PRE = {
            "x", "i", "Cool", "Dark", "Super", "Mega", "Epic", "Shadow", "Frost", "Fire", "Night", "Star", "Lucky",
            "Silent", "Golden", "Blue", "Red", "Green", "Diamond", "Emerald", "Ice", "Blaze", "Storm", "Thunder",
            "Craft", "Build", "Mine", "PvP", "Sky", "Sea", "Moon", "Sun", "Knight", "Wolf", "Fox", "Hawk", "Lord",
            "King", "Queen", "Zombie", "Skeleton", "Creeper", "Ender", "Wither", "Slime", "Golem", "Pixel", "Block",
            "Cube", "Rush", "Jump", "Run", "Fast", "Speed", "Power", "Flash", "Zoom", "Pro", "Noob", "New", "Old",
            "Big", "Little", "Tiny", "Huge", "Wide", "Deep", "High", "Low", "True", "Real", "Fake", "Pure", "Only"
    };

    private final JavaPlugin plugin;
    private final String rawPrefix;
    /** viewer -> (target -> last sent state key) */
    private final Map<UUID, Map<UUID, String>> state = new HashMap<UUID, Map<UUID, String>>();
    /** viewer -> fake id -> the profile we sent, so a viewer that changes world can have them removed exactly. */
    private final Map<UUID, Map<UUID, GameProfile>> fakeSent = new HashMap<UUID, Map<UUID, GameProfile>>();
    private volatile int lobbyFakeTab;
    private BukkitTask task;
    private static Field actionField, playersField;

    public TabListService(JavaPlugin plugin, String rawPrefix, int lobbyFakeTab) {
        this.plugin = plugin;
        this.rawPrefix = rawPrefix == null ? "" : rawPrefix;
        this.lobbyFakeTab = Math.max(0, lobbyFakeTab);
    }

    /** core.lobby-fake-tab: fake entries padded into each lobby tab list (0 = off). */
    public void setLobbyFakeTab(int n) { this.lobbyFakeTab = Math.max(0, n); }

    public int lobbyFakeTab() { return lobbyFakeTab; }

    /** Resync one viewer immediately (after a live config change). */
    public void syncNow(Player p) {
        if (p != null && p.isOnline()) syncViewer(p);
    }

    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, new Runnable() {
            @Override public void run() { syncAll(); }
        }, 20L, 20L);
    }

    public void stop() {
        if (task != null) task.cancel();
        task = null;
        state.clear();
        fakeSent.clear();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        final Player p = e.getPlayer();
        // run after the server has sent its own ADD_PLAYER packets
        Bukkit.getScheduler().runTaskLater(plugin, new Runnable() {
            @Override public void run() {
                if (!p.isOnline()) return;
                state.remove(p.getUniqueId());
                fakeSent.remove(p.getUniqueId());
                syncViewer(p);
                for (Player v : Bukkit.getOnlinePlayers()) {
                    if (v != p) syncViewer(v);
                }
            }
        }, 5L);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        state.remove(id);
        fakeSent.remove(id);
        for (Map<UUID, String> m : state.values()) m.remove(id);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(final PlayerChangedWorldEvent e) {
        final Player p = e.getPlayer();
        // Remove any fake tab entries we added in the old world BEFORE dropping tracking: the client keeps them
        // until we say otherwise, so leaving a lobby (with padding) for a game / ACTest must explicitly clear them.
        Map<UUID, GameProfile> oldFake = fakeSent.remove(p.getUniqueId());
        if (oldFake != null && !oldFake.isEmpty()) {
            for (GameProfile gp : oldFake.values()) {
                try { sendInfo(p, PacketPlayOutPlayerInfo.EnumPlayerInfoAction.REMOVE_PLAYER, gp, 0,
                        net.minecraft.server.v1_8_R3.WorldSettings.EnumGamemode.SURVIVAL, null); }
                catch (Throwable ignored) {}
            }
        }
        state.remove(p.getUniqueId());
        Bukkit.getScheduler().runTaskLater(plugin, new Runnable() {
            @Override public void run() {
                if (!p.isOnline()) return;
                syncViewer(p);
                for (Player v : Bukkit.getOnlinePlayers()) {
                    if (v != p) syncViewer(v);
                }
            }
        }, 3L);
    }

    private void syncAll() {
        for (Player v : Bukkit.getOnlinePlayers()) {
            if (isHuman(v)) syncViewer(v);
        }
    }

    private static boolean isHuman(Player p) {
        try { return net.openhypixel.core.CoreUtil.isBot(p) == false; } catch (Throwable t) { return true; }
    }

    private String starName(Player target) {
        if (rawPrefix.isEmpty()) return null;
        String col = org.bukkit.ChatColor.translateAlternateColorCodes('&', rawPrefix);
        return col + target.getName();
    }

    private void syncViewer(Player viewer) {
        if (!viewer.isOnline()) return;
        Map<UUID, String> seen = state.get(viewer.getUniqueId());
        if (seen == null) { seen = new HashMap<UUID, String>(); state.put(viewer.getUniqueId(), seen); }
        Map<UUID, GameProfile> fake = fakeSent.get(viewer.getUniqueId());
        if (fake == null) { fake = new HashMap<UUID, GameProfile>(); fakeSent.put(viewer.getUniqueId(), fake); }
        // Honest tab isolation: a viewer inside a game world sees only that game's participants (including its
        // spectators); a lobby viewer sees only its own lobby's players. The list you see in the lobby is
        // therefore never the same as the list you see inside a game. Vanilla 1.8 sends every online player to
        // every client, so anyone outside the viewer's set must be removed explicitly.
        Game viewerGame = null;
        try {
            net.openhypixel.api.game.GameManager gm = net.openhypixel.api.OpenHypixel.find(net.openhypixel.api.game.GameManager.class);
            if (gm instanceof net.openhypixel.core.game.GameManagerImpl) {
                net.openhypixel.core.game.GameManagerImpl gmi = (net.openhypixel.core.game.GameManagerImpl) gm;
                viewerGame = gmi.gameByWorld(viewer.getWorld());
                // A shared pre-game waiting world is not the game's own world: fall back to the game the viewer
                // is actually queued in, so a waiting lobby is isolated like a game and never gets fake padding.
                if (viewerGame == null) viewerGame = gmi.gameOf(viewer);
            }
        } catch (Throwable ignored) {}
        Set<UUID> present = new HashSet<UUID>();
        for (Player o : Bukkit.getOnlinePlayers()) {
            boolean visible;
            if (viewerGame != null) {
                visible = viewerGame.players().contains(o);        // in a game: only that game's participants
            } else {
                visible = o.getWorld().equals(viewer.getWorld());  // lobby / ACTest: only this world's players
            }
            if (!visible) {
                // Honest isolation: vanilla 1.8 sends every online player into every client's tab list. Anyone
                // outside the viewer's world/game must be removed explicitly, even if we never added them here
                // (the client ignores a REMOVE for a name it does not show, so this is idempotent and safe).
                seen.remove(o.getUniqueId());
                try { send(viewer, new PacketPlayOutPlayerInfo(PacketPlayOutPlayerInfo.EnumPlayerInfoAction.REMOVE_PLAYER, ep(o))); }
                catch (Throwable ignored) {}
                continue;
            }
            present.add(o.getUniqueId());
            String team = teamColorOf(o);
            String want = team != null ? "team:" + team : (isHuman(o) ? "star" : "plain");
            putViewer(viewer, o, seen, want, want);
        }
        // Lobby tab padding: fake names (no entities) so the lobby looks busy; real bots load only in games.
        // The ACTest world is a bare test platform, so it never gets padding.
        if (viewerGame == null && !isACTest(viewer.getWorld())) addFake(viewer, seen, present, fake);
        // players no longer in the viewer's set (left the world / the game / went offline)
        for (UUID id : new ArrayList<UUID>(seen.keySet())) {
            if (present.contains(id)) continue;
            seen.remove(id);
            GameProfile fp = fake.remove(id);   // a padded entry: remove the exact profile we sent
            if (fp != null) {
                try { sendInfo(viewer, PacketPlayOutPlayerInfo.EnumPlayerInfoAction.REMOVE_PLAYER, fp, 0,
                        net.minecraft.server.v1_8_R3.WorldSettings.EnumGamemode.SURVIVAL, null); }
                catch (Throwable ignored) {}
                continue;
            }
            Player o = Bukkit.getPlayer(id);
            if (o != null && o.isOnline()) {
                try { send(viewer, new PacketPlayOutPlayerInfo(PacketPlayOutPlayerInfo.EnumPlayerInfoAction.REMOVE_PLAYER, ep(o))); }
                catch (Throwable ignored) {}
            }
        }
    }

    private static boolean isACTest(World w) {
        return w != null && w.getName().equalsIgnoreCase(net.openhypixel.core.actest.ACTestService.WORLD_NAME);
    }

    // ------------------------------------------------------------------ fake tab entries

    private void addFake(Player viewer, Map<UUID, String> seen, Set<UUID> present, Map<UUID, GameProfile> fake) {
        int n = lobbyFakeTab;
        if (n <= 0) return;
        World w = viewer.getWorld();
        Random r = new Random(w.getName().hashCode() * 31L + 20261218L);
        for (int i = 0; i < n; i++) {
            String name = fakeName(r, i);
            UUID id = UUID.nameUUIDFromBytes((w.getName() + "#" + i).getBytes(StandardCharsets.UTF_8));
            present.add(id);
            if (seen.containsKey(id)) continue;
            seen.put(id, "fake");
            GameProfile gp = new GameProfile(id, name);
            fake.put(id, gp);
            try {
                sendInfo(viewer, PacketPlayOutPlayerInfo.EnumPlayerInfoAction.ADD_PLAYER, gp, fakePing(r),
                        net.minecraft.server.v1_8_R3.WorldSettings.EnumGamemode.SURVIVAL, name);
            } catch (Throwable ignored) {}
        }
    }

    private static String fakeName(Random r, int i) {
        String pre = FAKE_PRE[r.nextInt(FAKE_PRE.length)];
        String num = String.valueOf(100 + r.nextInt(900));
        String n = pre + num;
        return n.length() > 16 ? n.substring(0, 16) : n;
    }

    private static int fakePing(Random r) {
        return 30 + r.nextInt(150);
    }

    private void putViewer(Player viewer, Player target, Map<UUID, String> seen, String want, String key) {
        String old = seen.get(target.getUniqueId());
        if (want.equals(old)) return;
        seen.put(target.getUniqueId(), want);
        try {
            send(viewer, new PacketPlayOutPlayerInfo(PacketPlayOutPlayerInfo.EnumPlayerInfoAction.ADD_PLAYER, ep(target)));
            String disp = displayFor(target, want);
            if (disp != null) sendUpdateDisplay(viewer, target, disp);
        } catch (Throwable ignored) {}
    }

    /**
     * The tab display name for a target. Bed Wars participants show their team colour letter + name coloured by
     * the team (e.g. red team "§cR §cName"), like Hypixel's tab. Everyone else keeps the star/plain name.
     */
    private String displayFor(Player target, String want) {
        if (want != null && want.startsWith("team:")) {
            try {
                TeamColor c = TeamColor.valueOf(want.substring(5));
                // Bed Wars tab: team colour letter + (real-player red star) + team-coloured name, like Hypixel.
                String star = isHuman(target) ? org.bukkit.ChatColor.RED + "*" : "";
                return c.chat + c.letter() + " " + c.chat + star + target.getName();
            } catch (Throwable t) { return target.getName(); }
        }
        if ("star".equals(want)) return starName(target);
        return target.getName(); // plain
    }

    /** The TeamColor name of a Bed Wars participant (the game assigned them a team), else null. */
    private static String teamColorOf(Player p) {
        try {
            GameManager gm = net.openhypixel.api.OpenHypixel.find(GameManager.class);
            if (gm == null) return null;
            Game g = gm.gameOf(p);
            if (g instanceof BedwarsGame) {
                GameTeam t = ((BedwarsGame) g).teamOf(p);
                if (t != null && t.color() != null) return t.color().name();
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static EntityPlayer ep(Player p) {
        return ((org.bukkit.craftbukkit.v1_8_R3.entity.CraftPlayer) p).getHandle();
    }

    private static void send(Player viewer, PacketPlayOutPlayerInfo pkt) {
        try { net.openhypixel.core.CoreUtil.send(viewer, pkt); } catch (Throwable ignored) {}
    }

    private static void sendUpdateDisplay(Player viewer, Player target, String display) {
        try {
            EntityPlayer ep = ep(target);
            sendInfo(viewer, PacketPlayOutPlayerInfo.EnumPlayerInfoAction.UPDATE_DISPLAY_NAME,
                    ep.getProfile(), ep.ping, ep.playerInteractManager.getGameMode(), display);
        } catch (Throwable ignored) {}
    }

    /** Generic PlayerInfo packet with an explicit profile (used for the fake tab entries and display updates). */
    private static void sendInfo(Player viewer, PacketPlayOutPlayerInfo.EnumPlayerInfoAction action,
                                 com.mojang.authlib.GameProfile profile, int ping,
                                 net.minecraft.server.v1_8_R3.WorldSettings.EnumGamemode gm, String display) {
        try {
            PacketPlayOutPlayerInfo pkt = new PacketPlayOutPlayerInfo();
            if (actionField == null) {
                actionField = PacketPlayOutPlayerInfo.class.getDeclaredField("a");
                actionField.setAccessible(true);
                playersField = PacketPlayOutPlayerInfo.class.getDeclaredField("b");
                playersField.setAccessible(true);
            }
            actionField.set(pkt, action);
            Class<?> cls = Class.forName("net.minecraft.server.v1_8_R3.PacketPlayOutPlayerInfo$PlayerInfoData");
            Constructor<?> c = cls.getConstructor(PacketPlayOutPlayerInfo.class, com.mojang.authlib.GameProfile.class, int.class,
                    net.minecraft.server.v1_8_R3.WorldSettings.EnumGamemode.class, net.minecraft.server.v1_8_R3.IChatBaseComponent.class);
            Object data = c.newInstance(pkt, profile, ping, gm,
                    display == null ? null : net.openhypixel.core.CoreUtil.text(display));
            List<Object> list = new ArrayList<Object>();
            list.add(data);
            playersField.set(pkt, list);
            send(viewer, pkt);
        } catch (Throwable ignored) {}
    }
}
