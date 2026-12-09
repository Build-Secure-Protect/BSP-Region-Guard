package com.mrgregles.bsp_region_guard.block;

import com.mrgregles.bsp_region_guard.arena.ArenaInsurance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * The Insurance Stand (D274, D288, look 4A "steel counter", D331): two blocks wide, two tall, one deep, in BSP-Core's
 * steel like BSP-Teleport's Access Shop, turned to face the admin who places it. The lower block on the right as you
 * face it is the controller: it keeps the arena link and draws the screen; the column on your left is its clockwise
 * neighbour ({@code wing}). Only admins place it (never inside an arena) or break it ({@link ArenaInsurance#onPlace},
 * {@link ArenaInsurance#onBreak}); breaking any part removes all four and drops one stand. A click anywhere opens the
 * shop; an admin's click with the Region Wand links it to an arena. The model is written by {@code tools/gen_assets.py}.
 */
public class InsuranceStandBlock extends BaseEntityBlock {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final EnumProperty<DoubleBlockHalf> HALF = BlockStateProperties.DOUBLE_BLOCK_HALF;
    public static final BooleanProperty WING = BooleanProperty.create("wing");
    /** The counter (lower half) and the monitor (upper half), one deep (z 1 to 15), facing north before turning. */
    private static final VoxelShape LOWER = Block.box(0, 0, 1, 16, 16, 15), UPPER = Block.box(0, 0, 6, 16, 16, 15.5);
    private static final VoxelShape[] LOWER_BY_FACING = turned(LOWER), UPPER_BY_FACING = turned(UPPER);

    public InsuranceStandBlock() {
        super(Properties.of().mapColor(MapColor.COLOR_GRAY).strength(3.0F, 3600000.0F).sound(SoundType.METAL).noOcclusion()
                .pushReaction(PushReaction.BLOCK).lightLevel(s -> 7));
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(HALF, DoubleBlockHalf.LOWER).setValue(WING, false));
    }

    private static VoxelShape[] turned(VoxelShape north) {
        VoxelShape[] out = new VoxelShape[4];
        for (Direction d : Direction.Plane.HORIZONTAL) {
            VoxelShape[] s = {Shapes.empty()};
            north.forAllBoxes((x0, y0, z0, x1, y1, z1) -> {
                double[] a = rotate(d, x0, z0), b = rotate(d, x1, z1);
                s[0] = Shapes.or(s[0], Shapes.box(Math.min(a[0], b[0]), y0, Math.min(a[1], b[1]), Math.max(a[0], b[0]), y1, Math.max(a[1], b[1])));
            });
            out[d.get2DDataValue()] = s[0];
        }
        return out;
    }

    /** A point of a north-facing box turned the way the blockstate turns the model (y 90 per step clockwise). */
    private static double[] rotate(Direction d, double x, double z) {
        return switch (d) {
            case EAST -> new double[]{1 - z, x};
            case SOUTH -> new double[]{1 - x, 1 - z};
            case WEST -> new double[]{z, 1 - x};
            default -> new double[]{x, z};
        };
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, HALF, WING);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    @SuppressWarnings("deprecation")
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        int i = state.getValue(FACING).get2DDataValue();
        return state.getValue(HALF) == DoubleBlockHalf.UPPER ? UPPER_BY_FACING[i] : LOWER_BY_FACING[i];
    }

    public static boolean isController(BlockState state) {
        return state.getValue(HALF) == DoubleBlockHalf.LOWER && !state.getValue(WING);
    }

    /** The controller's position for any part. */
    public static BlockPos controller(BlockState state, BlockPos pos) {
        BlockPos p = state.getValue(HALF) == DoubleBlockHalf.UPPER ? pos.below() : pos;
        return state.getValue(WING) ? p.relative(state.getValue(FACING).getCounterClockWise()) : p;
    }

    /** The four parts' positions, the controller first. */
    public static List<BlockPos> parts(BlockPos controller, Direction facing) {
        BlockPos wing = controller.relative(facing.getClockWise());
        return List.of(controller, controller.above(), wing, wing.above());
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return isController(state) ? new InsuranceStandBlockEntity(pos, state) : null;
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        Direction facing = ctx.getHorizontalDirection().getOpposite();
        return roomFor(ctx.getLevel(), ctx.getClickedPos(), facing) ? defaultBlockState().setValue(FACING, facing) : null;
    }

    /** Whether a stand facing {@code facing} with its controller at {@code controller} has its other three places free. */
    public static boolean roomFor(Level level, BlockPos controller, Direction facing) {
        for (BlockPos p : parts(controller, facing)) {
            if (p.getY() >= level.getMaxBuildHeight() || !p.equals(controller) && !level.getBlockState(p).canBeReplaced()) {
                return false;
            }
        }
        return true;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity by, ItemStack stack) {
        placeParts(level, pos, state.getValue(FACING));
    }

    /** Sets the three parts beside and above a controller (placing, and GameTests). */
    public static void placeParts(Level level, BlockPos controller, Direction facing) {
        BlockState base = level.getBlockState(controller);
        List<BlockPos> p = parts(controller, facing);
        level.setBlock(p.get(1), base.setValue(HALF, DoubleBlockHalf.UPPER), 3);
        level.setBlock(p.get(2), base.setValue(WING, true), 3);
        level.setBlock(p.get(3), base.setValue(HALF, DoubleBlockHalf.UPPER).setValue(WING, true), 3);
    }

    /** A part whose vertical or side neighbour in the stand has gone goes too, so a stand is never left half standing. */
    @Override
    @SuppressWarnings("deprecation")
    public BlockState updateShape(BlockState state, Direction dir, BlockState neighbour, LevelAccessor level, BlockPos pos, BlockPos neighbourPos) {
        boolean wing = state.getValue(WING);
        Direction facing = state.getValue(FACING);
        Direction vertical = state.getValue(HALF) == DoubleBlockHalf.UPPER ? Direction.DOWN : Direction.UP;
        Direction side = wing ? facing.getCounterClockWise() : facing.getClockWise();
        if (dir == vertical || dir == side) {
            boolean ok = neighbour.is(this) && neighbour.getValue(FACING) == facing
                    && (dir == vertical ? neighbour.getValue(HALF) != state.getValue(HALF) && neighbour.getValue(WING) == wing
                                        : neighbour.getValue(WING) != wing && neighbour.getValue(HALF) == state.getValue(HALF));
            if (!ok) {
                return Blocks.AIR.defaultBlockState();
            }
        }
        return super.updateShape(state, dir, neighbour, level, pos, neighbourPos);
    }

    /**
     * One stand drops, whichever part is broken (audit): only the controller's loot table gives the item. The other
     * parts go without drops and without telling their neighbours (flag 16), so nothing else breaks with drops; the
     * controller's drop is made here when another part was broken, unless in creative mode.
     */
    @Override
    public boolean onDestroyedByPlayer(BlockState state, Level level, BlockPos pos, Player player, boolean willHarvest, FluidState fluid) {
        BlockPos c = controller(state, pos);
        if (!pos.equals(c) && !player.isCreative() && level.getBlockState(c).getBlock() instanceof InsuranceStandBlock && !level.isClientSide()) {
            Block.dropResources(level.getBlockState(c), level, c, level.getBlockEntity(c));
        }
        for (BlockPos p : parts(c, state.getValue(FACING))) {
            if (!p.equals(pos) && level.getBlockState(p).getBlock() instanceof InsuranceStandBlock) {
                level.setBlock(p, Blocks.AIR.defaultBlockState(), 35 | 16);
            }
        }
        return super.onDestroyedByPlayer(state, level, pos, player, willHarvest, fluid);
    }

    /** The controller going (by any means) takes the stand off its arena's list. */
    @Override
    @SuppressWarnings("deprecation")
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (!newState.is(this) && isController(state) && level instanceof ServerLevel sl && level.getBlockEntity(pos) instanceof InsuranceStandBlockEntity be) {
            ArenaInsurance.unlinkStand(sl, pos, be.arena());
        }
        super.onRemove(state, level, pos, newState, moved);
    }

    @Override
    @SuppressWarnings("deprecation")
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (hand != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }
        if (player instanceof ServerPlayer sp && level instanceof ServerLevel sl) {
            ArenaInsurance.use(sp, sl, controller(state, pos));
        }
        return InteractionResult.sidedSuccess(level.isClientSide());
    }
}
