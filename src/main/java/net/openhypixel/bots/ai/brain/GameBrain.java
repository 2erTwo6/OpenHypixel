package net.openhypixel.bots.ai.brain;

import net.openhypixel.api.game.Game;
import net.openhypixel.api.game.GameState;
import net.openhypixel.api.game.GameTeam;
import net.openhypixel.api.game.events.GameKillEvent;
import net.openhypixel.bots.ai.perception.Perception;
import net.openhypixel.bots.ai.perception.Sighting;
import net.openhypixel.bots.ai.util.CheatIntel;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** A brain bound to one game: team awareness, perception filtering to participants, start/end chat. */
public abstract class GameBrain extends BaseBrain {
    protected final Game game;
    private boolean saidStart, saidEnd;
    private GameState seenState;
    /** Last seen anticheat score per enemy UUID (updated by the AC scan, kept ~6s). */
    private final Map<UUID, double[]> acSeen = new HashMap<>();
    private long nextAcScan;
    private long lastAcCallout = -10000;
    private long lastNoobCallout = -10000;

    protected GameBrain(Game game) { this.game = game; }

    public Game game() { return game; }

    @Override
    protected void onStart() {
        ctx.perception.setFilter(new Perception.Filter() {
            public boolean relevant(Player p) {
                return game.players().contains(p) && !game.isSpectator(p) && game.alivePlayers().contains(p);
            }
            public boolean ally(Player p) { return isAlly(p); }
        });
        onGameStart();
    }

    protected void onGameStart() {}

    public boolean isAlly(Player p) {
        GameTeam mine = game.teamOf(ctx.player);
        if (mine == null) return false;
        GameTeam theirs = game.teamOf(p);
        return theirs != null && theirs.color() == mine.color();
    }

    public GameTeam myTeam() { return game.teamOf(ctx.player); }

    public List<Player> teammates() {
        GameTeam t = myTeam();
        List<Player> out = new java.util.ArrayList<>();
        if (t == null) return out;
        for (Player p : t.members()) if (p != ctx.player) out.add(p);
        return out;
    }

    @Override
    protected boolean canAct() {
        return super.canAct() && ctx.player.getWorld() == game.world() && !game.isSpectator(ctx.player);
    }

    public void onGameState(GameState from, GameState to) {
        if ((to == GameState.PLAYING || to == GameState.STARTING) && !saidStart) {
            saidStart = true;
            ctx.chat.gameStart();
        }
        if (to == GameState.ENDING && !saidEnd) {
            saidEnd = true;
            ctx.chat.gameEnd(won());
            ctx.combat.disengage();
        }
    }

    /** Call at the top of think(): catches state transitions that happened before this brain existed. */
    protected void pollState() {
        GameState st = game.state();
        if (st != seenState) {
            GameState from = seenState;
            seenState = st;
            if (from != null || st == GameState.STARTING || st == GameState.ENDING) onGameState(from, st);
        }
    }

    /** Some kill happened in this game (any players). */
    public void onAnyKill(GameKillEvent e) {}

    protected boolean won() {
        GameTeam t = myTeam();
        if (t != null) {
            if (!t.alive()) return false;
            for (GameTeam o : game.teams()) if (o != t && o.alive()) return false;
            return true;
        }
        List<Player> alive = game.alivePlayers();
        return alive.size() == 1 && alive.contains(ctx.player);
    }

    protected boolean playing() { return game.state() == GameState.PLAYING; }

    // ------------------------------------------------------------------------------------------------ AC intel

    /** Latest anticheat score we have for a player (0 when unknown / stale). */
    public double acScore(Player p) {
        if (p == null) return 0;
        double[] e = acSeen.get(p.getUniqueId());
        if (e == null || ctx.tick - (long) e[1] > 120) return 0; // >6s stale
        return e[0];
    }

    public boolean acSuspicious(Player p) { return acScore(p) >= CheatIntel.SUSPICIOUS; }

    @Override
    protected void beforeThink() {
        if (!playing() || ctx.tick < nextAcScan) return;
        nextAcScan = ctx.tick + 20; // once a second
        acScan();
    }

    /**
     * Background anticheat scan: for every enemy the bot actually sees (known, in sight), read their VL from the
     * plugin's Watchdog and (when installed) nopp. A high score is remembered so the brain can react (defend earlier
     * against a suspected hacker), and sometimes the bot voices it in English and files a /wdr.
     */
    private void acScan() {
        long now = ctx.tick;
        for (Sighting s : ctx.perception.all()) {
            if (!s.known || s.ally || s.player == null || s.player == ctx.player) continue;
            double v = CheatIntel.score(s.player);
            if (v > 0.5) acSeen.put(s.player.getUniqueId(), new double[]{v, now});
            // call out real human players; a cheating bot is only called out at a small chance and much less often
            boolean isBotPlayer = net.openhypixel.watchdog.framework.Util.isBot(s.player);
            if (v >= CheatIntel.SUSPICIOUS && s.confidence(now) > 0.4 && s.lastPos != null
                    && s.lastPos.distance(ctx.pos()) < 40) {
                // "I think someone is hacking" — English, rate-limited, sometimes a report follows.
                // Note: callout(text, chance) multiplies the chance by the bot's chattiness, so a 0 chance would
                // make the line impossible; the outer roll already decides whether to speak, so say it directly.
                long cd = isBotPlayer ? 3600 : 1200;      // bot target: ~3 min, human: ~60 s
                double chance = isBotPlayer ? 0.1 : 0.35; // bot target: small chance, human: 35%
                if (now - lastAcCallout > cd && ctx.rng.nextDouble() < chance) {
                    lastAcCallout = now;
                    // stop walking/fighting for a moment — a bot that notices a hacker stops and types about it
                    try { ctx.nav.stop(); } catch (Throwable ignored) {}
                    // sometimes mention the player by name (@name), like a human calling them out in chat
                    String mention = ctx.rng.nextDouble() < 0.4 ? "@" + s.player.getName() + " " : "";
                    ctx.chat.say(mention + acLine(v), 0);
                }
                if (ctx.rng.nextDouble() < (isBotPlayer ? 0.02 : 0.15)) ctx.chat.report(s.player.getName());
            } else if (v < CheatIntel.SUSPICIOUS && s.confidence(now) > 0.4 && s.lastPos != null
                    && s.lastPos.distance(ctx.pos()) < 40 && cheatingSign(s)) {
                // No VL yet (the anticheat has not caught up) but something is clearly off: a bot pretending to be
                // a new player still calls it out, in a noob voice, at a much lower rate ("you're definitely hacking").
                long cd = isBotPlayer ? 4800 : 1800;      // bot target: ~4 min, human: ~90 s
                double chance = isBotPlayer ? 0.05 : 0.15;
                if (now - lastNoobCallout > cd && ctx.rng.nextDouble() < chance) {
                    lastNoobCallout = now;
                    try { ctx.nav.stop(); } catch (Throwable ignored) {}
                    String mention = ctx.rng.nextDouble() < 0.3 ? "@" + s.player.getName() + " " : "";
                    ctx.chat.say(mention + noobLine(), 0);
                }
            }
        }
        // drop stale entries
        java.util.Iterator<Map.Entry<UUID, double[]>> it = acSeen.entrySet().iterator();
        while (it.hasNext()) {
            if (now - (long) it.next().getValue()[1] > 300) it.remove();
        }
    }

    /** A cheater without a flag yet still shows it: flying with flight off, or a small VL already logged. */
    private boolean cheatingSign(Sighting s) {
        try {
            if (s.player.isFlying()) return true;             // flight ability with a no-flight profile
            return CheatIntel.score(s.player) > 8;            // already flagged a bit (below SUSPICIOUS)
        } catch (Throwable t) {
            return false;
        }
    }

    /** A new-player voice for a suspected cheater: "you're definitely hacking" with a noob tone. */
    private String noobLine() {
        String[] l = {
                "im kinda new but u definitely hacking", "i just started but ur hacking fr",
                "noob here but that's hacking", "im bad but u definitely hacking",
                "even i can tell u hacking", "u think im new so i wont notice? ur hacking",
                "im a noob but even i know u hacking", "i dont play much but thats hacking",
                "u hacking? even a noob like me sees it",
        };
        return l[ctx.rng.nextInt(l.length)];
    }

    /** One random English line from a bigger pool, so repeated callouts vary; heavier when the score is very high. */
    private String acLine(double v) {
        String[] l = {
                "i think someone is hacking", "that guy is hacking", "he's hacking", "someone is cheating",
                "bro is cheating", "cmon watchdog, he's cheating", "that's not legit at all",
                "he's moving like a hacker", "something is off with him, he's hacking", "that guy is sus af",
                "report him, he's hacking", "he's 100% cheating", "i smell a hacker", "no way that's legit",
                "someone here is hacking", "bro really thinks we won't notice", "that's a bannable one",
                "ok who's using hacks here", "he's definitely using something", "that's just not normal movement",
                "watchdog, this guy is hacking", "is he flying? that's hacking", "this is not vanilla movement",
                "he's hacking for sure", "he's definitely hacking, report him", "how is that even possible, he's hacking",
                "he's so obviously cheating", "that movement is not legit", "i think someone here is hacking",
        };
        String s = l[ctx.rng.nextInt(l.length)];
        return v >= 60 ? s + " fr" : s;
    }
}
