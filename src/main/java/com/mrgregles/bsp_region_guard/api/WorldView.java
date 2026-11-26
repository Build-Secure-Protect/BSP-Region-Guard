package com.mrgregles.bsp_region_guard.api;

import org.jetbrains.annotations.Nullable;

/**
 * One world of this server as Region Guard sees it, for another mod's list of worlds (Server Utilities' staff panel).
 * API 10.
 *
 * @param dimension    the world id, for example {@code minecraft:overworld}
 * @param minY         the lowest block a region may cover (inclusive)
 * @param maxY         the highest block a region may cover (inclusive)
 * @param pvpWorld     true when it counts as a PvP world (the config's {@code claims.pvpWorlds}, else BSP Core's totem worlds)
 * @param plotsAllowed true when plots for sale and open areas may be made here ({@code claims().claimsAllowedIn})
 * @param plotRule     why: {@code not_pvp}, {@code pvp_denied}, {@code world_allows}, {@code config_allows},
 *                     {@code world_refuses} or {@code config_refuses} (D92, D93)
 * @param border       the world border, or null for none
 */
public record WorldView(String dimension, int minY, int maxY, boolean pvpWorld, boolean plotsAllowed, String plotRule, @Nullable Border border) {
}
