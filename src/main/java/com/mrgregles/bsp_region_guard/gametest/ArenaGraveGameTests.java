package com.mrgregles.bsp_region_guard.gametest;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.api.Cuboid;
import com.mrgregles.bsp_region_guard.api.RegionGuardApi;
import com.mrgregles.bsp_region_guard.arena.Arenas;
import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.flag.Flags;
import com.mrgregles.bsp_region_guard.flag.State;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionShape;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** PvP arenas, step E5: the {@code graves-open} flag a running battle turns on, for BSP-InventorySync's graves (D276, D277). */
@GameTestHolder(BSPRegionGuard.MODID)
@PrefixGameTestTemplate(false)
public class ArenaGraveGameTests {
    private static final String EMPTY = "empty";

    @GameTest(template = EMPTY, batch = "arena_insurance")
    public void a_running_battle_opens_graves_inside_its_arena_only(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = RegionStore.get(level);
        RegionEdits.Result made = RegionEdits.create(level, "grave_arena", Cuboid.of(h.absolutePos(new BlockPos(2, 1, 2)), h.absolutePos(new BlockPos(8, 6, 8))),
                RegionShape.BOX, 0, true);
        h.assertTrue(made.ok(), made.message());
        Region r = store.get("grave_arena");
        Region side = new Region("grave_side", level.dimension(), Cuboid.of(h.absolutePos(new BlockPos(12, 1, 2)), h.absolutePos(new BlockPos(14, 4, 4))),
                com.mrgregles.bsp_region_guard.region.RegionType.PROTECTED);
        store.add(side);
        BlockPos inside = h.absolutePos(new BlockPos(5, 2, 5)), outside = h.absolutePos(new BlockPos(5, 2, 12)), inSide = h.absolutePos(new BlockPos(13, 2, 3));
        var regions = RegionGuardApi.get().regions();
        try {
            h.assertFalse(regions.gravesOpen(level, inside) || regions.gravesOpen(level, outside), "graves keep their private time by default");
            h.assertTrue(Arenas.start(level, store, r, 600).ok(), "a battle starts");
            h.assertTrue(regions.gravesOpen(level, inside), "inside the running arena graves open at once (D276)");
            h.assertFalse(regions.gravesOpen(level, outside), "not outside it");
            // D463: BSP-InventorySync asks about a void death at the world's floor (or top) below or above it (RG-IS1)
            BlockPos floor = new BlockPos(inside.getX(), level.getMinBuildHeight(), inside.getZ()), top = new BlockPos(inside.getX(), level.getMaxBuildHeight() - 1, inside.getZ());
            h.assertTrue(regions.gravesOpen(level, floor) && regions.gravesOpen(level, top), "a void death under the running arena counts");
            h.assertFalse(regions.gravesOpen(level, new BlockPos(outside.getX(), level.getMinBuildHeight(), outside.getZ())), "not under another column");
            int between = (level.getMinBuildHeight() + r.bounds().minY()) / 2;
            if (between > level.getMinBuildHeight() && between < r.bounds().minY()) {
                h.assertFalse(regions.gravesOpen(level, new BlockPos(inside.getX(), between, inside.getZ())), "nor somewhere in between, below the arena's box");
            }
            Arenas.stop(level, store, r);
            h.assertFalse(regions.gravesOpen(level, floor), "nor once the battle is over");
            h.assertFalse(regions.gravesOpen(level, inside), "the battle over: as before");
            h.assertTrue(r.flag(Flags.GRAVES_OPEN) == null, "the arena's own value is back (none)");

            side.setFlag(Flags.GRAVES_OPEN, State.ALLOW);
            store.touch(side);
            h.assertTrue(regions.gravesOpen(level, inSide), "admins may set it on any region");
            r.setFlag(Flags.GRAVES_OPEN, State.ALLOW);
            store.touch(r);
            Arenas.start(level, store, r, 600);
            Arenas.stop(level, store, r);
            h.assertTrue(r.flag(Flags.GRAVES_OPEN) == State.ALLOW && regions.gravesOpen(level, inside), "an arena set by hand keeps its value after a battle");
        } finally {
            Region left = store.get("grave_arena");
            if (left != null) {
                Arenas.stop(level, store, left);
            }
            store.remove("grave_arena");
            store.remove("grave_side");
        }
        h.succeed();
    }
}
