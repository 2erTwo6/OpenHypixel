package net.openhypixel.core.command;

import net.openhypixel.core.Core;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/**
 * /actest [leave|rebuild] - the anticheat test server, separate from the lobbies and games. Use it to try to
 * cheat and see the Watchdog catch you with your own profile.
 * /i - preset test kit (diamond sword, golden apples, ...) on the test server.
 * /give &lt;item&gt; [amount] - any item on the test server (overrides vanilla /give while on ACTest).
 */
public final class ACTestCommand implements CommandExecutor {
    private final Core core;

    public ACTestCommand(Core core) { this.core = core; }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(ChatColor.RED + "Players only.");
            return true;
        }
        Player p = (Player) sender;
        String name = command.getName().toLowerCase();
        if (name.equals("i")) {
            core.atest.giveKit(p);
            return true;
        }
        if (name.equals("give")) {
            if (args.length < 1) { p.sendMessage(ChatColor.RED + "Usage: /give <item> [amount]"); return true; }
            int n = args.length >= 2 ? parseInt(args[1], 1) : 1;
            core.atest.giveItem(p, args[0], n);
            return true;
        }
        String sub = args.length >= 1 ? args[0].toLowerCase() : "";
        if (sub.equals("leave")) {
            core.games.sendToLobby(p, null);
            p.sendMessage(ChatColor.GRAY + "You left the " + net.openhypixel.core.actest.ACTestService.WORLD_NAME + " test server.");
            return true;
        }
        if (sub.equals("rebuild")) {
            core.atest.rebuild();
            p.sendMessage(ChatColor.GREEN + "Test platform rebuilt.");
            return true;
        }
        if (core.atest.isACTest(p.getWorld())) {
            p.sendMessage(ChatColor.YELLOW + "You are already on the " + net.openhypixel.core.actest.ACTestService.WORLD_NAME + " test server.");
            return true;
        }
        core.atest.send(p);
        return true;
    }

    private static int parseInt(String s, int def) {
        try { return Integer.parseInt(s); } catch (NumberFormatException e) { return def; }
    }
}
