package net.openhypixel.bots.ai.brain.bedwars;

import net.openhypixel.api.game.BedwarsView;
import net.openhypixel.bots.ai.BotContext;
import net.openhypixel.bots.ai.brain.BedwarsBrain;

/** One Bed Wars activity (shop trip, defend, rush...). tick() returns false when finished (or given up). */
public abstract class BwTask {
    protected final BedwarsBrain brain;
    protected final BotContext ctx;
    protected final BedwarsView view;
    protected long started;

    protected BwTask(BedwarsBrain brain) {
        this.brain = brain;
        this.ctx = brain.context();
        this.view = brain.view();
        this.started = ctx.tick;
    }

    public abstract String name();

    /** @return true while still running. */
    public abstract boolean tick();

    /** Interrupted or replaced: release anything held (GUI, actions). */
    public void abort() {
        ctx.nav.stop();
        if (ctx.c.containerOpen()) ctx.c.closeWindow();
    }

    public long startedTick() { return started; }

    protected long age() { return ctx.tick - started; }

    /** Whether a fight may interrupt this task right now. */
    public boolean interruptible() { return true; }
}
