package net.openhypixel.core.command;

import net.openhypixel.core.Core;
import net.openhypixel.core.CoreUtil;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * /ping: show your current latency. /setping &lt;ms|reset&gt;: set a simulated server latency for testing; it is
 * shown by /ping and fed into the anticheat's latency tolerance. The value is stored in core.simulated-ping.
 */
public final class PingCommand implements CommandExecutor, TabCompleter {
    private final Core core;

    public PingCommand(Core core) { this.core = core; }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (label.equalsIgnoreCase("ping")) return ping(sender);
        return setPing(sender, args);
    }

    private boolean ping(CommandSender sender) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(ChatColor.GREEN + "Simulated server latency: " + ChatColor.YELLOW + CoreUtil.simulatedPingMs + "ms");
            return true;
        }
        Player p = (Player) sender;
        int real = 0;
        try { real = ((org.bukkit.craftbukkit.v1_8_R3.entity.CraftPlayer) p).getHandle().ping; } catch (Throwable ignored) {}
        int sim = CoreUtil.simulatedPingMs;
        int effective = Math.max(real, sim);
        sender.sendMessage(ChatColor.GREEN + "Your ping: " + ChatColor.YELLOW + effective + "ms"
                + (sim > 0 ? ChatColor.GRAY + " (real " + real + "ms, simulated " + sim + "ms)" : ""));
        return true;
    }

    private boolean setPing(CommandSender sender, String[] args) {
        if (args.length < 1) {
            sender.sendMessage(ChatColor.RED + "Usage: /setping <ms|reset>   (0-1000; 0 = real ping)");
            return true;
        }
        int ms;
        if (args[0].equalsIgnoreCase("reset") || args[0].equalsIgnoreCase("0")) ms = 0;
        else {
            try { ms = Integer.parseInt(args[0]); } catch (NumberFormatException e) {
                sender.sendMessage(ChatColor.RED + "Usage: /setping <ms|reset>");
                return true;
            }
            if (ms < 0) ms = 0;
            if (ms > 1000) ms = 1000;
        }
        CoreUtil.simulatedPingMs = ms;
        core.config.simulatedPing = ms;
        core.plugin.getConfig().set("core.simulated-ping", ms);
        core.plugin.saveConfig();
        sender.sendMessage(ms == 0
                ? ChatColor.GREEN + "Simulated latency reset; the server uses the real ping."
                : ChatColor.GREEN + "Simulated server latency set to " + ChatColor.YELLOW + ms + "ms"
                        + ChatColor.GREEN + " (shown by /ping and used by the anticheat).");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<String>();
        if (alias.equalsIgnoreCase("setping") && args.length == 1) {
            for (String x : new String[]{"50", "100", "150", "200", "300", "500", "reset"})
                if (x.startsWith(args[0].toLowerCase())) out.add(x);
        }
        return out;
    }
}
