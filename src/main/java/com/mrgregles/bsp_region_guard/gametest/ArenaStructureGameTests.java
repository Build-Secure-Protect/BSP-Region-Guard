package com.mrgregles.bsp_region_guard.gametest;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.api.Cuboid;
import com.mrgregles.bsp_region_guard.arena.ArenaLoot;
import com.mrgregles.bsp_region_guard.arena.ArenaProfile;
import com.mrgregles.bsp_region_guard.arena.ArenaProfileEdits;
import com.mrgregles.bsp_region_guard.arena.ArenaProfiles;
import com.mrgregles.bsp_region_guard.arena.ArenaStructures;
import com.mrgregles.bsp_region_guard.arena.ArenaTerrain;
import com.mrgregles.bsp_region_guard.arena.GeneratorView;
import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionShape;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.nio.file.Files;
import java.util.List;

/** PvP arenas, step E6 part 1: loot tiers, pins and random structures, and a growth that builds them (D342 to D347, D352 to D358). Own batch: a growth writes many blocks. */
@GameTestHolder(BSPRegionGuard.MODID)
@PrefixGameTestTemplate(false)
public class ArenaStructureGameTests {
    private static final String EMPTY = "empty";
    private static final String BATCH = "arena_structures";
    private static final long ALL_AT_ONCE = 60_000_000_000L;

    private static Region box(GameTestHelper h, String id, BlockPos a, BlockPos b) {
        RegionEdits.Result made = RegionEdits.create(h.getLevel(), id, Cuboid.of(h.absolutePos(a), h.absolutePos(b)), RegionShape.BOX, 0, true);
        if (!made.ok()) {
            throw new IllegalStateException(made.message());
        }
        return RegionStore.get(h.getLevel()).get(id);
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void loot_tiers_start_as_decided_and_keep_edits(GameTestHelper h) throws Exception {
        String before = Files.isRegularFile(ArenaLoot.file()) ? Files.readString(ArenaLoot.file()) : null;
        Files.deleteIfExists(ArenaLoot.file());
        ArenaLoot.reload();
        try {
            List<ArenaLoot.Tier> t = ArenaLoot.tiers();
            h.assertTrue(t.size() == 5 && t.stream().map(ArenaLoot.Tier::key).toList().equals(ArenaLoot.KEYS), "five tiers (D345)");
            h.assertTrue(t.get(0).lootr() && t.get(1).lootr() && !t.get(2).lootr() && !t.get(3).lootr() && !t.get(4).lootr(),
                    "Common and Rare Lootr, the rest shared (D346, D358)");
            h.assertTrue(t.get(4).name().equals("Champion") && t.get(4).tables().equals(List.of("bsp_region_guard:chests/arena_champion")) && t.get(4).guardScale() == 4,
                    "the top tier: Champion, its own empty table, guards x4");
            h.assertTrue(ArenaLoot.edit("common", "chest", "shared").ok() && !ArenaLoot.tier("common").lootr(), "Common shared");
            h.assertFalse(ArenaLoot.edit("rare", "add", "not a table").ok(), "a table id needs a namespace");
            h.assertTrue(ArenaLoot.edit("rare", "add", "minecraft:chests/igloo_chest").ok() && ArenaLoot.tier("rare").tables().size() == 2, "a second table");
            h.assertFalse(ArenaLoot.edit("rare", "add", "minecraft:chests/igloo_chest").ok(), "not twice");
            h.assertTrue(ArenaLoot.edit("rare", "remove", "minecraft:chests/igloo_chest").ok() && ArenaLoot.tier("rare").tables().size() == 1, "removed");
            h.assertFalse(ArenaLoot.edit("epic", "scale", "11").ok(), "guard scale at most 10");
            h.assertTrue(ArenaLoot.edit("champion", "name", "Arena Relics").ok() && ArenaLoot.tier("Arena Relics").key().equals("champion"), "renamed; found by name");
            ArenaLoot.reload();
            h.assertTrue(!ArenaLoot.tier("common").lootr() && ArenaLoot.tier("champion").name().equals("Arena Relics"), "kept in the file");
        } finally {
            if (before == null) {
                Files.deleteIfExists(ArenaLoot.file());
            } else {
                Files.writeString(ArenaLoot.file(), before);
            }
            ArenaLoot.reload();
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void a_shared_chest_is_filled_now_and_a_lootr_tier_keeps_its_table(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos a = h.absolutePos(new BlockPos(1, 1, 1)), b = h.absolutePos(new BlockPos(3, 1, 1));
        level.setBlock(a, Blocks.CHEST.defaultBlockState(), 3);
        level.setBlock(b, Blocks.CHEST.defaultBlockState(), 3);
        ArenaLoot.Tier shared = new ArenaLoot.Tier("t", "T", 0, false, List.of("minecraft:chests/simple_dungeon"), 1);
        ArenaLoot.Tier lootr = new ArenaLoot.Tier("t", "T", 0, true, List.of("minecraft:chests/simple_dungeon"), 1);
        h.assertTrue(ArenaLoot.fill(level, a, shared, RandomSource.create(3)), "a container");
        ChestBlockEntity ca = (ChestBlockEntity) level.getBlockEntity(a);
        boolean any = false;
        for (int i = 0; i < ca.getContainerSize(); i++) {
            any |= !ca.getItem(i).isEmpty();
        }
        CompoundTag ta = ca.saveWithoutMetadata();
        h.assertTrue(any && !ta.contains("LootTable"), "shared: filled now, no table left for Lootr to take (D346)");
        h.assertTrue(ArenaLoot.fill(level, b, lootr, RandomSource.create(3)), "a container");
        CompoundTag tb = level.getBlockEntity(b).saveWithoutMetadata();
        h.assertTrue(tb.getString("LootTable").equals("minecraft:chests/simple_dungeon"), "Lootr tier (no Lootr here): the table, filled when opened: " + tb);
        h.assertFalse(ArenaLoot.fill(level, a.above(), shared, RandomSource.create(3)), "no container, nothing done");
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void pins_are_kept_moved_and_refused_outside(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = RegionStore.get(level);
        Region r = box(h, "st_pins", new BlockPos(2, 1, 2), new BlockPos(30, 20, 30));
        try {
            BlockPos mid = h.absolutePos(new BlockPos(16, 1, 16));
            h.assertFalse(ArenaStructures.pin(level, store, r, "nomod:nothing", mid.getX(), mid.getZ()).ok(), "an unknown structure");
            h.assertFalse(ArenaStructures.pin(level, store, r, "minecraft:igloo", mid.getX() + 100, mid.getZ()).ok(), "outside the arena");
            h.assertTrue(ArenaStructures.pin(level, store, r, "minecraft:igloo", mid.getX(), mid.getZ()).ok(), "pinned (D344)");
            ArenaStructures.Pin p = ArenaStructures.pins(r).get(0);
            h.assertTrue(p.turn() == -1 && p.tier().equals("common") && p.profiles().isEmpty() && p.guards().isEmpty(), "random turn, Common, every profile, no guards");
            h.assertFalse(ArenaStructures.editPin(store, r, 0, "turn", "4").ok(), "a turn is 0 to 3 or -1");
            h.assertTrue(ArenaStructures.editPin(store, r, 0, "turn", "2").ok() && ArenaStructures.editPin(store, r, 0, "tier", "legendary").ok(), "turned, tiered");
            h.assertFalse(ArenaStructures.editPin(store, r, 0, "tier", "mythic").ok(), "only the five tiers");
            h.assertTrue(ArenaStructures.editPin(store, r, 0, "move", (mid.getX() + 3) + " " + mid.getZ()).ok() && ArenaStructures.pins(r).get(0).x() == mid.getX() + 3, "moved");
            h.assertTrue(ArenaStructures.pins(r).get(0).turn() == 2 && ArenaStructures.pins(r).get(0).tier().equals("legendary"), "kept");
            h.assertTrue(ArenaStructures.editPin(store, r, 0, "only", "some_profile").ok() && ArenaStructures.pins(r).get(0).profiles().equals(List.of("some_profile")),
                    "limited to one profile (D354)");
            h.assertTrue(ArenaStructures.editPin(store, r, 0, "only", "").ok() && ArenaStructures.pins(r).get(0).profiles().isEmpty(), "every profile again");
            h.assertTrue(ArenaStructures.editPin(store, r, 0, "del", "").ok() && ArenaStructures.pins(r).isEmpty(), "unpinned");
            // audit: guard spots keep to their pins when one is unpinned
            for (int i = 0; i < 3; i++) {
                ArenaStructures.pin(level, store, r, "minecraft:igloo", mid.getX() + i, mid.getZ());
                com.mrgregles.bsp_region_guard.arena.ArenaGuards.setSpot(r, i, mid.offset(i, 0, 0));
            }
            ArenaStructures.editPin(store, r, 0, "del", "");
            var spots = com.mrgregles.bsp_region_guard.arena.ArenaGuards.spots(r);
            h.assertTrue(spots.size() == 2 && spots.get(0).equals(mid.offset(1, 0, 0)) && spots.get(1).equals(mid.offset(2, 0, 0)), "the others' spots moved down with them: " + spots);
            h.assertTrue(ArenaStructures.fitsArenas("structory:graveyard") && !ArenaStructures.fitsArenas("towns_and_towers:village_plains")
                    && ArenaStructures.fitsArenas("minecraft:desert_pyramid"), "the survey's list (D342)");
        } finally {
            store.remove("st_pins");
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH, timeoutTicks = 600)
    public void a_growth_builds_its_pin_and_random_structures_inside_the_arena(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = RegionStore.get(level);
        String name = "rg test structures";
        ArenaProfileEdits.delete(name);
        h.assertTrue(ArenaProfileEdits.create(name).ok(), "profile made");
        for (String s : List.of("hills flat", "depth 18", "plants off", "caves off")) {
            h.assertTrue(ArenaProfileEdits.set(level.getServer(), name, s).ok(), s);
        }
        ArenaProfile prof = ArenaProfiles.get(name);
        Region r = box(h, "st_grow", new BlockPos(0, 1, 0), new BlockPos(63, 44, 63)); // room for the igloo beside the pyramid
        BlockPos outside = h.absolutePos(new BlockPos(-1, 20, 20)), above = h.absolutePos(new BlockPos(20, 45, 20));
        level.setBlock(outside, Blocks.GOLD_BLOCK.defaultBlockState(), 3);
        level.setBlock(above, Blocks.GLASS.defaultBlockState(), 3);
        try {
            h.assertTrue(ArenaStructures.editRandom(level, prof.id(), "add", -1, "minecraft:igloo").ok(), "+ RANDOM (D343)");
            h.assertFalse(ArenaStructures.editRandom(level, prof.id(), "count", 0, "9").ok(), "at most 8 of one");
            h.assertTrue(ArenaStructures.editRandom(level, prof.id(), "tier", 0, "rare").ok(), "its tier");
            prof = ArenaProfiles.get(name);
            BlockPos mid = h.absolutePos(new BlockPos(32, 1, 32));
            h.assertTrue(ArenaStructures.pin(level, store, r, "minecraft:desert_pyramid", mid.getX(), mid.getZ()).ok(), "a pinned pyramid");
            ArenaStructures.editPin(store, r, 0, "tier", "legendary");

            long seed = ArenaTerrain.nextSeed(store, r);
            ArenaTerrain.Job preview = ArenaTerrain.preview(level, r, prof, seed);
            ArenaStructures.Plan one = ArenaStructures.plan(level, r, prof, seed, preview::surfaceAt), two = ArenaStructures.plan(level, r, prof, seed, preview::surfaceAt);
            h.assertTrue(one.placements().size() == two.placements().size(), "the same seed plans the same");
            for (int i = 0; i < one.placements().size(); i++) {
                h.assertTrue(String.valueOf(one.placements().get(i).box()).equals(String.valueOf(two.placements().get(i).box())), "the same boxes (D355)");
            }
            h.assertTrue(one.placements().size() == 2 && one.placements().get(1).entry() == 0 && one.skipped() == 0,
                    "the pin and the random igloo both have a spot: " + one.placements().size() + ", skipped " + one.skipped());
            ArenaStructures.Placement pyramid = one.placements().get(0);
            h.assertTrue(pyramid.pin() == 0 && pyramid.fits(), "the pin fits: " + pyramid.why());
            BoundingBox pb = pyramid.box();

            h.assertTrue(ArenaTerrain.regen(level, store, r, prof.id(), null).ok(), "growing with the previewed seed");
            h.assertTrue(RegionEdits.idProblem(store, r, "st_grow_renamed") != null, "no rename while it regrows (audit)");
            h.assertTrue(ArenaTerrain.nextSeed(store, r) != seed, "the next growth gets a new seed");
            for (int i = 0; i < 400 && ArenaTerrain.regrowing(r); i++) {
                ArenaTerrain.work(level.getServer(), ALL_AT_ONCE);
            }
            h.assertFalse(ArenaTerrain.regrowing(r), "done");

            int chests = 0, filled = 0, spawners = 0;
            BoundingBox scan = ArenaStructures.scanBox(pb);
            for (BlockPos p : BlockPos.betweenClosed(scan.minX(), scan.minY(), scan.minZ(), scan.maxX(), scan.maxY(), scan.maxZ())) {
                BlockEntity be = level.getBlockEntity(p);
                if (be instanceof SpawnerBlockEntity) {
                    spawners++;
                }
                if (be instanceof ChestBlockEntity c) {
                    chests++;
                    boolean any = false;
                    for (int i = 0; i < c.getContainerSize(); i++) {
                        any |= !c.getItem(i).isEmpty();
                    }
                    if (any && !c.saveWithoutMetadata().contains("LootTable")) {
                        filled++;
                    }
                }
            }
            h.assertTrue(chests > 0 && filled == chests, "the pyramid's chests hold Legendary loot, shared (D357): " + filled + " of " + chests);
            h.assertTrue(spawners == 0, "no spawners (D347)");
            BlockPos spot = com.mrgregles.bsp_region_guard.arena.ArenaGuards.spots(r).get(0);
            h.assertTrue(spot != null && level.getBlockEntity(spot.below()) instanceof ChestBlockEntity, "the pin's guards will stand at its chest: " + spot);
            for (ArenaStructures.Placement pl : one.placements()) {
                if (pl.entry() == 0 && pl.fits()) { // the random igloo, when it found a spot: built on the arena's ground
                    int snow = 0;
                    BoundingBox ib = ArenaStructures.scanBox(pl.box());
                    for (BlockPos p : BlockPos.betweenClosed(ib.minX(), ib.minY(), ib.minZ(), ib.maxX(), ib.maxY(), ib.maxZ())) {
                        if (level.getBlockState(p).is(Blocks.SNOW_BLOCK) && r.contains(p)) {
                            snow++;
                        }
                    }
                    h.assertTrue(snow > 10, "the igloo stands in the arena: " + snow + " snow blocks");
                }
            }
            h.assertTrue(level.getBlockState(outside).is(Blocks.GOLD_BLOCK) && level.getBlockState(above).is(Blocks.GLASS), "nothing outside the arena changed");
        } finally {
            ArenaTerrain.clearAll();
            ArenaProfileEdits.delete(name);
            store.remove("st_grow");
        }
        h.succeed();
    }

    /** The world's generator, with all its natural land {@code above} blocks over sea level (under it when negative). */
    private static ChunkGenerator land(ServerLevel level, int above) {
        ChunkGenerator world = level.getChunkSource().getGenerator();
        return new GeneratorView(world) {
            @Override
            public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor heights, RandomState random) {
                return world.getSeaLevel() + above;
            }
        };
    }

    /** What vanilla itself makes of a structure in a chunk over some land. */
    private static StructureStart vanilla(ServerLevel level, ChunkGenerator gen, String id, long seed, BlockPos at) {
        Structure s = level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(new ResourceLocation(id));
        return s.generate(level.registryAccess(), gen, gen.getBiomeSource(), level.getChunkSource().randomState(), level.getStructureManager(), seed,
                new ChunkPos(at), 0, level, b -> true);
    }

    @GameTest(template = EMPTY, batch = "arena_temples")
    public void a_temple_is_the_same_over_low_and_high_natural_land(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        ChunkGenerator low = land(level, -10), high = land(level, 10);
        BlockPos mid = h.absolutePos(new BlockPos(16, 1, 16));
        RegionStore store = RegionStore.get(level);
        try {
            Region r = box(h, "st_land", new BlockPos(0, 1, 0), new BlockPos(32, 30, 32));
            for (String id : List.of("minecraft:desert_pyramid", "minecraft:jungle_pyramid")) {
                for (long seed = 1; seed <= 8; seed++) {
                    h.assertFalse(vanilla(level, low, id, seed, mid).isValid(), id + ": vanilla refuses land under sea level");
                    StructureStart made = vanilla(level, high, id, seed, mid);
                    h.assertTrue(made.isValid(), id + ": vanilla makes it on land over sea level");
                    BoundingBox v = made.getPieces().get(0).getBoundingBox();
                    ArenaStructures.Generated a = ArenaStructures.generate(level, r, id, mid.getX(), mid.getZ(), -1, seed, (x, z) -> mid.getY() + 5, low);
                    ArenaStructures.Generated b = ArenaStructures.generate(level, r, id, mid.getX(), mid.getZ(), -1, seed, (x, z) -> mid.getY() + 5, high);
                    h.assertTrue(a != null && b != null, id + ": made over both");
                    h.assertTrue(a.box().equals(b.box()), id + ": the same box over both: " + a.box() + ", " + b.box());
                    h.assertTrue(b.box().getXSpan() == v.getXSpan() && b.box().getYSpan() == v.getYSpan() && b.box().getZSpan() == v.getZSpan()
                            && a.start().getPieces().get(0).getRotation() == made.getPieces().get(0).getRotation(), id + ": vanilla's own size and turn");
                    h.assertTrue(a.box().minY() == mid.getY() + 5, id + ": on the arena's ground: " + a.box());
                }
            }
        } finally {
            store.remove("st_land");
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = "arena_temples", timeoutTicks = 600)
    public void a_pyramid_and_a_jungle_temple_grow_over_land_under_sea_level(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = RegionStore.get(level);
        String name = "rg test temples";
        ArenaProfileEdits.delete(name);
        try {
            h.assertTrue(ArenaProfileEdits.create(name).ok(), "profile made");
            for (String s : List.of("hills flat", "depth 18", "plants off", "caves off")) {
                h.assertTrue(ArenaProfileEdits.set(level.getServer(), name, s).ok(), s);
            }
            h.assertTrue(ArenaStructures.editRandom(level, ArenaProfiles.get(name).id(), "add", -1, "minecraft:jungle_pyramid").ok(), "a random jungle temple");
            ArenaProfile prof = ArenaProfiles.get(name);
            Region r = box(h, "st_temples", new BlockPos(0, 1, 0), new BlockPos(63, 44, 63));
            BlockPos mid = h.absolutePos(new BlockPos(18, 1, 18)); // a corner, so the jungle temple has room
            h.assertTrue(ArenaStructures.pin(level, store, r, "minecraft:desert_pyramid", mid.getX(), mid.getZ()).ok(), "a pinned pyramid");

            long seed = ArenaTerrain.nextSeed(store, r);
            ArenaTerrain.Job preview = ArenaTerrain.preview(level, r, prof, seed);
            ArenaStructures.Plan low = ArenaStructures.plan(level, r, prof, seed, preview::surfaceAt, land(level, -10));
            ArenaStructures.Plan here = ArenaStructures.plan(level, r, prof, seed, preview::surfaceAt);
            h.assertTrue(low.placements().size() == 2 && low.skipped() == 0 && low.placements().stream().allMatch(ArenaStructures.Placement::fits),
                    "both planned over land under sea level: " + low.placements() + ", skipped " + low.skipped());
            for (int i = 0; i < 2; i++) {
                h.assertTrue(low.placements().get(i).box().equals(here.placements().get(i).box()), "the same spots over this world's own land");
            }

            h.assertTrue(ArenaTerrain.regen(level, store, r, prof.id(), null).ok(), "growing");
            for (int i = 0; i < 400 && ArenaTerrain.regrowing(r); i++) {
                ArenaTerrain.work(level.getServer(), ALL_AT_ONCE);
            }
            h.assertFalse(ArenaTerrain.regrowing(r), "done");
            int sandstone = 0, cobble = 0;
            for (ArenaStructures.Placement pl : low.placements()) {
                BoundingBox b = pl.box();
                for (BlockPos p : BlockPos.betweenClosed(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ())) {
                    if (pl.pin() == 0 && level.getBlockState(p).is(Blocks.SANDSTONE)) {
                        sandstone++;
                    } else if (pl.entry() == 0 && (level.getBlockState(p).is(Blocks.COBBLESTONE) || level.getBlockState(p).is(Blocks.MOSSY_COBBLESTONE))) {
                        cobble++;
                    }
                }
            }
            h.assertTrue(sandstone > 300, "the pyramid stands in its planned box: " + sandstone + " sandstone");
            h.assertTrue(cobble > 200, "the jungle temple stands in its planned box: " + cobble + " cobblestone");
        } finally {
            ArenaTerrain.clearAll();
            ArenaProfileEdits.delete(name);
            store.remove("st_temples");
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void a_pins_guards_are_kept_and_checked(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = RegionStore.get(level);
        Region r = box(h, "st_guards", new BlockPos(2, 1, 2), new BlockPos(20, 10, 20));
        try {
            BlockPos mid = h.absolutePos(new BlockPos(10, 1, 10));
            ArenaStructures.pin(level, store, r, "minecraft:igloo", mid.getX(), mid.getZ());
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.ArenaGuards.edit(level, store, r, 0, "add", "boss random").ok(), "a random boss (D359)");
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.ArenaGuards.edit(level, store, r, 0, "add", "mob minecraft:zombie").ok(), "a mob");
            h.assertFalse(com.mrgregles.bsp_region_guard.arena.ArenaGuards.edit(level, store, r, 0, "add", "mob minecraft:cow").ok(), "only monsters");
            h.assertFalse(com.mrgregles.bsp_region_guard.arena.ArenaGuards.edit(level, store, r, 0, "add", "boss nomod:nobody").ok(), "only bosses offered");
            h.assertFalse(com.mrgregles.bsp_region_guard.arena.ArenaGuards.edit(level, store, r, 0, "count", "1 17").ok(), "at most 16 of one");
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.ArenaGuards.edit(level, store, r, 0, "count", "1 3").ok()
                    && ArenaStructures.pins(r).get(0).guards().get(1).count() == 3, "three zombies");
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.ArenaGuards.edit(level, store, r, 0, "del", "0").ok()
                    && ArenaStructures.pins(r).get(0).guards().size() == 1, "the boss removed");
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.ArenaGuards.standIn("apotheosis:overworld/husk", RandomSource.create(1)).equals("minecraft:husk"),
                    "without Apotheosis a boss is its vanilla mob");
        } finally {
            store.remove("st_guards");
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH, timeoutTicks = 200)
    public void a_battle_brings_the_guards_scaled_and_takes_them_away(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = RegionStore.get(level);
        Region r = box(h, "st_battle", new BlockPos(0, 1, 0), new BlockPos(30, 10, 30));
        for (int x = 0; x <= 30; x++) {
            for (int z = 0; z <= 30; z++) {
                level.setBlock(h.absolutePos(new BlockPos(x, 1, z)), Blocks.STONE.defaultBlockState(), 3);
            }
        }
        r.setFlag(com.mrgregles.bsp_region_guard.flag.Flags.MOB_SPAWNING, com.mrgregles.bsp_region_guard.flag.State.DENY);
        store.touch(r);
        try {
            BlockPos mid = h.absolutePos(new BlockPos(15, 1, 15));
            ArenaStructures.pin(level, store, r, "minecraft:igloo", mid.getX(), mid.getZ());
            ArenaStructures.editPin(store, r, 0, "tier", "epic");
            com.mrgregles.bsp_region_guard.arena.ArenaGuards.edit(level, store, r, 0, "add", "boss minecraft:vindicator");
            com.mrgregles.bsp_region_guard.arena.ArenaGuards.edit(level, store, r, 0, "add", "mob minecraft:zombie");
            com.mrgregles.bsp_region_guard.arena.ArenaGuards.edit(level, store, r, 0, "count", "1 2");
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.Arenas.start(level, store, r, 600).ok(), "a battle");
            List<java.util.UUID> on = com.mrgregles.bsp_region_guard.arena.ArenaGuards.of(r);
            h.assertTrue(on.size() == 3, "a boss and two zombies on duty, even where mob-spawning is denied: " + on.size());
            int zombies = 0, bosses = 0;
            for (java.util.UUID id : on) {
                net.minecraft.world.entity.Entity e = level.getEntity(id);
                h.assertTrue(e instanceof net.minecraft.world.entity.Mob m && m.isPersistenceRequired() && r.contains(e.blockPosition())
                        && e.getPersistentData().contains(com.mrgregles.bsp_region_guard.arena.ArenaGuards.TAG), "a guard that never despawns, in the arena (D349)");
                if (e instanceof net.minecraft.world.entity.monster.Zombie z) {
                    zombies++;
                    h.assertTrue(Math.abs(z.getMaxHealth() - 40) < 0.01 && z.getHealth() == z.getMaxHealth(), "Epic's x2: 40 health, full: " + z.getMaxHealth());
                }
                if (e instanceof net.minecraft.world.entity.monster.Vindicator v) {
                    bosses++;
                    h.assertTrue(v.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST).is(net.minecraft.world.item.Items.DIAMOND_CHESTPLATE),
                            "a stand-in boss in diamond from Epic up");
                }
            }
            h.assertTrue(zombies == 2 && bosses == 1, "two zombies and the vindicator");
            net.minecraft.world.entity.Entity stray = level.getEntity(on.get(1));
            stray.teleportTo(stray.getX() + 13, stray.getY(), stray.getZ());
            com.mrgregles.bsp_region_guard.arena.ArenaGuards.tick(level.getServer());
            h.assertTrue(stray.distanceToSqr(mid.getX() + 0.5, stray.getY(), mid.getZ() + 0.5) <= 12 * 12, "pulled back within 12 blocks");

            net.minecraft.world.entity.monster.Zombie leftover = net.minecraft.world.entity.EntityType.ZOMBIE.create(level);
            leftover.moveTo(mid.getX() + 0.5, mid.getY() + 1, mid.getZ() + 0.5);
            leftover.getPersistentData().putString(com.mrgregles.bsp_region_guard.arena.ArenaGuards.TAG, "gone");
            level.addFreshEntity(leftover);
            h.assertTrue(level.getEntity(leftover.getUUID()) == null, "a guard with no battle to belong to doesn't load");

            com.mrgregles.bsp_region_guard.arena.Arenas.stop(level, store, r);
            for (java.util.UUID id : on) {
                h.assertTrue(level.getEntity(id) == null, "the battle over: the guards are gone (D349)");
            }
            h.assertTrue(com.mrgregles.bsp_region_guard.arena.ArenaGuards.of(r).isEmpty(), "none left on the list");
        } finally {
            Region left = store.get("st_battle");
            if (left != null) {
                com.mrgregles.bsp_region_guard.arena.Arenas.stop(level, store, left);
            }
            store.remove("st_battle");
        }
        h.succeed();
    }
}
