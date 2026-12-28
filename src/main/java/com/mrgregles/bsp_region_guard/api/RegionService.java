package com.mrgregles.bsp_region_guard.api;

import com.mrgregles.bsp_region_guard.flag.Flag;
import com.mrgregles.bsp_region_guard.flag.StateFlag;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Regions and flags, for other mods. Every call runs on the server thread and reads this server's regions only.
 *
 * <p>Flags are the constants in {@code com.mrgregles.bsp_region_guard.flag.Flags} (stable, as are {@code Flag},
 * {@code StateFlag} and {@code State} in that package); a flag of another mod is registered with
 * {@link #registerFlag}. How a flag is resolved: the regions at the position by priority, the first explicit value
 * wins, deny beats allow at equal priority, then parents, then the world default (the global region), then the
 * flag's default. Build-type flags let owners and members through; admins with bypass on pass player checks.
 */
public interface RegionService {
    /** Ids of the regions at a position, highest priority first, the world default ({@code __global__}) last if it exists. */
    List<String> regionIdsAt(ServerLevel level, BlockPos pos);

    /**
     * Whether a state flag allows the action there, for a player, or {@code null} for the world itself (fire, fluids,
     * mobs). Exemptions are included. For {@code teleport-in}, {@code teleport-out}, {@code set-home},
     * {@code totem-place} and {@code totem-drop} a BSP Core Anti Totem zone blocking the same rule also says no, and
     * {@code teleport-in} and {@code set-home} say no outside the world border.
     */
    boolean allows(ServerLevel level, BlockPos pos, StateFlag flag, @Nullable Player player);

    /**
     * Whether a grave made at this spot opens to everyone at once (D276, D277): the {@code graves-open} flag allows it
     * there. A running arena battle turns it on inside its arena; admins may set it on any region. For BSP-InventorySync,
     * which leaves PvP deaths as they are. API 12.
     *
     * <p>A spot at the world's floor or top block counts as inside a running arena whose column it is in (D463):
     * BSP-InventorySync asks about a void death at the floor below it. Quick and in memory: it is asked on the server
     * thread during a death. <b>Keep this name and these parameters:</b> BSP-InventorySync 0.9.0 calls it by reflection
     * (RG-IS1), and a change silently makes every grave private again.
     */
    default boolean gravesOpen(ServerLevel level, BlockPos pos) {
        return allows(level, pos, com.mrgregles.bsp_region_guard.flag.Flags.GRAVES_OPEN, null);
    }

    /** A flag's value there: the explicit value that wins, else the flag's default; {@code null} when neither exists. */
    @Nullable
    <T> T value(ServerLevel level, BlockPos pos, Flag<T> flag);

    /** A region's box, or {@code null} for an unknown id, the world default (which has no box) or a region without corners yet. */
    @Nullable
    Cuboid bounds(ServerLevel level, String regionId);

    /** The world's border, or {@code null} when it has none. */
    @Nullable
    Border border(ServerLevel level);

    /**
     * Every world on the network with a border or edge links, this server's worlds included, as last read from the
     * shared storage (other servers' worlds are read every 5 minutes and when a link or border changes; this server's
     * are current). Every dimension is listed; worlds with neither a border nor links are left out. Each link appears
     * once, on the world whose admin made it. Sorted by server, then world. Empty when shared storage is off. Never
     * waits on the database. API 9.
     */
    List<EdgeWorld> edgeWorlds();

    /**
     * Every region of this world, of every kind (SU-RG3): the world default ({@code __global__}, with null bounds) once
     * it exists, mines' shells ({@link RegionView#shellOf()} set), claims, plots and the rest, as they are now. API 10.
     * On the server thread only: from another thread it throws {@link IllegalStateException} (use {@code server.execute}).
     */
    List<RegionView> all(ServerLevel level);

    /** One region as it is now, or {@code null} for an unknown id. Server thread only, as {@link #all}. API 10. */
    @Nullable
    RegionView view(ServerLevel level, String regionId);

    /** Every registered flag, Region Guard's and other mods', in registration order (D192). API 10. */
    List<FlagInfo> flags();

    /** The world's heights, whether it counts as a PvP world and whether plots may be made there. API 10. */
    WorldView world(ServerLevel level);

    /**
     * Registers a flag of another mod; it then appears in the admin screen. Call it before the server starts. Returns the
     * flag. Near another player's placed totem a state flag counts as the built-in flag it falls back to (since 0.11.3).
     */
    <F extends Flag<?>> F registerFlag(F flag);

    /** Lets a mod lift region rules for a player in a spot, the way the Shatter Totem rule does. Register once, early. */
    void addExemption(Exemption exemption);
}
