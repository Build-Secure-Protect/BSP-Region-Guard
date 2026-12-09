package com.mrgregles.bsp_region_guard.arena;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.api.Cuboid;
import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionShape;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import com.mrgregles.bsp_region_guard.region.RegionType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Clearable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelWriter;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.TickEvent;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Grows an arena's terrain from a profile (D219 to D224, D230 to D235). Runs as a job over several ticks:
 *
 * <ol>
 *     <li>chunk by chunk: the biomes are set (as {@code /fillbiome} does) and every column inside the arena's shape is
 *     rebuilt from the floor up: ground to a height from Region Guard's own noise, air above. The ground's top comes
 *     from the world's own surface rules for the column's biome (so modded biomes get their own blocks, D231);
 *     under it stone, and deepslate up to the profile's height (D232). Caves are cut when the ground is deep enough
 *     (D233);</li>
 *     <li>chunk by chunk: the biomes' plants, trees and snow cover, through a world that refuses every block outside
 *     the arena (D220);</li>
 *     <li>the players nearby get the new biomes.</li>
 * </ol>
 * Never while a player is inside, and nobody may walk in while it runs (D224).
 */
public final class ArenaTerrain {
    private static final long BUDGET_NS = 15_000_000L;
    private static final int QUIET = 2 | 16; // tell clients, keep neighbours' shapes as they are
    /** Patches are cells about this wide (mock-up default 3). */
    private static final int PATCH = 32;
    private static final int CAVE_ROOF = 6, CAVE_FLOOR = 3;

    /** One regrowth. */
    public static final class Job {
        final ResourceKey<Level> dimension;
        final String arena;
        final Cuboid box;
        final RegionShape shape;
        final ArenaProfile profile;
        final List<Holder<Biome>> biomes;
        final long seed;
        final int floor, top, slateTop;
        final boolean caves;
        final SimplexNoise hills, hills2, cheese, worm1, worm2;
        final List<ChunkPos> chunks = new ArrayList<>();
        final List<ChunkAccess> touched = new ArrayList<>();
        @Nullable
        final java.util.UUID by;
        int phase, chunkIndex, column;
        /** E6: the growth's structures, worked out once the plants are in, built one per step (D356). */
        @Nullable
        ArenaStructures.Plan plan;
        int placed, filled;
        /** X2: the arena's raid points, placed once after the structures. */
        boolean pointsPlaced;
        /** The current chunk's surface, worked out once per chunk (null: the simple palette). */
        @Nullable
        ProtoChunk surface;
        int surfaceFor = -1;
        /** How far up the current chunk's surface was worked out (see {@link ArenaTerrain#surface}). */
        int surfaceShift;
        long blocks;

        Job(ResourceKey<Level> dimension, String arena, Cuboid box, RegionShape shape, ArenaProfile profile, List<Holder<Biome>> biomes, long seed,
            @Nullable java.util.UUID by) {
            this.dimension = dimension;
            this.arena = arena;
            this.box = box;
            this.shape = shape;
            this.profile = profile;
            this.biomes = biomes;
            this.seed = seed;
            this.by = by;
            int depth = Math.max(1, Math.min(profile.depth(), box.sizeY()));
            floor = box.minY();
            top = floor + depth - 1;
            slateTop = floor + Math.min(profile.deepslate(), depth) - 1;
            caves = profile.caves() && depth >= ArenaProfile.CAVE_DEPTH;
            RandomSource r = RandomSource.create(seed);
            hills = new SimplexNoise(r);
            hills2 = new SimplexNoise(r);
            cheese = new SimplexNoise(r);
            worm1 = new SimplexNoise(r);
            worm2 = new SimplexNoise(r);
            for (int cx = box.minX() >> 4; cx <= box.maxX() >> 4; cx++) {
                for (int cz = box.minZ() >> 4; cz <= box.maxZ() >> 4; cz++) {
                    chunks.add(new ChunkPos(cx, cz));
                }
            }
        }

        public boolean inside(int x, int z) {
            return shape.containsColumn(box, x, z);
        }

        /** Done so far, 0 to 100. */
        int percent() {
            int n = chunks.size();
            if (n == 0) {
                return 100;
            }
            double done = phase == 0 ? chunkIndex : phase == 1 ? n + chunkIndex : 2.0 * n;
            if (phase == 2 && plan != null && !plan.placements().isEmpty()) {
                return (int) Math.min(99, 90 + 9.0 * placed / plan.placements().size());
            }
            return (int) Math.min(99, done * 100 / (2.0 * n));
        }

        /** The ground's top in a column (D219): the profile's hills under the depth's top, never below the floor. */
        public int surfaceAt(int x, int z) {
            int depth = top - floor + 1;
            ArenaProfile.Hills h = profile.hills();
            if (h == ArenaProfile.Hills.FLAT || depth < 3) {
                return top;
            }
            double f = 1.0 / h.scale;
            double n = hills.getValue(x * f, z * f) * 0.65 + hills2.getValue(x * f * 2.3, z * f * 2.3) * 0.35; // about -1 to 1
            double v = Math.max(0, Math.min(1, (n + 1) / 2));
            switch (h) {
                case EXTREME -> v = Math.pow(v, 1.6);
                case PLATEAUS -> v = Math.min(1, Math.floor(v * 4) / 3.0);
                case CANYONS -> {
                    double ridge = 1 - Math.abs(n);
                    double t = Math.max(0, Math.min(1, (ridge - 0.78) / 0.17));
                    v = 1 - t * t * (3 - 2 * t);
                }
                default -> {
                }
            }
            int drop = (int) Math.round(h.amp * depth * (1 - v));
            return Math.max(floor + 1, top - drop);
        }

        /** The biome of a column: one for the whole arena, or patches (D221, mock-up default 3). */
        public Holder<Biome> biomeAt(int x, int z) {
            if (biomes.size() == 1) {
                return biomes.get(0);
            }
            int cx = Math.floorDiv(x, PATCH), cz = Math.floorDiv(z, PATCH);
            double best = Double.MAX_VALUE;
            int pick = 0;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    long h = hash(cx + dx, cz + dz);
                    double px = (cx + dx) * PATCH + (h & 31) * PATCH / 32.0, pz = (cz + dz) * PATCH + (h >>> 5 & 31) * PATCH / 32.0;
                    double d = (px - x) * (px - x) + (pz - z) * (pz - z);
                    if (d < best) {
                        best = d;
                        pick = (int) Math.floorMod(h >>> 10, (long) biomes.size());
                    }
                }
            }
            return biomes.get(pick);
        }

        private long hash(int a, int b) {
            long h = seed ^ (a * 0x9E3779B97F4A7C15L) ^ (b * 0xC2B2AE3D27D4EB4FL);
            h ^= h >>> 33;
            h *= 0xff51afd7ed558ccdL;
            h ^= h >>> 33;
            return h & Long.MAX_VALUE;
        }

        /** A cave here (D233): blobs and worm tunnels, under a roof of {@link #CAVE_ROOF} and over {@link #CAVE_FLOOR} solid blocks. */
        boolean cave(int x, int y, int z, int surface) {
            if (!caves || y < floor + CAVE_FLOOR || y > surface - CAVE_ROOF) {
                return false;
            }
            if (cheese.getValue(x / 24.0, y / 14.0, z / 24.0) > 0.62) {
                return true;
            }
            return Math.abs(worm1.getValue(x / 18.0, y / 12.0, z / 18.0)) < 0.07 && Math.abs(worm2.getValue(x / 18.0 + 50, y / 12.0, z / 18.0 - 50)) < 0.07;
        }
    }

    private static final Map<String, Job> JOBS = new LinkedHashMap<>();

    private ArenaTerrain() {
    }

    private static String key(ResourceKey<Level> dimension, String id) {
        return dimension.location() + "|" + id;
    }

    /** The regrowth running for an arena, or null. */
    @Nullable
    public static Job job(Region r) {
        return JOBS.get(key(r.dimension(), r.id()));
    }

    public static boolean regrowing(Region r) {
        return job(r) != null;
    }

    /** True while any arena regrows: the cheap check before the per-move ones. */
    public static boolean anyRegrowing() {
        return !JOBS.isEmpty();
    }

    /** 0 to 100 while regrowing, -1 otherwise. */
    public static int progress(Region r) {
        Job j = job(r);
        return j == null ? -1 : j.percent();
    }

    /** For tests and a server stop. */
    public static void clearAll() {
        JOBS.clear();
    }

    private static RegionEdits.Result ok(String m) {
        return new RegionEdits.Result(true, m);
    }

    private static RegionEdits.Result fail(String m) {
        return new RegionEdits.Result(false, m);
    }

    /** The non-spectator players inside the arena. */
    static List<ServerPlayer> playersInside(ServerLevel level, Region r) {
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer p : level.players()) {
            if (!p.isSpectator() && r.contains(p.blockPosition())) {
                out.add(p);
            }
        }
        return out;
    }

    /**
     * {@code /rg arena regen} and REGENERATE: starts growing the arena's next profile ({@code profileId} null) or the
     * one named. Refused during a battle, while anyone is inside (D224), while it already regrows, or without a profile.
     */
    public static RegionEdits.Result regen(ServerLevel level, RegionStore store, Region r, @Nullable String profileId, @Nullable ServerPlayer by) {
        if (r.type() != RegionType.ARENA) {
            return fail(r.id() + " is not an arena.");
        }
        if (!r.hasCorners()) {
            return fail(r.id() + " has no corners yet.");
        }
        if (Arenas.running(r)) {
            return fail("A battle is running in " + r.id() + ". Stop it first.");
        }
        if (regrowing(r)) {
            return fail(r.id() + " is already regrowing: " + progress(r) + "%.");
        }
        List<ServerPlayer> inside = playersInside(level, r);
        if (!inside.isEmpty()) {
            List<String> names = inside.stream().map(p -> p.getGameProfile().getName()).toList();
            return fail(String.join(" and ", names.size() > 2 ? List.of(String.join(", ", names.subList(0, names.size() - 1)), names.get(names.size() - 1)) : names)
                    + (names.size() == 1 ? " is" : " are") + " in the arena. Terrain never regrows with anyone inside.");
        }
        ArenaProfile p;
        if (profileId != null) {
            p = ArenaProfiles.get(profileId);
            if (p == null) {
                return fail("No profile called " + profileId + ".");
            }
        } else {
            p = ArenaUse.next(r);
            if (p == null) {
                return fail("No terrain profile is ticked for " + r.id() + ". Tick one in PROFILES, or /rg arena use " + r.id() + " <profile> on.");
            }
        }
        List<String> unknown = new ArrayList<>();
        long seed = nextSeed(store, r); // D355: the seed the planner previewed
        List<Holder<Biome>> biomes = biomes(level, p, seed, unknown);
        if (biomes.isEmpty()) {
            return fail("None of " + p.name() + "'s biomes is loaded on this server: " + String.join(", ", unknown) + ".");
        }
        r.typeData().putLong(NEXT_SEED, level.getRandom().nextLong()); // the growth after this one
        store.touch(r);
        clearEntities(level, r);
        Job job = new Job(level.dimension(), r.id(), r.bounds(), r.shape(), p, biomes, seed, by == null ? null : by.getUUID());
        JOBS.put(key(level.dimension(), r.id()), job);
        ArenaChunks.hold(level, r); // D296: the job's chunks stay loaded until it is done
        if (profileId == null) {
            ArenaUse.advance(store, r, p);
        }
        BSPRegionGuard.LOGGER.info("Arena {}: regrowing as {} ({} chunks)", r.id(), p.name(), job.chunks.size());
        return ok("Regrowing " + r.id() + " as " + p.name() + "." + (unknown.isEmpty() ? "" : " Skipped biomes not on this server: " + String.join(", ", unknown) + "."));
    }

    /** The seed of the arena's next growth, kept so the planner's preview is what grows (D355). */
    public static final String NEXT_SEED = "arenaNextSeed";

    /** The seed the arena's next growth will use; one is made and kept the first time. */
    public static long nextSeed(RegionStore store, Region r) {
        if (!r.typeData().contains(NEXT_SEED)) {
            r.typeData().putLong(NEXT_SEED, new java.util.Random().nextLong());
            store.touch(r);
        }
        return r.typeData().getLong(NEXT_SEED);
    }

    /** REROLL in the planner: another seed for the next growth. */
    public static void reroll(RegionStore store, Region r) {
        r.typeData().putLong(NEXT_SEED, new java.util.Random().nextLong());
        store.touch(r);
    }

    /** A profile's biomes loaded here (those missing go to {@code unknown}); with layout ONE, the one the seed picks (D221). */
    static List<Holder<Biome>> biomes(ServerLevel level, ArenaProfile p, long seed, List<String> unknown) {
        Registry<Biome> registry = level.registryAccess().registryOrThrow(Registries.BIOME);
        List<Holder<Biome>> biomes = new ArrayList<>();
        for (String b : p.biomes()) {
            ResourceLocation id = ResourceLocation.tryParse(b);
            var holder = id == null ? null : registry.getHolder(ResourceKey.create(Registries.BIOME, id)).orElse(null);
            if (holder == null) {
                unknown.add(b);
            } else {
                biomes.add(holder);
            }
        }
        if (!biomes.isEmpty() && !p.patches()) { // D221: one of them at random each time
            biomes = List.of(biomes.get(RandomSource.create(seed).nextInt(biomes.size())));
        }
        return biomes;
    }

    /** A growth worked out but not started, for the planner's preview (D355); null when none of its biomes is here. */
    @Nullable
    public static Job preview(ServerLevel level, Region r, ArenaProfile p, long seed) {
        List<Holder<Biome>> biomes = biomes(level, p, seed, new ArrayList<>());
        return biomes.isEmpty() ? null : new Job(level.dimension(), r.id(), r.bounds(), r.shape(), p, biomes, seed, null);
    }

    /** Items, arrows, mobs and the rest inside the arena go first (mock-up default 6); players never. */
    private static void clearEntities(ServerLevel level, Region r) {
        Cuboid b = r.bounds();
        AABB area = new AABB(b.minX(), b.minY(), b.minZ(), b.maxX() + 1, b.maxY() + 1, b.maxZ() + 1);
        for (Entity e : level.getEntities((Entity) null, area, e -> !(e instanceof Player) && r.contains(e.blockPosition()))) {
            e.discard();
        }
    }

    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && !JOBS.isEmpty()) {
            work(event.getServer(), BUDGET_NS);
        }
    }

    public static void onServerStopping(net.minecraftforge.event.server.ServerStoppingEvent event) {
        if (!JOBS.isEmpty()) {
            BSPRegionGuard.LOGGER.warn("Arena terrain: {} regrowth(s) stopped half done by the server stop; run REGENERATE again", JOBS.size());
        }
        JOBS.clear();
    }

    /** Works on the jobs for about {@code budgetNanos}. Public so GameTests can finish a job at once. */
    public static void work(MinecraftServer server, long budgetNanos) {
        long end = System.nanoTime() + budgetNanos;
        while (!JOBS.isEmpty() && System.nanoTime() < end) {
            String k = JOBS.keySet().iterator().next();
            Job j = JOBS.get(k);
            ServerLevel level = server.getLevel(j.dimension);
            Region r = level == null ? null : RegionStore.get(level).get(j.arena);
            if (r == null || r.type() != RegionType.ARENA || !j.box.equals(r.bounds()) || j.shape != r.shape()) {
                JOBS.remove(k); // removed, changed or reshaped meanwhile
                ArenaChunks.release(level, j.dimension, j.arena);
                BSPRegionGuard.LOGGER.warn("Arena terrain: {} changed while regrowing; stopped", j.arena);
                continue;
            }
            try {
                if (step(level, r, j, end)) {
                    JOBS.remove(k);
                    ArenaChunks.release(level, r);
                    finish(level, RegionStore.get(level), r, j);
                }
            } catch (RuntimeException e) {
                JOBS.remove(k);
                ArenaChunks.release(level, r);
                BSPRegionGuard.LOGGER.error("Arena terrain: regrowing {} failed", j.arena, e);
                tell(server, j, "Regrowing " + j.arena + " failed: " + e);
            }
        }
    }

    /** True when the job is done. */
    private static boolean step(ServerLevel level, Region r, Job j, long end) {
        while (System.nanoTime() < end) {
            if (j.phase == 0) {
                if (j.chunkIndex >= j.chunks.size()) {
                    j.phase = 1;
                    j.chunkIndex = 0;
                    j.surface = null;
                    j.surfaceFor = -1;
                    continue;
                }
                ChunkPos cp = j.chunks.get(j.chunkIndex);
                if (j.surfaceFor != j.chunkIndex) { // once per chunk, even when it uses up a tick's time (audit 2026-12-06)
                    LevelChunk chunk = level.getChunk(cp.x, cp.z);
                    setBiomes(level, j, chunk);
                    j.touched.add(chunk);
                    j.surface = surface(level, j, cp);
                    j.surfaceFor = j.chunkIndex;
                    continue; // the time check comes first
                }
                while (j.column < 256 && System.nanoTime() < end) {
                    int x = cp.getMinBlockX() + (j.column & 15), z = cp.getMinBlockZ() + (j.column >> 4);
                    j.column++;
                    if (j.inside(x, z)) {
                        column(level, j, x, z);
                    }
                }
                if (j.column >= 256) {
                    j.column = 0;
                    j.chunkIndex++;
                }
            } else if (j.phase == 1) {
                if (!j.profile.plants() || j.chunkIndex >= j.chunks.size()) {
                    j.phase = 2;
                    continue;
                }
                plants(level, j, j.chunks.get(j.chunkIndex));
                j.chunkIndex++;
            } else {
                // E6: pins, then random structures, one per step (D356)
                if (j.plan == null) {
                    j.plan = ArenaStructures.plan(level, r, j.profile, j.seed, j::surfaceAt);
                    ArenaGuards.clearSpots(r); // part 2: where this growth's pins put their guards
                    RegionStore.get(level).touch(r);
                    continue;
                }
                List<ArenaStructures.Placement> todo = j.plan.placements();
                while (j.placed < todo.size() && !todo.get(j.placed).fits()) {
                    j.placed++;
                }
                if (j.placed >= todo.size()) {
                    if (!j.pointsPlaced) {
                        j.pointsPlaced = true;
                        if (Raids.isExtraction(r)) { // X2: Extraction Chests, gateways and secret doors in the new ground (D387, D409, D410)
                            List<net.minecraft.world.level.levelgen.structure.BoundingBox> boxes = new ArrayList<>();
                            for (ArenaStructures.Placement pl : todo) {
                                if (pl.fits() && pl.box() != null) {
                                    boxes.add(pl.box());
                                }
                            }
                            RaidPoints.place(level, r, boxes);
                            continue;
                        }
                    }
                    return true;
                }
                ArenaStructures.Placement pl = todo.get(j.placed);
                ArenaStructures.Built built = ArenaStructures.build(level, clipped(level, j), r, pl, j.seed + j.placed, j::surfaceAt);
                j.filled += built.filled();
                if (pl.pin() >= 0) {
                    ArenaGuards.setSpot(r, pl.pin(), built.guards());
                    RegionStore.get(level).touch(r);
                }
                j.placed++;
            }
        }
        return false;
    }

    /** The arena's biomes in one chunk, as {@code /fillbiome} sets them: every quart whose middle is inside. */
    private static void setBiomes(ServerLevel level, Job j, LevelChunk chunk) {
        int qMinY = j.box.minY() >> 2, qMaxY = j.box.maxY() >> 2;
        chunk.fillBiomesFromNoise((qx, qy, qz, sampler) -> {
            int x = (qx << 2) + 2, z = (qz << 2) + 2;
            if (qy >= qMinY && qy <= qMaxY && j.inside(x, z)) {
                return j.biomeAt(x, z);
            }
            return chunk.getNoiseBiome(qx, qy, qz);
        }, level.getChunkSource().randomState().sampler());
        chunk.setUnsaved(true);
    }

    /**
     * The world's own surface for this chunk's arena columns (D231): a scratch chunk is filled with the generator's
     * stone to each column's height, given the arena's biomes, and the generator's surface rules are run on it. Null
     * when the world isn't made by the noise generator or the rules fail; the simple palette is used then.
     *
     * <p>The rules only lay a biome's top blocks on ground at or above the world's original surface there, so an arena
     * below it (in a cave, or deep in a test world) would get bare stone. The scratch ground is then worked out higher
     * up, just above the original surface, and copied down ({@link Job#surfaceShift}).</p>
     */
    @Nullable
    private static ProtoChunk surface(ServerLevel level, Job j, ChunkPos cp) {
        if (!(level.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator gen)) {
            return null;
        }
        try {
            Registry<Biome> registry = level.registryAccess().registryOrThrow(Registries.BIOME);
            ProtoChunk proto = new ProtoChunk(cp, UpgradeData.EMPTY, level, registry, null);
            var random = level.getChunkSource().randomState();
            proto.fillBiomesFromNoise((qx, qy, qz, sampler) -> j.biomeAt((qx << 2) + 2, (qz << 2) + 2), random.sampler());
            BlockState stone = gen.generatorSettings().value().defaultBlock();
            int topMax = Integer.MIN_VALUE, original = Integer.MIN_VALUE;
            for (int i = 0; i < 256; i++) {
                int x = cp.getMinBlockX() + (i & 15), z = cp.getMinBlockZ() + (i >> 4);
                if (j.inside(x, z)) {
                    topMax = Math.max(topMax, j.surfaceAt(x, z));
                }
            }
            for (int[] at : new int[][]{{0, 0}, {15, 0}, {0, 15}, {15, 15}, {8, 8}}) {
                original = Math.max(original, gen.getBaseHeight(cp.getMinBlockX() + at[0], cp.getMinBlockZ() + at[1], Heightmap.Types.WORLD_SURFACE_WG, level, random));
            }
            int shift = Math.max(0, Math.min(original + 8 - topMax, level.getMaxBuildHeight() - 1 - topMax));
            j.surfaceShift = shift;
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int i = 0; i < 256; i++) {
                int x = cp.getMinBlockX() + (i & 15), z = cp.getMinBlockZ() + (i >> 4);
                if (!j.inside(x, z)) {
                    continue;
                }
                int s = j.surfaceAt(x, z);
                for (int y = j.floor; y <= s; y++) {
                    proto.setBlockState(pos.set(x, y + shift, z), stone, false);
                }
            }
            Heightmap.primeHeightmaps(proto, EnumSet.of(Heightmap.Types.WORLD_SURFACE_WG, Heightmap.Types.OCEAN_FLOOR_WG));
            BiomeManager biomes = new BiomeManager((qx, qy, qz) -> j.biomeAt((qx << 2) + 2, (qz << 2) + 2), BiomeManager.obfuscateSeed(level.getSeed()));
            gen.buildSurface(proto, new WorldGenerationContext(gen, level), random, level.structureManager(), biomes, registry, Blender.empty());
            return proto;
        } catch (RuntimeException | LinkageError e) {
            BSPRegionGuard.LOGGER.debug("Arena terrain: the world's surface rules could not be used for {}: {}", cp, e.toString());
            return null;
        }
    }

    /** One column inside the arena: ground, layers, caves, then air to the top of the arena. */
    private static void column(ServerLevel level, Job j, int x, int z) {
        int s = j.surfaceAt(x, z);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        ProtoChunk proto = j.surface;
        BlockState fallbackTop = null;
        for (int y = j.floor; y <= j.box.maxY(); y++) {
            pos.set(x, y, z);
            BlockState state;
            if (y > s || j.cave(x, y, z, s)) {
                state = Blocks.AIR.defaultBlockState();
            } else {
                BlockState made = proto == null ? null : proto.getBlockState(new BlockPos(x, y + j.surfaceShift, z));
                if (made != null && !made.isAir() && !made.is(Blocks.STONE) && !made.is(Blocks.DEEPSLATE) && !made.is(Blocks.BEDROCK) && made.getFluidState().isEmpty()) {
                    state = made; // the biome's own ground from the surface rules
                } else if (proto == null && y > s - 4) {
                    if (fallbackTop == null) {
                        fallbackTop = sandy(j.biomeAt(x, z)) ? Blocks.SAND.defaultBlockState() : Blocks.GRASS_BLOCK.defaultBlockState();
                    }
                    state = y == s ? fallbackTop : fallbackTop.is(Blocks.SAND) ? Blocks.SAND.defaultBlockState() : Blocks.DIRT.defaultBlockState();
                } else {
                    state = y <= j.slateTop ? Blocks.DEEPSLATE.defaultBlockState() : Blocks.STONE.defaultBlockState(); // D232
                }
            }
            BlockEntity be = level.getBlockEntity(pos);
            if (be != null) {
                Clearable.tryClear(be);
            }
            if (level.getBlockState(pos) != state) {
                level.setBlock(pos, state, QUIET);
                j.blocks++;
            }
        }
    }

    private static boolean sandy(Holder<Biome> b) {
        return b.is(BiomeTags.IS_BEACH) || b.is(Biomes.DESERT) || b.is(BiomeTags.IS_BADLANDS);
    }

    /**
     * The biomes' plants, trees and snow cover in one chunk (D220), placed as the game places them, through a world
     * that refuses every block outside the arena's shape and height, so nothing grows past the edge.
     */
    private static void plants(ServerLevel level, Job j, ChunkPos cp) {
        Set<Holder<Biome>> here = new LinkedHashSet<>();
        for (int i = 0; i < 256; i++) { // every column (audit: a diagonal missed an edge chunk's inside and some patches)
            int x = cp.getMinBlockX() + (i & 15), z = cp.getMinBlockZ() + (i >> 4);
            if (j.inside(x, z)) {
                here.add(j.biomeAt(x, z));
            }
        }
        if (here.isEmpty()) {
            return;
        }
        WorldGenLevel clipped = clipped(level, j);
        var generator = level.getChunkSource().getGenerator();
        WorldgenRandom random = new WorldgenRandom(new LegacyRandomSource(j.seed));
        long decoration = random.setDecorationSeed(j.seed, cp.getMinBlockX(), cp.getMinBlockZ());
        BlockPos origin = new BlockPos(cp.getMinBlockX(), level.getMinBuildHeight(), cp.getMinBlockZ());
        int[] steps = {GenerationStep.Decoration.VEGETAL_DECORATION.ordinal(), GenerationStep.Decoration.TOP_LAYER_MODIFICATION.ordinal()};
        Set<PlacedFeature> done = new java.util.HashSet<>();
        for (int step : steps) {
            int index = 0;
            for (Holder<Biome> biome : here) {
                List<HolderSet<PlacedFeature>> features = biome.value().getGenerationSettings().features();
                if (step >= features.size()) {
                    continue;
                }
                for (Holder<PlacedFeature> f : features.get(step)) {
                    if (!done.add(f.value())) {
                        continue;
                    }
                    random.setFeatureSeed(decoration, index++, step);
                    try {
                        f.value().placeWithBiomeCheck(clipped, generator, random, origin);
                    } catch (RuntimeException | LinkageError e) {
                        BSPRegionGuard.LOGGER.debug("Arena terrain: a feature of {} failed in {}: {}", biome.unwrapKey().map(Object::toString).orElse("?"), j.arena, e.toString());
                    }
                }
            }
        }
    }

    /** The world, but every block change outside the arena (shape and height) is refused. */
    static WorldGenLevel clipped(ServerLevel level, Job j) {
        return (WorldGenLevel) Proxy.newProxyInstance(WorldGenLevel.class.getClassLoader(), new Class<?>[]{WorldGenLevel.class}, (proxy, method, args) -> {
            Class<?> declared = method.getDeclaringClass();
            if (declared == Object.class) {
                return switch (method.getParameterCount()) {
                    case 0 -> method.getName().equals("hashCode") ? System.identityHashCode(proxy) : "ArenaTerrain clipped " + level;
                    default -> proxy == args[0];
                };
            }
            if (args != null && args.length == 3 && args[0] instanceof Heightmap.Types type && method.getReturnType() == int.class
                    && args[1] instanceof Integer x && args[2] instanceof Integer z) {
                // the arena's own ground, even under a roof or deep underground; outside it, above the arena, so a tree
                // there is refused whole instead of leaving its leaves inside (audit)
                return j.inside(x, z) ? height(level, j, type, x, z) : j.box.maxY() + 2;
            }
            if (args != null && args.length > 0 && args[0] instanceof BlockPos at && method.getName().equals("scheduleTick")
                    && (at.getY() < j.floor || at.getY() > j.box.maxY() || !j.inside(at.getX(), at.getZ()))) {
                return null; // audit: no fluid or block ticks outside the arena from what grows in it
            }
            if (args != null && args.length == 2 && args[0] instanceof Heightmap.Types type && args[1] instanceof BlockPos at
                    && method.getReturnType() == BlockPos.class) {
                int y = j.inside(at.getX(), at.getZ()) ? height(level, j, type, at.getX(), at.getZ()) : j.box.maxY() + 2;
                return new BlockPos(at.getX(), y, at.getZ()); // the same, as a position (E6: pyramids, huts)
            }
            if (args != null && args.length > 0 && args[0] instanceof BlockPos pos && method.getReturnType() == boolean.class
                    && (declared == LevelWriter.class || declared == WorldGenLevel.class)) {
                if (pos.getY() < j.floor || pos.getY() > j.box.maxY() || !j.inside(pos.getX(), pos.getZ())) {
                    return false; // setBlock, removeBlock, destroyBlock and ensureCanWrite outside the arena
                }
            }
            try {
                return method.invoke(level, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        });
    }

    /** A heightmap's answer inside the arena: one above the highest block the heightmap counts, from the arena's top down. */
    private static int height(ServerLevel level, Job j, Heightmap.Types type, int x, int z) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int y = j.box.maxY(); y >= j.floor; y--) {
            if (type.isOpaque().test(level.getBlockState(pos.set(x, y, z)))) {
                return y + 1;
            }
        }
        return j.floor;
    }

    private static void finish(ServerLevel level, RegionStore store, Region r, Job j) {
        level.getChunkSource().chunkMap.resendBiomesForChunks(j.touched);
        ArenaUse.grown(store, r, j.profile);
        BSPRegionGuard.LOGGER.info("Arena {}: regrown as {} ({} blocks changed)", r.id(), j.profile.name(), j.blocks);
        String built = "";
        if (j.plan != null) {
            long n = j.plan.placements().stream().filter(ArenaStructures.Placement::fits).count();
            long missed = j.plan.placements().size() - n + j.plan.skipped();
            built = n == 0 && missed == 0 ? "" : " " + n + (n == 1 ? " structure" : " structures") + " (" + j.filled + (j.filled == 1 ? " chest" : " chests") + ")"
                    + (missed > 0 ? ", " + missed + " that didn't fit" : "") + ".";
        }
        tell(level.getServer(), j, r.id() + " regrown as " + j.profile.name() + "." + built);
    }

    private static void tell(MinecraftServer server, Job j, String text) {
        ServerPlayer p = j.by == null ? null : server.getPlayerList().getPlayer(j.by);
        if (p != null) {
            p.displayClientMessage(Component.literal(text), false);
        }
    }
}
