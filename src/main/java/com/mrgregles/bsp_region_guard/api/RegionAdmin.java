package com.mrgregles.bsp_region_guard.api;

import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * Admin edits of this server's regions for another mod (Server Utilities' staff panel, SU-RG4 and SU-RG5). API 10.
 *
 * <p>Region Guard does not check who asks: the calling mod has already decided the actor may do this. <b>Call it on
 * the server thread</b> ({@code server.execute(...)} from a web or network thread): from another thread every call is
 * refused and nothing changes. Each call applies the same rules and side effects as the {@code /rg} commands and the admin screen
 * (the clients' region lists, shared storage, {@code RegionChangedEvent}). {@code actor} is a name for Region Guard's
 * server log (one line per change, D187).
 *
 * <p>Every edit takes the {@code expectedVersion} the caller last read ({@link RegionView#version()}); when the region
 * changed since, nothing happens and the result is {@linkplain Result#stale() stale}, so an edit made in game is never
 * overwritten unseen. A successful edit returns the new version: pass it to the next call when one save makes several
 * edits (D182). A mine's timer does not move the version (D180).
 */
public interface RegionAdmin {
    /**
     * What happened.
     *
     * @param ok       false means refused and nothing changed, except after an unexpected error part way, which the
     *                 message says ("That could not be done: ...") and the server log shows
     * @param stale    true when refused because the region's version was not {@code expectedVersion}
     * @param message  the sentence {@code /rg} would print, or why not
     * @param regionId the region's id afterwards (a rename gives the new one; null after a removal or an unknown id)
     * @param version  the region's version afterwards (-1 when it is gone or unknown)
     */
    record Result(boolean ok, boolean stale, String message, @Nullable String regionId, int version) {
    }

    /**
     * A region to make from two corners ({@link #create}, {@link #preview}); D191.
     *
     * @param id              1 to 32 letters, digits, '_' or '-'
     * @param box             both corners inclusive, within the world's height
     * @param type            {@code protected}, {@code mine}, {@code plot_for_sale} or {@code open_for_buying}
     * @param parentId        a region to inherit from, or null
     * @param name            the name players see, or null for the id
     * @param price           a plot for sale: its price (above 0)
     * @param costPerBlock    an open area: the cost per block of ground (above 0)
     * @param minSize         an open area: the smallest plot side, 0 for the config's
     * @param maxSize         an open area: the largest plot side, 0 for the config's
     * @param fill            a mine: its starting fill (shares in tenths of a percent adding up to 1000), or empty
     * @param intervalSeconds a mine: seconds between automatic resets, 0 for none
     */
    record NewRegion(String id, Cuboid box, String type, int priority, @Nullable String parentId, @Nullable String name,
                     long price, long costPerBlock, int minSize, int maxSize, List<RegionView.Fill> fill, int intervalSeconds) {
        /** A protected region. */
        public static NewRegion protectedRegion(String id, Cuboid box, int priority) {
            return new NewRegion(id, box, "protected", priority, null, null, 0, 0, 0, 0, List.of(), 0);
        }
    }

    // ------------------------------------------------------------------ flags

    /**
     * Sets a flag from the text {@code /rg flag} takes ({@code allow}/{@code deny}, {@code true}/{@code false}, numbers,
     * game modes, {@code world x y z [yaw pitch]}, comma-separated sets); null or blank clears it. {@code audience}
     * null or {@code visitors} sets the region's own value; {@code owners} or {@code members} a plot's, open area's or
     * claim's list (allow, deny or null), for the flags {@link FlagInfo#lists()} marks.
     */
    Result setFlag(ServerLevel level, String regionId, int expectedVersion, String actor, String flag, @Nullable String value, @Nullable String audience);

    // ------------------------------------------------------------------ identity and shape

    /** The name players see; blank goes back to the id. The id stays (D188). */
    Result setName(ServerLevel level, String regionId, int expectedVersion, String actor, String name);

    /** A new id; a mine's shell, the region map's undo steps, Land Office lists and plot backups follow (D188, D189). */
    Result rename(ServerLevel level, String regionId, int expectedVersion, String actor, String newId);

    Result setPriority(ServerLevel level, String regionId, int expectedVersion, String actor, int priority);

    /** Null or blank removes the parent. Loops and {@code __global__} are refused (D189). */
    Result setParent(ServerLevel level, String regionId, int expectedVersion, String actor, @Nullable String parentId);

    /**
     * Between {@code protected}, {@code plot_for_sale} and {@code open_for_buying} only, and only for a region that is one
     * of these (D190). A plot for sale needs a price set, an open area a cost ({@link #sale}, {@link #open} set both).
     */
    Result setType(ServerLevel level, String regionId, int expectedVersion, String actor, String type);

    /** New corners, within the world's height; a plot keeps to the nesting rule D59. */
    Result redefine(ServerLevel level, String regionId, int expectedVersion, String actor, Cuboid box);

    // ------------------------------------------------------------------ people (D186)

    /** Adds an owner by UUID, online or not (a member becomes an owner). */
    Result addOwner(ServerLevel level, String regionId, int expectedVersion, String actor, UUID player);

    /** Removes an owner; a claim's last owner is refused (remove the claim instead). */
    Result removeOwner(ServerLevel level, String regionId, int expectedVersion, String actor, UUID player);

    Result addMember(ServerLevel level, String regionId, int expectedVersion, String actor, UUID player);

    Result removeMember(ServerLevel level, String regionId, int expectedVersion, String actor, UUID player);

    // ------------------------------------------------------------------ plots and open areas

    /** Puts a region up for sale at {@code price} ({@code 0} takes a plot off sale, back to protected), as {@code /rg sale}. */
    Result sale(ServerLevel level, String regionId, int expectedVersion, String actor, long price);

    /** Opens a region for buying at {@code costPerBlock} ({@code 0} closes it) with plot sides from min to max (0: the config's). */
    Result open(ServerLevel level, String regionId, int expectedVersion, String actor, long costPerBlock, int minSize, int maxSize);

    /** The coin tier prices are in; null or {@code default} for the config's. */
    Result coinTier(ServerLevel level, String regionId, int expectedVersion, String actor, @Nullable String tier);

    /** The most plots one player may own inside (D100); -1 for no limit. The world default takes it too. */
    Result plotLimit(ServerLevel level, String regionId, int expectedVersion, String actor, int limit);

    /** The plot's look, {@code marker;#RRGGBB;size;nameSize;height} as {@link RegionView.Claim#look()} gives it. */
    Result look(ServerLevel level, String regionId, int expectedVersion, String actor, String look);

    /** The flags a buyer may set (D163); null for the config's list. */
    Result buyerFlags(ServerLevel level, String regionId, int expectedVersion, String actor, @Nullable List<String> flags);

    // ------------------------------------------------------------------ mines

    /** The whole fill table, shares in tenths of a percent adding up to 1000; {@code filler} (one of the blocks, or null) fills the rest. */
    Result mineFill(ServerLevel level, String regionId, int expectedVersion, String actor, List<RegionView.Fill> fill, @Nullable String filler);

    /** Seconds between automatic resets; 0 for none. The first reset is that long from now. */
    Result mineInterval(ServerLevel level, String regionId, int expectedVersion, String actor, int seconds);

    /** Where players inside are moved on a reset; null for just above the mine. */
    Result mineSpawn(ServerLevel level, String regionId, int expectedVersion, String actor, @Nullable RegionView.Location spawn);

    /**
     * The BSP-Teleport warp a {@code /back} out of the mine leads to (API 11); null, blank or {@code none} clears it. The
     * name is saved as given; when BSP-Teleport is installed and has no such warp, it is saved with a warning in the message.
     */
    Result mineBackWarp(ServerLevel level, String regionId, int expectedVersion, String actor, @Nullable String warp);

    /** Makes or resizes the mine's shell, {@code radius} 1 to 64 blocks around it. */
    Result mineShell(ServerLevel level, String regionId, int expectedVersion, String actor, int radius);

    /** Resets a mine now, as {@code /rg mine reset}. Takes no version: it changes no setting. */
    Result resetMine(ServerLevel level, String mineId, String actor);

    // ------------------------------------------------------------------ the world default

    /**
     * The world border on the world default ({@code __global__}): a square {@code size} blocks across (at least 16), or
     * null for none. {@code expectedVersion} is the world default's; 0 when the world has none yet (this makes it).
     */
    Result border(ServerLevel level, int expectedVersion, String actor, @Nullable Border border);

    /** Plots in this world while it counts as a PvP world (D92): {@code allow}, {@code deny} or {@code default}. Versions as {@link #border}. */
    Result plotsInPvp(ServerLevel level, int expectedVersion, String actor, String value);

    // ------------------------------------------------------------------ triggers (D195)

    /**
     * Adds a teleport trigger: {@code cause} {@code enter}, {@code exit}, {@code timer} or {@code shutdown};
     * {@code destination} as {@code /rg trigger add} takes it ({@code [seconds] [server/]world x y z [message]}; not {@code here}).
     */
    Result addTrigger(ServerLevel level, String regionId, int expectedVersion, String actor, String cause, String destination);

    /** Removes a trigger by its number, from 1. */
    Result removeTrigger(ServerLevel level, String regionId, int expectedVersion, String actor, int index);

    // ------------------------------------------------------------------ remove and create

    /**
     * Removes a region. A claim is given up with the refund an admin's {@code /claim abandon} gives (an admin plot goes
     * back on sale, D183); a mine takes its shell with it; a shell on its own and the world default are refused (D184).
     */
    Result remove(ServerLevel level, String regionId, int expectedVersion, String actor);

    /** Makes a region from two corners with the commands' and the region map's checks (D191). */
    Result create(ServerLevel level, NewRegion region, String actor);

    /** The same checks as {@link #create} without making anything: {@code ok} says whether create would. */
    Result preview(ServerLevel level, NewRegion region);
}
