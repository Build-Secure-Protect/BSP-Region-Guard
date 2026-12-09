package com.mrgregles.bsp_region_guard.gametest;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.api.Cuboid;
import com.mrgregles.bsp_region_guard.arena.ArenaCameras;
import com.mrgregles.bsp_region_guard.arena.ArenaViewers;
import com.mrgregles.bsp_region_guard.arena.ArenaWatch;
import com.mrgregles.bsp_region_guard.arena.Arenas;
import com.mrgregles.bsp_region_guard.block.ArenaViewerBlockEntity;
import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.compat.BspCore;
import com.mrgregles.bsp_region_guard.flag.FlagLocation;
import com.mrgregles.bsp_region_guard.network.RegionSync;
import com.mrgregles.bsp_region_guard.protection.MovementTracker;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionShape;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import com.mrgregles.bsp_region_guard.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** PvP arenas, step E3: cameras, Arena Viewers, viewing signs and watch mode (D269 to D272, D284 to D286, D299 to D307). */
@GameTestHolder(BSPRegionGuard.MODID)
@PrefixGameTestTemplate(false)
public class ArenaViewerGameTests {
    private static final String EMPTY = "empty";
    /** Watchers and battles are kept for the whole server: these run on their own. */
    private static final String BATCH = "arena_watch";

    private static RegionStore store(GameTestHelper h) {
        return RegionStore.get(h.getLevel());
    }

    private static Region boxArena(GameTestHelper h, String id, BlockPos a, BlockPos b) {
        RegionEdits.Result made = RegionEdits.create(h.getLevel(), id, Cuboid.of(h.absolutePos(a), h.absolutePos(b)), RegionShape.BOX, 0, true);
        if (!made.ok()) {
            throw new IllegalStateException(made.message());
        }
        Region r = store(h).get(id);
        if (r.type() != com.mrgregles.bsp_region_guard.region.RegionType.ARENA) {
            throw new IllegalStateException("not an arena");
        }
        return r;
    }

    private static FlagLocation spot(GameTestHelper h, BlockPos rel, float yaw, float pitch) {
        BlockPos a = h.absolutePos(rel);
        return FlagLocation.of(h.getLevel(), a.getX() + 0.5, a.getY(), a.getZ() + 0.5, yaw, pitch);
    }

    private static void moveTo(GameTestHelper h, ServerPlayer p, BlockPos rel) {
        BlockPos a = h.absolutePos(rel);
        p.setPos(a.getX() + 0.5, a.getY(), a.getZ() + 0.5);
    }

    private static boolean near(ServerPlayer p, FlagLocation s) {
        return p.distanceToSqr(s.x(), s.y(), s.z()) < 0.01;
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void cameras_are_added_named_renamed_and_deleted(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = store(h);
        Region r = boxArena(h, "av_cams", new BlockPos(2, 1, 2), new BlockPos(12, 8, 12));
        try {
            h.assertTrue(ArenaCameras.add(level, store, r, spot(h, new BlockPos(7, 6, 1), 0, 0), null).ok(), "first camera");
            h.assertTrue(ArenaCameras.add(level, store, r, spot(h, new BlockPos(1, 4, 7), -90, 20), null).ok(), "second camera");
            List<ArenaCameras.Camera> cams = ArenaCameras.list(r);
            h.assertTrue(cams.size() == 2 && cams.get(0).name().equals("Camera 1") && cams.get(1).name().equals("Camera 2"), "Camera 1 and Camera 2 (D302): " + cams);
            h.assertTrue(cams.get(0).facing().equals("south") && cams.get(1).facing().equals("east"), "facing as players read it: " + cams.get(0).facing() + ", " + cams.get(1).facing());
            h.assertTrue(ArenaCameras.facing(10, 75).equals("down") && ArenaCameras.facing(180, 0).equals("north") && ArenaCameras.facing(135, 0).equals("north-west"),
                    "down, north, north-west");

            h.assertTrue(ArenaCameras.add(level, store, r, spot(h, new BlockPos(7, 12, 7), 0, 90), "sky eye").ok(), "a named camera");
            h.assertFalse(ArenaCameras.add(level, store, r, spot(h, new BlockPos(7, 12, 8), 0, 90), "Sky Eye").ok(), "names are unique, any capitals");
            h.assertFalse(ArenaCameras.add(level, store, r, spot(h, new BlockPos(7, 12, 8), 0, 90), "42").ok(), "plain numbers pick cameras, so they are no names");
            h.assertFalse(ArenaCameras.add(level, store, r, spot(h, new BlockPos(7, 12, 8), 0, 90), "a;b").ok(), "no ; or | in names");
            h.assertFalse(ArenaCameras.add(level, store, r, spot(h, new BlockPos(7, 12, 8), 0, 90), "x".repeat(ArenaCameras.MAX_NAME + 1)).ok(), "names are short");
            FlagLocation far = spot(h, new BlockPos(12 + ArenaCameras.REACH + 5, 4, 7), 0, 0);
            h.assertFalse(ArenaCameras.add(level, store, r, far, null).ok(), "too far from the arena (D308)");
            FlagLocation nether = new FlagLocation(Level.NETHER, 0, 64, 0, 0, 0);
            h.assertFalse(ArenaCameras.add(level, store, r, nether, null).ok(), "another world");

            h.assertTrue(ArenaCameras.find(ArenaCameras.list(r), "SKY EYE") == 2 && ArenaCameras.find(ArenaCameras.list(r), "2") == 1
                    && ArenaCameras.find(ArenaCameras.list(r), "9") < 0, "found by name or number");
            h.assertTrue(ArenaCameras.rename(store, r, "2", "West Wall").ok() && ArenaCameras.list(r).get(1).name().equals("West Wall"), "renamed");
            h.assertFalse(ArenaCameras.rename(store, r, "1", "west wall").ok(), "no rename onto another camera's name");
            h.assertTrue(ArenaCameras.delete(level, store, r, "Camera 1").ok() && ArenaCameras.list(r).size() == 2
                    && ArenaCameras.list(r).get(0).name().equals("West Wall"), "deleted by name");
            h.assertTrue(ArenaCameras.add(level, store, r, spot(h, new BlockPos(7, 6, 1), 0, 0), null).ok() && ArenaCameras.list(r).get(2).name().equals("Camera 1"),
                    "the first free number again");
            while (ArenaCameras.list(r).size() < ArenaCameras.MAX) {
                h.assertTrue(ArenaCameras.add(level, store, r, spot(h, new BlockPos(7, 6, 1), 0, 0), null).ok(), "up to 8");
            }
            h.assertFalse(ArenaCameras.add(level, store, r, spot(h, new BlockPos(7, 6, 1), 0, 0), null).ok(), "no ninth camera (D270)");

            Map<String, String> data = new HashMap<>();
            r.typeData().getAllKeys().forEach(k -> data.put(k, "raw"));
            RegionSync.arenaDetail(level.getServer(), r, data);
            h.assertTrue(data.get("arena.cameras").split(";").length == ArenaCameras.MAX && data.get("arena.cameras").startsWith("West Wall|")
                    && !data.containsKey(ArenaCameras.CAMERAS) && "0".equals(data.get("arena.viewers")), "the screen's detail: " + data.get("arena.cameras"));
            h.assertFalse(ArenaCameras.add(level, store, store.global(), spot(h, new BlockPos(7, 6, 1), 0, 0), null).ok(), "only arenas have cameras");
        } finally {
            store.remove("av_cams");
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void a_viewer_links_to_the_nearest_arena_and_only_admins_place_it_outside_arenas(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = store(h);
        Region near = boxArena(h, "av_near", new BlockPos(2, 1, 2), new BlockPos(6, 6, 6));
        Region far = boxArena(h, "av_far", new BlockPos(2, 1, 20), new BlockPos(6, 6, 26));
        ServerPlayer admin = TestPlayers.mockServerPlayer(h), player = TestPlayers.mockServerPlayer(h);
        List<? extends String> previous = BspCore.setAdminNames(List.of(admin.getGameProfile().getName()));
        BlockPos pos = h.absolutePos(new BlockPos(10, 1, 4));
        BlockPos inside = h.absolutePos(new BlockPos(4, 1, 4));
        try {
            level.setBlockAndUpdate(pos, ModBlocks.ARENA_VIEWER.get().defaultBlockState());
            ArenaViewerBlockEntity be = (ArenaViewerBlockEntity) level.getBlockEntity(pos);
            h.assertTrue(be != null && be.arena().isEmpty(), "a new viewer isn't linked");
            h.assertTrue(ArenaViewers.link(level, pos, be).ok() && be.arena().equals("av_near"), "first the nearest arena: " + be.arena());
            h.assertTrue(ArenaViewers.spots(near, ArenaViewers.VIEWERS).contains(pos), "the arena keeps the viewer");
            h.assertTrue(ArenaViewers.link(level, pos, be).ok() && be.arena().equals("av_far"), "again: the next nearest");
            h.assertTrue(ArenaViewers.spots(near, ArenaViewers.VIEWERS).isEmpty() && ArenaViewers.spots(far, ArenaViewers.VIEWERS).contains(pos), "moved to the other arena");
            h.assertTrue(ArenaViewers.link(level, pos, be).ok() && be.arena().equals("av_near"), "and round again");
            h.assertTrue(ArenaViewers.isWatchBlock(level, pos, level.getBlockState(pos)), "anyone may use it, protection or not (D272)");

            // placing: admins only, never inside an arena (D284)
            BlockEvent.EntityPlaceEvent byPlayer = new BlockEvent.EntityPlaceEvent(BlockSnapshot.create(level.dimension(), level, pos), Blocks.STONE.defaultBlockState(), player);
            ArenaViewers.onPlace(byPlayer);
            h.assertTrue(byPlayer.isCanceled(), "players can't place one");
            BlockEvent.EntityPlaceEvent byAdmin = new BlockEvent.EntityPlaceEvent(BlockSnapshot.create(level.dimension(), level, pos), Blocks.STONE.defaultBlockState(), admin);
            ArenaViewers.onPlace(byAdmin);
            h.assertFalse(byAdmin.isCanceled(), "an admin can, outside arenas");
            level.setBlockAndUpdate(inside, ModBlocks.ARENA_VIEWER.get().defaultBlockState());
            BlockEvent.EntityPlaceEvent inArena = new BlockEvent.EntityPlaceEvent(BlockSnapshot.create(level.dimension(), level, inside), Blocks.STONE.defaultBlockState(), admin);
            ArenaViewers.onPlace(inArena);
            h.assertTrue(inArena.isCanceled(), "never inside an arena");
            level.setBlockAndUpdate(inside, Blocks.AIR.defaultBlockState());

            BlockEvent.BreakEvent breakByPlayer = new BlockEvent.BreakEvent(level, pos, level.getBlockState(pos), player);
            ArenaViewers.onBreak(breakByPlayer);
            h.assertTrue(breakByPlayer.isCanceled(), "players can't break one");
            BlockEvent.BreakEvent breakByAdmin = new BlockEvent.BreakEvent(level, pos, level.getBlockState(pos), admin);
            ArenaViewers.onBreak(breakByAdmin);
            h.assertFalse(breakByAdmin.isCanceled(), "an admin can");

            // a renamed arena keeps its viewer; a broken viewer leaves the arena's list
            h.assertTrue(RegionEdits.rename(store, near, "av_near2").ok(), "renamed");
            Region renamed = store.get("av_near2");
            h.assertTrue(be.arena().equals("av_near2"), "the viewer follows the rename: " + be.arena());
            level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
            h.assertTrue(ArenaViewers.spots(renamed, ArenaViewers.VIEWERS).isEmpty(), "a broken viewer is forgotten");
        } finally {
            BspCore.setAdminNames(new ArrayList<>(previous));
            level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(inside, Blocks.AIR.defaultBlockState());
            store.remove("av_near");
            store.remove("av_near2");
            store.remove("av_far");
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void a_viewing_sign_reads_watch_and_counts_the_cameras(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = store(h);
        Region r = boxArena(h, "av_sign", new BlockPos(2, 1, 2), new BlockPos(8, 6, 8));
        r.setName("Crimson Pit");
        store.touch(r);
        BlockPos pos = h.absolutePos(new BlockPos(11, 1, 5));
        BlockPos inside = h.absolutePos(new BlockPos(5, 1, 5));
        try {
            level.setBlockAndUpdate(pos, Blocks.OAK_SIGN.defaultBlockState());
            level.setBlockAndUpdate(inside, Blocks.OAK_SIGN.defaultBlockState());
            h.assertFalse(ArenaViewers.linkSign(level, store, r, inside).ok(), "no viewing signs inside the arena");
            h.assertFalse(ArenaViewers.linkSign(level, store, r, h.absolutePos(new BlockPos(12, 1, 5))).ok(), "only signs");
            h.assertTrue(ArenaViewers.linkSign(level, store, r, pos).ok(), "linked");
            SignBlockEntity sign = (SignBlockEntity) level.getBlockEntity(pos);
            h.assertTrue(sign.getFrontText().getMessage(0, false).getString().equals("[WATCH]") && sign.getFrontText().getMessage(1, false).getString().equals("Crimson Pit")
                    && sign.getFrontText().getMessage(2, false).getString().equals("0 cameras"), "[WATCH] / Crimson Pit / 0 cameras (D286)");
            h.assertTrue(sign.isWaxed() && "av_sign".equals(ArenaViewers.signArena(level, pos)) && ArenaViewers.isWatchBlock(level, pos, level.getBlockState(pos)),
                    "waxed, marked and usable by anyone");
            h.assertTrue(ArenaViewers.spots(r, ArenaViewers.SIGNS).contains(pos), "the arena keeps the sign");

            ArenaCameras.add(level, store, r, spot(h, new BlockPos(5, 6, 1), 0, 0), null);
            h.assertTrue(sign.getFrontText().getMessage(2, false).getString().equals("1 camera"), "a new camera shows on the sign");

            h.assertTrue(RegionEdits.rename(store, r, "Red Pit").ok(), "renamed");
            Region now = store.get("red_pit");
            h.assertTrue(now != null && "red_pit".equals(ArenaViewers.signArena(level, pos)) && sign.getFrontText().getMessage(1, false).getString().equals("Red Pit"),
                    "the sign follows the rename and shows the new name");

            BlockEvent.BreakEvent broken = new BlockEvent.BreakEvent(level, pos, level.getBlockState(pos), TestPlayers.mockServerPlayer(h));
            ArenaViewers.onBreak(broken);
            h.assertTrue(ArenaViewers.spots(now, ArenaViewers.SIGNS).isEmpty(), "a broken sign is forgotten");
        } finally {
            level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(inside, Blocks.AIR.defaultBlockState());
            store.remove("av_sign");
            store.remove("red_pit");
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH, timeoutTicks = 200)
    public void watching_holds_the_player_on_the_camera_and_puts_them_back(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = store(h);
        Region r = boxArena(h, "av_watch", new BlockPos(2, 1, 2), new BlockPos(10, 8, 10));
        ServerPlayer watcher = TestPlayers.mockServerPlayer(h), fighter = TestPlayers.mockServerPlayer(h), other = TestPlayers.mockServerPlayer(h);
        moveTo(h, watcher, new BlockPos(14, 1, 14));
        moveTo(h, fighter, new BlockPos(6, 1, 6));
        moveTo(h, other, new BlockPos(14, 1, 3));
        level.addNewPlayer(watcher);
        level.addNewPlayer(fighter);
        level.addNewPlayer(other);
        try {
            watcher.setGameMode(GameType.SURVIVAL);
            watcher.setHealth(13f);
            watcher.getFoodData().setFoodLevel(9);
            double sx = watcher.getX(), sy = watcher.getY(), sz = watcher.getZ();
            h.assertFalse(ArenaWatch.watch(watcher, r, 0).ok(), "no cameras yet");
            FlagLocation inArena = spot(h, new BlockPos(6, 5, 6), 45, 30), edge = spot(h, new BlockPos(1, 4, 6), -90, 0);
            ArenaCameras.add(level, store, r, inArena, "Pit");
            ArenaCameras.add(level, store, r, edge, "Edge");

            MovementTracker.tick(fighter, level.getGameTime());
            MovementTracker.tick(watcher, level.getGameTime());
            h.assertTrue(Arenas.start(level, store, r, 600).ok() && Arenas.battle(r).fighting(fighter.getUUID()), "a battle with one fighter");
            h.assertFalse(ArenaWatch.watch(fighter, r, 0).ok(), "a fighter in the battle can't watch");

            h.assertTrue(ArenaWatch.watch(watcher, r, 0).ok(), "anyone else can (D272)");
            h.assertTrue(watcher.isSpectator() && near(watcher, inArena) && watcher.getPersistentData().contains(ArenaWatch.SAVED),
                    "spectator at the camera, what they had saved to disk (D299)");
            h.assertFalse(Arenas.battle(r).fighters().contains(watcher.getUUID()), "a watcher is never a fighter (D300)");
            h.assertTrue(ArenaWatch.watchersOf(level.getServer(), r).contains(watcher), "watchers get the battle's titles (D300)");
            MovementTracker.tick(watcher, level.getGameTime() + 1);
            h.assertTrue(near(watcher, inArena), "nothing pushes a watcher out of a running arena");

            watcher.setPos(watcher.getX() + 5, watcher.getY(), watcher.getZ());
            ArenaWatch.tick(level.getServer());
            h.assertTrue(near(watcher, inArena), "held on the camera");
            ArenaWatch.step(watcher, 1);
            h.assertTrue(near(watcher, edge) && ArenaWatch.watching(watcher).camera() == 1, "right click: the next camera");
            ArenaWatch.step(watcher, 1);
            h.assertTrue(near(watcher, inArena), "and round to the first");

            ArenaWatch.leave(watcher);
            h.assertTrue(!watcher.isSpectator() && watcher.gameMode.getGameModeForPlayer() == GameType.SURVIVAL
                    && watcher.distanceToSqr(sx, sy, sz) < 0.01 && watcher.getHealth() == 13f && watcher.getFoodData().getFoodLevel() == 9,
                    "back where they were, as they were");
            h.assertFalse(watcher.getPersistentData().contains(ArenaWatch.SAVED) || ArenaWatch.isWatching(watcher), "nothing left saved");

            // a deleted camera moves its watchers on; the last one sends them home
            ArenaWatch.watch(watcher, r, 1);
            ArenaCameras.delete(level, store, r, "Edge");
            h.assertTrue(ArenaWatch.isWatching(watcher) && near(watcher, inArena), "moved to the first camera");
            ArenaCameras.delete(level, store, r, "Pit");
            h.assertTrue(!ArenaWatch.isWatching(watcher) && !watcher.isSpectator() && watcher.distanceToSqr(sx, sy, sz) < 0.01, "no cameras left: home");

            // logging out puts them back before the save; a crash is put right at the next login (D299)
            ArenaCameras.add(level, store, r, inArena, "Pit");
            ArenaWatch.watch(other, r, 0);
            ArenaWatch.onLoggedOut(new PlayerEvent.PlayerLoggedOutEvent(other));
            h.assertTrue(!other.isSpectator() && other.blockPosition().equals(h.absolutePos(new BlockPos(14, 1, 3))), "a logout puts them back");
            ArenaWatch.watch(watcher, r, 0);
            ArenaWatch.clearAll(); // the server went down while they watched
            h.assertTrue(watcher.isSpectator() && watcher.getPersistentData().contains(ArenaWatch.SAVED), "still a spectator, the save remains");
            ArenaWatch.onLoggedIn(new PlayerEvent.PlayerLoggedInEvent(watcher));
            h.assertTrue(!watcher.isSpectator() && watcher.distanceToSqr(sx, sy, sz) < 0.01 && !watcher.getPersistentData().contains(ArenaWatch.SAVED),
                    "the next login puts them back");

            // the arena removed while watching
            ArenaWatch.watch(watcher, r, 0);
            Arenas.stop(level, store, r);
            store.remove("av_watch");
            ArenaWatch.tick(level.getServer());
            h.assertTrue(!ArenaWatch.isWatching(watcher) && !watcher.isSpectator(), "the arena is gone: home");
        } finally {
            Region left = store.get("av_watch");
            if (left != null) {
                Arenas.stop(level, store, left);
            }
            for (ServerPlayer p : List.of(watcher, fighter, other)) {
                ArenaWatch.leave(p);
                level.removePlayerImmediately(p, Entity.RemovalReason.DISCARDED);
            }
            store.remove("av_watch");
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void a_player_at_the_map_gets_terrain_only_around_that_arena(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = store(h);
        Region r = boxArena(h, "av_map", new BlockPos(2, 1, 2), new BlockPos(8, 6, 8));
        ServerPlayer p = TestPlayers.mockServerPlayer(h);
        try {
            long here = new ChunkPos(h.absolutePos(new BlockPos(5, 1, 5))).toLong();
            long away = new ChunkPos(h.absolutePos(new BlockPos(5, 1, 5)).offset(1000, 0, 0)).toLong();
            h.assertFalse(ArenaWatch.mayMapChunk(p, level.dimension(), here), "no map open, no tiles");
            h.assertFalse(ArenaWatch.mayWatch(p, r), "no map open: a WATCH from the client doesn't count (audit)");
            ArenaWatch.openMap(p, r);
            h.assertTrue(ArenaWatch.mayMapChunk(p, level.dimension(), here), "the arena's ground");
            h.assertTrue(ArenaWatch.mayWatch(p, r), "from the arena's map it does");
            h.assertFalse(ArenaWatch.mayMapChunk(p, level.dimension(), away), "not the rest of the world");
            h.assertFalse(ArenaWatch.mayMapChunk(p, Level.NETHER, here), "not other worlds");
            ArenaWatch.mapClosed(p);
            h.assertFalse(ArenaWatch.mayMapChunk(p, level.dimension(), here), "closed: no more tiles");
        } finally {
            store.remove("av_map");
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH, timeoutTicks = 200)
    public void switching_arenas_keeps_the_first_spot_and_the_map_and_page_get_each_cameras_look(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = store(h);
        Region a = boxArena(h, "av_sw_a", new BlockPos(2, 1, 2), new BlockPos(8, 6, 8));
        Region b = boxArena(h, "av_sw_b", new BlockPos(2, 1, 14), new BlockPos(8, 6, 20));
        ServerPlayer p = TestPlayers.mockServerPlayer(h);
        moveTo(h, p, new BlockPos(12, 1, 10));
        level.addNewPlayer(p);
        try {
            p.setGameMode(GameType.SURVIVAL);
            double sx = p.getX(), sy = p.getY(), sz = p.getZ();
            FlagLocation steep = spot(h, new BlockPos(5, 9, 5), 90, 70), flat = spot(h, new BlockPos(5, 4, 22), 180, 0);
            ArenaCameras.add(level, store, a, steep, "Sky Eye");
            ArenaCameras.add(level, store, b, flat, "Gate");

            // the CAMERAS page and the map draw each camera's arrow from its yaw, a ring when it looks down (D316, D321)
            Map<String, String> data = new HashMap<>();
            RegionSync.arenaDetail(level.getServer(), a, data);
            h.assertTrue(data.get("arena.cameras").endsWith("|down|90"), "the page's detail carries the facing and the yaw: " + data.get("arena.cameras"));
            var map = com.mrgregles.bsp_region_guard.network.ArenaMapPacket.of(level.getServer(), a, -1);
            h.assertTrue(map.cameras().size() == 1 && map.cameras().get(0).yaw() == 90f && map.cameras().get(0).pitch() == 70f && map.watching() == -1,
                    "the map has the yaw and pitch, and no camera watched");

            // the map, then a camera: closing the map while watching keeps the arena's tiles allowed
            ArenaWatch.openMap(p, a);
            h.assertTrue(ArenaWatch.watch(p, a, 0).ok() && near(p, steep), "watching from the map");
            ArenaWatch.mapClosed(p);
            long ground = new ChunkPos(h.absolutePos(new BlockPos(5, 1, 5))).toLong();
            h.assertTrue(ArenaWatch.mayMapChunk(p, level.dimension(), ground), "the map key still shows the terrain while watching");
            h.assertTrue(com.mrgregles.bsp_region_guard.network.ArenaMapPacket.of(level.getServer(), a, ArenaWatch.watching(p).camera()).watching() == 0,
                    "the map marks the camera being watched");

            // another arena straight from watching: the spot saved first is the one they go home to
            h.assertTrue(ArenaWatch.watch(p, b, 0).ok() && near(p, flat), "switched to the other arena");
            h.assertTrue(ArenaWatch.watching(p).arena().equals("av_sw_b") && ArenaWatch.watching(p).dimension().equals(level.dimension()),
                    "watching the other arena, in its world");
            ArenaWatch.leave(p);
            h.assertTrue(!p.isSpectator() && p.distanceToSqr(sx, sy, sz) < 0.01, "home to where they stood before the first camera");
        } finally {
            ArenaWatch.leave(p);
            ArenaWatch.mapClosed(p);
            level.removePlayerImmediately(p, Entity.RemovalReason.DISCARDED);
            store.remove("av_sw_a");
            store.remove("av_sw_b");
        }
        h.succeed();
    }
}
