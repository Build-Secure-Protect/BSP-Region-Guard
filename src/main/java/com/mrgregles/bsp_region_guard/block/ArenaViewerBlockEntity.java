package com.mrgregles.bsp_region_guard.block;

import com.mrgregles.bsp_region_guard.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** An Arena Viewer's link: the id of the arena it shows, in its own world (D284, D307); empty when not linked. */
public class ArenaViewerBlockEntity extends BlockEntity {
    private String arena = "";

    public ArenaViewerBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlocks.ARENA_VIEWER_ENTITY.get(), pos, state);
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
