/*
 * Ported from discursion/hypixel2020 (FSOracle/ProjectLegacy) under the MIT License.
 * Copyright (c) 2026 discursion.
 */
package net.openhypixel.api.game;

/** An unstarted game may release a bot slot for a queued human on the server thread. */
public interface HumanPriorityGame {
    boolean releaseBotForHuman();
}
