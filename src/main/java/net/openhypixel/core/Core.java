package net.openhypixel.core;

import net.openhypixel.core.game.BotQueueFiller;
import net.openhypixel.core.game.GameManagerImpl;
import net.openhypixel.core.lobby.LobbyBots;
import net.openhypixel.core.lobby.LobbyManager;
import net.openhypixel.core.lobby.PlayerCounts;
import net.openhypixel.core.lobby.npc.NpcManager;
import net.openhypixel.core.profile.ProfileServiceImpl;
import net.openhypixel.core.scoreboard.ScoreboardServiceImpl;
import org.bukkit.plugin.java.JavaPlugin;

/** Wiring of every core component (one instance, built by CoreModule). */
public final class Core {
    public final JavaPlugin plugin;
    public final CoreConfig config;
    public final ProfileServiceImpl profiles;
    public final ScoreboardServiceImpl scoreboards;
    public final GameManagerImpl games;
    public final BotQueueFiller filler;
    public final PlayerCounts counts;
    public final net.openhypixel.core.store.StoreService store;
    public LobbyManager lobby;
    public NpcManager npcs;
    public LobbyBots lobbyBots;
    public net.openhypixel.core.scoreboard.TabListService tabList;
    public net.openhypixel.core.lobby.LeaderboardDisplay leaderboardDisplay;
    public final net.openhypixel.core.actest.ACTestService atest;

    public Core(JavaPlugin plugin, CoreConfig config) {
        this.plugin = plugin;
        this.config = config;
        this.profiles = new ProfileServiceImpl(plugin, config);
        this.scoreboards = new ScoreboardServiceImpl();
        this.games = new GameManagerImpl(plugin, config);
        this.filler = new BotQueueFiller(plugin, config, games);
        this.counts = new PlayerCounts(config, games);
        this.store = new net.openhypixel.core.store.StoreService(plugin, config);
        this.atest = new net.openhypixel.core.actest.ACTestService(this);
        games.setFiller(filler);
    }
}
