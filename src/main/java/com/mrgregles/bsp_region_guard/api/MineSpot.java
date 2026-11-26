package com.mrgregles.bsp_region_guard.api;

/**
 * A spot in a world of this server: where a mine's reset sends the players inside (API 11).
 *
 * @param dimension the world's dimension id, for example {@code minecraft:overworld}
 * @param x         block x, with decimals
 * @param y         feet height
 * @param z         block z, with decimals
 * @param yaw       facing, degrees
 * @param pitch     looking up or down, degrees
 */
public record MineSpot(String dimension, double x, double y, double z, float yaw, float pitch) {
}
