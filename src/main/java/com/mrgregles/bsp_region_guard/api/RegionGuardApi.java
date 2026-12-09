package com.mrgregles.bsp_region_guard.api;

/**
 * Entry point of the BSP Region Guard API.
 *
 * <p>Obtain it with {@link #get()} once the mod has loaded (any time from {@code FMLCommonSetupEvent} on); call the
 * services on the server thread. A mod that treats Region Guard as optional checks
 * {@code ModList.get().isLoaded("bsp_region_guard")} first and keeps every call in one class. Everything is described
 * in {@code docs/API.md}; the Forge events are in the {@code event} subpackage.
 */
public interface RegionGuardApi {
    /**
     * Version of this API contract, raised whenever a method is added or changed. 2 (2026-10-14): claims paid from the
     * BSP Core bank in Shatter Pieces with purchases answering through a callback; {@code Cuboid}, {@code Exemption}
     * and {@code Border} in this package; {@code regions().bounds} and {@code regions().border}. 3 (2026-10-15):
     * {@code RegionTriggerEvent.Cause.EDGE} for travel across a linked world edge. 4 (2026-10-15): for BSP Core's Land
     * Office, {@code claims().selection}, {@code claims().claimsNear} and {@code bounds()} on the two claim events.
     * 5 (2026-10-15): {@link #serverId()}. 6 (2026-10-23): plots priced in Shatter Coins, {@code claims().paysInCoins}
     * and {@code claims().priceText}. 7 (2026-11-05): {@code api.client.BannedListView}, the player-side BANNED HERE
     * screen and count for a region, for the Land Office. 8 (2026-11-05): plot lists per Land Office,
     * {@code claims().plotsForSale(level, office)}, {@code openAreas(level, office)}, {@code listedAt}, and
     * {@code api.client.OfficePlotsView}. 9 (2026-11-08): {@code regions().edgeWorlds()} with {@code EdgeWorld} and
     * {@code EdgeTarget}, every world on the network with a border or edge links, read only. 10 (2026-11-26): for
     * Server Utilities' staff panel, {@code regions().all}, {@code view} and {@code flags} with {@code RegionView} and
     * {@code FlagInfo}, {@link #admin()} ({@code RegionAdmin}: edits with a version check, create and preview), and
     * {@code event.RegionChangedEvent}. 11 (2026-11-26): for BSP-Teleport's {@code /back} out of a mine (TR7),
     * {@code mines().mineHolding}, {@code backWarp} and {@code spawn} with {@code MineSpot}, the mine's back warp in
     * {@code RegionView.Mine.backWarp} and {@code admin().mineBackWarp}. 12 (2026-12-06): PvP arenas, the region type
     * {@code arena}, {@code RegionView.shape} (box, circle, hexagon) and {@code RegionView.Arena} (read only); the flag
     * {@code Flags.GRAVES_OPEN} and {@code regions().gravesOpen} for BSP-InventorySync's graves (D277); extraction
     * mode and, for Server Utilities' staff panel, {@link #arenas()} ({@code ArenaService}, {@code ArenaInfo}) and
     * {@code event.ArenaEvent} (D401, D414); released in 0.10.0. 13 (2026-12-09): arena schedules and
     * announcements (D470 to D479): {@code ArenaInfo.schedule}, {@code arenas().addScheduleTime}, {@code editScheduleTime},
     * {@code deleteScheduleTime}, {@code setWarnings}, {@code setReach}, {@code setMinPlayers}, {@code upcoming}, and
     * {@code event.ArenaEvent.Announced}.
     */
    int API_VERSION = 13;

    /** The live API instance. */
    static RegionGuardApi get() {
        return RegionGuardApiHolder.INSTANCE;
    }

    /** The mod's version string, for example {@code 0.1.0}. */
    String modVersion();

    /**
     * This server's name in the shared storage ({@code storage.serverId}), which must equal its Velocity server name.
     * Given even when shared storage is off, so a mod can compare it with its own name for this server.
     */
    String serverId();

    /** Land claims: listings, quotes, purchases, enlarging, abandoning. */
    ClaimService claims();

    /** Regions and flags at positions, the world border, flag registration and exemptions. */
    RegionService regions();

    /** Automated mines: whether a region is one, resetting it, its countdown. */
    MineService mines();

    /** Admin edits of regions with a version check, and creating regions from two corners (API 10). */
    RegionAdmin admin();

    /**
     * PvP arenas and extraction raids for a staff panel (API 12): every arena's settings and state, every in-game control
     * with a version check, the raid stash tools; the events are {@code event.ArenaEvent}.
     */
    ArenaService arenas();

    /**
     * Publishes a message to the other servers through the shared storage; it arrives there as
     * {@code RemoteMessageEvent}, through Redis within milliseconds when configured and always through the MySQL message
     * table (each message is handled once). Safe to call while the server is stopping: queued messages are sent before
     * the storage closes.
     *
     * @param kind      what the message is, prefixed with the mod's id (for example {@code bsp_teleport.landing})
     * @param dimension a world id, or empty
     * @param regionId  a region id, or empty
     * @param payload   any text
     * @return false when shared storage is off (nothing is sent)
     */
    boolean publish(String kind, String dimension, String regionId, String payload);
}
