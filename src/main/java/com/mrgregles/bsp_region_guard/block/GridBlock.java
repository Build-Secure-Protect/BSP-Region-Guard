package com.mrgregles.bsp_region_guard.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.FluidState;

import java.util.ArrayList;
import java.util.List;

/**
 * A block made of a grid of parts (extraction mode's blocks): {@code w} wide, {@code h} tall, {@code d} deep, turned to
 * face {@link #FACING}. Part 0 is the controller. In the block's own frame +x is the facing's clockwise side, +y up, +z
 * away from the front, the same frame as the Insurance Stand, so each part's model (written by {@code tools/gen_assets.py},
 * the whole design cut into one-block pieces) lines up after the blockstate's turn. Removing any part removes them all.
 */
public abstract class GridBlock extends HorizontalDirectionalBlock {
    protected GridBlock(Properties props) {
        super(props);
    }

    /** The part property, 0 to {@code w * h * d - 1}; a static field of the subclass (read while the block is built). */
    protected abstract IntegerProperty part();

    public abstract int width();

    public abstract int height();

    public abstract int depth();

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, part());
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    /** Part index from its place in the grid. */
    public int index(int x, int y, int z) {
        return x + width() * (y + height() * z);
    }

    /** A part's place in the grid: {x, y, z}. */
    public int[] local(int index) {
        int w = width(), h = height();
        return new int[]{index % w, index / w % h, index / (w * h)};
    }

    public static BlockPos offset(BlockPos controller, Direction facing, int x, int y, int z) {
        return controller.relative(facing.getClockWise(), x).above(y).relative(facing.getOpposite(), z);
    }

    public BlockPos controller(BlockState state, BlockPos pos) {
        int[] l = local(state.getValue(part()));
        Direction f = state.getValue(FACING);
        return pos.relative(f.getCounterClockWise(), l[0]).below(l[1]).relative(f, l[2]);
    }

    /** Every part's position, part 0 (the controller) first. */
    public List<BlockPos> parts(BlockPos controller, Direction facing) {
        List<BlockPos> out = new ArrayList<>();
        for (int i = 0; i < width() * height() * depth(); i++) {
            int[] l = local(i);
            out.add(offset(controller, facing, l[0], l[1], l[2]));
        }
        return out;
    }

    /** Sets every part, from {@code base} (its other properties kept). */
    public void placeAll(Level level, BlockPos controller, Direction facing, BlockState base) {
        List<BlockPos> ps = parts(controller, facing);
        for (int i = 0; i < ps.size(); i++) {
            level.setBlock(ps.get(i), base.setValue(FACING, facing).setValue(part(), i), 2 | 16);
        }
        for (BlockPos p : ps) {
            level.blockUpdated(p, this);
        }
    }

    /** Changes one property on every part (a chest or pad's phase, a door opening). */
    public <T extends Comparable<T>> void setAll(Level level, BlockPos anyPart, net.minecraft.world.level.block.state.properties.Property<T> prop, T value) {
        BlockState s = level.getBlockState(anyPart);
        if (!s.is(this)) {
            return;
        }
        for (BlockPos p : parts(controller(s, anyPart), s.getValue(FACING))) {
            BlockState here = level.getBlockState(p);
            if (here.is(this)) {
                level.setBlock(p, here.setValue(prop, value), 3);
            }
        }
    }

    /** Whether every place is free to build on (placing by hand). */
    public boolean roomFor(Level level, BlockPos controller, Direction facing) {
        for (BlockPos p : parts(controller, facing)) {
            if (p.getY() >= level.getMaxBuildHeight() || p.getY() < level.getMinBuildHeight() || !p.equals(controller) && !level.getBlockState(p).canBeReplaced()) {
                return false;
            }
        }
        return true;
    }

    /** Removes the other parts when one goes, without drops (only the controller's loot table drops anything). */
    protected void removeOthers(Level level, BlockState state, BlockPos pos) {
        for (BlockPos p : parts(controller(state, pos), state.getValue(FACING))) {
            if (!p.equals(pos) && level.getBlockState(p).is(this)) {
                level.setBlock(p, Blocks.AIR.defaultBlockState(), 35 | 16);
            }
        }
    }

    @Override
    public boolean onDestroyedByPlayer(BlockState state, Level level, BlockPos pos, Player player, boolean willHarvest, FluidState fluid) {
        BlockPos c = controller(state, pos);
        if (!pos.equals(c) && !player.isCreative() && level.getBlockState(c).is(this) && !level.isClientSide()) {
            Block.dropResources(level.getBlockState(c), level, c, level.getBlockEntity(c));
        }
        removeOthers(level, state, pos);
        return super.onDestroyedByPlayer(state, level, pos, player, willHarvest, fluid);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (!newState.is(this) && !level.isClientSide()) {
            removeOthers(level, state, pos); // an explosion, a command, a growth: never half a block left
        }
        super.onRemove(state, level, pos, newState, moved);
    }
}
