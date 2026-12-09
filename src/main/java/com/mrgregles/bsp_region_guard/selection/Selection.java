package com.mrgregles.bsp_region_guard.selection;

import com.mrgregles.bsp_region_guard.region.RegionShape;
import com.mrgregles.bsp_region_guard.api.Cuboid;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Two clicks by a player, in one world. Complete once both are set. For a box they are its corners; for a circle or
 * hexagon (admins only, D210) the first is the centre and the second sets the radius (D211). A selection copied from
 * a region keeps that region's exact box ({@link #set(ResourceKey, Cuboid, RegionShape)}) until a click changes it.
 */
public final class Selection {
    private RegionShape shape = RegionShape.BOX;
    /** The exact box of a selection copied from a region or stretched to full height; null once a click changes it. */
    @Nullable
    private Cuboid fixed;
    @Nullable
    private ResourceKey<Level> dimension;
    @Nullable
    private BlockPos pos1;
    @Nullable
    private BlockPos pos2;

    public void setPos1(ResourceKey<Level> dimension, BlockPos pos) {
        switchWorld(dimension);
        fixed = null;
        pos1 = pos.immutable();
    }

    public void setPos2(ResourceKey<Level> dimension, BlockPos pos) {
        switchWorld(dimension);
        fixed = null;
        pos2 = pos.immutable();
    }

    /** A box selection with these corners. */
    public void set(ResourceKey<Level> dimension, Cuboid box) {
        set(dimension, box, RegionShape.BOX);
    }

    /** Exactly this box and shape (a region's, or the selection stretched to full height). */
    public void set(ResourceKey<Level> dimension, Cuboid box, RegionShape shape) {
        this.dimension = dimension;
        this.shape = shape;
        fixed = box;
        if (shape == RegionShape.BOX) {
            pos1 = box.min();
            pos2 = box.max();
        } else {
            // the clicks a circle or hexagon is drawn with: its centre and its east edge, so a new click carries on from
            // them (audit 2026-12-06)
            int cx = (box.minX() + box.maxX()) / 2, cz = (box.minZ() + box.maxZ()) / 2;
            pos1 = new BlockPos(cx, box.minY(), cz);
            pos2 = new BlockPos(cx + RegionShape.radiusOf(box), box.minY(), cz);
        }
    }

    public RegionShape shape() {
        return shape;
    }

    /**
     * Picks the shape (D210). Clicks made so far are read again with the new shape; a box copied from a region keeps
     * its size, now drawn as the new shape.
     */
    public void setShape(RegionShape shape) {
        this.shape = shape;
    }

    public void clear() {
        fixed = null;
        dimension = null;
        pos1 = null;
        pos2 = null;
    }

    private void switchWorld(ResourceKey<Level> dimension) {
        if (!dimension.equals(this.dimension)) {
            fixed = null;
            pos1 = null;
            pos2 = null;
            this.dimension = dimension;
        }
    }

    @Nullable
    public ResourceKey<Level> dimension() {
        return dimension;
    }

    @Nullable
    public BlockPos pos1() {
        return pos1;
    }

    @Nullable
    public BlockPos pos2() {
        return pos2;
    }

    public boolean isComplete() {
        return dimension != null && pos1 != null && pos2 != null;
    }

    /** The selected box (for a circle or hexagon the box around it), or {@code null} until both clicks are set. */
    @Nullable
    public Cuboid cuboid() {
        if (!isComplete()) {
            return null;
        }
        return fixed != null ? fixed : shape.wandBox(pos1, pos2);
    }
}
