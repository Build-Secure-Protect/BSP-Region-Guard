package com.mrgregles.bsp_region_guard.arena;

import com.mrgregles.bsp_region_guard.block.ArenaViewerBlock;
import com.mrgregles.bsp_region_guard.block.ArenaViewerBlockEntity;
import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.network.RegionSync;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import com.mrgregles.bsp_region_guard.region.RegionType;
import com.mrgregles.bsp_region_guard.registry.ModItems;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Arena Viewers and viewing signs (D284, D286, D303, D307): linking them to an arena of their own world, what a
 * right-click does, who may place and break a viewer, and the sign's text. The arena keeps the spots of its linked
 * viewers and signs ({@code arenaViewers}, {@code arenaSigns}) to count them and to keep signs current.
 */
public final class ArenaViewers {
    public static final String VIEWERS = "arenaViewers", SIGNS = "arenaSigns";
    /** A viewing sign's mark in the sign's Forge data: the arena's id. */
    public static final String SIGN_TAG = "bsp_region_guard_watch";
    public static final String GONE = "That arena is gone.";

    private ArenaViewers() {
    }

    // ------------------------------------------------------------------ the spots an arena keeps

    public static List<BlockPos> spots(Region r, String key) {
        List<BlockPos> out = new ArrayList<>();
        if (r.typeData().contains(key, Tag.TAG_LONG_ARRAY)) {
            for (long l : r.typeData().getLongArray(key)) {
                out.add(BlockPos.of(l));
            }
        }
        return out;
    }

    private static void setSpots(Region r, String key, List<BlockPos> spots) {
        if (spots.isEmpty()) {
            r.typeData().remove(key);
        } else {
            r.typeData().put(key, new LongArrayTag(spots.stream().mapToLong(BlockPos::asLong).toArray()));
        }
    }

    static void addSpot(RegionStore store, Region r, String key, BlockPos pos) {
        List<BlockPos> spots = spots(r, key);
        if (!spots.contains(pos)) {
            spots.add(pos.immutable());
            setSpots(r, key, spots);
            store.touch(r);
        }
    }

    static void removeSpot(RegionStore store, @Nullable Region r, String key, BlockPos pos) {
        if (r == null) {
            return;
        }
        List<BlockPos> spots = spots(r, key);
        if (spots.remove(pos)) {
            setSpots(r, key, spots);
            store.touch(r);
        }
    }

    @Nullable
    static Region arena(ServerLevel level, String id) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        Region r = RegionStore.get(level).get(id);
        return r != null && r.type() == RegionType.ARENA ? r : null;
    }

    // ------------------------------------------------------------------ Arena Viewers

    /** A right-click on a viewer: admins with the wand link it, everyone else gets the map (D284, D285). */
    public static void use(ServerPlayer player, ServerLevel level, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof ArenaViewerBlockEntity be)) {
            return;
        }
        boolean admin = RegionSync.mayEdit(player);
        if (admin && player.getMainHandItem().is(ModItems.REGION_WAND.get())) {
            RegionEdits.Result res = link(level, pos, be);
            player.displayClientMessage(Component.literal(res.message()), false);
            return;
        }
        if (be.arena().isEmpty()) {
            player.displayClientMessage(Component.literal("This viewer isn't linked to an arena yet."
                    + (admin ? " Link it to an arena: right-click it with the Region Wand." : "")), true);
            return;
        }
        Region r = arena(level, be.arena());
        if (r == null) {
            player.displayClientMessage(Component.literal(GONE), true);
            return;
        }
        ArenaWatch.openMap(player, r);
    }

    /**
     * Links a viewer to the nearest arena of its world; when it is linked already, to the next nearest after that one,
     * round and round (D284).
     */
    public static RegionEdits.Result link(ServerLevel level, BlockPos pos, ArenaViewerBlockEntity be) {
        RegionStore store = RegionStore.get(level);
        List<Region> arenas = arenasByDistance(level, pos);
        if (arenas.isEmpty()) {
            return new RegionEdits.Result(false, "No arenas in this world yet.");
        }
        Region next = nextArena(arenas, be.arena());
        removeSpot(store, arena(level, be.arena()), VIEWERS, pos);
        be.setArena(next.id());
        addSpot(store, next, VIEWERS, pos);
        int cams = ArenaCameras.list(next).size();
        return new RegionEdits.Result(true, "Arena Viewer linked to " + next.name() + " (" + ArenaCameras.count(cams) + ")."
                + (arenas.size() > 1 ? " Right-click again with the wand for the next arena." : ""));
    }

    /** The arenas of this world with corners, nearest to {@code pos} first. */
    static List<Region> arenasByDistance(ServerLevel level, BlockPos pos) {
        List<Region> arenas = new ArrayList<>();
        for (Region r : RegionStore.get(level).all()) {
            if (r.type() == RegionType.ARENA && r.hasCorners()) {
                arenas.add(r);
            }
        }
        arenas.sort(Comparator.<Region>comparingDouble(r -> distanceSq(r, pos)).thenComparing(Region::id));
        return arenas;
    }

    /** The arena after {@code current} in that list, round and round; the nearest when not linked (D284, D288). */
    static Region nextArena(List<Region> arenas, String current) {
        int at = -1;
        for (int i = 0; i < arenas.size(); i++) {
            if (arenas.get(i).id().equals(current)) {
                at = i;
            }
        }
        return arenas.get((at + 1) % arenas.size());
    }

    /** The viewer at {@code pos} was broken or replaced: its arena forgets it. */
    public static void unlinkViewer(ServerLevel level, BlockPos pos, String arenaId) {
        removeSpot(RegionStore.get(level), arena(level, arenaId), VIEWERS, pos);
    }

    private static double distanceSq(Region r, BlockPos pos) {
        var b = r.bounds();
        double dx = Math.max(0, Math.max(b.minX() - pos.getX(), pos.getX() - b.maxX()));
        double dy = Math.max(0, Math.max(b.minY() - pos.getY(), pos.getY() - b.maxY()));
        double dz = Math.max(0, Math.max(b.minZ() - pos.getZ(), pos.getZ() - b.maxZ()));
        return dx * dx + dy * dy + dz * dz;
    }

    /** The arena a spot is inside, or null: Arena Viewers never stand in one (D284). */
    @Nullable
    public static Region arenaAt(ServerLevel level, BlockPos pos) {
        for (Region r : RegionStore.get(level).at(pos)) {
            if (r.type() == RegionType.ARENA) {
                return r;
            }
        }
        return null;
    }

    /** Only admins place a viewer, and never inside an arena (D284). */
    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getPlacedBlock().getBlock() instanceof ArenaViewerBlock) || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        String why = null;
        if (!(event.getEntity() instanceof ServerPlayer sp) || !RegionSync.mayEdit(sp)) {
            why = "Only admins place Arena Viewers.";
        } else {
            Region in = arenaAt(level, event.getPos());
            if (in != null) {
                why = "Arena Viewers stand outside arenas, and this is inside " + in.name() + ".";
            }
        }
        if (why != null) {
            event.setCanceled(true);
            if (event.getEntity() instanceof Player p) {
                p.displayClientMessage(Component.literal(why), true);
            }
        } else if (event.getEntity() instanceof Player p) {
            p.displayClientMessage(Component.literal("Link it to an arena: right-click it with the Region Wand."), true);
        }
    }

    /** Only admins break a viewer (D284); a broken viewing sign leaves its arena's list. */
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (event.getState().getBlock() instanceof ArenaViewerBlock) {
            if (!(event.getPlayer() instanceof ServerPlayer sp) || !RegionSync.mayEdit(sp)) {
                event.setCanceled(true);
                event.getPlayer().displayClientMessage(Component.literal("Only admins break Arena Viewers."), true);
            }
            return;
        }
        String id = signArena(level, event.getPos());
        if (id != null) {
            removeSpot(RegionStore.get(level), arena(level, id), SIGNS, event.getPos());
        }
    }

    // ------------------------------------------------------------------ viewing signs (D286)

    /** The arena id on a viewing sign, or null when the block is no viewing sign. */
    @Nullable
    public static String signArena(ServerLevel level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof SignBlockEntity sign && sign.getPersistentData().contains(SIGN_TAG)) {
            return sign.getPersistentData().getString(SIGN_TAG);
        }
        return null;
    }

    /** Whether a right-click here opens the arena map: Region Guard's protection lets anyone use these (D272). */
    public static boolean isWatchBlock(ServerLevel level, BlockPos pos, BlockState state) {
        return state.getBlock() instanceof ArenaViewerBlock || state.hasBlockEntity() && signArena(level, pos) != null;
    }

    /** The sign an admin is looking at, within 6 blocks, or null. */
    @Nullable
    public static BlockPos lookedAtSign(ServerPlayer player) {
        HitResult hit = player.pick(6.0, 0f, false);
        if (hit instanceof BlockHitResult bh && hit.getType() == HitResult.Type.BLOCK
                && player.serverLevel().getBlockEntity(bh.getBlockPos()) instanceof SignBlockEntity) {
            return bh.getBlockPos();
        }
        return null;
    }

    /** {@code /rg arena sign <arena>} and LINK SIGN: the sign the admin looks at becomes a viewing sign of {@code r}. */
    public static RegionEdits.Result linkSign(ServerPlayer admin, RegionStore store, Region r) {
        if (r.type() != RegionType.ARENA) {
            return new RegionEdits.Result(false, r.id() + " is not an arena.");
        }
        BlockPos pos = lookedAtSign(admin);
        if (pos == null) {
            return new RegionEdits.Result(false, "Look at a sign (within 6 blocks) first.");
        }
        return linkSign(admin.serverLevel(), store, r, pos);
    }

    public static RegionEdits.Result linkSign(ServerLevel level, RegionStore store, Region r, BlockPos pos) {
        if (!r.dimension().equals(level.dimension())) {
            return new RegionEdits.Result(false, "Viewing signs link to an arena of their own world.");
        }
        if (!(level.getBlockEntity(pos) instanceof SignBlockEntity sign)) {
            return new RegionEdits.Result(false, "That is not a sign.");
        }
        Region in = arenaAt(level, pos);
        if (in != null) {
            return new RegionEdits.Result(false, "Viewing signs stand outside arenas, and this one is inside " + in.name() + ".");
        }
        String old = sign.getPersistentData().getString(SIGN_TAG);
        if (!old.isEmpty() && !old.equals(r.id())) {
            removeSpot(store, arena(level, old), SIGNS, pos);
        }
        sign.getPersistentData().putString(SIGN_TAG, r.id());
        addSpot(store, r, SIGNS, pos);
        writeSign(level, pos, sign, r);
        return new RegionEdits.Result(true, "The sign at " + pos.getX() + " " + pos.getY() + " " + pos.getZ() + " now opens the map of " + r.name() + ".");
    }

    /** "[WATCH] / arena / N cameras" on both sides, waxed so nobody edits it (D286). */
    static void writeSign(ServerLevel level, BlockPos pos, SignBlockEntity sign, Region r) {
        String name = r.name().length() > 15 ? r.name().substring(0, 15) : r.name();
        Component[] lines = {
                Component.literal("[WATCH]").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD),
                Component.literal(name),
                Component.literal(ArenaCameras.count(ArenaCameras.list(r).size())),
                Component.empty()};
        Component[] copy = Arrays.copyOf(lines, 4);
        sign.setText(new SignText(lines, copy, net.minecraft.world.item.DyeColor.BLACK, false), true);
        sign.setText(new SignText(Arrays.copyOf(lines, 4), Arrays.copyOf(lines, 4), net.minecraft.world.item.DyeColor.BLACK, false), false);
        sign.setWaxed(true);
        sign.setChanged();
        BlockState state = level.getBlockState(pos);
        level.sendBlockUpdated(pos, state, state, 3);
    }

    /** Rewrites the loaded viewing signs of an arena (cameras added or deleted); signs not loaded are fixed when clicked. */
    public static void refreshSigns(ServerLevel level, Region r) {
        if (!r.dimension().equals(level.dimension())) {
            return;
        }
        for (BlockPos pos : spots(r, SIGNS)) {
            if (level.isLoaded(pos) && level.getBlockEntity(pos) instanceof SignBlockEntity sign && r.id().equals(sign.getPersistentData().getString(SIGN_TAG))) {
                writeSign(level, pos, sign, r);
            }
        }
    }

    /** A right-click on a viewing sign opens the map (D286); the sign's text is brought up to date first. */
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        String id = level.getBlockState(event.getPos()).hasBlockEntity() ? signArena(level, event.getPos()) : null;
        if (id == null) {
            return;
        }
        event.setCanceled(true);
        Region r = arena(level, id);
        if (r == null) {
            player.displayClientMessage(Component.literal(GONE), true);
            return;
        }
        if (level.getBlockEntity(event.getPos()) instanceof SignBlockEntity sign) {
            writeSign(level, event.getPos(), sign, r);
        }
        ArenaWatch.openMap(player, r);
    }

    /** A renamed arena keeps its viewers and signs (B16 renames change the id). */
    public static void renamed(ServerLevel level, String oldId, Region now) {
        for (BlockPos pos : spots(now, VIEWERS)) {
            if (level.getBlockEntity(pos) instanceof ArenaViewerBlockEntity be && be.arena().equals(oldId)) {
                be.setArena(now.id());
            }
        }
        for (BlockPos pos : spots(now, SIGNS)) {
            if (level.getBlockEntity(pos) instanceof SignBlockEntity sign && oldId.equals(sign.getPersistentData().getString(SIGN_TAG))) {
                sign.getPersistentData().putString(SIGN_TAG, now.id());
                writeSign(level, pos, sign, now);
            }
        }
    }

    /** "2 Arena Viewers, 1 sign" for the CAMERAS page and the info line. */
    public static String linkedLine(Region r) {
        int v = spots(r, VIEWERS).size(), s = spots(r, SIGNS).size();
        return (v == 1 ? "1 Arena Viewer" : v + " Arena Viewers") + ", " + (s == 1 ? "1 sign" : s + " signs");
    }
}
