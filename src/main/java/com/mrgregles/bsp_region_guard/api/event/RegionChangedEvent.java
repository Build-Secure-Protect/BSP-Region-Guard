package com.mrgregles.bsp_region_guard.api.event;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraftforge.eventbus.api.Event;
import org.jetbrains.annotations.Nullable;

/**
 * Fired on the Forge bus after a region of this server was created, changed or removed, by any route: commands, the
 * admin screen, the region map, purchases, abandons, wipes, resets, the admin api and shared storage (D181). Posted at
 * the end of the server tick in which the change happened, once per region per tick with its last state, on the server
 * thread. Not cancellable. API 10.
 *
 * <p>A rename is a {@link Change#REMOVED} for the old id and a {@link Change#CREATED} for the new one, which carries
 * {@link #renamedFrom()}. A change made only by a mine's timer (its next reset time) is {@link Change#CHANGED} with
 * {@link #timerOnly()} true and keeps the region's {@link #version()} (D180).
 */
public class RegionChangedEvent extends Event {
    /** What happened to the region. */
    public enum Change { CREATED, CHANGED, REMOVED }

    private final ServerLevel level;
    private final String regionId;
    private final Change change;
    private final int version;
    private final boolean timerOnly;
    @Nullable
    private final String renamedFrom;

    /** Fired by Region Guard; other mods only listen. */
    public RegionChangedEvent(ServerLevel level, String regionId, Change change, int version, boolean timerOnly, @Nullable String renamedFrom) {
        this.level = level;
        this.regionId = regionId;
        this.change = change;
        this.version = version;
        this.timerOnly = timerOnly;
        this.renamedFrom = renamedFrom;
    }

    /** The world of the region. */
    public ServerLevel level() {
        return level;
    }

    /** The world it happened in. */
    public ResourceKey<Level> dimension() {
        return level.dimension();
    }

    /** The region's id (for a removal, the id it had). */
    public String regionId() {
        return regionId;
    }

    public Change change() {
        return change;
    }

    /** The region's version after the change, as {@code RegionView.version()} shows it; for a removal, its last version. */
    public int version() {
        return version;
    }

    /** True when the only change in that tick was a mine's timer (its next reset time); the version did not move. */
    public boolean timerOnly() {
        return timerOnly;
    }

    /**
     * For a {@link Change#CREATED} made by a rename: the id the region had before (the first one, when it was renamed
     * twice in a tick); also on a {@link Change#CHANGED} when it was renamed onto an id removed earlier in that tick.
     * Otherwise null.
     */
    @Nullable
    public String renamedFrom() {
        return renamedFrom;
    }
}
