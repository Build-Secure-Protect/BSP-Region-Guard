package com.mrgregles.bsp_region_guard.block;

import com.mrgregles.bsp_region_guard.arena.ArenaInsurance;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import com.mrgregles.bsp_region_guard.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * An Insurance Stand's link, on its controller: the id of the arena it sells cover for, in its own world; empty when
 * not linked. Clients get the arena's name and its tiers ("Silver|50|500 pieces") for the screen on the stand.
 */
public class InsuranceStandBlockEntity extends BlockEntity {
    private String arena = "";
    /** Client side: what the stand's screen shows. */
    private String arenaName = "";
    private List<String> tierLines = List.of();

    public InsuranceStandBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlocks.INSURANCE_STAND_ENTITY.get(), pos, state);
    }

    public String arena() {
        return arena;
    }

    public String arenaName() {
        return arenaName;
    }

    /** "name|percent|price" per tier, as the screen on the stand draws them. */
    public List<String> tierLines() {
        return tierLines;
    }

    public void setArena(String id) {
        arena = id == null ? "" : id;
        refresh();
    }

    /** Saves and sends the screen's text again (a new link, or the arena's tiers changed). */
    public void refresh() {
        setChanged();
        if (level instanceof ServerLevel) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    /** The screen sits in the upper half and reaches into the wing, so it must not be culled with this block. */
    @Override
    public AABB getRenderBoundingBox() {
        return new AABB(worldPosition).inflate(2);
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
        if (tag.contains("screenName")) { // the client's copy
            arenaName = tag.getString("screenName");
            List<String> lines = new ArrayList<>();
            for (Tag t : tag.getList("screenTiers", Tag.TAG_STRING)) {
                lines.add(t.getAsString());
            }
            tierLines = List.copyOf(lines);
        }
    }

    @Override
    public CompoundTag getUpdateTag() {
        CompoundTag tag = super.getUpdateTag();
        saveAdditional(tag);
        Region r = level instanceof ServerLevel sl && !arena.isEmpty() ? RegionStore.get(sl).get(arena) : null;
        tag.putString("screenName", r == null ? "" : r.name());
        ListTag lines = new ListTag();
        if (r != null) {
            for (ArenaInsurance.Tier t : ArenaInsurance.tiers(r)) {
                lines.add(StringTag.valueOf(t.name() + "|" + t.percent() + "|" + t.priceText()));
            }
        }
        tag.put("screenTiers", lines);
        return tag;
    }

    @Nullable
    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
