package com.mrgregles.bsp_region_guard.gametest;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.api.Cuboid;
import com.mrgregles.bsp_region_guard.api.MineService;
import com.mrgregles.bsp_region_guard.api.MineSpot;
import com.mrgregles.bsp_region_guard.api.RegionGuardApi;
import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.flag.FlagLocation;
import com.mrgregles.bsp_region_guard.mine.MineData;
import com.mrgregles.bsp_region_guard.mine.MineFiller;
import com.mrgregles.bsp_region_guard.mine.Mines;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import com.mrgregles.bsp_region_guard.region.RegionType;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Optional;

/** TR7 (BSP-Teleport's B51): which mine holds a player, a mine's back warp and spawn, and nobody stuck after a login. */
@GameTestHolder(BSPRegionGuard.MODID)
@PrefixGameTestTemplate(false)
public class MineBackGameTests {
    private static final String EMPTY = "empty";
    private static final ResourceLocation STONE = ResourceLocation.parse("minecraft:stone");

    private static RegionStore store(GameTestHelper h) {
        return RegionStore.get(h.getLevel());
    }

    private static MineService mines() {
        return RegionGuardApi.get().mines();
    }

    private static Region mine(GameTestHelper h, String id, BlockPos a, BlockPos b) {
        Region r = new Region(id, h.getLevel().dimension(), Cuboid.of(h.absolutePos(a), h.absolutePos(b)), RegionType.PROTECTED);
        store(h).add(r);
        Mines.makeMine(store(h), r);
        MineData.put(r, STONE, 100);
        store(h).touch(r);
        return r;
    }

    private static void standAt(ServerPlayer p, GameTestHelper h, double x, double y, double z) {
        BlockPos o = h.absolutePos(BlockPos.ZERO);
        p.setPos(o.getX() + x, o.getY() + y, o.getZ() + z);
    }

    private static void fill(ServerLevel level, Cuboid box, net.minecraft.world.level.block.state.BlockState state) {
        for (BlockPos p : BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ())) {
            level.setBlock(p, state, 2);
        }
    }

    @GameTest(template = EMPTY)
    public void mine_holding_is_the_mine_box_and_not_its_shell(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        ServerPlayer p = TestPlayers.mockServerPlayer(h);
        Region m = mine(h, "mb_hold", new BlockPos(4, 1, 4), new BlockPos(9, 5, 9));
        try {
            Mines.makeShell(level, store(h), m, 3);
            standAt(p, h, 6.5, 2, 6.5);
            h.assertTrue(mines().mineHolding(p).equals(Optional.of("mb_hold")), "inside the box: " + mines().mineHolding(p));
            standAt(p, h, 2.5, 2, 6.5);
            h.assertTrue(store(h).get("mb_hold_shell").bounds().contains(h.absolutePos(new BlockPos(2, 2, 6))), "the spot is in the shell");
            h.assertTrue(mines().mineHolding(p).isEmpty(), "in the shell: no mine");
            standAt(p, h, 6.5, 6, 6.5);
            h.assertTrue(mines().mineHolding(p).isEmpty(), "standing on top of the mine touches it but is not inside");
            standAt(p, h, 3.8, 2, 6.5);
            h.assertTrue(mines().mineHolding(p).equals(Optional.of("mb_hold")), "a body half over the edge counts, as for a reset");
            standAt(p, h, 30.5, 2, 30.5);
            h.assertTrue(mines().mineHolding(p).isEmpty(), "far outside: no mine");

            // overlapping mines: the higher priority wins, then the lower id
            Region other = mine(h, "mb_hold_a", new BlockPos(6, 1, 6), new BlockPos(12, 5, 12));
            standAt(p, h, 7.5, 2, 7.5);
            other.setPriority(m.priority());
            store(h).touch(other);
            h.assertTrue(mines().mineHolding(p).equals(Optional.of("mb_hold")), "same priority: the lower id (mb_hold before mb_hold_a)");
            other.setPriority(m.priority() + 5);
            store(h).touch(other);
            h.assertTrue(mines().mineHolding(p).equals(Optional.of("mb_hold_a")), "the higher priority wins");
        } finally {
            store(h).remove("mb_hold_a");
            store(h).remove("mb_hold_shell");
            store(h).remove("mb_hold");
            p.discard();
        }
        h.succeed();
    }

    @GameTest(template = EMPTY)
    public void a_mine_s_back_warp_is_set_cleared_and_kept(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = store(h);
        Region m = mine(h, "mb_warp", new BlockPos(1, 1, 1), new BlockPos(5, 4, 5));
        Region plain = new Region("mb_warp_plain", level.dimension(), Cuboid.of(h.absolutePos(new BlockPos(8, 1, 8)), h.absolutePos(new BlockPos(9, 2, 9))), RegionType.PROTECTED);
        store.add(plain);
        try {
            h.assertTrue(mines().backWarp(level, "mb_warp").isEmpty(), "none set: empty");
            var set = RegionEdits.mineBackWarp(store, m, "Mine_Entrance");
            h.assertTrue(set.ok() && set.message().contains("Mine_Entrance"), set.message());
            h.assertTrue("Mine_Entrance".equals(mines().backWarp(level, "mb_warp")), "saved as typed");
            h.assertTrue("Mine_Entrance".equals(RegionGuardApi.get().regions().view(level, "mb_warp").mine().backWarp()), "the regions api shows it");
            h.assertTrue("Mine_Entrance".equals(MineData.backWarp(Region.load(m.save()))), "kept across a restart (saved and loaded back)");
            int before = m.editVersion();
            h.assertTrue(RegionEdits.mineBackWarp(store, m, "Mine_Entrance").ok() && m.editVersion() == before, "the same name again changes nothing, not even the version");

            h.assertFalse(RegionEdits.mineBackWarp(store, m, "two words").ok(), "a name with a space is refused");
            h.assertTrue("Mine_Entrance".equals(mines().backWarp(level, "mb_warp")), "a refused name changes nothing");
            h.assertFalse(RegionEdits.mineBackWarp(store, plain, "x").ok(), "only a mine has a back warp");
            h.assertTrue(mines().backWarp(level, "mb_warp_plain").isEmpty() && mines().backWarp(level, "no_such_region").isEmpty(), "not a mine: empty");

            h.assertFalse(RegionEdits.mineBackWarp(store, m, "bad\u0007name").ok(), "control characters are refused");
            h.assertTrue(RegionEdits.mineBackWarp(store, m, "NONE").ok() && mines().backWarp(level, "mb_warp").isEmpty(), "none clears it");
            int cleared = m.editVersion();
            h.assertTrue(RegionEdits.mineBackWarp(store, m, "none").ok() && m.editVersion() == cleared, "clearing it twice changes nothing");
            h.assertFalse(Region.load(m.save()).typeData().contains(MineData.BACK_WARP), "cleared for good, not saved as empty");

            // the admin api checks the edit version like every other mine setting
            int version = m.editVersion();
            h.assertFalse(RegionGuardApi.get().admin().mineBackWarp(level, "mb_warp", version - 1, "test", "gate").ok(), "an old version is refused");
            h.assertTrue(RegionGuardApi.get().admin().mineBackWarp(level, "mb_warp", version, "test", "gate").ok() && "gate".equals(mines().backWarp(level, "mb_warp")),
                    "the admin api sets it");
            h.assertTrue(RegionGuardApi.get().admin().mineBackWarp(level, "mb_warp", m.editVersion(), "test", null).ok() && mines().backWarp(level, "mb_warp").isEmpty(),
                    "and null clears it");
        } finally {
            store.remove("mb_warp");
            store.remove("mb_warp_plain");
        }
        h.succeed();
    }

    @GameTest(template = EMPTY)
    public void a_mine_s_spawn_is_its_set_spot_or_above_its_middle(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = store(h);
        Region m = mine(h, "mb_spawn", new BlockPos(2, 1, 2), new BlockPos(7, 4, 9));
        Region plain = new Region("mb_spawn_plain", level.dimension(), Cuboid.of(h.absolutePos(new BlockPos(12, 1, 12)), h.absolutePos(new BlockPos(13, 2, 13))), RegionType.PROTECTED);
        store.add(plain);
        try {
            String dim = level.dimension().location().toString();
            MineSpot top = mines().spawn(level, "mb_spawn").orElse(null);
            Cuboid b = m.bounds();
            h.assertTrue(top != null && top.dimension().equals(dim) && dim.contains(":"), "a dimension id: " + (top == null ? null : top.dimension()));
            h.assertTrue(top.x() == (b.minX() + b.maxX() + 1) / 2.0 && top.z() == (b.minZ() + b.maxZ() + 1) / 2.0 && top.y() >= b.maxY() + 1,
                    "no spawn set: above the middle of the top, " + top);
            FlagLocation at = Mines.spawnOf(level, m);
            h.assertTrue(at.x() == top.x() && at.y() == top.y() && at.z() == top.z(), "the same spot a reset uses");

            MineData.setSpawn(m, FlagLocation.of(level, b.minX() - 2.5, b.minY() + 1, b.minZ() - 1.5, 90, 10));
            store.touch(m);
            MineSpot set = mines().spawn(level, "mb_spawn").orElse(null);
            h.assertTrue(set != null && set.x() == b.minX() - 2.5 && set.y() == b.minY() + 1 && set.z() == b.minZ() - 1.5 && set.yaw() == 90 && set.pitch() == 10
                    && set.dimension().equals(dim), "the set spawn: " + set);

            // a set spawn in a world this server does not have: above the mine, so nobody is sent nowhere or left inside
            MineData.setSpawn(m, new FlagLocation(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,
                    ResourceLocation.parse("bsp_test:nowhere")), 1.5, 70, 2.5, 0, 0));
            store.touch(m);
            MineSpot lost = mines().spawn(level, "mb_spawn").orElse(null);
            h.assertTrue(lost != null && lost.dimension().equals(dim) && lost.x() == top.x() && lost.y() == top.y() && lost.z() == top.z(),
                    "a spawn in a missing world falls back to above the mine: " + lost);

            h.assertTrue(mines().spawn(level, "mb_spawn_plain").isEmpty() && mines().spawn(level, "no_such_region").isEmpty(), "not a mine: empty");
        } finally {
            store.remove("mb_spawn");
            store.remove("mb_spawn_plain");
        }
        h.succeed();
    }

    /** D205: two seconds after a login, a player inside a refilled mine goes to its spawn; one in a mined-out box stays. */
    @GameTest(template = EMPTY, batch = "mine_login", timeoutTicks = 200)
    public void a_login_inside_a_refilled_mine_moves_the_player_out(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = store(h);
        Region full = mine(h, "mb_login_full", new BlockPos(2, 1, 2), new BlockPos(6, 4, 6));
        Region empty = mine(h, "mb_login_empty", new BlockPos(10, 1, 2), new BlockPos(14, 4, 6));
        ServerPlayer stuck = TestPlayers.mockServerPlayer(h), free = TestPlayers.mockServerPlayer(h), ghost = TestPlayers.mockServerPlayer(h);
        MineFiller.plan(level, full.bounds(), MineData.fill(full), RandomSource.create(7)).apply(Integer.MAX_VALUE); // refilled while they were away
        fill(level, empty.bounds(), Blocks.AIR.defaultBlockState()); // dug out
        standAt(stuck, h, 4.5, 2, 4.5);
        standAt(free, h, 12.5, 2, 4.5);
        standAt(ghost, h, 4.5, 2, 3.5);
        level.addNewPlayer(stuck);
        level.addNewPlayer(free);
        level.addNewPlayer(ghost);
        ghost.setGameMode(GameType.SPECTATOR);
        double freeY = free.getY();
        // a boat beside the player in the dug-out box is no reason to move them: only blocks count
        var boat = new net.minecraft.world.entity.vehicle.Boat(level, free.getX(), free.getY(), free.getZ());
        boat.setNoGravity(true); // stays beside them for the two seconds
        level.addFreshEntity(boat);
        Mines.onLoggedIn(new PlayerEvent.PlayerLoggedInEvent(stuck));
        Mines.onLoggedIn(new PlayerEvent.PlayerLoggedInEvent(free));
        Mines.onLoggedIn(new PlayerEvent.PlayerLoggedInEvent(ghost));
        h.assertTrue(Mines.loginCheckPending(stuck.getUUID()), "a check waits for the stuck player");
        h.assertTrue(Mines.mineHolding(stuck) == full, "not moved at once: Teleport's landings come first");
        h.runAfterDelay(Mines.LOGIN_CHECK_TICKS + 5, () -> {
            try {
                h.assertFalse(Mines.loginCheckPending(stuck.getUUID()) || Mines.loginCheckPending(free.getUUID()), "the checks ran");
                h.assertTrue(Mines.mineHolding(stuck) == null && stuck.getY() >= full.bounds().maxY() + 1, "moved to the mine's spawn, above it: y " + stuck.getY());
                h.assertTrue(level.noCollision(stuck), "and no longer inside blocks");
                h.assertTrue(boat.isAlive() && boat.getBoundingBox().intersects(free.getBoundingBox()), "the boat is still beside the player");
                h.assertTrue(Mines.mineHolding(free) == empty && free.getY() == freeY, "inside a dug-out box: not moved");
                h.assertTrue(Mines.mineHolding(ghost) == full, "a spectator is left where they are");
                h.assertFalse(Mines.unstick(free), "nothing to do for a player standing in air, next to a boat");
            } finally {
                for (ServerPlayer p : List.of(stuck, free, ghost)) {
                    level.removePlayerImmediately(p, Entity.RemovalReason.DISCARDED);
                }
                boat.discard();
                fill(level, full.bounds(), Blocks.AIR.defaultBlockState());
                store.remove("mb_login_full");
                store.remove("mb_login_empty");
            }
            h.succeed();
        });
    }
}
