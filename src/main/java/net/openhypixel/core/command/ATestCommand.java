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
 */
public final class ATestCommand implements CommandExecutor {
    private final Core core;

    public ATestCommand(Core core) { this.core = core; }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(ChatColor.RED + "Players only.");
            return true;
        }
        Player p = (Player) sender;
        String sub = args.length >= 1 ? args[0].toLowerCase() : "";
        if (sub.equals("leave")) {
            core.games.sendToLobby(p, null);
            p.sendMessage(ChatColor.GRAY + "You left the " + net.openhypixel.core.actest.ATestService.WORLD_NAME + " test server.");
            return true;
        }
        if (sub.equals("rebuild")) {
            core.atest.rebuild();
            p.sendMessage(ChatColor.GREEN + "Test platform rebuilt.");
            return true;
        }
        if (core.atest.isATest(p.getWorld())) {
            p.sendMessage(ChatColor.YELLOW + "You are already on the " + net.openhypixel.core.actest.ATestService.WORLD_NAME + " test server.");
            return true;
        }
        core.atest.send(p);
        return true;
    }
}
