package com.mrgregles.bsp_region_guard.block;

import com.mrgregles.bsp_region_guard.arena.RaidGates;
import com.mrgregles.bsp_region_guard.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;

/**
 * Extraction mode's blocks (X2, looks 9C, 15B, 16C): the Extraction Chest (a steel drop pod), the main gateway (a 5×5
 * landing pad), the secret door (a 3×3 round vault door), the Raid Gate (a 2×2 steel terminal) and the Stash (a two-tall
 * cabinet of drawers). The first three are placed only by an arena's growth and can't be broken; the gate and the stash
 * are placed and broken by admins. Models and textures come from {@code tools/gen_assets.py}.
 */
public final class RaidBlocks {
    /** Closed, open, in use (someone extracting or leaving): the ring lights and the beam follow it (D390, D418). */
    public static final IntegerProperty PHASE = IntegerProperty.create("phase", 0, 2);
    public static final int CLOSED = 0, OPEN = 1, BUSY = 2;

    private RaidBlocks() {
    }

    private static Block.Properties steel(boolean unbreakable) {
        Block.Properties p = Block.Properties.of().mapColor(MapColor.COLOR_GRAY).sound(SoundType.METAL).noOcclusion().pushReaction(PushReaction.BLOCK);
        return unbreakable ? p.strength(-1.0F, 3600000.0F).noLootTable() : p.strength(3.0F, 3600000.0F);
    }

    // ------------------------------------------------------------------ the Extraction Chest (9C drop pod)

    public static class ExtractionChest extends HorizontalDirectionalBlock implements EntityBlock {
        private static final VoxelShape SHAPE = Block.box(1, 0, 1, 15, 13, 15);

        public ExtractionChest() {
            super(steel(true).lightLevel(s -> s.getValue(PHASE) == CLOSED ? 3 : 12));
            registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(PHASE, CLOSED));
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACING, PHASE);
        }

        @Override
        @SuppressWarnings("deprecation")
        public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
            return SHAPE;
        }

        @Nullable
        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new Beam(pos, state);
        }

        @Override
        @SuppressWarnings("deprecation")
        public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
            if (hand == InteractionHand.MAIN_HAND && player instanceof ServerPlayer sp && level instanceof ServerLevel sl) {
                RaidGates.useChest(sp, sl, pos);
            }
            return InteractionResult.sidedSuccess(level.isClientSide());
        }
    }

    // ------------------------------------------------------------------ the main gateway (15B landing pad, 5×5)

    public static class GatewayPad extends GridBlock implements EntityBlock {
        public static final IntegerProperty PART = IntegerProperty.create("part", 0, 24);
        /** The middle of the pad: the beam rises from it. */
        public static final int MIDDLE = 12;
        private static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, 3.2, 16);

        public GatewayPad() {
            super(steel(true).lightLevel(s -> s.getValue(PHASE) == CLOSED ? 0 : 10));
            registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(PART, 0).setValue(PHASE, CLOSED));
        }

        @Override
        protected IntegerProperty part() {
            return PART;
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            super.createBlockStateDefinition(builder);
            builder.add(PHASE);
        }

        @Override
        public int width() {
            return 5;
        }

        @Override
        public int height() {
            return 1;
        }

        @Override
        public int depth() {
            return 5;
        }

        @Override
        @SuppressWarnings("deprecation")
        public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
            return SHAPE;
        }

        @Nullable
        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return state.getValue(PART) == MIDDLE ? new Beam(pos, state) : null;
        }
    }

    // ------------------------------------------------------------------ the secret door (16C vault door, 3×3)

    public static class VaultDoor extends GridBlock {
        public static final IntegerProperty PART = IntegerProperty.create("part", 0, 8);
        public static final BooleanProperty OPEN = BooleanProperty.create("open");
        /** The middle of the door, where the key goes. */
        public static final int MIDDLE = 4;

        public VaultDoor() {
            super(steel(true).lightLevel(s -> 4));
            registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(PART, 0).setValue(OPEN, false));
        }

        @Override
        protected IntegerProperty part() {
            return PART;
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            super.createBlockStateDefinition(builder);
            builder.add(OPEN);
        }

        @Override
        public int width() {
            return 3;
        }

        @Override
        public int height() {
            return 3;
        }

        @Override
        public int depth() {
            return 1;
        }

        @Override
        @SuppressWarnings("deprecation")
        public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
            if (hand == InteractionHand.MAIN_HAND && player instanceof ServerPlayer sp && level instanceof ServerLevel sl) {
                RaidGates.useDoor(sp, sl, controller(state, pos));
            }
            return InteractionResult.sidedSuccess(level.isClientSide());
        }
    }

    // ------------------------------------------------------------------ the Raid Gate (9C terminal, 2×2) and the Stash (9C cabinet)

    /** Placed by admins like the Insurance Stand, turned to face them. */
    public abstract static class Placed extends GridBlock {
        protected Placed() {
            super(steel(false).lightLevel(s -> 7));
        }

        @Nullable
        @Override
        public BlockState getStateForPlacement(BlockPlaceContext ctx) {
            Direction facing = ctx.getHorizontalDirection().getOpposite();
            return roomFor(ctx.getLevel(), ctx.getClickedPos(), facing) ? defaultBlockState().setValue(FACING, facing) : null;
        }

        @Override
        public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity by, ItemStack stack) {
            placeAll(level, pos, state.getValue(FACING), state);
        }

        @Override
        @SuppressWarnings("deprecation")
        public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
            if (hand == InteractionHand.MAIN_HAND && player instanceof ServerPlayer sp && level instanceof ServerLevel sl) {
                used(sp, sl, controller(state, pos));
            }
            return InteractionResult.sidedSuccess(level.isClientSide());
        }

        protected abstract void used(ServerPlayer player, ServerLevel level, BlockPos controller);
    }

    public static class RaidGate extends Placed implements EntityBlock {
        public static final IntegerProperty PART = IntegerProperty.create("part", 0, 3);

        public RaidGate() {
            registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(PART, 0));
        }

        @Override
        protected IntegerProperty part() {
            return PART;
        }

        @Override
        public int width() {
            return 2;
        }

        @Override
        public int height() {
            return 2;
        }

        @Override
        public int depth() {
            return 1;
        }

        @Nullable
        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return state.getValue(PART) == 0 ? new Gate(pos, state) : null;
        }

        @Override
        protected void used(ServerPlayer player, ServerLevel level, BlockPos controller) {
            RaidGates.useGate(player, level, controller);
        }

        @Override
        @SuppressWarnings("deprecation")
        public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
            if (!newState.is(this) && state.getValue(PART) == 0 && level instanceof ServerLevel sl && level.getBlockEntity(pos) instanceof Gate g) {
                RaidGates.unlinkGate(sl, pos, g.arena());
            }
            super.onRemove(state, level, pos, newState, moved);
        }
    }

    public static class Stash extends Placed {
        public static final IntegerProperty PART = IntegerProperty.create("part", 0, 1);

        public Stash() {
            registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(PART, 0));
        }

        @Override
        protected IntegerProperty part() {
            return PART;
        }

        @Override
        public int width() {
            return 1;
        }

        @Override
        public int height() {
            return 2;
        }

        @Override
        public int depth() {
            return 1;
        }

        @Override
        protected void used(ServerPlayer player, ServerLevel level, BlockPos controller) {
            RaidGates.useStash(player, controller);
        }
    }

    // ------------------------------------------------------------------ block entities

    /** On an Extraction Chest and a pad's middle: only so the client draws the beam ({@code client/RaidBeamRenderer}). */
    public static class Beam extends BlockEntity {
        public Beam(BlockPos pos, BlockState state) {
            super(ModBlocks.RAID_BEAM_ENTITY.get(), pos, state);
        }

        @Override
        public AABB getRenderBoundingBox() {
            return new AABB(worldPosition).inflate(1).expandTowards(0, 256, 0);
        }
    }

    /** A Raid Gate's link: the id of its arena, in its own world. */
    public static class Gate extends BlockEntity {
        private String arena = "";

        public Gate(BlockPos pos, BlockState state) {
            super(ModBlocks.RAID_GATE_ENTITY.get(), pos, state);
        }

        public String arena() {
            return arena;
        }

        public void setArena(String id) {
            arena = id == null ? "" : id;
            setChanged();
        }

        @Override
        protected void saveAdditional(CompoundTag tag) {
            super.saveAdditional(tag);
            if (!arena.isEmpty()) {
                tag.putString("arena", arena);
            }
        }

        @Override
        public void load(CompoundTag tag) {
            super.load(tag);
            arena = tag.getString("arena");
        }
    }

}
