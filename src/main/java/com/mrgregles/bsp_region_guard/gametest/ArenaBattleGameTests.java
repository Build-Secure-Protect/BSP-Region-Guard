package com.mrgregles.bsp_region_guard.gametest;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.api.Cuboid;
import com.mrgregles.bsp_region_guard.arena.Arenas;
import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.compat.BspCore;
import com.mrgregles.bsp_region_guard.flag.FlagLocation;
import com.mrgregles.bsp_region_guard.flag.Flags;
import com.mrgregles.bsp_region_guard.flag.State;
import com.mrgregles.bsp_region_guard.protection.MovementTracker;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionQuery;
import com.mrgregles.bsp_region_guard.region.RegionShape;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityTeleportEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;

/** PvP arenas, step B: battles, the timer, nobody in or out, the exit spot and logins during a battle (D214 to D218, D237 to D241, D249). */
@GameTestHolder(BSPRegionGuard.MODID)
@PrefixGameTestTemplate(false)
public class ArenaBattleGameTests {
    private static final String EMPTY = "empty";
    private static final String BATCH = "arena_battle";

    private static RegionStore store(GameTestHelper h) {
        return RegionStore.get(h.getLevel());
    }

    private static Region boxArena(GameTestHelper h, String id, BlockPos a, BlockPos b) {
        RegionEdits.Result made = RegionEdits.create(h.getLevel(), id, Cuboid.of(h.absolutePos(a), h.absolutePos(b)), RegionShape.BOX, 0, true);
        if (!made.ok()) {
            throw new IllegalStateException(made.message());
        }
        return store(h).get(id);
    }

    private static void moveTo(GameTestHelper h, ServerPlayer p, BlockPos rel) {
        BlockPos a = h.absolutePos(rel);
        p.setPos(a.getX() + 0.5, a.getY(), a.getZ() + 0.5);
    }

    private static boolean standsAt(GameTestHelper h, ServerPlayer p, BlockPos rel) {
        return p.blockPosition().equals(h.absolutePos(rel));
    }

    private static void leave(ServerLevel level, ServerPlayer... players) {
        for (ServerPlayer p : players) {
            level.removePlayerImmediately(p, Entity.RemovalReason.DISCARDED);
        }
    }

    @GameTest(template = EMPTY)
    public void battle_times_read_as_typed(GameTestHelper h) {
        h.assertTrue(Integer.valueOf(600).equals(Arenas.parseLength("10m")) && Integer.valueOf(90).equals(Arenas.parseLength("90s"))
                && Integer.valueOf(3600).equals(Arenas.parseLength("1h")), "10m, 90s, 1h");
        h.assertTrue(Integer.valueOf(330).equals(Arenas.parseLength("5:30")) && Integer.valueOf(3900).equals(Arenas.parseLength("1:05:00")), "5:30 and 1:05:00");
        h.assertTrue(Integer.valueOf(600).equals(Arenas.parseLength(" 10 ")), "a plain number is minutes");
        h.assertTrue(Arenas.parseLength("0") == null && Arenas.parseLength("25h") == null && Arenas.parseLength("soon") == null && Arenas.parseLength("1:2:3:4") == null,
                "zero, over a day and words are refused");
        h.assertTrue(Arenas.clock(462).equals("7:42") && Arenas.clock(3900).equals("1:05:00") && Arenas.clock(5).equals("0:05"), "clock text");
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void a_battle_switches_the_arena_on_and_back(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = store(h);
        BlockPos c = h.absolutePos(new BlockPos(8, 1, 8));
        RegionEdits.create(level, "ab_flags", RegionShape.CIRCLE.wandBox(c, c.offset(5, 0, 0)), RegionShape.CIRCLE, 0, true);
        Region r = store.get("ab_flags");
        ServerPlayer fighter = TestPlayers.mockServerPlayer(h), outsider = TestPlayers.mockServerPlayer(h);
        moveTo(h, fighter, new BlockPos(8, 1, 8));
        moveTo(h, outsider, new BlockPos(30, 1, 30));
        level.addNewPlayer(fighter);
        level.addNewPlayer(outsider);
        try {
            r.setFlag(Flags.BLOCK_PLACE, State.ALLOW); // the admin's own value between battles
            store.touch(r);
            RegionEdits.Result started = Arenas.start(level, store, r, 1);
            h.assertTrue(started.ok() && started.message().contains("No exit spot"), started.message());
            h.assertTrue(r.flag(Flags.PVP) == State.ALLOW && r.flag(Flags.BLOCK_BREAK) == State.ALLOW && r.flag(Flags.TELEPORT_OUT) == State.DENY,
                    "a battle turns PvP and breaking on and BSP-Teleport's teleports off (D214, D216, D238)");
            h.assertTrue(RegionQuery.allows(level, c, Flags.PVP, null) && !RegionQuery.allows(level, c, Flags.TELEPORT_OUT, fighter), "and the flags answer so");
            Arenas.Battle b = Arenas.battle(r);
            h.assertTrue(b != null && b.fighters().contains(fighter.getUUID()) && !b.fighters().contains(outsider.getUUID()), "fighters are the players inside at the start (D241)");
            h.assertFalse(Arenas.start(level, store, r, 60).ok(), "one battle at a time");
            h.assertFalse(RegionEdits.type(level, store, r, "protected").ok(), "no type change during a battle");
            h.assertTrue(Arenas.pvp(store, r, false).ok() && r.flag(Flags.PVP) == State.DENY && Arenas.running(r), "PvP off by hand; the battle runs on");
            h.assertTrue(Arenas.pvp(store, r, true).ok(), "and on again");

            Arenas.tick(level.getServer(), level.getServer().getTickCount() + 40);
            h.assertFalse(Arenas.running(r), "the timer ended it");
            h.assertTrue(r.flag(Flags.PVP) == State.DENY && r.flag(Flags.BLOCK_BREAK) == State.DENY && r.flag(Flags.TELEPORT_OUT) == null,
                    "the arena's own values are back: PvP off (D217)");
            h.assertTrue(r.flag(Flags.BLOCK_PLACE) == State.ALLOW, "the admin's own placing value is kept");
            h.assertFalse(r.typeData().contains(Arenas.RUNNING) || r.typeData().contains(Arenas.BEFORE), "no battle mark left");
            h.assertTrue(Arenas.length(r) == 1, "the battle time is remembered for next time");

            h.assertTrue(Arenas.start(level, store, r, null).ok() && Arenas.battle(r).length() == 1, "START without a time uses the last one");
            h.assertTrue(Arenas.stop(level, store, r).ok() && !Arenas.running(r) && r.flag(Flags.PVP) == State.DENY, "STOP ends it at once");
            h.assertFalse(Arenas.stop(level, store, r).ok(), "nothing to stop");
            h.assertFalse(Arenas.start(level, store, r, 0).ok(), "no zero-length battle");
        } finally {
            Arenas.stop(level, store, r);
            leave(level, fighter, outsider);
            store.remove("ab_flags");
        }
        h.succeed();
    }

    private static final BlockPos OUT = new BlockPos(12, 2, 5), NEAR = new BlockPos(10, 2, 5), IN = new BlockPos(8, 2, 5), DEEP = new BlockPos(5, 2, 5);

    @GameTest(template = EMPTY, batch = BATCH)
    public void nobody_walks_or_teleports_in_or_out_during_a_battle(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = store(h);
        Region r = boxArena(h, "ab_walls", new BlockPos(2, 1, 2), new BlockPos(9, 5, 8));
        ServerPlayer fighter = TestPlayers.mockServerPlayer(h), outsider = TestPlayers.mockServerPlayer(h), admin = TestPlayers.mockServerPlayer(h);
        List<? extends String> previousAdmins = BspCore.setAdminNames(List.of(admin.getGameProfile().getName()));
        moveTo(h, fighter, DEEP);
        moveTo(h, outsider, NEAR);
        moveTo(h, admin, NEAR);
        level.addNewPlayer(fighter);
        try {
            long t = 0;
            for (ServerPlayer p : List.of(fighter, outsider, admin)) {
                MovementTracker.tick(p, t++);
            }
            h.assertTrue(Arenas.start(level, store, r, 600).ok(), "battle on");

            moveTo(h, outsider, IN);
            MovementTracker.tick(outsider, t++);
            h.assertTrue(standsAt(h, outsider, NEAR), "a player outside can't walk in (D225)");
            moveTo(h, fighter, NEAR);
            MovementTracker.tick(fighter, t++);
            h.assertTrue(standsAt(h, fighter, DEEP), "a fighter can't walk out");
            moveTo(h, admin, IN);
            MovementTracker.tick(admin, t++);
            h.assertTrue(standsAt(h, admin, IN), "an admin with bypass on walks in (D237)");

            h.assertTrue(Arenas.crossing(level, h.absolutePos(NEAR), h.absolutePos(DEEP)) != null, "a jump in crosses the edge");
            h.assertTrue(Arenas.crossing(level, h.absolutePos(DEEP), h.absolutePos(OUT)) != null, "a jump out crosses it");
            h.assertTrue(Arenas.crossing(level, h.absolutePos(DEEP), h.absolutePos(IN)) == null, "a jump inside the arena is fine");
            BlockPos deep = h.absolutePos(DEEP);
            h.assertTrue(MinecraftForge.EVENT_BUS.post(new EntityTeleportEvent(outsider, deep.getX() + 0.5, deep.getY(), deep.getZ() + 0.5)),
                    "a mod's teleport into the battle is refused (D238)");
            h.assertFalse(MinecraftForge.EVENT_BUS.post(new EntityTeleportEvent(admin, deep.getX() + 0.5, deep.getY(), deep.getZ() + 0.5)), "an admin's goes through");

            h.assertTrue(Arenas.stop(level, store, r).ok(), "battle off");
            moveTo(h, outsider, IN);
            MovementTracker.tick(outsider, t++);
            h.assertTrue(standsAt(h, outsider, IN), "after the battle anyone walks in (D225)");
            h.assertFalse(MinecraftForge.EVENT_BUS.post(new EntityTeleportEvent(outsider, deep.getX() + 0.5, deep.getY(), deep.getZ() + 0.5)), "and teleports");
        } finally {
            BspCore.setAdminNames(new ArrayList<>(previousAdmins));
            Arenas.stop(level, store, r);
            leave(level, fighter);
            outsider.discard();
            admin.discard();
            store.remove("ab_walls");
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void deaths_go_to_the_exit_and_logins_keep_only_fighters(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = store(h);
        Region r = boxArena(h, "ab_life", new BlockPos(2, 1, 2), new BlockPos(9, 5, 9));
        BlockPos exitAt = h.absolutePos(new BlockPos(14, 2, 14));
        ServerPlayer alive = TestPlayers.mockServerPlayer(h), fallen = TestPlayers.mockServerPlayer(h), late = TestPlayers.mockServerPlayer(h);
        moveTo(h, alive, new BlockPos(4, 2, 4));
        moveTo(h, fallen, new BlockPos(6, 2, 6));
        moveTo(h, late, new BlockPos(30, 2, 30));
        level.addNewPlayer(alive);
        level.addNewPlayer(fallen);
        try {
            h.assertTrue(Arenas.setExit(store, r, new FlagLocation(level.dimension(), exitAt.getX() + 0.5, exitAt.getY(), exitAt.getZ() + 0.5, 90, 0)).ok(), "exit spot set");
            h.assertTrue(Arenas.onDeath(fallen) == null, "no battle: a death changes nothing");
            h.assertTrue(Arenas.start(level, store, r, 600).ok(), "battle on");

            FlagLocation back = Arenas.onDeath(fallen);
            h.assertTrue(back != null && Math.floor(back.x()) == exitAt.getX() && Math.floor(back.z()) == exitAt.getZ(), "a death in the battle comes back at the exit spot (D218)");
            h.assertTrue(Arenas.battle(r).dead().contains(fallen.getUUID()), "and the fighter is marked dead");

            h.assertFalse(Arenas.moveOutIfNotFighting(alive), "a fighter logging in inside stays (D240)");
            moveTo(h, late, new BlockPos(5, 2, 5)); // logged out in there before the battle, back during it
            h.assertTrue(Arenas.moveOutIfNotFighting(late) && late.blockPosition().equals(exitAt), "someone else goes to the exit spot: " + late.blockPosition());
            h.assertTrue(Arenas.moveOutIfNotFighting(fallen) && fallen.blockPosition().equals(exitAt), "a fighter who died is no longer in the fight");

            h.assertTrue(Arenas.setExit(store, r, null).ok(), "exit spot cleared");
            moveTo(h, late, new BlockPos(5, 2, 5));
            h.assertTrue(Arenas.moveOutIfNotFighting(late) && !r.contains(late.blockPosition()), "without an exit spot: just outside the edge, " + late.blockPosition());
            moveTo(h, late, new BlockPos(5, 2, 5));
            h.assertTrue(Arenas.onDeath(late) == null, "no exit spot: a normal respawn");
            moveTo(h, late, new BlockPos(30, 2, 30));
            h.assertFalse(Arenas.moveOutIfNotFighting(late), "a login outside the arena is left alone");
        } finally {
            Arenas.stop(level, store, r);
            leave(level, alive, fallen);
            late.discard();
            store.remove("ab_life");
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void the_arena_tab_gets_its_settings_and_fighters(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = store(h);
        BlockPos c = h.absolutePos(new BlockPos(8, 1, 8));
        RegionEdits.create(level, "ab_tab", RegionShape.HEXAGON.wandBox(c, c.offset(5, 0, 0)), RegionShape.HEXAGON, 0, true);
        Region r = store.get("ab_tab");
        ServerPlayer fighter = TestPlayers.mockServerPlayer(h);
        moveTo(h, fighter, new BlockPos(8, 1, 8));
        level.addNewPlayer(fighter);
        try {
            java.util.Map<String, String> data = new java.util.LinkedHashMap<>();
            com.mrgregles.bsp_region_guard.network.RegionSync.arenaDetail(level.getServer(), r, data);
            h.assertTrue("hexagon".equals(data.get("arena.shape")) && "5".equals(data.get("arena.radius")) && "".equals(data.get("arena.exit"))
                    && "600".equals(data.get("arena.length")) && "0".equals(data.get("arena.left")) && "off".equals(data.get("arena.pvp")), "between battles: " + data);
            BlockPos e = h.absolutePos(new BlockPos(20, 2, 20));
            Arenas.setExit(store, r, new FlagLocation(level.dimension(), e.getX() + 0.5, e.getY(), e.getZ() + 0.5, 0, 0));
            Arenas.start(level, store, r, 90);
            Arenas.onDeath(fighter);
            data.clear();
            com.mrgregles.bsp_region_guard.network.RegionSync.arenaDetail(level.getServer(), r, data);
            h.assertTrue(data.get("arena.exit").equals(Math.round(e.getX() + 0.5) + " " + e.getY() + " " + Math.round(e.getZ() + 0.5)), "exit spot: " + data.get("arena.exit"));
            int left = Integer.parseInt(data.get("arena.left"));
            h.assertTrue(left > 85 && left <= 90 && "90".equals(data.get("arena.length")) && "on".equals(data.get("arena.pvp")), "during the battle: " + data);
            h.assertTrue(data.get("arena.fighters").equals(fighter.getGameProfile().getName() + ":died:-1"), "fighters with their state: " + data.get("arena.fighters"));
            data.put(Arenas.BEFORE, "x");
            com.mrgregles.bsp_region_guard.network.RegionSync.arenaDetail(level.getServer(), r, data);
            h.assertFalse(data.containsKey(Arenas.BEFORE), "the raw type data keys are left out");
        } finally {
            Arenas.stop(level, store, r);
            leave(level, fighter);
            store.remove("ab_tab");
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void a_late_fighter_dies_where_they_logged_out_and_comes_back_at_the_exit(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = store(h);
        Region r = boxArena(h, "ab_late", new BlockPos(2, 1, 2), new BlockPos(9, 5, 9));
        BlockPos exitAt = h.absolutePos(new BlockPos(14, 2, 14));
        ServerPlayer fighter = TestPlayers.mockServerPlayer(h);
        moveTo(h, fighter, new BlockPos(5, 2, 5));
        level.addNewPlayer(fighter);
        try {
            Arenas.setExit(store, r, new FlagLocation(level.dimension(), exitAt.getX() + 0.5, exitAt.getY(), exitAt.getZ() + 0.5, 0, 0));
            h.assertTrue(Arenas.combatLog(r) && Arenas.loginTime(r) == 180, "on by default with 3 minutes (D243, D245)");
            Arenas.start(level, store, r, 600);
            long out = 1_000_000L;
            Arenas.noteLogout(fighter, out);
            h.assertTrue(Arenas.away(fighter.getUUID()) != null && Arenas.away(fighter.getUUID()).penalty(), "10 minutes left, 3 to come back: a penalty waits (D247)");
            h.assertFalse(Arenas.checkLogin(fighter, out + 179_000), "back within 3 minutes: no penalty");
            h.assertTrue(Arenas.away(fighter.getUUID()) == null && fighter.isAlive(), "and nothing waits any more");

            Arenas.noteLogout(fighter, out);
            Arenas.stop(level, store, r); // the battle ends while they are away: late is still late (D247)
            h.assertTrue(Arenas.checkLogin(fighter, out + 181_000), "back after 3 minutes: penalised");
            h.assertTrue(fighter.isDeadOrDying(), "they died where they logged out (D242)");
            MinecraftForge.EVENT_BUS.post(new net.minecraftforge.event.entity.player.PlayerEvent.PlayerRespawnEvent(fighter, false));
            h.assertTrue(fighter.blockPosition().equals(exitAt), "and come back at the exit spot: " + fighter.blockPosition());
        } finally {
            Arenas.stop(level, store, r);
            leave(level, fighter);
            store.remove("ab_late");
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void no_penalty_for_crashes_little_time_left_or_the_switch_off(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = store(h);
        Region r = boxArena(h, "ab_crash", new BlockPos(2, 1, 2), new BlockPos(9, 5, 9));
        ServerPlayer fighter = TestPlayers.mockServerPlayer(h), other = TestPlayers.mockServerPlayer(h), outsider = TestPlayers.mockServerPlayer(h);
        moveTo(h, fighter, new BlockPos(5, 2, 5));
        moveTo(h, other, new BlockPos(6, 2, 6));
        moveTo(h, outsider, new BlockPos(30, 2, 30));
        level.addNewPlayer(fighter);
        level.addNewPlayer(other);
        try {
            Arenas.start(level, store, r, 600);
            long out = 5_000_000L;
            Arenas.noteLogout(outsider, out);
            h.assertTrue(Arenas.away(outsider.getUUID()) == null, "not a fighter: nothing noted");

            Arenas.noteLogout(fighter, out);
            leave(level, fighter); // gone from the server
            java.util.Map<String, String> data = new java.util.LinkedHashMap<>();
            com.mrgregles.bsp_region_guard.network.RegionSync.arenaDetail(level.getServer(), r, data);
            h.assertTrue(data.get("arena.fighters").contains(fighter.getGameProfile().getName() + ":late:"),
                    "the screen shows the time to come back: " + data.get("arena.fighters"));
            h.assertFalse(Arenas.markCrashed("nobody_here").ok(), "an unknown name is refused");
            h.assertTrue(Arenas.markCrashed(fighter.getGameProfile().getName().toUpperCase(java.util.Locale.ROOT)).ok(), "marked crashed, any capitals (D244)");
            data.clear();
            com.mrgregles.bsp_region_guard.network.RegionSync.arenaDetail(level.getServer(), r, data);
            h.assertTrue(data.get("arena.fighters").contains(":crashed:"), "shown as crashed: " + data.get("arena.fighters"));
            h.assertFalse(Arenas.checkLogin(fighter, out + 3_600_000L), "crashed: no penalty an hour later");

            h.assertTrue(Arenas.setLoginTime(store, r, 700).ok() && Arenas.loginTime(r) == 700, "login time set");
            Arenas.noteLogout(other, out);
            h.assertFalse(Arenas.away(other.getUUID()).penalty(), "less time left (10 min) than the login time: no penalty is due (D247)");
            h.assertFalse(Arenas.checkLogin(other, out + 3_600_000L) || other.isDeadOrDying(), "so none is applied");

            h.assertTrue(Arenas.setLoginTime(store, r, 60).ok() && Arenas.setCombatLog(store, r, false).ok() && !Arenas.combatLog(r), "penalty off");
            Arenas.noteLogout(other, out);
            h.assertTrue(Arenas.away(other.getUUID()) == null, "with the penalty off nothing is noted (D245)");
            h.assertFalse(Arenas.setLoginTime(store, r, 0).ok(), "no zero login time");
            h.assertTrue(Arenas.setCombatLog(store, r, true).ok(), "back on");
        } finally {
            Arenas.stop(level, store, r);
            leave(level, other);
            fighter.discard();
            outsider.discard();
            store.remove("ab_crash");
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void the_regions_api_shows_an_arena(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = store(h);
        BlockPos c = h.absolutePos(new BlockPos(8, 1, 8));
        RegionEdits.create(level, "ab_api", RegionShape.CIRCLE.wandBox(c, c.offset(4, 0, 0)), RegionShape.CIRCLE, 0, true);
        Region r = store.get("ab_api");
        ServerPlayer fighter = TestPlayers.mockServerPlayer(h);
        moveTo(h, fighter, new BlockPos(8, 1, 8));
        level.addNewPlayer(fighter);
        try {
            var api = com.mrgregles.bsp_region_guard.api.RegionGuardApi.get();
            h.assertTrue(com.mrgregles.bsp_region_guard.api.RegionGuardApi.API_VERSION >= 12, "API 12 or later");
            var v = api.regions().view(level, "ab_api");
            h.assertTrue(v != null && v.type().equals("arena") && v.shape().equals("circle") && v.arena() != null, "type, shape and arena block");
            h.assertTrue(v.arena().radius() == 4 && v.arena().exit() == null && v.arena().secondsLeft() == 0 && !v.arena().pvp() && v.arena().combatLog()
                    && v.arena().loginSeconds() == 180 && v.arena().profiles().isEmpty() && v.arena().regrowing() == -1, "between battles: " + v.arena());
            BlockPos e = h.absolutePos(new BlockPos(20, 2, 20));
            Arenas.setExit(store, r, new FlagLocation(level.dimension(), e.getX() + 0.5, e.getY(), e.getZ() + 0.5, 0, 0));
            Arenas.start(level, store, r, 120);
            var during = api.regions().view(level, "ab_api").arena();
            h.assertTrue(during.exit() != null && during.secondsLeft() > 115 && during.battleSeconds() == 120 && during.fighters() == 1
                    && during.fightersLeft() == 1 && during.pvp(), "during a battle: " + during);
            var plain = api.regions().all(level).stream().filter(x -> !x.type().equals("arena")).findFirst();
            h.assertTrue(plain.isEmpty() || plain.get().shape().equals("box") && plain.get().arena() == null, "other regions: box, no arena block");
            var old = new com.mrgregles.bsp_region_guard.api.RegionView("x", "x", "protected", "minecraft:overworld", null, true, 0, null, List.of(), List.of(),
                    java.util.Map.of(), java.util.Map.of(), null, -1, null, null, null, List.of(), 0, 0L);
            h.assertTrue(old.shape().equals("box") && old.arena() == null, "the API 11 constructor still works");
        } finally {
            Arenas.stop(level, store, r);
            leave(level, fighter);
            store.remove("ab_api");
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void an_exit_spot_inside_the_arena_brings_the_fighter_back_into_the_fight(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = store(h);
        Region r = boxArena(h, "ab_inside", new BlockPos(2, 1, 2), new BlockPos(11, 5, 11));
        ServerPlayer fighter = TestPlayers.mockServerPlayer(h);
        moveTo(h, fighter, new BlockPos(4, 2, 4));
        level.addNewPlayer(fighter);
        BlockPos exitAt = h.absolutePos(new BlockPos(9, 2, 9));
        try {
            Arenas.setExit(store, r, new FlagLocation(level.dimension(), exitAt.getX() + 0.5, exitAt.getY(), exitAt.getZ() + 0.5, 0, 0));
            MovementTracker.tick(fighter, 0); // tracked from before the battle, as from a login
            h.assertTrue(Arenas.start(level, store, r, 600).ok(), "battle on");
            h.assertTrue(r.contains(fighter.blockPosition()) && Arenas.running(r), "inside at " + fighter.blockPosition() + ", exit " + exitAt);
            MovementTracker.onDeath(new net.minecraftforge.event.entity.living.LivingDeathEvent(fighter, level.damageSources().generic()));
            MovementTracker.onRespawn(new net.minecraftforge.event.entity.player.PlayerEvent.PlayerRespawnEvent(fighter, false));
            h.assertTrue(fighter.blockPosition().equals(exitAt), "respawned at the exit spot inside: " + fighter.blockPosition());
            MovementTracker.tick(fighter, 1);
            MovementTracker.tick(fighter, 2);
            h.assertTrue(fighter.blockPosition().equals(exitAt) && r.contains(fighter.blockPosition()), "and not pushed out as walking in (audit): " + fighter.blockPosition());
        } finally {
            Arenas.stop(level, store, r);
            leave(level, fighter);
            store.remove("ab_inside");
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void a_new_arena_under_an_old_id_has_no_battle(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = store(h);
        Region r = boxArena(h, "ab_reuse", new BlockPos(2, 1, 2), new BlockPos(6, 4, 6));
        try {
            h.assertTrue(Arenas.start(level, store, r, 600).ok(), "battle on");
            store.remove("ab_reuse");
            Region again = boxArena(h, "ab_reuse", new BlockPos(2, 1, 2), new BlockPos(6, 4, 6));
            Arenas.tick(level.getServer(), level.getServer().getTickCount());
            h.assertFalse(Arenas.running(again), "the old battle doesn't carry over to the new arena (audit)");
            h.assertTrue(again.flag(Flags.PVP) == State.DENY, "which keeps its between-battle values");
        } finally {
            store.remove("ab_reuse");
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void the_last_fighter_standing_wins_and_goes_to_the_podium(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = store(h);
        Region r = boxArena(h, "ab_podium", new BlockPos(2, 1, 2), new BlockPos(11, 5, 11));
        ServerPlayer a = TestPlayers.mockServerPlayer(h), b = TestPlayers.mockServerPlayer(h), c = TestPlayers.mockServerPlayer(h);
        moveTo(h, a, new BlockPos(4, 2, 4));
        moveTo(h, b, new BlockPos(6, 2, 6));
        moveTo(h, c, new BlockPos(8, 2, 8));
        level.addNewPlayer(a);
        level.addNewPlayer(b);
        level.addNewPlayer(c);
        BlockPos first = h.absolutePos(new BlockPos(16, 2, 4)), second = h.absolutePos(new BlockPos(16, 2, 6));
        BlockPos cAt = c.blockPosition();
        try {
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.ArenaPodium.setSpot(store, r, 1, new FlagLocation(level.dimension(), first.getX() + 0.5, first.getY(), first.getZ() + 0.5, 0, 0)).ok()
                    && com.mrgregles.bsp_region_guard.arena.ArenaPodium.setSpot(store, r, 2, new FlagLocation(level.dimension(), second.getX() + 0.5, second.getY(), second.getZ() + 0.5, 0, 0)).ok(),
                    "1st and 2nd spots set; 3rd left unset (D265)");
            h.assertFalse(com.mrgregles.bsp_region_guard.arena.ArenaPodium.setSpot(store, r, 4, null).ok(), "only places 1 to 3");
            com.mrgregles.bsp_region_guard.arena.ArenaPodium.setAnnounce(store, r, "off");
            h.assertTrue(Arenas.start(level, store, r, 600).ok(), "battle on with three fighters");
            Arenas.onDeath(c, b); // b kills c
            Arenas.onDeath(b, a); // a kills b
            Arenas.Battle battle = Arenas.battle(r);
            h.assertTrue(battle.kills(a.getUUID()) == 1 && battle.kills(b.getUUID()) == 1 && battle.alive() == 1, "kills and the one left");
            Arenas.tick(level.getServer(), level.getServer().getTickCount());
            h.assertFalse(Arenas.running(r), "one fighter left ends the battle (D263)");
            h.assertTrue(a.blockPosition().equals(first), "the winner stands on the 1st place spot: " + a.blockPosition());
            h.assertTrue(b.blockPosition().equals(second), "the last to die on the 2nd: " + b.blockPosition());
            h.assertTrue(c.blockPosition().equals(cAt), "3rd has no spot set: not moved (D265)");
            h.assertTrue(r.flag(Flags.PVP) == State.DENY, "and PvP is off");
        } finally {
            Arenas.stop(level, store, r);
            leave(level, a, b, c);
            store.remove("ab_podium");
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void places_rank_survivors_by_kills_then_health_and_the_dead_by_last_to_die(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = store(h);
        Region r = boxArena(h, "ab_places", new BlockPos(2, 1, 2), new BlockPos(13, 5, 13));
        ServerPlayer[] p = new ServerPlayer[5];
        for (int i = 0; i < p.length; i++) {
            p[i] = TestPlayers.mockServerPlayer(h);
            moveTo(h, p[i], new BlockPos(3 + i * 2, 2, 5));
            level.addNewPlayer(p[i]);
        }
        try {
            com.mrgregles.bsp_region_guard.arena.ArenaPodium.setAnnounce(store, r, "off");
            Arenas.start(level, store, r, 600);
            Arenas.onDeath(p[4], p[0]); // first to die, killed by p0
            Arenas.onDeath(p[3], null); // second to die, a fall
            p[1].setHealth(5);
            p[2].setHealth(15);
            List<java.util.UUID> order = com.mrgregles.bsp_region_guard.arena.ArenaPodium.places(level.getServer(), Arenas.battle(r));
            h.assertTrue(order.equals(List.of(p[0].getUUID(), p[2].getUUID(), p[1].getUUID(), p[3].getUUID(), p[4].getUUID())),
                    "survivors by kills (p0), then health (p2 over p1), then the dead, last to die first (D264)");
            h.assertTrue(Arenas.stop(level, store, r).ok() && p[0].blockPosition().equals(h.absolutePos(new BlockPos(3, 2, 5))), "STOP is a cancel: no podium (D294)");
            RegionEdits.Result net = com.mrgregles.bsp_region_guard.arena.ArenaPodium.setAnnounce(store, r, "network");
            h.assertTrue(net.ok() && (com.mrgregles.bsp_region_guard.arena.ArenaPodium.networkOn() || net.message().contains("this server only")),
                    "WHOLE NETWORK warns when shared storage is off (D281): " + net.message());
            h.assertFalse(com.mrgregles.bsp_region_guard.arena.ArenaPodium.setAnnounce(store, r, "everywhere").ok(), "unknown choice refused");
        } finally {
            Arenas.stop(level, store, r);
            leave(level, p);
            store.remove("ab_places");
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void the_sky_timer_follows_its_settings_and_the_battle(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = store(h);
        Region r = boxArena(h, "ab_sky", new BlockPos(2, 1, 2), new BlockPos(41, 5, 21)); // 40 wide: 4 blocks tall at size 1
        try {
            java.util.function.Supplier<java.util.Optional<com.mrgregles.bsp_region_guard.network.SkyTimersPacket.Timer>> mine = () ->
                    com.mrgregles.bsp_region_guard.arena.ArenaSky.timers(level).stream().filter(t -> t.arena().equals("ab_sky")).findFirst();
            h.assertTrue(mine.get().isEmpty(), "no battle: no timer");
            h.assertTrue(Arenas.start(level, store, r, 300).ok(), "battle on");
            var t = mine.get().orElseThrow();
            var b = r.bounds();
            h.assertTrue(t.y() == b.maxY() + 1 + 8 && t.x() == (b.minX() + b.maxX() + 1) / 2.0 && t.style().equals("blocky") && Math.abs(t.tall() - 4f) < 0.01
                    && t.secondsLeft() > 295 && !t.over(), "8 above the top, over the centre, blocky, 4 tall: " + t);
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.ArenaSky.set(store, r, "style neon").ok()
                    && com.mrgregles.bsp_region_guard.arena.ArenaSky.set(store, r, "height 20").ok()
                    && com.mrgregles.bsp_region_guard.arena.ArenaSky.set(store, r, "offset 5 -3").ok()
                    && com.mrgregles.bsp_region_guard.arena.ArenaSky.set(store, r, "size 2").ok(), "settings (D282)");
            t = mine.get().orElseThrow();
            h.assertTrue(t.style().equals("neon") && t.y() == b.maxY() + 21 && t.x() == (b.minX() + b.maxX() + 1) / 2.0 + 5
                    && t.z() == (b.minZ() + b.maxZ() + 1) / 2.0 - 3 && Math.abs(t.tall() - 8f) < 0.01, "applied: " + t);
            h.assertFalse(com.mrgregles.bsp_region_guard.arena.ArenaSky.set(store, r, "style rainbow").ok()
                    || com.mrgregles.bsp_region_guard.arena.ArenaSky.set(store, r, "size 9").ok()
                    || com.mrgregles.bsp_region_guard.arena.ArenaSky.set(store, r, "height -1").ok(), "out of range refused");
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.ArenaSky.set(store, r, "off").ok() && mine.get().isEmpty(), "off: none");
            com.mrgregles.bsp_region_guard.arena.ArenaSky.set(store, r, "on");
            Arenas.stop(level, store, r);
            h.assertTrue(mine.get().map(x -> x.over()).orElse(false), "BATTLE OVER shows after the end (mock-up default 4)");
        } finally {
            Arenas.stop(level, store, r);
            store.remove("ab_sky");
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void an_arena_keeps_its_chunks_loaded_while_it_fights(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = store(h);
        Region r = boxArena(h, "ab_chunks", new BlockPos(2, 1, 2), new BlockPos(40, 5, 20));
        try {
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.ArenaChunks.held(r).isEmpty(), "nothing held between battles");
            h.assertTrue(Arenas.start(level, store, r, 600).ok(), "battle on");
            var held = com.mrgregles.bsp_region_guard.arena.ArenaChunks.held(r);
            var b = r.bounds();
            int wide = (b.maxX() >> 4) - (b.minX() >> 4) + 3, deep = (b.maxZ() >> 4) - (b.minZ() >> 4) + 3;
            h.assertTrue(held.size() == wide * deep, "the box's chunks and one around (D296): " + held.size() + " of " + wide * deep);
            h.assertTrue(held.contains(new net.minecraft.world.level.ChunkPos((b.minX() >> 4) - 1, (b.minZ() >> 4) - 1))
                    && held.contains(new net.minecraft.world.level.ChunkPos((b.maxX() >> 4) + 1, (b.maxZ() >> 4) + 1)), "corners with the margin");
            h.assertTrue(level.hasChunk(b.maxX() >> 4, b.maxZ() >> 4), "and loaded");
            Arenas.stop(level, store, r);
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.ArenaChunks.held(r).isEmpty(), "let go when the battle ends");
            var big = com.mrgregles.bsp_region_guard.arena.ArenaChunks.chunksOf(new Cuboid(0, 0, 0, 1023, 10, 1023));
            h.assertTrue(big.size() == com.mrgregles.bsp_region_guard.arena.ArenaChunks.MAX_CHUNKS && big.contains(new net.minecraft.world.level.ChunkPos(32, 32))
                    && !big.contains(new net.minecraft.world.level.ChunkPos(-1, -1)), "a huge arena keeps its middle 1024 chunks");
        } finally {
            Arenas.stop(level, store, r);
            store.remove("ab_chunks");
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = "arena_restart")
    public void a_restart_puts_a_fighting_arena_back(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = store(h);
        Region r = boxArena(h, "ab_restart", new BlockPos(2, 1, 2), new BlockPos(6, 4, 6));
        try {
            h.assertTrue(Arenas.start(level, store, r, 600).ok(), "battle on");
            Arenas.clearAll(); // the server crashed: the battle in memory is gone, the arena's save still says fighting
            h.assertTrue(r.flag(Flags.PVP) == State.ALLOW && r.typeData().contains(Arenas.RUNNING), "still marked as fighting");
            Arenas.onServerStarted(new net.minecraftforge.event.server.ServerStartedEvent(level.getServer()));
            h.assertTrue(r.flag(Flags.PVP) == State.DENY && r.flag(Flags.BLOCK_BREAK) == State.DENY && r.flag(Flags.TELEPORT_IN) == null,
                    "the next start puts the between-battle values back (D249)");
            h.assertFalse(r.typeData().contains(Arenas.RUNNING), "and the mark goes");

            // D246: a server stop never counts against a fighter who logged out
            ServerPlayer fighter = TestPlayers.mockServerPlayer(h);
            moveTo(h, fighter, new BlockPos(4, 2, 4));
            level.addNewPlayer(fighter);
            Arenas.start(level, store, r, 600);
            Arenas.noteLogout(fighter, 1000L);
            h.assertTrue(Arenas.away(fighter.getUUID()) != null, "a penalty waits");
            Arenas.onServerStopping(new net.minecraftforge.event.server.ServerStoppingEvent(level.getServer()));
            h.assertTrue(Arenas.away(fighter.getUUID()) == null && !Arenas.running(r) && r.flag(Flags.PVP) == State.DENY, "the stop ended the battle and cleared it");
            leave(level, fighter);
        } finally {
            store.remove("ab_restart");
        }
        h.succeed();
    }
}
