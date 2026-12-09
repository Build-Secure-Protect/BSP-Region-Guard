package com.mrgregles.bsp_region_guard.api;

import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * One region as it was when read, for another mod (Server Utilities' staff panel, SU-RG3). Immutable; read it again
 * after a {@code RegionChangedEvent}. API 10.
 *
 * @param id          the region's id, unique in its world ({@code __global__} for the world default)
 * @param name        the name players see
 * @param type        the region type's key: {@code protected}, {@code global}, {@code plot_for_sale}, {@code open_for_buying}, {@code claim}, {@code mine},
 *                    {@code arena} (API 12)
 * @param dimension   the world id, for example {@code minecraft:overworld}
 * @param bounds      the box, both corners inclusive; null for the world default and for a region without corners yet
 * @param hasCorners  false only for a region made without corners, which applies nowhere yet (D73)
 * @param priority    higher wins; the world default has {@link Integer#MIN_VALUE}
 * @param parentId    the region it inherits from, or null
 * @param owners      owners, with their last known names (blank when the server never saw them)
 * @param members     members, the same way
 * @param flags       the region's own flag values (unset flags absent), as the text {@code /rg flag} prints:
 *                    {@code allow}/{@code deny}, {@code true}/{@code false}, numbers, game modes, locations as
 *                    {@code world x y z yaw pitch}, and string sets joined with commas (D193)
 * @param lists       plots for sale, open areas and claims: {@code owners} and {@code members} (the admin's starting
 *                    values) and, for a claim, {@code memberSet} (the owner's own choices), each a flag name to
 *                    {@code allow} or {@code deny}; empty for other kinds. {@link #flags} is the VISITORS list.
 * @param shellOf     for a mine's shell ({@code <mine>_shell}): the mine's id; otherwise null
 * @param plotLimit   the most plots one player may own inside (D100), or -1 for no limit
 * @param claim       plots for sale, open areas and claims: prices and purchase; otherwise null
 * @param mine        mines: fill, timer, spawn, shell; otherwise null
 * @param world       the world default: border and plots in PvP; otherwise null (edge links: {@code regions().edgeWorlds()}, D194)
 * @param triggers    the region's teleport triggers, in the order {@code /rg trigger list} numbers them (from 1)
 * @param version     raised by every change except a mine's timer (D180); the admin api checks it
 * @param updatedAt   when it last changed, milliseconds since 1970 (a mine's timer included)
 * @param shape       the outline inside {@link #bounds}: {@code box}, or for an arena {@code circle} or {@code hexagon}
 *                    (API 12). A circle is the ellipse that fits the box; a hexagon has corners at the middle of the east
 *                    and west sides and flat north and south sides. Use the box for overlap and map drawing.
 * @param arena       PvP arenas: battle, exit spot, combat log and terrain; otherwise null (API 12)
 */
public record RegionView(String id, String name, String type, String dimension, @Nullable Cuboid bounds, boolean hasCorners,
                         int priority, @Nullable String parentId, List<Person> owners, List<Person> members,
                         Map<String, String> flags, Map<String, Map<String, String>> lists, @Nullable String shellOf, int plotLimit,
                         @Nullable Claim claim, @Nullable Mine mine, @Nullable World world, List<TriggerView> triggers,
                         int version, long updatedAt, String shape, @Nullable Arena arena) {

    /** The shape before API 12, without {@link #shape} and {@link #arena} (kept for code built against API 10 and 11). */
    public RegionView(String id, String name, String type, String dimension, @Nullable Cuboid bounds, boolean hasCorners,
                      int priority, @Nullable String parentId, List<Person> owners, List<Person> members,
                      Map<String, String> flags, Map<String, Map<String, String>> lists, @Nullable String shellOf, int plotLimit,
                      @Nullable Claim claim, @Nullable Mine mine, @Nullable World world, List<TriggerView> triggers,
                      int version, long updatedAt) {
        this(id, name, type, dimension, bounds, hasCorners, priority, parentId, owners, members, flags, lists, shellOf, plotLimit, claim, mine, world,
                triggers, version, updatedAt, "box", null);
    }

    /**
     * A PvP arena (API 12). Read only through the api: arenas are run in game (commands, the ARENA tab, the battle panel).
     *
     * @param radius        a circle's or hexagon's radius in blocks (east to west), 0 for a box
     * @param exit          where players who die in a battle come back, or null for a normal respawn
     * @param battleSeconds the battle time START uses (the last one), in seconds
     * @param secondsLeft   seconds left in the running battle, 0 when none runs
     * @param fighters      players in the running battle (inside when it started), 0 when none runs
     * @param fightersLeft  fighters still in the fight (not dead), 0 when none runs
     * @param pvp           whether the arena's {@code pvp} flag allows PvP now
     * @param combatLog     whether fighters who log out and come back late are penalised
     * @param loginSeconds  how long a fighter who logged out has to come back
     * @param profiles      the terrain profiles it grows, by id (the file name in {@code config/bsp_region_guard/arena_profiles/}), in order
     * @param random        true: the next profile is picked at random; false: in turn
     * @param nextProfile   the id REGENERATE grows next in turn, {@code ""} for random or none
     * @param lastProfile   the id last grown, {@code ""} when never
     * @param lastGrownAt   when it was last grown (ms), 0 when never
     * @param regrowing     0 to 100 while its terrain regrows, -1 otherwise
     */
    public record Arena(int radius, @Nullable Location exit, int battleSeconds, int secondsLeft, int fighters, int fightersLeft, boolean pvp,
                        boolean combatLog, int loginSeconds, List<String> profiles, boolean random, String nextProfile, String lastProfile,
                        long lastGrownAt, int regrowing) {
    }

    /** A player on a region; {@code name} is blank when the server never saw them. */
    public record Person(UUID id, String name) {
    }

    /**
     * Prices and purchase of a plot for sale, an open area or a claim. Amounts are Shatter Pieces, or with coins on,
     * coins of {@code coinTier}.
     *
     * @param price        a plot's price (for a claim made from a plot: what it sells for again), 0 when none
     * @param costPerBlock an open area's cost per block of ground, 0 when none
     * @param minSize      an open area's smallest plot side, 0 when the config decides
     * @param maxSize      an open area's largest plot side, 0 when the config decides
     * @param coinTier     the coin tier set on the region, or null for the config's
     * @param buyerFlags   the flags a buyer may set (D163)
     * @param look         the plot's look as {@code marker;#RRGGBB;size;nameSize;height}
     * @param boughtFor    a claim: pieces paid, 0 when none
     * @param boughtCoins  a claim: coins paid in copper-coin units, 0 when none
     * @param boughtAt     a claim: when bought (ms), 0 when unknown
     * @param origin       a claim: {@code plot} (an admin plot, goes back on sale when given up) or {@code open} (outlined), else empty
     */
    public record Claim(long price, long costPerBlock, int minSize, int maxSize, @Nullable String coinTier, List<String> buyerFlags,
                        String look, long boughtFor, long boughtCoins, long boughtAt, String origin) {
    }

    /**
     * A mine.
     *
     * @param fill            blocks and their shares in tenths of a percent (1000 is the whole), in table order
     * @param filler          the block that fills what the shares leave, or null
     * @param intervalSeconds seconds between automatic resets, 0 for none
     * @param nextResetAt     the next automatic reset (ms), 0 when none is planned
     * @param spawn           where players inside are moved on a reset, or null for just above the mine
     * @param shellId         the shell's id, or null when the mine has none
     * @param backWarp        the BSP-Teleport warp a {@code /back} out of the mine leads to, or {@code ""} for none (API 11)
     */
    public record Mine(List<Fill> fill, @Nullable String filler, int intervalSeconds, long nextResetAt, @Nullable Location spawn, @Nullable String shellId,
                       String backWarp) {
        /** The shape before API 11, without the back warp (kept for code built against API 10). */
        public Mine(List<Fill> fill, @Nullable String filler, int intervalSeconds, long nextResetAt, @Nullable Location spawn, @Nullable String shellId) {
            this(fill, filler, intervalSeconds, nextResetAt, spawn, shellId, "");
        }
    }

    /** One fill row: a block id and its share in tenths of a percent. */
    public record Fill(String block, int weight) {
    }

    /** A place in a world. */
    public record Location(String dimension, double x, double y, double z, float yaw, float pitch) {
    }

    /**
     * The world default's own settings.
     *
     * @param border     the world border, or null for none
     * @param plotsInPvp {@code allow}, {@code deny} or {@code default} (the config decides), D92
     */
    public record World(@Nullable Border border, String plotsInPvp) {
    }

    /**
     * One teleport trigger.
     *
     * @param cause           {@code enter}, {@code exit}, {@code timer} or {@code shutdown}
     * @param server          another server's name, or empty for this one
     * @param intervalSeconds for a timer, its seconds; otherwise 0
     * @param text            as {@code /rg trigger list} shows it
     */
    public record TriggerView(String cause, String server, String world, double x, double y, double z, int intervalSeconds, String message, String text) {
    }
}
