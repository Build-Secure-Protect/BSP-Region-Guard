package com.mrgregles.bsp_region_guard.gametest;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.api.Cuboid;
import com.mrgregles.bsp_region_guard.api.RegionGuardApi;
import com.mrgregles.bsp_region_guard.arena.ArenaAnnounce;
import com.mrgregles.bsp_region_guard.arena.ArenaSchedule;
import com.mrgregles.bsp_region_guard.arena.Arenas;
import com.mrgregles.bsp_region_guard.arena.Raids;
import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionShape;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.time.ZonedDateTime;
import java.util.List;

/** Arena schedules and announcements (D470 to D479). */
@GameTestHolder(BSPRegionGuard.MODID)
@PrefixGameTestTemplate(false)
public class ArenaScheduleGameTests {
    private static final String EMPTY = "empty", BATCH = "arena_schedule";
    private static final BlockPos A = new BlockPos(2, 2, 2), B = new BlockPos(13, 7, 13);

    private static RegionStore store(GameTestHelper h) {
        return RegionStore.get(h.getLevel());
    }

    private static Region arena(GameTestHelper h, String id, boolean raid) {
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
        if (raid) {
            Raids.setMode(level, store(h), r, true);
            Raids.set(store(h), r, "regrow", "off");
        }
        return r;
    }

    private static ServerPlayer player(GameTestHelper h, BlockPos rel) {
        ServerPlayer p = TestPlayers.mockServerPlayer(h);
        BlockPos a = h.absolutePos(rel);
        p.setPos(a.getX() + 0.5, a.getY(), a.getZ() + 0.5);
        h.getLevel().addNewPlayer(p);
        return p;
    }

    /** A start {@code minutes} from now on the clock, whole minutes, as the schedule's "HH:MM" and day. */
    private record At(long millis, String time, String day) {
    }

    private static At at(int minutesAhead) {
        ZonedDateTime t = ZonedDateTime.now(ArenaSchedule.zone()).plusMinutes(minutesAhead).withSecond(0).withNano(0);
        return new At(t.toInstant().toEpochMilli(), String.format("%02d:%02d", t.getHour(), t.getMinute()), ArenaSchedule.DAYS.get(t.getDayOfWeek().getValue() - 1));
    }

    private static boolean said(String part) {
        return ArenaAnnounce.sent().stream().anyMatch(s -> s.contains(part));
    }

    private static void cleanup(GameTestHelper h, String id, ServerPlayer... players) {
        Region r = store(h).get(id);
        if (r != null) {
            Arenas.stop(h.getLevel(), store(h), r);
            store(h).remove(id);
        }
        for (ServerPlayer p : players) {
            Raids.cancel(p.getUUID());
            h.getLevel().removePlayerImmediately(p, Entity.RemovalReason.DISCARDED);
        }
        ArenaSchedule.clearAll();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void a_schedule_warns_then_starts_or_skips(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        var server = level.getServer();
        Region r = arena(h, "as_pvp", false);
        ServerPlayer a = null, b = null;
        try {
            ArenaSchedule.clearAll();
            ArenaAnnounce.clearSent();
            At t = at(120);
            h.assertTrue(ArenaSchedule.add(store(h), r, t.time, t.day, "").ok(), "+ TIME (D470)");
            h.assertTrue(!ArenaSchedule.add(store(h), r, "25:00", "", "").ok() && !ArenaSchedule.add(store(h), r, "20:00", "someday", "").ok(), "bad times and days are refused");
            h.assertTrue(ArenaSchedule.next(r, t.millis - 60_000) == t.millis, "the next start is found in the network's zone (D471)");
            ArenaSchedule.tick(server, t.millis - 40 * 60_000L); // the server is up from here
            h.assertTrue(ArenaAnnounce.sent().isEmpty(), "nothing 40 minutes before");
            ArenaSchedule.tick(server, t.millis - 10 * 60_000L + 1000L); // the server ticks every second: just after the 10-minute mark
            h.assertTrue(said("PvP battle, starting on") && said("in 10 minutes") && !said("in 30 minutes"), "the latest warning due, never a burst of missed ones (D473): " + ArenaAnnounce.sent());
            ArenaSchedule.tick(server, t.millis - 30_000L);
            h.assertTrue(said("in 1 minute"), "1 minute");
            ArenaSchedule.tick(server, t.millis + 1000L);
            h.assertTrue(!Arenas.running(r) && said("didn't start: too few players: 0 of 2"), "too few inside: skipped and said (D472)");
            h.assertTrue(ArenaSchedule.setMin(store(h), r, 2).ok() && ArenaSchedule.minPlayers(r) == 2, "admins set the minimum");

            At t2 = at(180);
            ArenaSchedule.add(store(h), r, t2.time, t2.day, "5m");
            a = player(h, new BlockPos(6, 2, 6));
            b = player(h, new BlockPos(8, 2, 8));
            ArenaSchedule.tick(server, t2.millis + 1000L);
            h.assertTrue(Arenas.running(r) && said("PvP battle, started on") && said("with 2 fighters"), "enough inside: it starts, with its own length, and says so");
            h.assertTrue(Arenas.length(r) == 300, "the entry's length");
            Arenas.stop(level, store(h), r);
            h.assertTrue(Arenas.length(r) == 600, "and the arena's own length is back after (audit)");
            Arenas.start(level, store(h), r, null);

            At t3 = at(240);
            ArenaSchedule.add(store(h), r, t3.time, t3.day, "");
            ArenaSchedule.tick(server, t3.millis + 1000L);
            h.assertTrue(!said("didn't start: a battle is running"), "busy: it waits (D476)");
            ArenaSchedule.tick(server, t3.millis + 301_000L);
            h.assertTrue(said("didn't start: a battle is running"), "then skips after 5 minutes");
            Arenas.stop(level, store(h), r);

            At t4 = at(300);
            ArenaSchedule.add(store(h), r, t4.time, t4.day, "");
            ArenaSchedule.clearAll(); // a restart
            ArenaSchedule.tick(server, t4.millis + 60_000L);
            h.assertFalse(Arenas.running(r), "a time missed while the server was down is skipped, not caught up (D476)");

            ArenaAnnounce.clearSent();
            h.assertTrue(ArenaSchedule.setReach(store(h), r, "off").ok(), "REACH OFF");
            At t5 = at(360);
            ArenaSchedule.add(store(h), r, t5.time, t5.day, "");
            ArenaSchedule.tick(server, t5.millis - 20 * 60_000L);
            ArenaSchedule.tick(server, t5.millis - 4 * 60_000L);
            h.assertTrue(ArenaAnnounce.sent().isEmpty(), "reach off: silent (D474)");
            h.assertTrue(ArenaSchedule.setWarnings(store(h), r, "30,now").ok() && ArenaSchedule.warnings(r) == (1 | ArenaSchedule.NOW_BIT), "warnings switch");
        } finally {
            if (a != null) {
                cleanup(h, "as_pvp", a, b);
            } else {
                cleanup(h, "as_pvp");
            }
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void a_scheduled_raid_needs_its_sign_ups(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        var server = level.getServer();
        Region r = arena(h, "as_raid", true);
        ServerPlayer a = player(h, new BlockPos(20, 2, 20)), b = player(h, new BlockPos(21, 2, 20));
        try {
            ArenaSchedule.clearAll();
            ArenaAnnounce.clearSent();
            At t = at(120);
            ArenaSchedule.add(store(h), r, t.time, "every", "");
            ArenaSchedule.tick(server, t.millis - 40 * 60_000L);
            Raids.signUp(a, r);
            ArenaSchedule.tick(server, t.millis - 4 * 60_000L);
            h.assertTrue(said("1 of 16 signed up"), "a raid's warning counts the sign-ups: " + ArenaAnnounce.sent());
            ArenaSchedule.tick(server, t.millis + 1000L);
            h.assertTrue(Raids.secondsToStart(server, r) < 0 && said("too few players: 1 of 2"), "one signed up of two: skipped");
            At t2 = at(150);
            ArenaSchedule.add(store(h), r, t2.time, t2.day, "");
            Raids.signUp(b, r);
            ArenaSchedule.tick(server, t2.millis + 1000L);
            h.assertTrue(Raids.secondsToStart(server, r) >= 0, "two signed up: the raid's 10-second warning starts");
        } finally {
            Raids.clearAll();
            cleanup(h, "as_raid", a, b);
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void arenas_lists_the_network_and_the_api_edits_schedules(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        var server = level.getServer();
        Region r = arena(h, "as_api", false);
        try {
            ArenaSchedule.clearAll();
            var api = RegionGuardApi.get().arenas();
            At t = at(90);
            var res = api.addScheduleTime(level, "as_api", r.editVersion(), "staff", t.time, List.of(t.day), 600);
            h.assertTrue(res.ok() && ArenaSchedule.list(r).size() == 1 && ArenaSchedule.list(r).get(0).length() == 600, "the api adds a time (D478): " + res.message());
            h.assertTrue(api.addScheduleTime(level, "as_api", r.editVersion() - 1, "staff", "20:00", List.of(), 0).stale(), "with the version check");
            res = api.setWarnings(level, "as_api", r.editVersion(), "staff", List.of(10, 1), false);
            h.assertTrue(res.ok() && ArenaSchedule.warnings(r) == (1 << 1 | 1 << 3), "warnings through the api");
            res = api.setMinPlayers(level, "as_api", res.version(), "staff", 3);
            h.assertTrue(res.ok() && ArenaSchedule.minPlayers(r) == 3, "the minimum through the api");
            var info = api.get(level, "as_api");
            h.assertTrue(info.schedule().times().size() == 1 && info.schedule().nextStart() == t.millis && info.schedule().warnings().equals(List.of(10, 1))
                    && !info.schedule().atStart() && info.schedule().minPlayers() == 3, "ArenaInfo.schedule: " + info.schedule());
            ArenaSchedule.rememberRemote("moongrove", List.of(new ArenaSchedule.Upcoming("moongrove", "minecraft:overworld", "sky_ring", "Sky Ring", "battle", t.millis + 60_000)),
                    System.currentTimeMillis());
            List<String> lines = ArenaSchedule.upcomingLines(server, System.currentTimeMillis(), 10);
            h.assertTrue(lines.size() == 2 && lines.get(0).contains("as_api") && lines.get(1).contains("Sky Ring") && lines.get(1).contains("moongrove"),
                    "/arenas: this server's and the network's, earliest first (D477): " + lines);
            h.assertTrue(api.upcoming(server).size() == 2, "and through the api");
            String payload = String.join("\t", "5", "raid", "Crimson Pit", "frostwarf", String.valueOf(t.millis), "3", "16", "");
            String line = ArenaAnnounce.line(payload, false).getString();
            h.assertTrue(line.contains("Crimson Pit extraction raid, starting on frostwarf in 5 minutes") && line.contains("3 of 16 signed up"),
                    "another server's announcement reads the same here: " + line);
            var toast = ArenaAnnounce.toast(payload);
            h.assertTrue(toast != null && toast.title().equals("CRIMSON PIT · 5 MIN") && toast.line().equals("extraction raid, starting on frostwarf in 5 minutes")
                    && toast.hint().equals("3 of 16 signed up"), "the toast (21C, D481): " + toast);
            res = api.deleteScheduleTime(level, "as_api", r.editVersion(), "staff", 1);
            h.assertTrue(res.ok() && ArenaSchedule.list(r).isEmpty(), "and deletes it");
        } finally {
            cleanup(h, "as_api");
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void a_start_added_late_says_the_real_time(GameTestHelper h) {
        var server = h.getLevel().getServer();
        Region r = arena(h, "as_late", false);
        try {
            ArenaSchedule.clearAll();
            ArenaAnnounce.clearSent();
            At t = at(60);
            ArenaSchedule.tick(server, t.millis - 40 * 60_000L);
            ArenaSchedule.add(store(h), r, t.time, t.day, "");
            ArenaSchedule.tick(server, t.millis - 3 * 60_000L + 1000L); // added three minutes before
            h.assertTrue(said("in 3 minutes") && !said("in 5 minutes"), "the real minutes left, not the warning's (audit): " + ArenaAnnounce.sent());
        } finally {
            cleanup(h, "as_late");
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void the_week_grid_takes_a_start_every_fifteen_minutes(GameTestHelper h) {
        Region r = arena(h, "as_grid", false);
        try {
            for (String day : ArenaSchedule.DAYS) {
                for (int m = 0; m < 24 * 60; m += ArenaSchedule.GRID_STEP) {
                    var res = ArenaSchedule.toggleCell(store(h), r, day, String.format("%02d:%02d", m / 60, m % 60));
                    if (!res.ok()) {
                        throw new IllegalStateException(res.message());
                    }
                }
            }
            h.assertTrue(ArenaSchedule.list(r).size() == 96 && ArenaSchedule.list(r).stream().allMatch(e -> e.days() == 0b1111111),
                    "every 15 minutes of every day: 96 times, each every day (D480)");
            h.assertTrue(ArenaSchedule.cellLength(store(h), r, "sat", "15:30", "30m").ok(), "one cell's length");
            h.assertTrue(ArenaSchedule.at(r, 5, 15 * 60 + 30).length() == 1800 && ArenaSchedule.at(r, 4, 15 * 60 + 30).length() == 0,
                    "only that day's start changes");
            ArenaSchedule.toggleCell(store(h), r, "sat", "15:30");
            h.assertTrue(ArenaSchedule.at(r, 5, 15 * 60 + 30) == null && ArenaSchedule.list(r).size() == 96, "a second click removes it, and the rest stay together");
            h.assertFalse(ArenaSchedule.cellLength(store(h), r, "sat", "15:30", "10m").ok(), "no length for an empty cell");
        } finally {
            cleanup(h, "as_grid");
        }
        h.succeed();
    }

    /** BSP Core's CR-5: the world default's view knows when the server allows no totem placement. */
    @GameTest(template = EMPTY, batch = BATCH)
    public void a_no_totem_server_is_known_to_the_world_default(GameTestHelper h) {
        Boolean before = com.mrgregles.bsp_region_guard.compat.BspCore.noTotemServerForTests;
        try {
            com.mrgregles.bsp_region_guard.compat.BspCore.noTotemServerForTests = null;
            h.assertFalse(com.mrgregles.bsp_region_guard.compat.BspCore.isNoTotemServer(), "BSP Core's own answer: the dev server lists no no-totem servers");
            java.util.Map<String, String> data = new java.util.HashMap<>();
            com.mrgregles.bsp_region_guard.network.RegionSync.worldDefaultData(h.getLevel(), data);
            h.assertTrue("false".equals(data.get("noTotemServer")), "the world default's detail says no");
            com.mrgregles.bsp_region_guard.compat.BspCore.noTotemServerForTests = true;
            data.clear();
            com.mrgregles.bsp_region_guard.network.RegionSync.worldDefaultData(h.getLevel(), data);
            h.assertTrue(com.mrgregles.bsp_region_guard.compat.BspCore.isNoTotemServer() && "true".equals(data.get("noTotemServer")),
                    "a no-totem server reaches the world default's detail (audit)");
        } finally {
            com.mrgregles.bsp_region_guard.compat.BspCore.noTotemServerForTests = before;
        }
        h.succeed();
    }
}
