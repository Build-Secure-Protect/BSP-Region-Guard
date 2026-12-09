package com.mrgregles.bsp_region_guard.gametest;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.api.Cuboid;
import com.mrgregles.bsp_region_guard.arena.ArenaProfile;
import com.mrgregles.bsp_region_guard.arena.ArenaProfileEdits;
import com.mrgregles.bsp_region_guard.arena.ArenaProfiles;
import com.mrgregles.bsp_region_guard.arena.ArenaTerrain;
import com.mrgregles.bsp_region_guard.arena.ArenaUse;
import com.mrgregles.bsp_region_guard.arena.Arenas;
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
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.nio.file.Files;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** PvP arenas, step C: terrain profiles and regrowing an arena's ground (D219 to D224, D230 to D235). Own batch: a regrowth writes many blocks. */
@GameTestHolder(BSPRegionGuard.MODID)
@PrefixGameTestTemplate(false)
public class ArenaTerrainGameTests {
    private static final String EMPTY = "empty";
    private static final String BATCH = "arena_terrain";
    private static final long ALL_AT_ONCE = 60_000_000_000L;

    private static RegionStore store(GameTestHelper h) {
        return RegionStore.get(h.getLevel());
    }

    private static Region circle(GameTestHelper h, String id, BlockPos rel, int radius, int height) {
        ServerLevel level = h.getLevel();
        BlockPos c = h.absolutePos(rel);
        RegionEdits.create(level, id, RegionShape.CIRCLE.wandBox(c, c.offset(radius, 0, 0)), RegionShape.CIRCLE, 0, true);
        Region r = store(h).get(id);
        RegionEdits.height(level, store(h), r, c.getY(), c.getY() + height - 1);
        return r;
    }

    private static ArenaProfile profile(GameTestHelper h, String name, String... settings) {
        ArenaProfileEdits.delete(name);
        h.assertTrue(ArenaProfileEdits.create(name).ok(), "profile " + name + " made");
        for (String s : settings) {
            RegionEdits.Result r = ArenaProfileEdits.set(h.getLevel().getServer(), name, s);
            h.assertTrue(r.ok(), s + ": " + r.message());
        }
        return ArenaProfiles.get(name);
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void profiles_are_saved_edited_and_read_back(GameTestHelper h) {
        String name = "rg test meadow";
        try {
            ArenaProfile p = profile(h, name);
            h.assertTrue(p.id().equals("rg_test_meadow") && Files.exists(ArenaProfiles.dir().resolve("rg_test_meadow.json")), "saved as a file (D223)");
            h.assertTrue(p.biomes().equals(List.of("minecraft:plains")) && p.hills() == ArenaProfile.Hills.ROLLING && p.depth() == 20 && p.caves() && p.plants(),
                    "a new profile's defaults: " + p.describe());
            var server = h.getLevel().getServer();
            RegionEdits.Result deep = ArenaProfileEdits.set(server, name, "depth 30");
            h.assertTrue(deep.ok() && deep.message().contains("caves possible"), "the cave tip (D234): " + deep.message());
            RegionEdits.Result shallow = ArenaProfileEdits.set(server, name, "depth 12");
            h.assertTrue(shallow.ok() && shallow.message().contains("too shallow for caves (needs 24)"), shallow.message());
            h.assertFalse(ArenaProfileEdits.set(server, name, "deepslate 13").ok(), "deepslate is at most the depth");
            h.assertTrue(ArenaProfileEdits.set(server, name, "deepslate 4").ok(), "deepslate 4");
            h.assertTrue(ArenaProfileEdits.set(server, name, "biome add desert").ok(), "a biome by its short id");
            h.assertFalse(ArenaProfileEdits.set(server, name, "biome add nomod:nowhere").ok(), "a biome that isn't loaded is refused");
            h.assertTrue(ArenaProfileEdits.set(server, name, "hills canyons").ok() && ArenaProfileEdits.set(server, name, "layout one").ok()
                    && ArenaProfileEdits.set(server, name, "plants off").ok(), "hills, layout and plants");
            h.assertFalse(ArenaProfileEdits.set(server, name, "hills mountains").ok(), "unknown hills refused");
            h.assertTrue(ArenaProfileEdits.set(server, name, "biome remove plains").ok(), "a biome removed");
            h.assertFalse(ArenaProfileEdits.set(server, name, "biome remove desert").ok(), "the last biome stays");

            ArenaProfiles.reload(); // read from the file again
            ArenaProfile back = ArenaProfiles.get("RG Test Meadow");
            h.assertTrue(back != null && back.biomes().equals(List.of("minecraft:desert")) && back.hills() == ArenaProfile.Hills.CANYONS && !back.patches()
                    && back.depth() == 12 && back.deepslate() == 4 && back.caves() && !back.plants(), "read back the same: " + (back == null ? "missing" : back.describe()));
            h.assertTrue(ArenaProfileEdits.copy(name, "rg test meadow 2").ok() && ArenaProfiles.get("rg test meadow 2").depth() == 12, "copied");
            h.assertFalse(ArenaProfileEdits.create(name).ok(), "names are unique");
            String longName = "a".repeat(ArenaProfile.MAX_NAME + 1);
            h.assertFalse(ArenaProfileEdits.create(longName).ok(), "a name over 64 characters is refused (audit)");
            h.assertFalse(ArenaProfileEdits.set(server, name, "name " + longName).ok(), "also as a rename");
            h.assertFalse(ArenaProfileEdits.copy(name, longName).ok(), "and as a copy");
        } finally {
            ArenaProfileEdits.delete(name);
            ArenaProfileEdits.delete("rg test meadow 2");
        }
        h.assertFalse(Files.exists(ArenaProfiles.dir().resolve("rg_test_meadow.json")), "deleted with its file");
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void the_profile_screen_edits_profiles_and_the_rotation(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = store(h);
        Region r = circle(h, "at_screen", new BlockPos(4, 1, 4), 3, 10);
        ServerPlayer admin = TestPlayers.mockServerPlayer(h);
        List<? extends String> previous = com.mrgregles.bsp_region_guard.compat.BspCore.setAdminNames(List.of(admin.getGameProfile().getName()));
        java.util.function.BiFunction<String, String[], String> act = (action, ab) -> com.mrgregles.bsp_region_guard.network.RegionSync.apply(admin,
                new com.mrgregles.bsp_region_guard.network.RegionActionPacket(action, "at_screen", ab[0], ab.length > 1 ? ab[1] : ""));
        try {
            act.apply(com.mrgregles.bsp_region_guard.network.RegionActionPacket.ARENA_PROFILE_NEW, new String[]{"rg test screen"});
            h.assertTrue(ArenaProfiles.get("rg test screen") != null, "+ NEW made it");
            act.apply(com.mrgregles.bsp_region_guard.network.RegionActionPacket.ARENA_PROFILE_SET, new String[]{"rg_test_screen", "hills extreme"});
            act.apply(com.mrgregles.bsp_region_guard.network.RegionActionPacket.ARENA_PROFILE_SET, new String[]{"rg_test_screen", "biome add minecraft:savanna"});
            ArenaProfile p = ArenaProfiles.get("rg_test_screen");
            h.assertTrue(p.hills() == ArenaProfile.Hills.EXTREME && p.biomes().contains("minecraft:savanna"), "HILLS and + ADD from the screen: " + p.describe());
            act.apply(com.mrgregles.bsp_region_guard.network.RegionActionPacket.ARENA_USE, new String[]{"rg_test_screen", "on"});
            act.apply(com.mrgregles.bsp_region_guard.network.RegionActionPacket.ARENA_PICK, new String[]{"random"});
            h.assertTrue(ArenaUse.ticked(r).equals(List.of("rg_test_screen")) && ArenaUse.random(r), "IN ROTATION and RANDOM");
            act.apply(com.mrgregles.bsp_region_guard.network.RegionActionPacket.ARENA_PROFILE_COPY, new String[]{"rg_test_screen", "rg test screen copy"});
            h.assertTrue(ArenaProfiles.get("rg test screen copy") != null && ArenaProfiles.get("rg test screen copy").hills() == ArenaProfile.Hills.EXTREME, "COPY");
            act.apply(com.mrgregles.bsp_region_guard.network.RegionActionPacket.ARENA_PROFILE_DELETE, new String[]{"rg_test_screen_copy"});
            h.assertTrue(ArenaProfiles.get("rg test screen copy") == null, "DELETE");
            String opened = act.apply(com.mrgregles.bsp_region_guard.network.RegionActionPacket.ARENA_PROFILES, new String[]{"open"});
            h.assertTrue(opened == null || opened.isEmpty(), "PROFILES opens quietly: " + opened);
        } finally {
            com.mrgregles.bsp_region_guard.compat.BspCore.setAdminNames(new java.util.ArrayList<>(previous));
            ArenaProfileEdits.delete("rg test screen");
            ArenaProfileEdits.delete("rg test screen copy");
            store.remove("at_screen");
            admin.discard();
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void regrowing_lays_deepslate_stone_ground_and_air_inside_the_circle_only(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = store(h);
        String name = "rg test flat";
        Region r = circle(h, "at_flat", new BlockPos(10, 1, 10), 6, 20);
        ServerPlayer visitor = TestPlayers.mockServerPlayer(h);
        try {
            profile(h, name, "hills flat", "depth 10", "deepslate 3", "plants off", "caves off");
            Cuboid box = r.bounds();
            BlockPos c = new BlockPos((box.minX() + box.maxX()) / 2, box.minY(), (box.minZ() + box.maxZ()) / 2);
            int floor = box.minY();
            BlockPos corner = new BlockPos(box.maxX(), floor + 2, box.maxZ()), above = c.above(20), junk = c.above(15);
            level.setBlock(corner, Blocks.GOLD_BLOCK.defaultBlockState(), 3);
            level.setBlock(above, Blocks.GLASS.defaultBlockState(), 3);
            level.setBlock(junk, Blocks.GLASS.defaultBlockState(), 3);

            RegionEdits.Result none = ArenaTerrain.regen(level, store, r, null, null);
            h.assertTrue(!none.ok() && none.message().contains("No terrain profile is ticked"), none.message());
            h.assertTrue(ArenaUse.use(store, r, name, true).ok() && ArenaUse.ticked(r).equals(List.of("rg_test_flat")), "ticked (D224)");

            visitor.setPos(c.getX() + 0.5, floor + 12, c.getZ() + 0.5);
            level.addNewPlayer(visitor);
            RegionEdits.Result busy = ArenaTerrain.regen(level, store, r, null, null);
            h.assertTrue(!busy.ok() && busy.message().contains(visitor.getGameProfile().getName() + " is in the arena"), "never with anyone inside: " + busy.message());
            level.removePlayerImmediately(visitor, Entity.RemovalReason.DISCARDED);

            h.assertTrue(ArenaTerrain.regen(level, store, r, null, null).ok(), "regrowing");
            h.assertTrue(ArenaTerrain.regrowing(r) && !Arenas.start(level, store, r, 60).ok(), "no battle while it regrows");
            h.assertFalse(com.mrgregles.bsp_region_guard.arena.ArenaChunks.held(r).isEmpty(), "its chunks stay loaded while it regrows (D296)");
            ServerPlayer walker = TestPlayers.mockServerPlayer(h);
            h.assertTrue(Arenas.moveRefusal(walker, level, List.of(r.id()), null, List.of()) != null, "nobody walks in while it regrows");
            walker.setPos(c.getX() + 20.5, floor + 2, c.getZ() + 0.5);
            h.assertTrue(Arenas.regrowingAt(level, c.above(12)) != null, "nor lands there (audit)");
            h.assertTrue(net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(new net.minecraftforge.event.entity.EntityTeleportEvent(walker, c.getX() + 0.5, floor + 12, c.getZ() + 0.5)),
                    "a pearl or mod teleport into a regrowing arena is refused (audit)");
            walker.discard();
            // a tiny budget a tick, smaller than one chunk's setup: it still gets through (audit: no endless redo)
            for (int i = 0; i < 20000 && ArenaTerrain.regrowing(r); i++) {
                ArenaTerrain.work(level.getServer(), 100_000L);
            }
            h.assertFalse(ArenaTerrain.regrowing(r), "done, even 0.1 ms at a time");
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.ArenaChunks.held(r).isEmpty(), "and let go when done");

            for (int y = floor; y <= floor + 2; y++) {
                h.assertTrue(level.getBlockState(c.atY(y)).is(Blocks.DEEPSLATE), "deepslate at the bottom (D232), y " + y + ": " + level.getBlockState(c.atY(y)));
            }
            for (int y = floor + 3; y <= floor + 9; y++) {
                BlockState s = level.getBlockState(c.atY(y));
                h.assertTrue(!s.isAir() && !s.is(Blocks.DEEPSLATE) && !s.is(Blocks.BEDROCK), "ground up to the depth, y " + y + ": " + s);
            }
            BlockState top = level.getBlockState(c.atY(floor + 9));
            h.assertTrue(top.is(Blocks.GRASS_BLOCK), "plains' own top block: " + top);
            for (int y = floor + 10; y <= box.maxY(); y++) {
                h.assertTrue(level.getBlockState(c.atY(y)).isAir(), "air above the ground (D222), y " + y);
            }
            h.assertTrue(level.getBlockState(corner).is(Blocks.GOLD_BLOCK), "the box's corner outside the circle is untouched");
            h.assertTrue(level.getBlockState(above).is(Blocks.GLASS), "above the arena is untouched");
            h.assertTrue(level.getBiome(c.atY(floor + 10)).is(Biomes.PLAINS), "the arena's biome is set");
            h.assertTrue("rg_test_flat".equals(r.typeData().getString(ArenaUse.GROWN)), "the grown profile is noted");
        } finally {
            ArenaTerrain.clearAll();
            store.remove("at_flat");
            ArenaProfileEdits.delete(name);
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH, timeoutTicks = 400)
    public void trees_and_caves_stay_inside_the_arena(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = store(h);
        String a = "rg test forest", b = "rg test desert";
        Region r = circle(h, "at_forest", new BlockPos(12, 1, 12), 10, 40);
        try {
            profile(h, a, "biome add forest", "biome remove plains", "hills hilly", "depth 30", "deepslate 6");
            profile(h, b, "biome add desert", "biome remove plains", "hills rolling", "depth 12", "caves off", "plants off");
            ArenaUse.use(store, r, a, true);
            ArenaUse.use(store, r, b, true);
            Cuboid box = r.bounds();
            RegionShape shape = r.shape();
            // everything around the circle, up past the arena's top, must be the same after growing a forest
            Map<BlockPos, BlockState> around = new HashMap<>();
            for (int x = box.minX() - 3; x <= box.maxX() + 3; x++) {
                for (int z = box.minZ() - 3; z <= box.maxZ() + 3; z++) {
                    if (!shape.containsColumn(box, x, z)) {
                        for (int y = box.minY(); y <= box.maxY() + 6; y++) {
                            BlockPos p = new BlockPos(x, y, z);
                            around.put(p, level.getBlockState(p));
                        }
                    }
                }
            }
            h.assertTrue(ArenaUse.nextName(r).equals(a), "rotation starts with the first ticked");
            h.assertTrue(ArenaProfileEdits.set(level.getServer(), b, "name rg test dunes").ok() && ArenaUse.ticked(r).contains("rg_test_dunes"),
                    "a renamed profile stays ticked: " + ArenaUse.ticked(r));
            b = "rg test dunes";
            RegionEdits.Result go = ArenaTerrain.regen(level, store, r, null, null);
            h.assertTrue(go.ok() && go.message().contains(a), go.message());
            h.assertTrue(ArenaUse.nextName(r).equals(b), "and the next one is lined up (ROTATE)");
            ArenaTerrain.work(level.getServer(), ALL_AT_ONCE);
            int changed = 0;
            for (var e : around.entrySet()) {
                if (level.getBlockState(e.getKey()) != e.getValue()) {
                    changed++;
                }
            }
            h.assertTrue(changed == 0, "nothing outside the circle changed (D220): " + changed + " blocks");
            int floor = box.minY();
            int logs = 0;
            for (BlockPos p : BlockPos.betweenClosed(box.minX(), floor, box.minZ(), box.maxX(), box.maxY(), box.maxZ())) {
                if (level.getBlockState(p).is(net.minecraft.tags.BlockTags.LOGS)) {
                    logs++;
                }
            }
            h.assertTrue(logs > 0, "the forest's trees grew inside (D220)");
            for (int x = box.minX(); x <= box.maxX(); x++) {
                for (int z = box.minZ(); z <= box.maxZ(); z++) {
                    if (shape.containsColumn(box, x, z)) {
                        for (int y = floor; y < floor + 3; y++) {
                            h.assertFalse(level.getBlockState(new BlockPos(x, y, z)).isAir(), "caves keep 3 solid blocks at the floor: " + x + " " + y + " " + z);
                        }
                    }
                }
            }
            RegionEdits.Result again = ArenaTerrain.regen(level, store, r, null, null);
            h.assertTrue(again.ok() && again.message().contains(b), "the second REGENERATE grows the next profile: " + again.message());
            ArenaTerrain.work(level.getServer(), ALL_AT_ONCE);
            BlockPos mid = new BlockPos((box.minX() + box.maxX()) / 2, floor + 12, (box.minZ() + box.maxZ()) / 2);
            h.assertTrue(level.getBiome(mid).is(Biomes.DESERT), "now a desert");
            boolean sand = false, sandstone = false;
            for (int y = floor; y < floor + 12; y++) {
                sand |= level.getBlockState(mid.atY(y)).is(Blocks.SAND);
                sandstone |= level.getBlockState(mid.atY(y)).is(Blocks.SANDSTONE);
            }
            h.assertTrue(sand && sandstone, "the world's own desert ground, sand over sandstone (D231): sand " + sand + ", sandstone " + sandstone);
            for (int y = floor + 12; y <= box.maxY(); y++) {
                h.assertTrue(level.getBlockState(mid.atY(y)).isAir(), "the forest is gone above the new ground, y " + y);
            }
        } finally {
            ArenaTerrain.clearAll();
            store.remove("at_forest");
            ArenaProfileEdits.delete(a);
            ArenaProfileEdits.delete(b);
        }
        h.succeed();
    }
}
