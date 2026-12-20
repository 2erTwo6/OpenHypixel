package net.openhypixel.core.command;

import net.openhypixel.core.Core;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;

import java.util.ArrayList;
import java.util.List;

/**
 * /lb &lt;bw|sw&gt; [stat]: top players of a game by wins (default) or another stat. Stat (Bed Wars):
 * wins, kills, finalkills, beds, coins, star. Stat (SkyWars): wins, kills, coins, level.
 */
public final class LeaderboardCommand implements CommandExecutor, TabCompleter {
    private final Core core;

    public LeaderboardCommand(Core core) { this.core = core; }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String game = args.length >= 1 ? args[0] : "bw";
        String stat = args.length >= 2 ? args[1] : "wins";
        String g = game.toLowerCase();
        if (!g.equals("bw") && !g.equals("sw") && !g.equals("duels")) {
            sender.sendMessage(ChatColor.RED + "Usage: /lb <bw|sw|duels> [wins|kills|finalkills|beds|coins|star|level|deaths]");
            return true;
        }
        List<String[]> top = core.profiles.leaderboard(g, stat, 10);
        String name = g.equals("bw") ? "Bed Wars" : g.equals("duels") ? "Duels" : "SkyWars";
        sender.sendMessage(ChatColor.GOLD + name + " leaderboard - " + stat.toLowerCase());
        if (top.isEmpty()) { sender.sendMessage(ChatColor.GRAY + "  no players yet"); return true; }
        int i = 1;
        for (String[] e : top) {
            ChatColor col = i == 1 ? ChatColor.GOLD : i == 2 ? ChatColor.GRAY : i == 3 ? ChatColor.DARK_AQUA : ChatColor.WHITE;
            sender.sendMessage(col + "#" + i + " " + ChatColor.WHITE + e[0] + ChatColor.GRAY + " - " + col + e[1]);
            i++;
        }
        sender.sendMessage(ChatColor.DARK_GRAY + "Sorted by " + stat.toLowerCase() + " (top " + top.size() + ").");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<String>();
        if (args.length == 1) {
            for (String x : new String[]{"bw", "sw", "duels"}) if (x.startsWith(args[0].toLowerCase())) out.add(x);
        } else if (args.length == 2) {
            for (String x : new String[]{"wins", "kills", "finalkills", "beds", "coins", "star", "level", "deaths"})
                if (x.startsWith(args[1].toLowerCase())) out.add(x);
        }
        return out;
    }
}
