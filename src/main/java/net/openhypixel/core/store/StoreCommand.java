package net.openhypixel.core.store;

import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** /store: open the STORE.HYPIXEL.NET-style GUI and switch real/infinite shopping mode. */
public final class StoreCommand implements CommandExecutor, TabCompleter {
    private final StoreService store;
    private final StoreMenu menu;

    public StoreCommand(StoreService store) {
        this.store = store;
        this.menu = new StoreMenu(store);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            if (!(sender instanceof Player)) { sender.sendMessage(ChatColor.RED + "Players only: /store opens the store GUI."); return true; }
            menu.open((Player) sender);
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("mode")) {
            if (!(sender instanceof Player) && args.length < 2) { sender.sendMessage(ChatColor.RED + "Usage: /store mode <real|infinite>"); return true; }
            if (!sender.hasPermission("openhypixel.admin") && !sender.isOp()) {
                sender.sendMessage(ChatColor.RED + "You do not have permission to change the store mode.");
                return true;
            }
            if (args.length < 2) {
                sender.sendMessage(ChatColor.GREEN + "Store mode: " + (store.isInfinite() ? "infinite" : "real"));
                return true;
            }
            String v = args[1].toLowerCase(Locale.ROOT);
            if (v.equals("infinite") || v.equals("unlimited") || v.equals("free")) {
                store.setInfinite(true);
                sender.sendMessage(ChatColor.GREEN + "Store mode set to infinite (free shopping).");
            } else if (v.equals("real")) {
                store.setInfinite(false);
                sender.sendMessage(ChatColor.GREEN + "Store mode set to real (coins are charged).");
            } else {
                sender.sendMessage(ChatColor.RED + "Usage: /store mode <real|infinite>");
            }
            return true;
        }
        if (sub.equals("reload")) {
            if (!sender.hasPermission("openhypixel.admin") && !sender.isOp()) {
                sender.sendMessage(ChatColor.RED + "You do not have permission to reload the store.");
                return true;
            }
            store.load();
            sender.sendMessage(ChatColor.GREEN + "Store config reloaded (" + store.products().size() + " products, mode "
                    + (store.isInfinite() ? "infinite" : "real") + ").");
            return true;
        }
        sender.sendMessage(ChatColor.YELLOW + "/store" + ChatColor.GRAY + " - open the store GUI");
        sender.sendMessage(ChatColor.YELLOW + "/store mode <real|infinite>" + ChatColor.GRAY + " - switch shopping mode");
        sender.sendMessage(ChatColor.YELLOW + "/store reload" + ChatColor.GRAY + " - reload store products");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<String>();
        if (args.length == 1) {
            for (String s : Arrays.asList("mode", "reload")) if (s.startsWith(args[0].toLowerCase(Locale.ROOT))) out.add(s);
        } else if (args.length == 2 && args[0].equalsIgnoreCase("mode")) {
            for (String s : Arrays.asList("real", "infinite")) if (s.startsWith(args[1].toLowerCase(Locale.ROOT))) out.add(s);
        }
        return out;
    }
}
