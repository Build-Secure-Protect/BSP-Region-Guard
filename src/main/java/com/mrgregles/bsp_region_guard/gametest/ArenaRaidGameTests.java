package com.mrgregles.bsp_region_guard.gametest;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.api.Cuboid;
import com.mrgregles.bsp_region_guard.arena.ArenaInsurance;
import com.mrgregles.bsp_region_guard.arena.Arenas;
import com.mrgregles.bsp_region_guard.arena.RaidStore;
import com.mrgregles.bsp_region_guard.arena.Raids;
import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.compat.BspCore;
import com.mrgregles.bsp_region_guard.flag.FlagLocation;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionShape;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;

/** Extraction mode, step X1: the raid core (D381 to D396, D403 to D411). */
@GameTestHolder(BSPRegionGuard.MODID)
@PrefixGameTestTemplate(false)
public class ArenaRaidGameTests {
    private static final String EMPTY = "empty";
    private static final String BATCH = "arena_raid";
    private static final BlockPos A = new BlockPos(2, 2, 2), B = new BlockPos(13, 7, 13), OUTSIDE = new BlockPos(18, 2, 18);

    private static RegionStore store(GameTestHelper h) {
        return RegionStore.get(h.getLevel());
    }

    /** An extraction arena over a stone floor, regrowth off, an exit spot outside. */
    private static Region raidArena(GameTestHelper h, String id) {
        ServerLevel level = h.getLevel();
        for (int x = 0; x < 24; x++) {
            for (int z = 0; z < 24; z++) {
                level.setBlock(h.absolutePos(new BlockPos(x, 1, z)), Blocks.STONE.defaultBlockState(), 3);
            }
        }
        RegionEdits.Result made = RegionEdits.create(level, id, Cuboid.of(h.absolutePos(A), h.absolutePos(B)), RegionShape.BOX, 0, true);
        if (!made.ok()) {
            throw new IllegalStateException(made.message());
        }
        Region r = store(h).get(id);
        Raids.setMode(level, store(h), r, true);
        Raids.set(store(h), r, "regrow", "off");
        Raids.set(store(h), r, "spread", "2");
        BlockPos e = h.absolutePos(OUTSIDE);
        Arenas.setExit(store(h), r, FlagLocation.of(level, e.getX() + 0.5, e.getY(), e.getZ() + 0.5, 0, 0));
        return r;
    }

    private static ServerPlayer player(GameTestHelper h, BlockPos rel, ItemStack... own) {
        ServerPlayer p = TestPlayers.mockServerPlayer(h);
        BlockPos a = h.absolutePos(rel);
        p.setPos(a.getX() + 0.5, a.getY(), a.getZ() + 0.5);
        h.getLevel().addNewPlayer(p);
        for (int i = 0; i < own.length; i++) {
            p.getInventory().setItem(i, own[i].copy());
        }
        return p;
    }

    private static ItemStack kitItem() {
        ItemStack s = new ItemStack(Items.STONE_SWORD);
        s.getOrCreateTag().putBoolean("testKit", true);
        return s;
    }

    private static void kitHooks(java.util.function.Function<ServerPlayer, BspCore.RaidGear> gear) {
        BspCore.raidGearForTests = gear;
        BspCore.raidKitMarkForTests = s -> s.hasTag() && s.getTag().getBoolean("testKit");
    }

    private static void cleanup(GameTestHelper h, String[] ids, ServerPlayer... players) {
        ServerLevel level = h.getLevel();
        for (String id : ids) {
            Region r = store(h).get(id);
            if (r != null) {
                Arenas.stop(level, store(h), r);
                store(h).remove(id);
            }
        }
        for (ServerPlayer p : players) {
            Raids.cancel(p.getUUID());
            RaidStore.forget(level.getServer(), p.getUUID());
            level.removePlayerImmediately(p, Entity.RemovalReason.DISCARDED);
        }
        BspCore.raidGearForTests = null;
        BspCore.raidKitMarkForTests = null;
    }

    private static int count(ServerPlayer p, net.minecraft.world.item.Item item) {
        int n = 0;
        for (ItemStack s : Raids.carried(p)) {
            if (s.is(item)) {
                n += s.getCount();
            }
        }
        return n;
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void raid_mode_settings_and_sign_ups(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Region r = raidArena(h, "ar_signup"), other = raidArena(h, "ar_signup2");
        ServerPlayer a = player(h, OUTSIDE), b = player(h, OUTSIDE), c = player(h, OUTSIDE);
        try {
            h.assertTrue(Raids.isExtraction(r), "the arena is in extraction mode (D381)");
            h.assertTrue(ArenaInsurance.buyRefusal(a, r) != null, "no insurance in extraction raids (D397)");
            h.assertTrue(Raids.set(store(h), r, "min", "3").ok() && !Raids.set(store(h), r, "max", "2").ok(), "the maximum can't go below the minimum");
            h.assertTrue(Raids.set(store(h), r, "min", "1").ok() && Raids.set(store(h), r, "max", "2").ok(), "1 to 2 players");
            h.assertFalse(Raids.set(store(h), r, "auto", "maybe").ok() || Raids.set(store(h), r, "every", "30s").ok() || Raids.set(store(h), r, "spread", "70").ok(),
                    "bad values are refused");

            RegionEdits.Result up = Raids.signUp(a, r);
            h.assertTrue(up.ok() && up.message().contains("Don't leave this server"), "signing up warns about leaving the server (D386): " + up.message());
            h.assertTrue(Raids.signUp(a, r).ok() && Raids.signups(r).size() == 1, "signing up twice changes nothing");
            h.assertTrue(Raids.signUp(b, r).ok() && !Raids.signUp(c, r).ok(), "a full raid refuses more");
            h.assertFalse(Raids.signUp(a, other).ok(), "one sign-up at a time");

            Raids.loggedOut(a, System.currentTimeMillis());
            h.assertTrue(Raids.signups(r).equals(List.of(b.getGameProfile().getName())), "leaving the server takes a player off the sign-up (D386)");
            h.assertTrue(Raids.setMode(level, store(h), r, false).ok() && Raids.signups(r).isEmpty() && !Raids.isExtraction(r), "back to PvP: the sign-ups go");
            h.assertFalse(Raids.signUp(c, r).ok(), "a PvP arena takes no sign-ups");
        } finally {
            cleanup(h, new String[]{"ar_signup", "ar_signup2"}, a, b, c);
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void a_raid_locks_own_gear_and_brings_raiders_in(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Region r = raidArena(h, "ar_start");
        ServerPlayer a = player(h, OUTSIDE, new ItemStack(Items.DIAMOND_SWORD), new ItemStack(Items.DIAMOND, 5));
        ServerPlayer b = player(h, OUTSIDE, new ItemStack(Items.IRON_INGOT));
        ServerPlayer c = player(h, new BlockPos(6, 2, 6)); // inside, not signed up
        try {
            kitHooks(p -> p == a ? new BspCore.RaidGear("raider", List.of(kitItem()), "satchel", 27) : BspCore.NO_GEAR);
            Raids.signUp(a, r);
            Raids.signUp(b, r);
            RegionEdits.Result started = Raids.begin(level, store(h), r, 60);
            h.assertTrue(started.ok(), started.message());
            h.assertTrue(count(a, Items.STONE_SWORD) == 1 && count(a, Items.DIAMOND_SWORD) == 0 && count(a, Items.DIAMOND) == 0,
                    "a raider goes in with the kit only (D383, D406)");
            h.assertTrue(Raids.carried(b).isEmpty(), "no kit: empty-handed (D403)");
            CompoundTag locker = RaidStore.locker(level.getServer(), a.getUUID());
            h.assertTrue(locker != null && locker.getList("inv", 10).size() == 2, "the own gear is in the locker");
            RaidStore.dropCache();
            h.assertTrue(RaidStore.locker(level.getServer(), a.getUUID()) != null, "and on disk, not only in memory");
            h.assertTrue(Raids.raider(a.getUUID()).slots() == 27 && Raids.raider(b.getUUID()).slots() == Raids.BASE_SLOTS, "the pack sets the allowance; 13 without (D389, D407)");
            h.assertTrue(r.contains(a.blockPosition()) && r.contains(b.blockPosition()), "the raiders were brought in");
            Arenas.Battle battle = Arenas.battle(r);
            h.assertTrue(battle != null && battle.fighters().size() == 2 && !battle.fighters().contains(c.getUUID()), "only raiders fight");
            h.assertFalse(r.contains(c.blockPosition()), "a player inside who didn't sign up is moved out");
            h.assertTrue(Raids.signups(r).isEmpty(), "the sign-up list is used up");
            h.assertFalse(Raids.signUp(c, r).ok(), "no sign-ups while a raid runs");
        } finally {
            cleanup(h, new String[]{"ar_start"}, a, b, c);
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void stop_sends_found_loot_to_the_stash_up_to_the_allowance(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Region r = raidArena(h, "ar_stop");
        ServerPlayer a = player(h, OUTSIDE, new ItemStack(Items.GOLD_INGOT));
        ServerPlayer b = player(h, OUTSIDE);
        try {
            kitHooks(p -> p == a ? new BspCore.RaidGear("raider", List.of(kitItem()), "", 0) : BspCore.NO_GEAR);
            Raids.signUp(a, r);
            Raids.signUp(b, r);
            h.assertTrue(Raids.begin(level, store(h), r, 600).ok(), "started");
            for (int i = 1; i <= 20; i++) { // 20 stacks of found loot beside the kit sword
                a.getInventory().setItem(i, new ItemStack(Items.EMERALD));
            }
            h.assertTrue(Arenas.stop(level, store(h), r).ok() && !Arenas.running(r), "STOP ends the raid");
            List<ItemStack> stash = RaidStore.stash(level.getServer(), a.getUUID());
            h.assertTrue(stash.size() == Raids.BASE_SLOTS && stash.stream().allMatch(s -> s.is(Items.EMERALD)),
                    "13 found stacks went to the stash, the kit never (D394, D389): " + stash.size());
            h.assertTrue(count(a, Items.GOLD_INGOT) == 1 && count(a, Items.EMERALD) == 0 && count(a, Items.STONE_SWORD) == 0, "the own gear is back, nothing else");
            h.assertTrue(RaidStore.locker(level.getServer(), a.getUUID()) == null, "the locker is empty");
            h.assertTrue(RaidStore.record(level.getServer(), a.getUUID()).getLong(RaidStore.LOST) == 8, "7 over the allowance and the kit sword are lost");
            h.assertFalse(r.contains(a.blockPosition()), "and they are out at the exit spot");
        } finally {
            cleanup(h, new String[]{"ar_stop"}, a, b);
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void the_timer_leaves_raiders_missing_in_action(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Region r = raidArena(h, "ar_timer");
        ServerPlayer a = player(h, OUTSIDE, new ItemStack(Items.GOLD_INGOT)), b = player(h, OUTSIDE);
        try {
            Raids.signUp(a, r);
            Raids.signUp(b, r);
            h.assertTrue(Raids.begin(level, store(h), r, 2).ok(), "started");
            a.getInventory().setItem(0, new ItemStack(Items.DIAMOND, 3));
            Arenas.tick(level.getServer(), level.getServer().getTickCount() + 100);
            h.assertFalse(Arenas.running(r), "the timer ended the raid");
            h.assertTrue(count(a, Items.DIAMOND) == 0 && count(a, Items.GOLD_INGOT) == 1, "missing in action: everything carried is lost, the own gear is back (D411)");
            h.assertTrue(RaidStore.stash(level.getServer(), a.getUUID()).isEmpty(), "nothing reaches the stash");
            h.assertTrue(Raids.raider(a.getUUID()) == null, "the raid is over for them");
        } finally {
            cleanup(h, new String[]{"ar_timer"}, a, b);
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void a_death_gives_own_gear_back_and_an_empty_raid_ends(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Region r = raidArena(h, "ar_death");
        ServerPlayer a = player(h, OUTSIDE, new ItemStack(Items.GOLD_INGOT)), b = player(h, OUTSIDE);
        try {
            Raids.signUp(a, r);
            Raids.signUp(b, r);
            h.assertTrue(Raids.begin(level, store(h), r, 600).ok(), "started");
            a.getInventory().setItem(0, new ItemStack(Items.DIAMOND, 3));
            h.assertTrue(Arenas.onDeath(a, b) != null, "a death in the raid comes back at the exit spot");
            a.getInventory().setItem(0, ItemStack.EMPTY); // the drops fell
            h.assertTrue(Raids.afterRespawn(a) && count(a, Items.GOLD_INGOT) == 1 && count(a, Items.DIAMOND) == 0, "at respawn the own gear is back (D392)");
            h.assertTrue(Arenas.running(r), "one raider is still in");
            Arenas.onDeath(b, null);
            Arenas.tick(level.getServer(), level.getServer().getTickCount() + 1);
            h.assertFalse(Arenas.running(r), "nobody left inside: the raid is over");
            h.assertTrue(Raids.afterRespawn(b), "the second one gets their gear back too");
        } finally {
            cleanup(h, new String[]{"ar_death"}, a, b);
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void a_raider_who_logs_out_comes_back_in_time_or_loses_it(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Region r = raidArena(h, "ar_logout");
        ServerPlayer a = player(h, OUTSIDE, new ItemStack(Items.GOLD_INGOT)), b = player(h, OUTSIDE, new ItemStack(Items.IRON_INGOT)),
                c = player(h, OUTSIDE, new ItemStack(Items.COPPER_INGOT));
        try {
            for (ServerPlayer p : List.of(a, b, c)) {
                Raids.signUp(p, r);
            }
            h.assertTrue(Raids.begin(level, store(h), r, 600).ok(), "started");
            for (ServerPlayer p : List.of(a, b, c)) {
                p.getInventory().setItem(0, new ItemStack(Items.EMERALD, 4));
            }
            long now = System.currentTimeMillis();
            Raids.loggedOut(a, now);
            h.assertTrue(count(a, Items.GOLD_INGOT) == 1 && count(a, Items.EMERALD) == 0, "logging out puts the own gear back on before the save (D393)");
            h.assertTrue(RaidStore.locker(level.getServer(), a.getUUID()) == null && Raids.raider(a.getUUID()).away(), "held, away");
            Raids.afterLogin(a, now + 300_000); // five minutes later: still in time (D466: ten minutes)
            h.assertTrue(count(a, Items.EMERALD) == 0 && Raids.raider(a.getUUID()).away(), "the raid inventory waits until BSP-Core's login removal has run");
            Raids.tick(level.getServer(), level.getServer().getTickCount() + 2);
            h.assertTrue(count(a, Items.EMERALD) == 4 && count(a, Items.GOLD_INGOT) == 0 && !Raids.raider(a.getUUID()).away(), "back in time: back in with the raid inventory");
            h.assertTrue(RaidStore.locker(level.getServer(), a.getUUID()) != null && r.contains(a.blockPosition()), "own gear in the locker again, inside the arena");

            Raids.loggedOut(b, now);
            Raids.afterLogin(b, now + (Raids.RETURN_SECONDS + 5) * 1000L);
            h.assertTrue(count(b, Items.IRON_INGOT) == 1 && count(b, Items.EMERALD) == 0 && Raids.raider(b.getUUID()) == null, "late: the raid inventory is lost");
            h.assertTrue(RaidStore.stash(level.getServer(), b.getUUID()).isEmpty(), "nothing stashed");

            Raids.loggedOut(c, now);
            h.assertTrue(Arenas.markCrashed(c.getGameProfile().getName()).ok(), "CRASHED takes a raider");
            Raids.afterLogin(c, now + (Raids.RETURN_SECONDS + 5) * 1000L);
            h.assertTrue(count(c, Items.COPPER_INGOT) == 1 && RaidStore.stash(level.getServer(), c.getUUID()).size() == 1, "crashed and late: the found loot is in the stash");
        } finally {
            cleanup(h, new String[]{"ar_logout"}, a, b, c);
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void a_locker_left_by_a_crash_gives_own_gear_back(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        ServerPlayer p = player(h, OUTSIDE, new ItemStack(Items.DIRT, 7));
        try {
            ServerPlayer donor = player(h, OUTSIDE, new ItemStack(Items.NETHERITE_INGOT));
            CompoundTag locker = new CompoundTag();
            locker.put("inv", donor.getInventory().save(new ListTag()));
            level.removePlayerImmediately(donor, Entity.RemovalReason.DISCARDED);
            RaidStore.setLocker(level.getServer(), p.getUUID(), locker);
            Raids.afterLogin(p, System.currentTimeMillis());
            h.assertTrue(count(p, Items.NETHERITE_INGOT) == 1 && count(p, Items.DIRT) == 0, "the own gear replaces what came back, never both");
            h.assertTrue(RaidStore.locker(level.getServer(), p.getUUID()) == null, "the locker is cleared");
            RaidStore.setLocker(level.getServer(), p.getUUID(), locker); // died, logged out on the death screen, server restarted
            p.getInventory().setItem(0, new ItemStack(Items.DIRT, 3));
            h.assertTrue(Raids.afterRespawn(p) && count(p, Items.NETHERITE_INGOT) == 1 && count(p, Items.DIRT) == 0, "a respawn gives a left-over locker back too");
        } finally {
            cleanup(h, new String[0], p);
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void raiders_cant_use_ender_chests_and_thrown_loot_vanishes(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Region r = raidArena(h, "ar_leaks");
        ServerPlayer a = player(h, OUTSIDE), b = player(h, OUTSIDE), outsider = player(h, OUTSIDE);
        try {
            Raids.signUp(a, r);
            Raids.signUp(b, r);
            h.assertTrue(Raids.begin(level, store(h), r, 600).ok(), "started");
            h.assertTrue(Raids.refusesUse(a, Blocks.ENDER_CHEST.defaultBlockState()) && !Raids.refusesUse(a, Blocks.CHEST.defaultBlockState()),
                    "ender chests are shut to raiders");
            h.assertFalse(Raids.refusesUse(outsider, Blocks.ENDER_CHEST.defaultBlockState()), "but not to others");
            BlockPos in = h.absolutePos(new BlockPos(6, 3, 6)), out = h.absolutePos(new BlockPos(18, 3, 6));
            ItemEntity thrown = new ItemEntity(level, out.getX() + 0.5, out.getY(), out.getZ() + 0.5, new ItemStack(Items.DIAMOND));
            thrown.addTag(Raids.RAID_ITEM_TAG);
            ItemEntity dropped = new ItemEntity(level, out.getX() + 0.5, out.getY(), out.getZ() + 1.5, new ItemStack(Items.DIAMOND));
            ItemEntity inside = new ItemEntity(level, in.getX() + 0.5, in.getY(), in.getZ() + 0.5, new ItemStack(Items.DIAMOND));
            level.addFreshEntity(thrown);
            level.addFreshEntity(dropped);
            level.addFreshEntity(inside);
            h.assertTrue(inside.getTags().contains(Raids.RAID_ITEM_TAG) && !dropped.getTags().contains(Raids.RAID_ITEM_TAG), "items appearing inside a raid are tagged");
            Raids.sweep(level);
            h.assertTrue(thrown.isRemoved() && !dropped.isRemoved() && !inside.isRemoved(), "a raid's item past the edge vanishes; others stay");
            dropped.discard();
            inside.discard();
        } finally {
            cleanup(h, new String[]{"ar_leaks"}, a, b, outsider);
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void auto_start_warns_then_brings_raiders_in(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Region r = raidArena(h, "ar_auto");
        ServerPlayer a = player(h, OUTSIDE), b = player(h, OUTSIDE);
        try {
            h.assertTrue(Raids.set(store(h), r, "every", "1m").ok() && Raids.set(store(h), r, "auto", "on").ok(), "auto start every minute");
            Raids.signUp(a, r);
            long t0 = (level.getServer().getTickCount() / 20 + 1) * 20L;
            Raids.tick(level.getServer(), t0);
            h.assertFalse(Arenas.running(r) || Raids.infoLine(level.getServer(), r).contains("starting"), "not due yet");
            Raids.tick(level.getServer(), t0 + 1200);
            h.assertFalse(Raids.infoLine(level.getServer(), r).contains("starting"), "one signed up is below the minimum of 2: no start");
            Raids.signUp(b, r);
            Raids.tick(level.getServer(), t0 + 1800);
            h.assertTrue(Raids.infoLine(level.getServer(), r).contains("starting") && !Arenas.running(r), "due with two: a 10-second warning first");
            Raids.tick(level.getServer(), t0 + 1800 + Raids.WARN_TICKS + 200);
            h.assertTrue(Arenas.running(r) && r.contains(a.blockPosition()) && r.contains(b.blockPosition()), "then the raiders are brought in");
        } finally {
            cleanup(h, new String[]{"ar_auto"}, a, b);
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void raid_data_survives_on_disk(GameTestHelper h) {
        var server = h.getLevel().getServer();
        ServerPlayer p = player(h, OUTSIDE);
        try {
            RaidStore.addToStash(server, p.getUUID(), List.of(new ItemStack(Items.DIAMOND, 2), new ItemStack(Items.EMERALD)));
            RaidStore.count(server, p.getUUID(), RaidStore.EXTRACTED, 2);
            RaidStore.dropCache();
            h.assertTrue(RaidStore.stashSize(server, p.getUUID()) == 2 && RaidStore.record(server, p.getUUID()).getLong(RaidStore.EXTRACTED) == 2, "read back from disk");
            ItemStack took = RaidStore.takeFromStash(server, p.getUUID(), 0);
            h.assertTrue(took.is(Items.DIAMOND) && took.getCount() == 2 && RaidStore.stashSize(server, p.getUUID()) == 1, "take only, one stack at a time");
            RaidStore.forget(server, p.getUUID());
            RaidStore.dropCache();
            h.assertTrue(RaidStore.stashSize(server, p.getUUID()) == 0 && RaidStore.record(server, p.getUUID()).isEmpty(), "a player reset clears it (PR16)");
        } finally {
            cleanup(h, new String[0], p);
        }
        h.succeed();
    }

    // ------------------------------------------------------------------ X2: blocks, points, keys

    @GameTest(template = EMPTY, batch = BATCH)
    public void grid_blocks_stand_whole_or_not_at_all(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        var pad = (com.mrgregles.bsp_region_guard.block.RaidBlocks.GatewayPad) com.mrgregles.bsp_region_guard.registry.ModBlocks.GATEWAY_PAD.get();
        BlockPos c = h.absolutePos(new BlockPos(2, 2, 2));
        pad.placeAll(level, c, net.minecraft.core.Direction.NORTH, pad.defaultBlockState());
        List<BlockPos> parts = pad.parts(c, net.minecraft.core.Direction.NORTH);
        h.assertTrue(parts.size() == 25 && parts.stream().allMatch(p -> level.getBlockState(p).is(pad)), "a gateway is 25 parts");
        BlockPos far = parts.get(24);
        h.assertTrue(far.equals(c.offset(4, 0, 4)) && pad.controller(level.getBlockState(far), far).equals(c), "every part knows its controller");
        level.setBlock(parts.get(7), Blocks.AIR.defaultBlockState(), 3);
        h.assertTrue(parts.stream().noneMatch(p -> level.getBlockState(p).is(pad)), "one part gone: all gone");
        var door = (com.mrgregles.bsp_region_guard.block.RaidBlocks.VaultDoor) com.mrgregles.bsp_region_guard.registry.ModBlocks.VAULT_DOOR.get();
        BlockPos d = h.absolutePos(new BlockPos(10, 2, 10));
        door.placeAll(level, d, net.minecraft.core.Direction.EAST, door.defaultBlockState());
        BlockPos middle = door.parts(d, net.minecraft.core.Direction.EAST).get(com.mrgregles.bsp_region_guard.block.RaidBlocks.VaultDoor.MIDDLE);
        h.assertTrue(middle.equals(d.relative(net.minecraft.core.Direction.SOUTH).above()), "a door facing east runs south and up from its controller");
        level.setBlock(d, Blocks.AIR.defaultBlockState(), 3);
        h.assertTrue(level.getBlockState(middle).isAir(), "and goes whole");
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void raid_points_grow_into_chests_gateways_and_doors(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        for (int x = 0; x < 24; x++) {
            for (int z = 0; z < 24; z++) {
                level.setBlock(h.absolutePos(new BlockPos(x, 1, z)), Blocks.STONE.defaultBlockState(), 3);
            }
        }
        for (int y = 2; y <= 4; y++) { // a structure's wall
            for (int z = 2; z <= 4; z++) {
                level.setBlock(h.absolutePos(new BlockPos(20, y, z)), Blocks.STONE_BRICKS.defaultBlockState(), 3);
            }
        }
        for (int x = 12; x <= 22; x++) { // a hill
            for (int z = 16; z <= 22; z++) {
                for (int y = 2; y <= 6; y++) {
                    level.setBlock(h.absolutePos(new BlockPos(x, y, z)), Blocks.STONE.defaultBlockState(), 3);
                }
            }
        }
        RegionEdits.Result made = RegionEdits.create(level, "ar_points", Cuboid.of(h.absolutePos(new BlockPos(0, 2, 0)), h.absolutePos(new BlockPos(23, 9, 23))), RegionShape.BOX, 0, true);
        h.assertTrue(made.ok(), made.message());
        Region r = store(h).get("ar_points");
        try {
            h.assertFalse(com.mrgregles.bsp_region_guard.arena.RaidPoints.add(store(h), r, "chest", 0, 0, "").ok(), "a PvP arena takes no points");
            Raids.setMode(level, store(h), r, true);
            BlockPos o = h.absolutePos(BlockPos.ZERO);
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.RaidPoints.add(store(h), r, "chest", o.getX() + 3, o.getZ() + 3, "").ok(), "a chest");
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.RaidPoints.add(store(h), r, "gateway", o.getX() + 6, o.getZ() + 12, "").ok(), "a gateway");
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.RaidPoints.add(store(h), r, "door", o.getX() + 18, o.getZ() + 3, "structure").ok(), "a door in a structure");
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.RaidPoints.add(store(h), r, "door", o.getX() + 10, o.getZ() + 19, "hill").ok(), "a door dug into a slope");
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.RaidPoints.add(store(h), r, "door", o.getX() + 3, o.getZ() + 20, "cave").ok(), "a door in a cave");
            h.assertFalse(com.mrgregles.bsp_region_guard.arena.RaidPoints.add(store(h), r, "door", o.getX() + 3, o.getZ() + 20, "roof").ok()
                    || com.mrgregles.bsp_region_guard.arena.RaidPoints.add(store(h), r, "chest", o.getX() + 40, o.getZ() + 3, "").ok(), "bad places and spots outside are refused");
            var box = new net.minecraft.world.level.levelgen.structure.BoundingBox(o.getX() + 16, o.getY() + 2, o.getZ(), o.getX() + 22, o.getY() + 7, o.getZ() + 6);
            var placed = com.mrgregles.bsp_region_guard.arena.RaidPoints.place(level, r, List.of(box));
            h.assertTrue(placed.size() == 5, "every point is placed or marked");
            h.assertTrue(placed.get(0).fits() && level.getBlockState(placed.get(0).pos()).is(com.mrgregles.bsp_region_guard.registry.ModBlocks.EXTRACTION_CHEST.get())
                    && placed.get(0).pos().getY() == o.getY() + 2, "the chest stands on the ground");
            var pad = com.mrgregles.bsp_region_guard.registry.ModBlocks.GATEWAY_PAD.get();
            h.assertTrue(placed.get(1).fits() && level.getBlockState(placed.get(1).pos().offset(2, 0, 2)).is(pad) && level.getBlockState(placed.get(1).pos().offset(-2, 0, -2)).is(pad),
                    "the 5x5 pad is laid round its point");
            var door = com.mrgregles.bsp_region_guard.registry.ModBlocks.VAULT_DOOR.get();
            var s = placed.get(2);
            h.assertTrue(s.fits() && s.pos().getX() == o.getX() + 20 && s.pos().getZ() == o.getZ() + 3 && level.getBlockState(s.pos()).is(door)
                    && (s.facing() == net.minecraft.core.Direction.WEST || s.facing() == net.minecraft.core.Direction.EAST), "the door is set into the structure's wall: " + s);
            var hill = placed.get(3);
            h.assertTrue(hill.fits() && level.getBlockState(hill.pos()).is(door) && level.getBlockState(hill.pos().relative(hill.facing())).isAir()
                    && level.getBlockState(hill.pos().relative(hill.facing(), 3)).isAir(), "a tunnel was dug with the door at its end: " + hill);
            h.assertFalse(placed.get(4).fits(), "no cave: the cave door is marked, not buried: " + placed.get(4).why());
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.RaidPoints.placed(r).size() == 5, "what grew is kept for the raid (X3)");
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.RaidPoints.delete(store(h), r, 5).ok() && com.mrgregles.bsp_region_guard.arena.RaidPoints.list(r).size() == 4, "DEL");
        } finally {
            store(h).remove("ar_points");
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void raid_keys_go_in_loot_and_never_reach_the_stash(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Region r = raidArena(h, "ar_keys");
        ServerPlayer a = player(h, OUTSIDE), b = player(h, OUTSIDE);
        try {
            BlockPos chest = h.absolutePos(new BlockPos(5, 2, 5));
            level.setBlock(chest, Blocks.CHEST.defaultBlockState(), 3);
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.RaidPoints.addKey(level, r, chest, level.getRandom()), "a key goes in the chest");
            var c = (net.minecraft.world.Container) level.getBlockEntity(chest);
            ItemStack key = ItemStack.EMPTY;
            for (int i = 0; i < c.getContainerSize(); i++) {
                if (com.mrgregles.bsp_region_guard.item.RaidKeyItem.isKey(c.getItem(i))) {
                    key = c.getItem(i);
                }
            }
            h.assertTrue(com.mrgregles.bsp_region_guard.item.RaidKeyItem.opens(key, level.dimension().location().toString(), r.id()), "it opens this arena's doors");
            Raids.signUp(a, r);
            Raids.signUp(b, r);
            h.assertTrue(Raids.begin(level, store(h), r, 600).ok(), "started");
            a.getInventory().setItem(0, key.copy());
            a.getInventory().setItem(1, new ItemStack(Items.EMERALD));
            Arenas.stop(level, store(h), r);
            List<ItemStack> stash = RaidStore.stash(level.getServer(), a.getUUID());
            h.assertTrue(stash.size() == 1 && stash.get(0).is(Items.EMERALD), "the key never reaches the stash (D410)");
            h.assertTrue(Raids.carried(a).stream().noneMatch(com.mrgregles.bsp_region_guard.item.RaidKeyItem::isKey), "and is gone");
        } finally {
            cleanup(h, new String[]{"ar_keys"}, a, b);
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void a_raid_gate_signs_players_up(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Region r = raidArena(h, "ar_gate");
        ServerPlayer a = player(h, OUTSIDE);
        try {
            var gate = (com.mrgregles.bsp_region_guard.block.RaidBlocks.RaidGate) com.mrgregles.bsp_region_guard.registry.ModBlocks.RAID_GATE.get();
            BlockPos at = h.absolutePos(new BlockPos(18, 2, 2));
            gate.placeAll(level, at, net.minecraft.core.Direction.NORTH, gate.defaultBlockState());
            var be = (com.mrgregles.bsp_region_guard.block.RaidBlocks.Gate) level.getBlockEntity(at);
            standAt(a, at.south(2));
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.RaidGates.gateAction(a, at, "signup") == null && Raids.signups(r).isEmpty(),
                    "an unlinked gate signs nobody up");
            be.setArena(r.id());
            var res = com.mrgregles.bsp_region_guard.arena.RaidGates.gateAction(a, at, "signup");
            h.assertTrue(res != null && res.ok() && Raids.signups(r).equals(List.of(a.getGameProfile().getName())), "SIGN UP on the gate's screen signs up (18A)");
            standAt(a, at.south(12));
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.RaidGates.gateAction(a, at, "cancel") == null && Raids.signups(r).size() == 1,
                    "too far from the gate: nothing happens");
            standAt(a, at.south(2));
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.RaidGates.gateAction(a, at, "cancel").ok() && Raids.signups(r).isEmpty(), "CANCEL takes them off");
            level.setBlock(at, Blocks.AIR.defaultBlockState(), 3);
        } finally {
            cleanup(h, new String[]{"ar_gate"}, a);
        }
        h.succeed();
    }

    // ------------------------------------------------------------------ X3: getting loot and players out

    /** A raid arena with a chest, a gateway and a door in a wall, grown; open-after 0 unless set. */
    private static List<com.mrgregles.bsp_region_guard.arena.RaidPoints.Placed> pointsArena(GameTestHelper h, Region r) {
        ServerLevel level = h.getLevel();
        for (int y = 2; y <= 4; y++) {
            for (int z = 4; z <= 6; z++) {
                level.setBlock(h.absolutePos(new BlockPos(12, y, z)), Blocks.STONE_BRICKS.defaultBlockState(), 3);
            }
        }
        BlockPos o = h.absolutePos(BlockPos.ZERO);
        com.mrgregles.bsp_region_guard.arena.RaidPoints.add(store(h), r, "chest", o.getX() + 5, o.getZ() + 5, "");
        com.mrgregles.bsp_region_guard.arena.RaidPoints.add(store(h), r, "gateway", o.getX() + 7, o.getZ() + 10, "");
        com.mrgregles.bsp_region_guard.arena.RaidPoints.add(store(h), r, "door", o.getX() + 11, o.getZ() + 5, "structure");
        var box = new net.minecraft.world.level.levelgen.structure.BoundingBox(o.getX() + 9, o.getY() + 2, o.getZ() + 3, o.getX() + 13, o.getY() + 6, o.getZ() + 7);
        Raids.set(store(h), r, "open-after", "0");
        return com.mrgregles.bsp_region_guard.arena.RaidPoints.place(level, r, List.of(box));
    }

    private static void standAt(ServerPlayer p, BlockPos pos) {
        p.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
    }

    private static int phase(ServerLevel level, BlockPos pos) {
        return level.getBlockState(pos).getValue(com.mrgregles.bsp_region_guard.block.RaidBlocks.PHASE);
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void chests_and_gateways_open_on_time(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Region r = raidArena(h, "ar_open");
        var placed = pointsArena(h, r);
        ServerPlayer a = player(h, OUTSIDE), b = player(h, OUTSIDE);
        var server = level.getServer();
        try {
            h.assertTrue(placed.get(0).fits() && placed.get(1).fits() && placed.get(2).fits(), "the points grew: " + placed);
            Raids.set(store(h), r, "open-after", "1m");
            Raids.signUp(a, r);
            Raids.signUp(b, r);
            long start = server.getTickCount();
            h.assertTrue(Raids.begin(level, store(h), r, 600).ok(), "started");
            var openings = com.mrgregles.bsp_region_guard.arena.Extraction.openings(r);
            h.assertTrue(openings.size() == 2 && openings.stream().noneMatch(com.mrgregles.bsp_region_guard.arena.Extraction.Opening::isOpen), "a chest and a gateway, closed at first");
            h.assertTrue(phase(level, placed.get(0).pos()) == 0, "the chest is dark");
            Raids.tick(server, start + 1100);
            h.assertTrue(phase(level, placed.get(0).pos()) == 0, "not yet");
            Raids.tick(server, start + 1220);
            h.assertTrue(phase(level, placed.get(0).pos()) == 1 && phase(level, placed.get(1).pos()) == 1, "both open after a minute, all at once (D388)");
            Arenas.stop(level, store(h), r);
            h.assertTrue(phase(level, placed.get(0).pos()) == 0, "closed again when the raid ends");
            Raids.set(store(h), r, "open-mode", "random");
            Raids.signUp(a, r);
            Raids.signUp(b, r);
            long start2 = server.getTickCount();
            h.assertTrue(Raids.begin(level, store(h), r, 600).ok(), "started again");
            var times = com.mrgregles.bsp_region_guard.arena.Extraction.openings(r).stream().map(com.mrgregles.bsp_region_guard.arena.Extraction.Opening::openAt).toList();
            h.assertTrue(times.contains(start2 + 1200) && times.stream().allMatch(t -> t >= start2 + 1200 && t <= start2 + (600 - 60) * 20L),
                    "random: the first at a minute, the rest before the last minute: " + times);
        } finally {
            cleanup(h, new String[]{"ar_open"}, a, b);
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void extracting_takes_ten_seconds_near_the_chest(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Region r = raidArena(h, "ar_chest");
        var placed = pointsArena(h, r);
        ServerPlayer a = player(h, OUTSIDE), b = player(h, OUTSIDE);
        var server = level.getServer();
        try {
            kitHooks(p -> BspCore.NO_GEAR);
            Raids.signUp(a, r);
            Raids.signUp(b, r);
            h.assertTrue(Raids.begin(level, store(h), r, 600).ok(), "started");
            long now = server.getTickCount();
            Raids.tick(server, now);
            BlockPos chest = placed.get(0).pos();
            h.assertTrue(phase(level, chest) == 1, "open at the start (open-after 0)");
            standAt(a, chest.east());
            standAt(b, chest.west());
            boolean went = com.mrgregles.bsp_region_guard.arena.Extraction.deposit(a, chest,
                    new java.util.ArrayList<>(List.of(new ItemStack(Items.EMERALD, 5), new ItemStack(Items.DIAMOND), new ItemStack(Items.GOLD_INGOT, 2), kitItem())));
            h.assertTrue(went && count(a, Items.STONE_SWORD) == 1 && count(a, Items.EMERALD) == 0, "three stacks go in; the kit item comes back (D385)");
            h.assertTrue(phase(level, chest) == 2, "the beam turns gold (D390)");
            h.assertFalse(com.mrgregles.bsp_region_guard.arena.Extraction.deposit(b, chest, new java.util.ArrayList<>(List.of(new ItemStack(Items.IRON_INGOT)))),
                    "one raider per chest");
            h.assertTrue(count(b, Items.IRON_INGOT) == 1, "and b keeps theirs");
            Raids.tick(server, now + 100);
            h.assertTrue(RaidStore.stashSize(server, a.getUUID()) == 0, "not yet after 5 seconds");
            Raids.tick(server, now + 205);
            h.assertTrue(RaidStore.stashSize(server, a.getUUID()) == 3 && Raids.raider(a.getUUID()).room() == 10 && phase(level, chest) == 1,
                    "after 10 seconds: in the stash, 10 of 13 left, the beam turquoise again");

            com.mrgregles.bsp_region_guard.arena.Extraction.deposit(b, chest, new java.util.ArrayList<>(List.of(new ItemStack(Items.IRON_INGOT))));
            standAt(b, chest.west(8));
            Raids.tick(server, now + 210);
            h.assertTrue(count(b, Items.IRON_INGOT) == 2 && RaidStore.stashSize(server, b.getUUID()) == 0, "moving away gives the stacks back (the refused one and this one)");

            standAt(b, chest.west());
            com.mrgregles.bsp_region_guard.arena.Extraction.deposit(b, chest, new java.util.ArrayList<>(List.of(new ItemStack(Items.IRON_INGOT))));
            int before = com.mrgregles.bsp_region_guard.arena.Extraction.spilled(level, chest).size();
            Arenas.onDeath(b, a);
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.Extraction.spilled(level, chest).size() == before + 1 && RaidStore.stashSize(server, b.getUUID()) == 0,
                    "dying spills them at the chest");
            com.mrgregles.bsp_region_guard.arena.Extraction.spilled(level, chest).forEach(Entity::discard);
            Raids.afterRespawn(b);
        } finally {
            cleanup(h, new String[]{"ar_chest"}, a, b);
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void a_gateway_takes_a_raider_out_after_ten_seconds(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Region r = raidArena(h, "ar_pad");
        var placed = pointsArena(h, r);
        ServerPlayer a = player(h, OUTSIDE, new ItemStack(Items.GOLD_INGOT)), b = player(h, OUTSIDE);
        var server = level.getServer();
        try {
            Raids.signUp(a, r);
            Raids.signUp(b, r);
            h.assertTrue(Raids.begin(level, store(h), r, 600).ok(), "started");
            long now = server.getTickCount();
            BlockPos pad = placed.get(1).pos();
            standAt(a, pad.offset(1, 0, 1));
            standAt(b, pad.offset(-6, 0, 0));
            a.getInventory().setItem(0, new ItemStack(Items.DIAMOND, 4));
            Raids.tick(server, now);
            h.assertTrue(phase(level, pad) == 2, "standing on the open pad starts leaving; the beam turns gold");
            Raids.tick(server, now + 205);
            h.assertTrue(Raids.raider(a.getUUID()) == null || Raids.raider(a.getUUID()).done(), "after 10 seconds a is out");
            h.assertTrue(count(a, Items.GOLD_INGOT) == 1 && count(a, Items.DIAMOND) == 0 && RaidStore.stashSize(server, a.getUUID()) == 1, "with the diamonds stashed and own gear back");
            h.assertFalse(r.contains(a.blockPosition()), "outside");
            standAt(b, pad);
            Raids.tick(server, now + 210);
            standAt(b, pad.offset(-6, 0, 0));
            Raids.tick(server, now + 420);
            h.assertTrue(Raids.raider(b.getUUID()) != null && !Raids.raider(b.getUUID()).done(), "stepping off cancels");
        } finally {
            cleanup(h, new String[]{"ar_pad"}, a, b);
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void a_raid_key_opens_a_secret_door(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Region r = raidArena(h, "ar_door");
        var placed = pointsArena(h, r);
        ServerPlayer a = player(h, OUTSIDE), b = player(h, OUTSIDE);
        var server = level.getServer();
        try {
            Raids.signUp(a, r);
            Raids.signUp(b, r);
            h.assertTrue(Raids.begin(level, store(h), r, 600).ok(), "started");
            var door = placed.get(2);
            var block = (com.mrgregles.bsp_region_guard.block.RaidBlocks.VaultDoor) com.mrgregles.bsp_region_guard.registry.ModBlocks.VAULT_DOOR.get();
            BlockPos controller = block.controller(level.getBlockState(door.pos()), door.pos());
            com.mrgregles.bsp_region_guard.arena.Extraction.useDoor(b, level, controller);
            h.assertTrue(!Raids.raider(b.getUUID()).done(), "no key: shut");
            b.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, com.mrgregles.bsp_region_guard.item.RaidKeyItem.forArena("minecraft:overworld", "elsewhere", "Elsewhere"));
            com.mrgregles.bsp_region_guard.arena.Extraction.useDoor(b, level, controller);
            h.assertTrue(!Raids.raider(b.getUUID()).done(), "another arena's key: shut");
            a.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, com.mrgregles.bsp_region_guard.item.RaidKeyItem.forArena(level.dimension().location().toString(), r.id(), r.name()));
            a.getInventory().setItem(3, new ItemStack(Items.EMERALD, 2));
            com.mrgregles.bsp_region_guard.arena.Extraction.useDoor(a, level, controller);
            h.assertTrue(level.getBlockState(door.pos()).getValue(com.mrgregles.bsp_region_guard.block.RaidBlocks.VaultDoor.OPEN), "the door opens");
            h.assertTrue(RaidStore.stashSize(server, a.getUUID()) == 1 && Raids.carried(a).stream().noneMatch(com.mrgregles.bsp_region_guard.item.RaidKeyItem::isKey)
                    && !r.contains(a.blockPosition()), "a is out at once with the loot stashed; the key is used up (D410)");
            Raids.tick(server, server.getTickCount() + 61);
            h.assertFalse(level.getBlockState(door.pos()).getValue(com.mrgregles.bsp_region_guard.block.RaidBlocks.VaultDoor.OPEN), "and swings shut");
        } finally {
            cleanup(h, new String[]{"ar_door"}, a, b);
        }
        h.succeed();
    }

    // ------------------------------------------------------------------ X4: the screens' server rules

    @GameTest(template = EMPTY, batch = BATCH)
    public void the_chest_screen_extracts_on_the_button(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Region r = raidArena(h, "ar_chest_screen");
        var placed = pointsArena(h, r);
        ServerPlayer a = player(h, OUTSIDE), b = player(h, OUTSIDE);
        var server = level.getServer();
        try {
            kitHooks(p -> BspCore.NO_GEAR);
            Raids.signUp(a, r);
            Raids.signUp(b, r);
            h.assertTrue(Raids.begin(level, store(h), r, 600).ok(), "started");
            long now = server.getTickCount();
            Raids.tick(server, now);
            BlockPos chest = placed.get(0).pos();
            standAt(a, chest.east());
            standAt(b, chest.west());
            com.mrgregles.bsp_region_guard.arena.Extraction.openChest(a, level, chest);
            h.assertTrue(a.containerMenu instanceof com.mrgregles.bsp_region_guard.menu.ExtractionMenu, "a right-click opens the 11A screen");
            var menu = (com.mrgregles.bsp_region_guard.menu.ExtractionMenu) a.containerMenu;
            h.assertTrue(menu.limit() == 9 && menu.slots() == 13 && menu.used() == 0 && menu.point() == 1, "it knows the limit and the allowance");
            h.assertFalse(menu.getSlot(0).mayPlace(kitItem()), "kit items can't go in (D385)");
            h.assertFalse(menu.getSlot(0).mayPlace(com.mrgregles.bsp_region_guard.item.RaidKeyItem.forArena("minecraft:overworld", r.id(), r.name())), "nor keys");
            h.assertTrue(menu.getSlot(0).mayPlace(new ItemStack(Items.EMERALD)), "found loot can");
            menu.box().setItem(0, new ItemStack(Items.EMERALD, 4));
            menu.box().setItem(1, new ItemStack(Items.DIAMOND));
            h.assertTrue(menu.clickMenuButton(a, com.mrgregles.bsp_region_guard.menu.ExtractionMenu.EXTRACT), "EXTRACT is taken");
            h.assertTrue(menu.filled() == 0 && phase(level, chest) == 2 && count(a, Items.EMERALD) == 0, "the stacks are in the countdown; the beam is gold");
            h.assertFalse(a.containerMenu instanceof com.mrgregles.bsp_region_guard.menu.ExtractionMenu, "and the screen closed");
            Raids.tick(server, now + 205);
            h.assertTrue(RaidStore.stashSize(server, a.getUUID()) == 2, "after 10 seconds both are in the stash");
            // closing without EXTRACT gives the stacks back (D445)
            var other = new com.mrgregles.bsp_region_guard.menu.ExtractionMenu(2, b.getInventory(), chest, 9, 0, 13, 1);
            other.box().setItem(0, new ItemStack(Items.IRON_INGOT, 3));
            other.removed(b);
            h.assertTrue(count(b, Items.IRON_INGOT) == 3 && phase(level, chest) == 1 && RaidStore.stashSize(server, b.getUUID()) == 0,
                    "closing without EXTRACT gives the stacks back and starts nothing");
            // the limit: one stack left to go
            var small = new com.mrgregles.bsp_region_guard.menu.ExtractionMenu(3, b.getInventory(), chest, 1, 12, 13, 1);
            small.box().setItem(0, new ItemStack(Items.GOLD_INGOT));
            h.assertFalse(small.getSlot(1).mayPlace(new ItemStack(Items.DIAMOND)), "no more than the limit goes in");
            small.removed(b);
        } finally {
            cleanup(h, new String[]{"ar_chest_screen"}, a, b);
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void the_gate_screen_shows_the_raid_and_the_gear(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Region r = raidArena(h, "ar_gate_screen");
        ServerPlayer a = player(h, OUTSIDE), b = player(h, OUTSIDE);
        var server = level.getServer();
        BlockPos gate = h.absolutePos(new BlockPos(20, 2, 2));
        try {
            kitHooks(p -> p == a ? new BspCore.RaidGear("Raider", List.of(kitItem(), new ItemStack(Items.BREAD, 8)), "Satchel", 27) : BspCore.NO_GEAR);
            RaidStore.addToStash(server, a.getUUID(), List.of(new ItemStack(Items.DIAMOND), new ItemStack(Items.EMERALD)));
            var m = com.mrgregles.bsp_region_guard.arena.RaidGates.gatePacket(a, gate, r, true, "", true);
            h.assertTrue(m.state().equals("open") && m.signed() == 0 && !m.signedUp() && m.startsIn() == -1 && m.max() == 16, "sign-up open, nobody yet: " + m);
            h.assertTrue(m.kit().equals("Raider") && m.kitItems().size() == 2 && m.pack().equals("Satchel") && m.packSlots() == 27 && m.baseSlots() == 13,
                    "the waiting kit and pack (18A, D417)");
            h.assertTrue(m.stash() == 2, "the stash's size");
            var mb = com.mrgregles.bsp_region_guard.arena.RaidGates.gatePacket(b, gate, r, true, "", true);
            h.assertTrue(mb.kit().isEmpty() && mb.packSlots() == 0, "no kit, no pack: empty-handed with 13");
            Raids.signUp(a, r);
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.RaidGates.gatePacket(a, gate, r, false, "", true).signedUp(), "signed up");
            Region other = raidArena(h, "ar_gate_other");
            Raids.signUp(b, other);
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.RaidGates.gatePacket(b, gate, r, false, "", true).elsewhere().equals(other.id()),
                    "signed up for another arena: the screen says which");
            Raids.cancel(b.getUUID());
            Raids.signUp(b, r);
            Raids.set(store(h), r, "auto", "on");
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.RaidGates.gatePacket(a, gate, r, false, "", true).startsIn() > 0, "auto start shows its time");
            h.assertTrue(Arenas.start(level, store(h), r, 600).ok(), "START");
            var starting = com.mrgregles.bsp_region_guard.arena.RaidGates.gatePacket(a, gate, r, false, "", true);
            h.assertTrue(starting.state().equals("starting") && starting.startsIn() >= 9 && starting.startsIn() <= 10, "the 10-second warning: " + starting.startsIn());
            h.assertTrue(Raids.begin(level, store(h), r, 600).ok(), "brought in");
            var running = com.mrgregles.bsp_region_guard.arena.RaidGates.gatePacket(b, gate, r, false, "", true);
            h.assertTrue(running.state().equals("running") && running.secondsLeft() > 590, "a raid on, with its time left");
        } finally {
            Raids.set(store(h), r, "auto", "off");
            cleanup(h, new String[]{"ar_gate_screen", "ar_gate_other"}, a, b);
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void the_stash_screen_pages_searches_and_takes(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        ServerPlayer a = player(h, new BlockPos(2, 2, 20));
        var server = level.getServer();
        BlockPos at = h.absolutePos(new BlockPos(4, 2, 20));
        try {
            var stash = (com.mrgregles.bsp_region_guard.block.RaidBlocks.Stash) com.mrgregles.bsp_region_guard.registry.ModBlocks.STASH.get();
            stash.placeAll(level, at, net.minecraft.core.Direction.NORTH, stash.defaultBlockState());
            List<ItemStack> loot = new java.util.ArrayList<>();
            for (int i = 0; i < 58; i++) {
                loot.add(new ItemStack(Items.IRON_SWORD)); // one a slot, so 36 fill the inventory
            }
            loot.add(new ItemStack(Items.DIAMOND, 2));
            loot.add(new ItemStack(Items.EMERALD, 5));
            RaidStore.addToStash(server, a.getUUID(), loot);
            RaidStore.count(server, a.getUUID(), RaidStore.RAIDS, 3);
            var page = com.mrgregles.bsp_region_guard.arena.RaidStash.page(server, a.getUUID(), at, "", "newest", 0, true, "", true);
            h.assertTrue(page.entries().size() == 54 && page.pages() == 2 && page.size() == 60, "54 a page (D447)");
            h.assertTrue(page.entries().get(0).index() == 59 && page.entries().get(0).stack().is(Items.EMERALD), "newest first");
            h.assertTrue(page.raids() == 3, "the raid record (12C)");
            var second = com.mrgregles.bsp_region_guard.arena.RaidStash.page(server, a.getUUID(), at, "", "newest", 1, false, "", true);
            h.assertTrue(second.entries().size() == 6 && second.page() == 1, "the second page");
            var found = com.mrgregles.bsp_region_guard.arena.RaidStash.page(server, a.getUUID(), at, "Diam", "newest", 0, false, "", true);
            h.assertTrue(found.matching() == 1 && found.entries().get(0).index() == 58, "search by name");
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.RaidStash.matching(server, a.getUUID(), "minecraft:emer", "oldest").size() == 1, "or by id");
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.RaidStash.matching(server, a.getUUID(), "", "name").get(0).stack().is(Items.DIAMOND), "sorted by name");
            standAt(a, at.south(12));
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.RaidStash.action(a, at, "take", "", "58 minecraft:diamond 2 newest 0") == null
                    && RaidStore.stashSize(server, a.getUUID()) == 60, "too far from the Stash: nothing (D448)");
            standAt(a, at.south(2));
            var wrong = com.mrgregles.bsp_region_guard.arena.RaidStash.action(a, at, "take", "", "58 minecraft:diamond 3 newest 0");
            h.assertTrue(wrong != null && !wrong.ok() && RaidStore.stashSize(server, a.getUUID()) == 60, "a stash that changed is never taken from wrongly");
            var took = com.mrgregles.bsp_region_guard.arena.RaidStash.action(a, at, "take", "", "58 minecraft:diamond 2 newest 0");
            h.assertTrue(took.ok() && count(a, Items.DIAMOND) == 2 && RaidStore.stashSize(server, a.getUUID()) == 59, "a click takes the stack");
            for (int i = 0; i < 36; i++) {
                a.getInventory().setItem(i, new ItemStack(Items.DIRT, 64));
            }
            var full = com.mrgregles.bsp_region_guard.arena.RaidStash.take(a, 58, "minecraft:emerald", 5);
            h.assertTrue(!full.ok() && RaidStore.stashSize(server, a.getUUID()) == 59, "a full inventory takes nothing");
            a.getInventory().clearContent();
            var all = com.mrgregles.bsp_region_guard.arena.RaidStash.takeAll(a, "sword");
            h.assertTrue(all.ok() && RaidStore.stashSize(server, a.getUUID()) == 23 && RaidStore.stash(server, a.getUUID()).get(22).is(Items.EMERALD),
                    "TAKE ALL takes what the search shows, oldest first, until the inventory is full: " + RaidStore.stashSize(server, a.getUUID()));
            level.setBlock(at, Blocks.AIR.defaultBlockState(), 3);
        } finally {
            cleanup(h, new String[0], a);
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void the_compass_shows_open_chests_and_gateways_only(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Region r = raidArena(h, "ar_compass");
        var placed = pointsArena(h, r);
        ServerPlayer a = player(h, OUTSIDE), b = player(h, OUTSIDE);
        var server = level.getServer();
        try {
            kitHooks(p -> BspCore.NO_GEAR);
            h.assertFalse(com.mrgregles.bsp_region_guard.arena.RaidHud.of(server, a.getUUID()).on(), "no strip outside a raid");
            Raids.set(store(h), r, "open-after", "1m");
            Raids.signUp(a, r);
            Raids.signUp(b, r);
            h.assertTrue(Raids.begin(level, store(h), r, 600).ok(), "started");
            long now = server.getTickCount();
            var before = com.mrgregles.bsp_region_guard.arena.RaidHud.of(server, a.getUUID());
            h.assertTrue(before.on() && before.points().isEmpty() && before.slots() == 13 && before.left() == 2, "the strip, nothing open yet");
            Raids.tick(server, now + 1220);
            var open = com.mrgregles.bsp_region_guard.arena.RaidHud.of(server, a.getUUID());
            h.assertTrue(open.points().size() == 2 && open.points().stream().noneMatch(p -> p.kind().equals("door")), "a chest and a gateway, never the door (D410)");
            var chestPoint = open.points().stream().filter(p -> p.kind().equals("chest")).findFirst().orElseThrow();
            h.assertTrue(chestPoint.number() == 1 && chestPoint.x() == placed.get(0).pos().getX() && !chestPoint.busy(), "numbered as on the planner, where it stands");
            standAt(a, placed.get(0).pos().east());
            com.mrgregles.bsp_region_guard.arena.Extraction.deposit(a, placed.get(0).pos(), new java.util.ArrayList<>(List.of(new ItemStack(Items.EMERALD))));
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.RaidHud.of(server, b.getUUID()).points().stream().anyMatch(p -> p.kind().equals("chest") && p.busy()),
                    "in use: gold for everyone");
            Arenas.stop(level, store(h), r);
            h.assertFalse(com.mrgregles.bsp_region_guard.arena.RaidHud.of(server, a.getUUID()).on(), "gone when the raid ends");
        } finally {
            cleanup(h, new String[]{"ar_compass"}, a, b);
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void the_extraction_page_reads_and_sets_the_raid(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Region r = raidArena(h, "ar_page");
        ServerPlayer admin = player(h, OUTSIDE), a = player(h, OUTSIDE), b = player(h, OUTSIDE);
        var server = level.getServer();
        List<? extends String> previous = BspCore.setAdminNames(List.of(admin.getGameProfile().getName()));
        try {
            kitHooks(p -> BspCore.NO_GEAR);
            java.util.function.BiFunction<String, String, String> act = (action, arg) -> com.mrgregles.bsp_region_guard.network.RegionSync.apply(admin,
                    new com.mrgregles.bsp_region_guard.network.RegionActionPacket(action, "ar_page", arg, ""));
            act.apply(com.mrgregles.bsp_region_guard.network.RegionActionPacket.ARENA_RAID, "min 3");
            act.apply(com.mrgregles.bsp_region_guard.network.RegionActionPacket.ARENA_RAID, "open-mode random");
            h.assertTrue(Raids.min(r) == 3 && com.mrgregles.bsp_region_guard.arena.Extraction.random(r), "the page's settings go through (13C)");
            act.apply(com.mrgregles.bsp_region_guard.network.RegionActionPacket.ARENA_RAID, "min 2");
            BlockPos o = h.absolutePos(BlockPos.ZERO);
            com.mrgregles.bsp_region_guard.arena.RaidPoints.add(store(h), r, "chest", o.getX() + 5, o.getZ() + 5, "");
            com.mrgregles.bsp_region_guard.arena.RaidPoints.add(store(h), r, "door", o.getX() + 8, o.getZ() + 8, "cave");
            com.mrgregles.bsp_region_guard.arena.RaidPoints.place(level, r, List.of()); // no cave here: the door can't fit
            Raids.signUp(a, r);
            java.util.Map<String, String> data = new java.util.LinkedHashMap<>();
            for (String k : r.typeData().getAllKeys()) {
                data.put(k, "raw");
            }
            com.mrgregles.bsp_region_guard.network.RegionSync.raidDetail(server, r, data);
            h.assertTrue(data.get("arena.mode").equals("extraction") && data.get("arena.raidOpenMode").equals("random") && data.get("arena.raidMin").equals("2"),
                    "the settings: " + data);
            h.assertTrue(data.get("arena.raidPoints").startsWith("chest|1|") && data.get("arena.raidPoints").contains("door|2|") && data.get("arena.raidPoints").endsWith("|bad"),
                    "the points, the door red: " + data.get("arena.raidPoints"));
            h.assertTrue(data.get("arena.raidSignups").equals(a.getGameProfile().getName()), "who signed up");
            h.assertFalse(data.containsKey(Raids.MODE) || data.containsKey(com.mrgregles.bsp_region_guard.arena.RaidPoints.POINTS), "raw keys stay out");
            Raids.signUp(b, r);
            h.assertTrue(Raids.begin(level, store(h), r, 600).ok(), "started");
            Raids.tick(server, server.getTickCount() + 1);
            data.clear();
            com.mrgregles.bsp_region_guard.network.RegionSync.raidDetail(server, r, data);
            h.assertTrue(data.get("arena.raiders").contains(a.getGameProfile().getName() + ":in:0:13"), "the live view's raiders: " + data.get("arena.raiders"));
            Arenas.stop(level, store(h), r);
            data.clear();
            com.mrgregles.bsp_region_guard.network.RegionSync.raidDetail(server, r, data);
            h.assertTrue(data.get("arena.raiders").isEmpty() || data.get("arena.raiders").contains(":stopped:"), "stopped raiders: " + data.get("arena.raiders"));
            String moded = act.apply(com.mrgregles.bsp_region_guard.network.RegionActionPacket.ARENA_MODE, "pvp");
            h.assertFalse(Raids.isExtraction(r), "MODE switches back to PvP battles: " + moded);
            data.clear();
            com.mrgregles.bsp_region_guard.network.RegionSync.raidDetail(server, r, data);
            h.assertTrue(data.get("arena.mode").equals("pvp") && !data.containsKey("arena.raidMin"), "a PvP arena shows only its mode");
        } finally {
            BspCore.setAdminNames(List.copyOf(previous));
            cleanup(h, new String[]{"ar_page"}, admin, a, b);
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void the_planner_edits_raid_points(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Region r = raidArena(h, "ar_plan_points");
        ServerPlayer admin = player(h, OUTSIDE);
        List<? extends String> previous = BspCore.setAdminNames(List.of(admin.getGameProfile().getName()));
        try {
            BlockPos o = h.absolutePos(BlockPos.ZERO);
            var act = (java.util.function.BiConsumer<String, String[]>) (action, ab) -> com.mrgregles.bsp_region_guard.arena.ArenaPlanner.act(admin, level, r, action, ab[0], ab[1]);
            act.accept("point-add", new String[]{"chest", (o.getX() + 5) + " " + (o.getZ() + 5)});
            act.accept("point-add", new String[]{"door", (o.getX() + 9) + " " + (o.getZ() + 9)});
            act.accept("point-add", new String[]{"gateway", (o.getX() + 40) + " " + (o.getZ() + 40)});
            var points = com.mrgregles.bsp_region_guard.arena.RaidPoints.list(r);
            h.assertTrue(points.size() == 2 && points.get(1).place().equals("any"), "+ EXTRACT and + SECRET DOOR (ANY at first); a spot outside is refused (D433)");
            act.accept("point-place", new String[]{"1", "hill"});
            act.accept("point-move", new String[]{"0", (o.getX() + 6) + " " + (o.getZ() + 4)});
            points = com.mrgregles.bsp_region_guard.arena.RaidPoints.list(r);
            h.assertTrue(points.get(1).place().equals("hill") && points.get(0).x() == o.getX() + 6 && points.get(0).z() == o.getZ() + 4, "PLACE and MOVE");
            com.mrgregles.bsp_region_guard.arena.RaidPoints.place(level, r, List.of());
            var plan = com.mrgregles.bsp_region_guard.arena.ArenaPlanner.build(admin, level, r, "", true, false);
            h.assertTrue(plan.extraction() && plan.points().size() == 2, "the planner gets the points");
            h.assertTrue(plan.points().get(0).grown() && plan.points().get(0).fits() && plan.points().get(1).grown() && !plan.points().get(1).fits()
                    && !plan.points().get(1).why().isEmpty(), "the door that didn't fit is red, with why: " + plan.points());
            act.accept("point-del", new String[]{"0", ""});
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.RaidPoints.list(r).size() == 1, "DELETE");
        } finally {
            BspCore.setAdminNames(List.copyOf(previous));
            cleanup(h, new String[]{"ar_plan_points"}, admin);
        }
        h.succeed();
    }

    // ------------------------------------------------------------------ X5: the arenas api for Server Utilities' staff panel

    private static com.mrgregles.bsp_region_guard.api.ArenaService api() {
        return com.mrgregles.bsp_region_guard.api.RegionGuardApi.get().arenas();
    }

    /** Every arena event, collected once for all tests (each test reads its own arena's). */
    private static final List<com.mrgregles.bsp_region_guard.api.event.ArenaEvent> EVENTS = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
    private static boolean listening;

    private static List<com.mrgregles.bsp_region_guard.api.event.ArenaEvent> events(String arena) {
        if (!listening) {
            listening = true;
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener((com.mrgregles.bsp_region_guard.api.event.ArenaEvent e) -> EVENTS.add(e));
        }
        synchronized (EVENTS) {
            return EVENTS.stream().filter(e -> e.arenaId().equals(arena)).toList();
        }
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void the_arenas_api_reads_an_arena(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Region r = raidArena(h, "ar_api_read");
        var placed = pointsArena(h, r);
        ServerPlayer a = player(h, OUTSIDE);
        try {
            Raids.signUp(a, r);
            var info = api().get(level, "ar_api_read");
            h.assertTrue(info != null && info.mode().equals("extraction") && info.version() == r.editVersion() && info.box() != null, "the arena: " + info);
            h.assertTrue(info.raid() != null && info.raid().min() == 2 && info.raid().openAfter() == 0 && info.raid().points().size() == 3, "its raid settings and points");
            var door = info.raid().points().get(2);
            h.assertTrue(door.kind().equals("door") && door.place().equals("structure") && door.grown() && door.fits() && door.at() != null
                    && (int) door.at().x() == placed.get(2).pos().getX(), "a point as grown: " + door);
            h.assertTrue(info.live().signedUp().size() == 1 && info.live().signedUp().get(0).id().equals(a.getUUID()) && !info.live().running(), "who signed up");
            h.assertTrue(info.battle().exit() != null && info.sky() != null && info.terrain().regrowing() == -1, "battle, sky, terrain");
            h.assertTrue(api().all(level).stream().anyMatch(x -> x.id().equals("ar_api_read")), "all arenas of the world");
            h.assertTrue(api().get(level, "nope") == null, "no such arena");
            h.assertTrue(api().lootTiers().size() == 5, "the five loot tiers");
            h.assertFalse(api().guardChoices(true).isEmpty(), "bosses to pick from");
        } finally {
            cleanup(h, new String[]{"ar_api_read"}, a);
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void the_arenas_api_controls_with_a_version_check(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Region r = raidArena(h, "ar_api_edit");
        ServerPlayer a = player(h, OUTSIDE), b = player(h, OUTSIDE);
        try {
            kitHooks(p -> BspCore.NO_GEAR);
            int v = r.editVersion();
            var res = api().raidSetting(level, "ar_api_edit", v, "staff", "max", "8");
            h.assertTrue(res.ok() && Raids.max(r) == 8 && res.version() != v, "an edit goes through and gives the new version: " + res);
            var stale = api().raidSetting(level, "ar_api_edit", v, "staff", "max", "9");
            h.assertTrue(!stale.ok() && stale.stale() && Raids.max(r) == 8, "an old version is refused as stale");
            v = res.version();
            BlockPos o = h.absolutePos(BlockPos.ZERO);
            res = api().addRaidPoint(level, "ar_api_edit", v, "staff", "door", o.getX() + 6, o.getZ() + 6, "cave");
            h.assertTrue(res.ok() && apiEditPoints().get(0).place().equals("cave"), "+ SECRET DOOR with its place");
            res = api().moveRaidPoint(level, "ar_api_edit", res.version(), "staff", 1, o.getX() + 7, o.getZ() + 7);
            res = api().setRaidPointPlace(level, "ar_api_edit", res.version(), "staff", 1, "hill");
            h.assertTrue(res.ok() && apiEditPoints().get(0).place().equals("hill") && apiEditPoints().get(0).x() == o.getX() + 7, "MOVE and PLACE");
            res = api().deleteRaidPoint(level, "ar_api_edit", res.version(), "staff", 1);
            h.assertTrue(res.ok() && apiEditPoints().isEmpty(), "DELETE");
            BlockPos c = h.absolutePos(new BlockPos(7, 4, 7));
            res = api().addCamera(level, "ar_api_edit", res.version(), "staff",
                    new com.mrgregles.bsp_region_guard.api.RegionView.Location("", c.getX() + 0.5, c.getY(), c.getZ() + 0.5, 90, 30), "North");
            h.assertTrue(res.ok() && com.mrgregles.bsp_region_guard.arena.ArenaCameras.list(r).size() == 1, "ADD HERE takes a spot instead: " + res.message());
            res = api().setPodium(level, "ar_api_edit", res.version(), "staff", 1,
                    new com.mrgregles.bsp_region_guard.api.RegionView.Location("minecraft:nowhere", 0, 64, 0, 0, 0));
            h.assertFalse(res.ok(), "a spot in a world that isn't here is refused");
            res = api().sky(level, "ar_api_edit", r.editVersion(), "staff", "style neon");
            h.assertTrue(res.ok() && com.mrgregles.bsp_region_guard.arena.ArenaSky.style(r).key().equals("neon"), "the sky timer");
            h.assertTrue(api().signUp(level, "ar_api_edit", "staff", a.getUUID()).ok() && api().signUp(level, "ar_api_edit", "staff", b.getUUID()).ok(),
                    "admins sign players up (no version)");
            h.assertTrue(api().cancelSignUp(level, "staff", b.getUUID()).ok() && Raids.signups(r).size() == 1, "and take them off");
            Raids.signUp(b, r);
            h.assertTrue(api().start(level, "ar_api_edit", "staff", 300).ok() && Raids.secondsToStart(level.getServer(), r) >= 0, "START gives the raid's warning");
            h.assertTrue(api().stop(level, "ar_api_edit", "staff").ok() && Raids.secondsToStart(level.getServer(), r) < 0, "STOP cancels it");
            var mode = api().setMode(level, "ar_api_edit", r.editVersion(), "staff", false);
            h.assertTrue(mode.ok() && !Raids.isExtraction(r), "MODE back to PvP battles");
            h.assertTrue(api().setPvp(level, "ar_api_edit", mode.version(), "staff", true).ok(), "PVP ON");
            com.mrgregles.bsp_region_guard.api.RegionAdmin.Result[] out = new com.mrgregles.bsp_region_guard.api.RegionAdmin.Result[1];
            int now = r.editVersion();
            Thread t = new Thread(() -> out[0] = api().setPvp(level, "ar_api_edit", now, "staff", false));
            t.start();
            t.join();
            h.assertTrue(out[0] != null && !out[0].ok(), "a call from another thread is refused");
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        } finally {
            cleanup(h, new String[]{"ar_api_edit"}, a, b);
        }
        h.succeed();
    }

    /** The raid points of ar_api_edit (for the test above). */
    private static List<com.mrgregles.bsp_region_guard.arena.RaidPoints.Point> apiEditPoints() {
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        for (ServerLevel l : server.getAllLevels()) {
            Region r = RegionStore.get(l).get("ar_api_edit");
            if (r != null) {
                return com.mrgregles.bsp_region_guard.arena.RaidPoints.list(r);
            }
        }
        return List.of();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void the_arenas_api_stash_tools(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        ServerPlayer a = player(h, OUTSIDE);
        var server = level.getServer();
        try {
            RaidStore.count(server, a.getUUID(), RaidStore.KILLS, 4);
            var give = api().addToStash(server, "staff", a.getUUID(), List.of(new ItemStack(Items.DIAMOND, 3), new ItemStack(Items.EMERALD)));
            h.assertTrue(give.ok() && api().stash(server, a.getUUID()).size() == 2, "give back into the stash (D414)");
            h.assertTrue(api().record(server, a.getUUID()).kills() == 4, "the record");
            var wrong = api().removeFromStash(server, "staff", a.getUUID(), 0, new ItemStack(Items.DIAMOND, 2));
            h.assertTrue(!wrong.ok() && api().stash(server, a.getUUID()).size() == 2, "removing a stack that changed is refused");
            h.assertTrue(api().removeFromStash(server, "staff", a.getUUID(), 0, new ItemStack(Items.DIAMOND, 3)).ok()
                    && api().stash(server, a.getUUID()).get(0).is(Items.EMERALD), "remove one stack");
            h.assertTrue(api().clearStash(server, "staff", a.getUUID()).ok() && api().stash(server, a.getUUID()).isEmpty(), "clear it");
        } finally {
            cleanup(h, new String[0], a);
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void arena_events_tell_the_staff_panel(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Region r = raidArena(h, "ar_events");
        var placed = pointsArena(h, r);
        ServerPlayer a = player(h, OUTSIDE), b = player(h, OUTSIDE), c = player(h, OUTSIDE);
        var server = level.getServer();
        try {
            kitHooks(p -> BspCore.NO_GEAR);
            events("ar_events");
            Raids.signUp(a, r);
            Raids.signUp(b, r);
            Raids.signUp(c, r);
            Raids.cancel(c.getUUID());
            var signs = events("ar_events").stream().filter(e -> e instanceof com.mrgregles.bsp_region_guard.api.event.ArenaEvent.SignUp)
                    .map(e -> ((com.mrgregles.bsp_region_guard.api.event.ArenaEvent.SignUp) e).change().name()).toList();
            h.assertTrue(signs.equals(List.of("SIGNED_UP", "SIGNED_UP", "SIGNED_UP", "CANCELLED")), "sign-ups and a cancel: " + signs);
            h.assertTrue(Raids.begin(level, store(h), r, 600).ok(), "started");
            h.assertTrue(events("ar_events").stream().anyMatch(e -> e instanceof com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Started s && s.raid() && s.fighters().size() == 2),
                    "Started, with the raiders");
            long now = server.getTickCount();
            Raids.tick(server, now);
            standAt(a, placed.get(0).pos().east());
            com.mrgregles.bsp_region_guard.arena.Extraction.deposit(a, placed.get(0).pos(), new java.util.ArrayList<>(List.of(new ItemStack(Items.EMERALD))));
            Raids.tick(server, now + 205);
            h.assertTrue(events("ar_events").stream().anyMatch(e -> e instanceof com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Extracted x && x.stacks() == 1 && x.point() == 1),
                    "Extracted");
            Arenas.onDeath(b, a);
            h.assertTrue(events("ar_events").stream().anyMatch(e -> e instanceof com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Death d && d.player().equals(b.getUUID())
                    && a.getUUID().equals(d.killer())), "Death, with the killer");
            h.assertTrue(events("ar_events").stream().anyMatch(e -> e instanceof com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Exit x && x.player().equals(b.getUUID())
                    && x.how() == com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Exit.How.DIED), "and their Exit: DIED");
            Raids.afterRespawn(b);
            Arenas.stop(level, store(h), r);
            h.assertTrue(events("ar_events").stream().anyMatch(e -> e instanceof com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Exit x && x.player().equals(a.getUUID())
                    && x.how() == com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Exit.How.STOPPED), "STOP: Exit STOPPED");
            h.assertTrue(events("ar_events").stream().anyMatch(e -> e instanceof com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Ended x
                    && x.reason() == com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Ended.Reason.STOPPED && x.places().isEmpty()), "Ended: STOPPED");
        } finally {
            cleanup(h, new String[]{"ar_events"}, a, b, c);
        }
        h.succeed();
    }

    // ------------------------------------------------------------------ X7: the audit's fixes

    @GameTest(template = EMPTY, batch = BATCH)
    public void audit_x7_an_open_chest_screen_never_carries_loot_out(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Region r = raidArena(h, "ar_x7_screen");
        var placed = pointsArena(h, r);
        ServerPlayer a = player(h, OUTSIDE), b = player(h, OUTSIDE);
        var server = level.getServer();
        try {
            kitHooks(p -> BspCore.NO_GEAR);
            Raids.signUp(a, r);
            Raids.signUp(b, r);
            h.assertTrue(Raids.begin(level, store(h), r, 600).ok(), "started");
            Raids.tick(server, server.getTickCount());
            BlockPos chest = placed.get(0).pos();
            standAt(a, chest.east());
            com.mrgregles.bsp_region_guard.arena.Extraction.openChest(a, level, chest);
            var menu = (com.mrgregles.bsp_region_guard.menu.ExtractionMenu) a.containerMenu;
            menu.box().setItem(0, new ItemStack(Items.EMERALD, 3));
            Arenas.stop(level, store(h), r);
            h.assertFalse(a.containerMenu instanceof com.mrgregles.bsp_region_guard.menu.ExtractionMenu, "the screen closed when the raid ended");
            h.assertTrue(count(a, Items.EMERALD) == 0 && RaidStore.stash(server, a.getUUID()).stream().anyMatch(st -> st.is(Items.EMERALD)),
                    "STOP: the screen's stacks counted as carried, to the stash, not into the inventory outside");
            // the timer: everything carried is lost, the screen's stacks too
            Raids.signUp(a, r);
            Raids.signUp(b, r);
            h.assertTrue(Raids.begin(level, store(h), r, 600).ok(), "started again");
            Raids.tick(server, server.getTickCount());
            standAt(a, chest.east());
            com.mrgregles.bsp_region_guard.arena.Extraction.openChest(a, level, chest);
            ((com.mrgregles.bsp_region_guard.menu.ExtractionMenu) a.containerMenu).box().setItem(0, new ItemStack(Items.GOLD_INGOT, 2));
            Arenas.tick(server, server.getTickCount() + 600 * 20 + 40);
            h.assertTrue(count(a, Items.GOLD_INGOT) == 0 && RaidStore.stash(server, a.getUUID()).stream().noneMatch(st -> st.is(Items.GOLD_INGOT)),
                    "missing in action: the screen's stacks are lost with the rest (D411)");
        } finally {
            cleanup(h, new String[]{"ar_x7_screen"}, a, b);
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void audit_x7_stash_takes_use_the_saved_places(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        ServerPlayer a = player(h, OUTSIDE);
        var server = level.getServer();
        try {
            CompoundTag unknown = new CompoundTag();
            unknown.putString("id", "gone_mod:thing");
            unknown.putByte("Count", (byte) 1);
            RaidStore.addRawForTests(server, a.getUUID(), unknown);
            RaidStore.addToStash(server, a.getUUID(), List.of(new ItemStack(Items.DIAMOND, 2), new ItemStack(Items.EMERALD, 4)));
            var shown = com.mrgregles.bsp_region_guard.arena.RaidStash.matching(server, a.getUUID(), "", "oldest");
            h.assertTrue(shown.size() == 2 && shown.get(0).index() == 1, "an entry that can't be read is not shown, and the others keep their saved places");
            var took = com.mrgregles.bsp_region_guard.arena.RaidStash.take(a, 1, "minecraft:diamond", 2);
            h.assertTrue(took.ok() && count(a, Items.DIAMOND) == 2 && RaidStore.stashSize(server, a.getUUID()) == 2, "the clicked stack is the one taken");
            h.assertTrue(RaidStore.stashAsSaved(server, a.getUUID()).get(0).isEmpty(), "the unreadable entry is kept on disk");
            var removed = api().removeFromStash(server, "staff", a.getUUID(), 0, new ItemStack(Items.EMERALD, 4));
            h.assertTrue(removed.ok() && RaidStore.stashSize(server, a.getUUID()) == 1 && RaidStore.stashAsSaved(server, a.getUUID()).get(0).isEmpty(),
                    "the api removes the emerald, not the unreadable entry before it");
            // a heavy stack goes to the screen light, and is still taken whole
            ItemStack heavy = new ItemStack(Items.WRITABLE_BOOK);
            heavy.getOrCreateTag().putString("filler", "x".repeat(40000));
            ItemStack light = com.mrgregles.bsp_region_guard.arena.RaidStash.forScreen(heavy);
            h.assertTrue(light.is(Items.WRITABLE_BOOK) && !light.hasTag() && com.mrgregles.bsp_region_guard.arena.RaidStash.forScreen(new ItemStack(Items.DIAMOND)).is(Items.DIAMOND),
                    "heavy NBT stays on the server");
        } finally {
            cleanup(h, new String[0], a);
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void audit_x7_opens_after_zero_as_the_page_shows_it(GameTestHelper h) {
        Region r = raidArena(h, "ar_x7_zero");
        try {
            h.assertTrue(Raids.set(store(h), r, "open-after", "2m").ok() && com.mrgregles.bsp_region_guard.arena.Extraction.openAfter(r) == 120, "2m");
            for (String zero : List.of("0:00", "0s", "0m", "0")) {
                h.assertTrue(Raids.set(store(h), r, "open-after", zero).ok() && com.mrgregles.bsp_region_guard.arena.Extraction.openAfter(r) == 0, zero + " is the start");
            }
        } finally {
            cleanup(h, new String[]{"ar_x7_zero"});
        }
        h.succeed();
    }

    // ------------------------------------------------------------------ X6: BSP-Core's raid kits (RG-C18, BSP-Core 1.30.0)

    @GameTest(template = EMPTY, batch = BATCH)
    public void raid_kits_come_from_bsp_core(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Region r = raidArena(h, "ar_x6_kits");
        ServerPlayer a = player(h, OUTSIDE), b = player(h, OUTSIDE);
        var server = level.getServer();
        var hooks = BspCore.raidGearForTests;
        var marks = BspCore.raidKitMarkForTests;
        try {
            BspCore.raidGearForTests = null; // BSP-Core's own answers
            BspCore.raidKitMarkForTests = null;
            h.assertTrue(Raids.baseSlots() == BspCore.raidBaseSlots(), "the base allowance is BSP-Core's, as its shop shows it (D464)");
            int base = Raids.baseSlots();
            h.assertTrue(Raids.allowance(0) == base && Raids.allowance(27) == Math.max(base, 27) && Raids.allowance(500) == Raids.MAX_SLOTS, "packs between the base and 64");
            h.assertTrue(BspCore.waitingRaidGear(a).isEmpty(), "nothing bought: no gear, not an error");
            ItemStack marked = new ItemStack(Items.IRON_SWORD);
            CompoundTag mark = new CompoundTag();
            mark.putString("kit", "rg_test_kit");
            marked.getOrCreateTag().put(BspCore.RAID_KIT_MARK, mark);
            h.assertTrue(BspCore.isRaidKitItem(marked) && !com.mrgregles.bsp_region_guard.arena.Extraction.mayDeposit(marked),
                    "BSP-Core's KIT mark is read, and kit gear can't be extracted (D385)");
            Raids.signUp(a, r);
            Raids.signUp(b, r);
            h.assertTrue(Raids.begin(level, store(h), r, 600).ok() && Raids.raider(a.getUUID()).slots() == base, "a raid with no gear bought: empty-handed, the base allowance");
            a.getInventory().setItem(0, marked.copy());
            a.getInventory().setItem(1, new ItemStack(Items.EMERALD));
            a.getEnderChestInventory().setItem(0, marked.copy());
            BlockPos inside = h.absolutePos(new BlockPos(6, 2, 6));
            ItemEntity dropped = new ItemEntity(level, inside.getX() + 0.5, inside.getY(), inside.getZ() + 0.5, marked.copy());
            level.addFreshEntity(dropped); // a dead raider's kit gear on the ground, tagged as it appears in the raid
            h.assertTrue(dropped.getTags().contains(Raids.RAID_ITEM_TAG), "drops in a running raid are tagged");
            Arenas.stop(level, store(h), r);
            h.assertFalse(dropped.isAlive(), "the raid's leftovers vanish when it ends (audit X6)");
            h.assertTrue(count(a, Items.IRON_SWORD) == 0 && a.getEnderChestInventory().getItem(0).isEmpty(), "kit gear is removed at the exit, the ender chest too");
            h.assertTrue(RaidStore.stash(server, a.getUUID()).size() == 1 && RaidStore.stash(server, a.getUUID()).get(0).is(Items.EMERALD), "the found loot is stashed, not the kit");
        } finally {
            BspCore.raidGearForTests = hooks;
            BspCore.raidKitMarkForTests = marks;
            cleanup(h, new String[]{"ar_x6_kits"}, a, b);
        }
        h.succeed();
    }
}
