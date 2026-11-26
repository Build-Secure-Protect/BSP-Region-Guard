package com.mrgregles.bsp_region_guard.api;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.Optional;

/**
 * Automated mines, for other mods (a shop that sells mine access, a scoreboard of resets). A mine is a region of
 * type {@code mine}; its fill table, interval and spawn are set by admins. {@code MineResetEvent} fires after each reset.
 */
public interface MineService {
    /** True when the region exists in this world and is a mine. */
    boolean isMine(ServerLevel level, String regionId);

    /** Resets the mine now (players inside are moved out first, the fill is written over a few ticks); returns the message a player would see. */
    String reset(ServerLevel level, String mineId);

    /** Seconds until the next automatic reset, or -1 when none is scheduled or the id is not a mine. */
    long secondsToReset(ServerLevel level, String mineId);

    /**
     * The mine whose box the player's body overlaps, the same test a reset uses to move players out (API 11). The
     * shell around a mine does not count. When mines overlap, the one with the highest priority, then the lowest id.
     * Works for a dying player ({@code LivingDeathEvent}) and while the server stops ({@code ServerStoppingEvent}).
     * Server thread.
     */
    Optional<String> mineHolding(ServerPlayer player);

    /** The mine's back warp, a BSP-Teleport warp name as an admin typed it; {@code ""} when none is set or the id is not a mine (API 11). */
    String backWarp(ServerLevel level, String mineId);

    /**
     * Where a reset sends the players inside: the mine's set spawn, else just above the top of its centre; empty when
     * the id is not a mine in this world (API 11).
     */
    Optional<MineSpot> spawn(ServerLevel level, String mineId);
}
