package com.mrgregles.bsp_region_guard.gametest;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.RegionGuardConfig;
import com.mrgregles.bsp_region_guard.api.Cuboid;
import com.mrgregles.bsp_region_guard.compat.BspCore;
import com.mrgregles.bsp_region_guard.flag.Flags;
import com.mrgregles.bsp_region_guard.flag.State;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import com.mrgregles.bsp_region_guard.region.RegionType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** WP-R8 (BSP-Weapons): a burning projectile asks {@code lighter} before it primes TNT or lights a campfire or candle. */
@GameTestHolder(BSPRegionGuard.MODID)
@PrefixGameTestTemplate(false)
public class BurningShotGameTests {
    private static final String EMPTY = "empty";
    private static final BlockPos SPOT = new BlockPos(5, 2, 5);
    private static final List<BlockState> LIGHTABLE = List.of(Blocks.TNT.defaultBlockState(),
            Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, false), Blocks.SOUL_CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, false),
            Blocks.CANDLE.defaultBlockState(), Blocks.CANDLE_CAKE.defaultBlockState());

    private static Region region(GameTestHelper h, String id) {
        Region r = new Region(id, h.getLevel().dimension(), Cuboid.of(h.absolutePos(new BlockPos(1, 1, 1)), h.absolutePos(new BlockPos(10, 8, 10))), RegionType.PROTECTED);
        RegionStore.get(h.getLevel()).add(r);
        return r;
    }

    private static Arrow arrow(GameTestHelper h, @Nullable Entity owner, boolean burning) {
        Vec3 at = Vec3.atCenterOf(h.absolutePos(SPOT.west(3)));
        Arrow a = new Arrow(h.getLevel(), at.x, at.y, at.z);
        a.setOwner(owner);
        if (burning) {
            a.setSecondsOnFire(100);
        }
        return a;
    }

    /** Sets the block, has the shot hit it as the game does, and tells whether it caught; leaves nothing behind. */
    private static boolean lights(GameTestHelper h, BlockState block, Arrow shot) {
        ServerLevel level = h.getLevel();
        BlockPos pos = h.absolutePos(SPOT);
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 2);
        level.setBlock(pos, block, 2);
        level.getBlockState(pos).onProjectileHit(level, block, new BlockHitResult(Vec3.atCenterOf(pos), Direction.WEST, pos, false), shot);
        BlockState now = level.getBlockState(pos);
        List<PrimedTnt> primed = level.getEntitiesOfClass(PrimedTnt.class, new AABB(pos).inflate(2));
        primed.forEach(Entity::discard);
        boolean lit = !primed.isEmpty() || now.hasProperty(BlockStateProperties.LIT) && now.getValue(BlockStateProperties.LIT);
        h.assertTrue(lit || now == block, "a refused block stays as it is: " + now);
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
        return lit;
    }

    private static void all(GameTestHelper h, boolean lit, @Nullable Entity owner, String what) {
        for (BlockState b : LIGHTABLE) {
            h.assertTrue(lights(h, b, arrow(h, owner, true)) == lit, what + ": " + b.getBlock().getDescriptionId() + (lit ? " should light" : " should not light"));
        }
    }

    @GameTest(template = EMPTY)
    public void a_burning_shot_asks_lighter_of_the_player_behind_it(GameTestHelper h) {
        ServerPlayer visitor = TestPlayers.mockServerPlayer(h), member = TestPlayers.mockServerPlayer(h);
        RegionStore.get(h.getLevel()).remove("bs_player"); // one a run that was cut off left in the test world
        try {
            all(h, true, visitor, "no region");
            Region r = region(h, "bs_player");
            r.addMember(member.getUUID());
            all(h, false, visitor, "a visitor in a protected region");
            all(h, true, member, "a member");
            h.assertFalse(lights(h, Blocks.TNT.defaultBlockState(), arrow(h, member, false)), "an arrow that is not burning lights nothing, as ever");
            r.setFlag(Flags.LIGHTER, State.ALLOW);
            all(h, true, visitor, "lighter allowed");
            r.setFlag(Flags.LIGHTER, State.DENY);
            all(h, false, visitor, "lighter denied");
            r.setFlag(Flags.LIGHTER, null);
            r.setFlag(Flags.BUILD, State.ALLOW);
            all(h, true, visitor, "build allowed, which lighter falls back to");
        } finally {
            RegionStore.get(h.getLevel()).remove("bs_player");
            visitor.discard();
            member.discard();
        }
        h.succeed();
    }

    @GameTest(template = EMPTY)
    public void a_burning_shot_with_no_player_behind_it_asks_the_world(GameTestHelper h) {
        Entity skeleton = EntityType.SKELETON.create(h.getLevel());
        try {
            all(h, true, null, "no region");
            Region r = region(h, "bs_world");
            all(h, false, null, "a dispenser's shot in a protected region");
            all(h, false, skeleton, "a skeleton's");
            r.setFlag(Flags.LIGHTER, State.ALLOW);
            all(h, true, null, "lighter allowed");
        } finally {
            RegionStore.get(h.getLevel()).remove("bs_world");
        }
        h.succeed();
    }

    /** The refusal is told as flint and steel's is, and only when the shot would have lit something. */
    @GameTest(template = EMPTY)
    public void a_refused_shooter_is_told(GameTestHelper h) {
        ServerPlayer visitor = TestPlayers.mockServerPlayer(h);
        region(h, "bs_told");
        try {
            TestPlayers.sentPackets(visitor);
            lights(h, Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, false).setValue(CampfireBlock.WATERLOGGED, true), arrow(h, visitor, true));
            lights(h, Blocks.CAMPFIRE.defaultBlockState(), arrow(h, visitor, true));
            lights(h, Blocks.TNT.defaultBlockState(), arrow(h, visitor, false));
            h.assertFalse(told(visitor), "a campfire in water or already lit, and a cold arrow, say nothing");
            lights(h, Blocks.CANDLE.defaultBlockState(), arrow(h, visitor, true));
            h.assertTrue(told(visitor), "a refused candle does");
        } finally {
            RegionStore.get(h.getLevel()).remove("bs_told");
            visitor.discard();
        }
        h.succeed();
    }

    private static boolean told(ServerPlayer p) {
        return TestPlayers.sentPackets(p).stream().anyMatch(m -> m instanceof ClientboundSystemChatPacket c && c.overlay());
    }

    /** The Shatter Totem rule covers lighter, so a raider's burning arrow still works near someone else's totem. */
    @GameTest(template = EMPTY)
    public void a_raiders_burning_shot_works_near_a_totem(GameTestHelper h) {
        ServerPlayer raider = TestPlayers.mockServerPlayer(h);
        BlockPos totem = h.absolutePos(SPOT.east(2));
        region(h, "bs_totem");
        BspCore.recordPlacedTotem(h.getLevel(), java.util.UUID.randomUUID(), totem, 0);
        try {
            all(h, true, raider, "a raider near a totem");
        } finally {
            BspCore.forgetPlacedTotem(h.getLevel(), totem);
            RegionStore.get(h.getLevel()).remove("bs_totem");
            raider.discard();
        }
        h.succeed();
    }

    /** Its own batch: the switch is for the whole server. */
    @GameTest(template = EMPTY, batch = "burning-shots-switch", timeoutTicks = 600)
    public void the_burning_shots_switch_turns_the_rule_off(GameTestHelper h) {
        TestWorld.whenReady(h, () -> switchOff(h), SPOT);
    }

    private static void switchOff(GameTestHelper h) {
        region(h, "bs_switch");
        try {
            RegionGuardConfig.MIXIN_BURNING_SHOTS.set(false);
            all(h, true, null, "the switch is off");
        } finally {
            RegionGuardConfig.MIXIN_BURNING_SHOTS.set(true);
            RegionStore.get(h.getLevel()).remove("bs_switch");
        }
        h.succeed();
    }

    /** A real flight: the arrow sticks in the refused TNT, still burning; the same shot at TNT outside primes it. */
    @GameTest(template = EMPTY, timeoutTicks = 60)
    public void a_refused_arrow_still_lands(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        ServerPlayer visitor = TestPlayers.mockServerPlayer(h);
        region(h, "bs_flight");
        BlockPos in = h.absolutePos(SPOT), out = h.absolutePos(new BlockPos(5, 2, 14));
        level.setBlock(in, Blocks.TNT.defaultBlockState(), 2);
        level.setBlock(out, Blocks.TNT.defaultBlockState(), 2);
        Arrow refused = arrow(h, visitor, true), free = arrow(h, visitor, true);
        Vec3 from = Vec3.atCenterOf(out.west(3));
        free.setPos(from.x, from.y, from.z);
        for (Arrow a : List.of(refused, free)) {
            a.shoot(1, 0, 0, 2, 0);
            level.addFreshEntity(a);
        }
        Vec3[] landed = new Vec3[1];
        h.runAfterDelay(15, () -> landed[0] = refused.position());
        h.runAfterDelay(20, () -> {
            try {
                List<PrimedTnt> primed = level.getEntitiesOfClass(PrimedTnt.class, new AABB(out).inflate(3));
                primed.forEach(Entity::discard);
                h.assertTrue(primed.size() == 1 && level.getBlockState(out).isAir(), "outside the region the arrow primes the TNT");
                h.assertTrue(level.getBlockState(in).is(Blocks.TNT), "inside, the TNT stays");
                h.assertTrue(refused.isAlive() && refused.isOnFire() && Math.abs(refused.getX() - in.getX()) < 0.3 && refused.position().equals(landed[0]),
                        "and the arrow sticks in it, still burning: " + landed[0] + ", then " + refused.position());
            } finally {
                refused.discard();
                free.discard();
                level.setBlock(in, Blocks.AIR.defaultBlockState(), 2);
                level.setBlock(out, Blocks.AIR.defaultBlockState(), 2);
                RegionStore.get(level).remove("bs_flight");
                visitor.discard();
            }
            h.succeed();
        });
    }
}
