/*
 * Ported from discursion/hypixel2020 (FSOracle/ProjectLegacy) under the MIT License.
 * Copyright (c) 2026 discursion.
 */
package net.openhypixel.api.core;

import net.openhypixel.api.OpenHypixel;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;

import java.util.UUID;

/** Shared public names for game notices and results; team-colored combat names stay separate. */
public final class PlayerNames {
    private PlayerNames() {}

    public static String display(Player player) {
        ProfileService profiles = OpenHypixel.find(ProfileService.class);
        return profiles == null ? ChatColor.GRAY + player.getName() : profiles.displayName(player);
    }

    public static String display(UUID uuid, String fallback) {
        ProfileService profiles = OpenHypixel.find(ProfileService.class);
        return profiles == null ? ChatColor.GRAY + fallback : profiles.displayName(uuid, fallback);
    }

    public static ChatColor color(Player player) {
        ProfileService profiles = OpenHypixel.find(ProfileService.class);
        return profiles == null ? ChatColor.GRAY : profiles.nameColor(player);
    }

    public static boolean hasRank(Player player) {
        ProfileService profiles = OpenHypixel.find(ProfileService.class);
        return profiles != null && profiles.hasRank(player);
    }
}
