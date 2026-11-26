package com.mrgregles.bsp_region_guard.api.event;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.entity.player.PlayerEvent;

/**
 * Fired on the Forge bus after a player gave a claim up; the refund (in Shatter Pieces) has been sent to the bank. Not cancellable.
 * When {@link #system()} is true no player acted: BSP-Core reset the player (PR16, no refund), or staff removed the claim through
 * the admin api (D183, refund as an admin's {@code /claim abandon}); the player is then the claim's owner (online, or a Forge
 * fake player with the owner's profile).
 */
public class ClaimAbandonedEvent extends PlayerEvent {
    private final String claimId;
    private final ResourceKey<Level> dimension;
    private final long refund;
    private final boolean system;

    /** Fired by Region Guard; other mods only listen. */
    public ClaimAbandonedEvent(ServerPlayer player, String claimId, ResourceKey<Level> dimension, long refund, @org.jetbrains.annotations.Nullable com.mrgregles.bsp_region_guard.api.Cuboid bounds) {
        this(player, claimId, dimension, refund, bounds, false);
    }

    /** Fired by Region Guard; other mods only listen. {@code system}: given up with no player acting (a player reset). */
    public ClaimAbandonedEvent(ServerPlayer player, String claimId, ResourceKey<Level> dimension, long refund, @org.jetbrains.annotations.Nullable com.mrgregles.bsp_region_guard.api.Cuboid bounds, boolean system) {
        super(player);
        this.system = system;
        this.claimId = claimId;
        this.dimension = dimension;
        this.refund = refund;
        this.bounds = bounds;
    }

    /** The claim's region id. */
    public String claimId() {
        return claimId;
    }

    /** The world it happened in. */
    public ResourceKey<Level> dimension() {
        return dimension;
    }

    /** What went back into the owner's bank, in Shatter Pieces (0 when nothing). */
    public long refund() {
        return refund;
    }

    /** True when no player acted: BSP-Core reset the claim's owner (PR16, refund 0) or staff removed it through the admin api (D183). */
    public boolean system() {
        return system;
    }

    @org.jetbrains.annotations.Nullable
    private final com.mrgregles.bsp_region_guard.api.Cuboid bounds;

    /** The claim's box (for an enlargement, the new one; for an abandon, the one it had), for a shop map to redraw (CR-4). */
    @org.jetbrains.annotations.Nullable
    public com.mrgregles.bsp_region_guard.api.Cuboid bounds() {
        return bounds;
    }
}
