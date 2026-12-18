package net.openhypixel.core.scoreboard;

import net.minecraft.server.v1_8_R3.EntityPlayer;
import net.minecraft.server.v1_8_R3.PacketPlayOutPlayerInfo;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Per-world Tab list isolation and the red "*" marker for real players.
 * Vanilla 1.8 sends every online player to every client's tab list across worlds; this keeps only players in the
 * same world in a viewer's tab list (world/game isolation) and prefixes real player entries with a red "*"
 * (bots stay plain). Real player names in chat, nametags and scoreboards get the same marker elsewhere.
 */
public final class TabListService implements Listener {
    private final JavaPlugin plugin;
    private final String rawPrefix;
    /** viewer -> (target -> last sent state key) */
    private final Map<UUID, Map<UUID, String>> state = new HashMap<UUID, Map<UUID, String>>();
    private BukkitTask task;
    private static Field actionField, playersField;

    public TabListService(JavaPlugin plugin, String rawPrefix) {
        this.plugin = plugin;
        this.rawPrefix = rawPrefix == null ? "" : rawPrefix;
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
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        final Player p = e.getPlayer();
        // run after the server has sent its own ADD_PLAYER packets
        Bukkit.getScheduler().runTaskLater(plugin, new Runnable() {
            @Override public void run() {
                if (!p.isOnline()) return;
                state.remove(p.getUniqueId());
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
        for (Map<UUID, String> m : state.values()) m.remove(id);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(final PlayerChangedWorldEvent e) {
        state.remove(e.getPlayer().getUniqueId());
        Bukkit.getScheduler().runTaskLater(plugin, new Runnable() {
            @Override public void run() {
                if (!e.getPlayer().isOnline()) return;
                syncViewer(e.getPlayer());
                for (Player v : Bukkit.getOnlinePlayers()) {
                    if (v != e.getPlayer()) syncViewer(v);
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
        // Same-world tab isolation: only players in the viewer's own world are shown. A player in a game
        // therefore sees only that game's participants (and the game's spectators), never every online
        // player across all worlds; a lobby shows only its own lobby's players. Vanilla 1.8 sends every
        // online player to every client, so a player leaving the world must be removed explicitly.
        // Real players get the red marker, bots stay plain.
        Set<UUID> present = new HashSet<UUID>();
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (!o.getWorld().equals(viewer.getWorld())) continue;
            present.add(o.getUniqueId());
            String want = isHuman(o) ? "star" : "plain";
            putViewer(viewer, o, seen, want, want);
        }
        // players no longer online, or no longer in this world (must be removed from the client tab list)
        for (UUID id : new ArrayList<UUID>(seen.keySet())) {
            if (present.contains(id)) continue;
            seen.remove(id);
            Player o = Bukkit.getPlayer(id);
            if (o != null && o.isOnline() && !o.getWorld().equals(viewer.getWorld())) {
                try { send(viewer, new PacketPlayOutPlayerInfo(PacketPlayOutPlayerInfo.EnumPlayerInfoAction.REMOVE_PLAYER, ep(o))); }
                catch (Throwable ignored) {}
            }
        }
    }

    private void putViewer(Player viewer, Player target, Map<UUID, String> seen, String want, String key) {
        String old = seen.get(target.getUniqueId());
        if (want.equals(old)) return;
        seen.put(target.getUniqueId(), want);
        try {
            send(viewer, new PacketPlayOutPlayerInfo(PacketPlayOutPlayerInfo.EnumPlayerInfoAction.ADD_PLAYER, ep(target)));
            if ("star".equals(want)) {
                String name = starName(target);
                if (name != null) sendUpdateDisplay(viewer, target, name);
            } else if ("plain".equals(want)) {
                sendUpdateDisplay(viewer, target, target.getName());
            }
        } catch (Throwable ignored) {}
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
            PacketPlayOutPlayerInfo pkt = new PacketPlayOutPlayerInfo();
            if (actionField == null) {
                actionField = PacketPlayOutPlayerInfo.class.getDeclaredField("a");
                actionField.setAccessible(true);
                playersField = PacketPlayOutPlayerInfo.class.getDeclaredField("b");
                playersField.setAccessible(true);
            }
            actionField.set(pkt, PacketPlayOutPlayerInfo.EnumPlayerInfoAction.UPDATE_DISPLAY_NAME);
            Class<?> cls = Class.forName("net.minecraft.server.v1_8_R3.PacketPlayOutPlayerInfo$PlayerInfoData");
            Constructor<?> c = cls.getConstructor(PacketPlayOutPlayerInfo.class, com.mojang.authlib.GameProfile.class, int.class,
                    net.minecraft.server.v1_8_R3.WorldSettings.EnumGamemode.class, net.minecraft.server.v1_8_R3.IChatBaseComponent.class);
            Object data = c.newInstance(pkt, ep.getProfile(), ep.ping, ep.playerInteractManager.getGameMode(),
                    net.openhypixel.core.CoreUtil.text(display));
            List<Object> list = new ArrayList<Object>();
            list.add(data);
            playersField.set(pkt, list);
            send(viewer, pkt);
        } catch (Throwable ignored) {}
    }
}
