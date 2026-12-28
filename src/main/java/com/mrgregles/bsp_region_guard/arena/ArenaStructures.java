package com.mrgregles.bsp_region_guard.arena;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.api.Cuboid;
import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionShape;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import com.mrgregles.bsp_region_guard.region.RegionType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.SinglePieceStructure;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntBinaryOperator;

/**
 * Structures in arena terrain (E6 part 1: D342 to D347, D354 to D357). A terrain profile lists random structures
 * ({@link ArenaProfile#structures()}); an arena keeps its pins ({@code arenaPins}: a structure at an exact spot, its
 * turn, loot tier, the profiles it grows with, and its guards for part 2). After the terrain grows, the pins go in, then
 * the random ones at spots rolled from the growth's seed, so the planner's preview shows exactly what will grow (D355).
 *
 * <p>A structure is generated as {@code /place structure} does, then moved so it stands on the arena's ground (one
 * that was all underground goes just under the ground), and goes in only where its whole box fits inside the arena's
 * shape and height (D343, D356). It is built through the arena-only world the plants use, so nothing lands outside.
 * Its plants and trees in the way are cleared first; its mob spawners are removed and its chests get its tier's loot
 * (D347, D357).
 */
public final class ArenaStructures {
    public static final String PINS = "arenaPins";
    public static final int MAX_PINS = 24, MAX_GUARDS = 8;
    /** Random structures keep this far from pins and from each other (D356). */
    public static final int GAP = 4;
    /** Spots tried for each random structure. */
    private static final int TRIES = 12;
    /** Blocks of ground left over a structure that was all underground. */
    private static final int ROOF = 3;
    /**
     * Structure generations a plan may try for its random structures, and for each pin (audit: a big list that never
     * fits must not freeze the server). A count, never a time, so the preview and the growth of a seed still match.
     */
    static final int RANDOM_BUDGET = 64, PIN_TRIES = 8;

    /** A guard entry of a pin (part 2): an Apotheosis boss ({@code boss}, its kind or {@code random}) or a mob ({@code mob}, an entity id), and how many. */
    public record Guard(String kind, String id, int count) {
        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("kind", kind);
            t.putString("id", id);
            t.putInt("count", count);
            return t;
        }

        static Guard load(CompoundTag t) {
            return new Guard(t.getString("kind"), t.getString("id"), Math.max(1, t.getInt("count")));
        }
    }

    /** A pinned structure (D344): where its middle goes, its turn (0 to 3 quarter turns, -1 random), tier, profiles (empty: all) and guards. */
    public record Pin(String structure, int x, int z, int turn, String tier, List<String> profiles, List<Guard> guards) {
        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("structure", structure);
            t.putInt("x", x);
            t.putInt("z", z);
            t.putInt("turn", turn);
            t.putString("tier", tier);
            ListTag p = new ListTag();
            profiles.forEach(s -> p.add(StringTag.valueOf(s)));
            t.put("profiles", p);
            ListTag g = new ListTag();
            guards.forEach(x -> g.add(x.save()));
            t.put("guards", g);
            return t;
        }

        static Pin load(CompoundTag t) {
            List<String> profiles = new ArrayList<>();
            for (Tag x : t.getList("profiles", Tag.TAG_STRING)) {
                profiles.add(x.getAsString());
            }
            List<Guard> guards = new ArrayList<>();
            for (Tag x : t.getList("guards", Tag.TAG_COMPOUND)) {
                guards.add(Guard.load((CompoundTag) x));
            }
            return new Pin(t.getString("structure"), t.getInt("x"), t.getInt("z"), t.contains("turn") ? t.getInt("turn") : -1, t.getString("tier"),
                    List.copyOf(profiles), List.copyOf(guards));
        }

        boolean growsWith(String profileId) {
            return profiles.isEmpty() || profiles.contains(profileId);
        }

        Pin with(int x, int z, int turn, String tier) {
            return new Pin(structure, x, z, turn, tier, profiles, guards);
        }
    }

    /**
     * One structure of a growth: from pin {@code pin} (else -1) or random entry {@code entry} (else -1), its box once
     * moved, whether it fits (and why not), and the generated structure ready to build (null when it could not be).
     */
    public record Placement(String structure, String tier, int pin, int entry, @Nullable BoundingBox box, boolean fits, String why,
                            @Nullable StructureStart start) {
    }

    /** A generated structure ready to build, and the box it will take (for one that places itself on the ground while built, where it will land). */
    public record Generated(StructureStart start, BoundingBox box) {
    }

    /** A growth's plan: the placements that fit and those that don't, and how many random structures found no spot. */
    public record Plan(List<Placement> placements, int skipped) {
    }

    private ArenaStructures() {
    }

    // ------------------------------------------------------------------ pins (the planner)

    public static List<Pin> pins(Region r) {
        List<Pin> out = new ArrayList<>();
        for (Tag t : r.typeData().getList(PINS, Tag.TAG_COMPOUND)) {
            out.add(Pin.load((CompoundTag) t));
        }
        return out;
    }

    private static void savePins(RegionStore store, Region r, List<Pin> pins) {
        ListTag list = new ListTag();
        pins.forEach(p -> list.add(p.save()));
        if (list.isEmpty()) {
            r.typeData().remove(PINS);
        } else {
            r.typeData().put(PINS, list);
        }
        store.touch(r);
    }

    private static RegionEdits.Result fail(String m) {
        return new RegionEdits.Result(false, m);
    }

    private static RegionEdits.Result ok(String m) {
        return new RegionEdits.Result(true, m);
    }

    /** Whether a structure id is one of the server's structures. */
    public static boolean known(ServerLevel level, String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl != null && level.registryAccess().registryOrThrow(Registries.STRUCTURE).containsKey(rl);
    }

    /** + PIN: a structure with its middle at (x, z), turned at random, Common loot, every profile, no guards. */
    public static RegionEdits.Result pin(ServerLevel level, RegionStore store, Region r, String structure, int x, int z) {
        if (r.type() != RegionType.ARENA || !r.hasCorners()) {
            return fail(r.id() + " is not an arena with corners.");
        }
        if (!known(level, structure)) {
            return fail("No structure " + structure + " on this server.");
        }
        if (!r.shape().containsColumn(r.bounds(), x, z)) {
            return fail("Pins go inside the arena.");
        }
        List<Pin> pins = pins(r);
        if (pins.size() >= MAX_PINS) {
            return fail(r.name() + " has " + MAX_PINS + " pins already.");
        }
        pins.add(new Pin(structure, x, z, -1, ArenaLoot.KEYS.get(0), List.of(), List.of()));
        savePins(store, r, pins);
        return ok(structure + " pinned at " + x + " " + z + ".");
    }

    /** MOVE, TURN and LOOT on a pin's card, and UNPIN: {@code move x z}, {@code turn -1..3}, {@code tier key}, {@code only profile|""}, {@code del}. */
    public static RegionEdits.Result editPin(RegionStore store, Region r, int index, String what, String value) {
        List<Pin> pins = pins(r);
        if (index < 0 || index >= pins.size()) {
            return fail(r.name() + " has no pin " + (index + 1) + ".");
        }
        Pin p = pins.get(index);
        String[] v = value.trim().split("\\s+");
        switch (what) {
            case "move" -> {
                Integer x = number(v[0]), z = v.length > 1 ? number(v[1]) : null;
                if (x == null || z == null || !r.shape().containsColumn(r.bounds(), x, z)) {
                    return fail("Pins go inside the arena.");
                }
                pins.set(index, p.with(x, z, p.turn(), p.tier()));
            }
            case "turn" -> {
                Integer t = number(v[0]);
                if (t == null || t < -1 || t > 3) {
                    return fail("A turn is 0, 90, 180 or 270 degrees, or random.");
                }
                pins.set(index, p.with(p.x(), p.z(), t, p.tier()));
            }
            case "tier" -> {
                if (!ArenaLoot.KEYS.contains(v[0])) {
                    return fail("No loot tier " + v[0] + ".");
                }
                pins.set(index, p.with(p.x(), p.z(), p.turn(), v[0]));
            }
            case "only" -> pins.set(index, new Pin(p.structure(), p.x(), p.z(), p.turn(), p.tier(),
                    value.isBlank() ? List.of() : List.of(value.trim()), p.guards())); // D354: every profile, or this one only
            case "del" -> pins.remove(index);
            default -> {
                return fail("A pin can move, turn, change tier or be unpinned.");
            }
        }
        if (what.equals("del")) {
            ArenaGuards.pinRemoved(r, index); // audit: the other pins' guard spots keep to their pins
        } else if (what.equals("move")) {
            ArenaGuards.dropSpot(r, index); // moved: its old spot no longer holds its structure
        }
        savePins(store, r, pins);
        return ok(what.equals("del") ? p.structure() + " unpinned." : p.structure() + " changed.");
    }

    /** A pin's guards, from the planner ({@link ArenaGuards#edit}). */
    static void setGuards(RegionStore store, Region r, int index, List<Guard> guards) {
        List<Pin> pins = pins(r);
        Pin p = pins.get(index);
        pins.set(index, new Pin(p.structure(), p.x(), p.z(), p.turn(), p.tier(), p.profiles(), List.copyOf(guards)));
        savePins(store, r, pins);
    }

    /** + RANDOM and the random list's count, tier and remove, on a profile (D354). */
    public static RegionEdits.Result editRandom(ServerLevel level, String profileId, String what, int index, String value) {
        ArenaProfile p = ArenaProfiles.get(profileId);
        if (p == null) {
            return fail("No profile " + profileId + ".");
        }
        List<ArenaProfile.RandomStructure> list = new ArrayList<>(p.structures());
        String v = value.trim();
        switch (what) {
            case "add" -> {
                if (!known(level, v)) {
                    return fail("No structure " + v + " on this server.");
                }
                if (list.size() >= ArenaProfile.MAX_STRUCTURES) {
                    return fail(p.name() + " lists " + ArenaProfile.MAX_STRUCTURES + " structures already.");
                }
                list.add(new ArenaProfile.RandomStructure(v, 1, ArenaLoot.KEYS.get(0)));
            }
            case "count", "tier", "del" -> {
                if (index < 0 || index >= list.size()) {
                    return fail(p.name() + " has no random structure " + (index + 1) + ".");
                }
                ArenaProfile.RandomStructure e = list.get(index);
                if (what.equals("del")) {
                    list.remove(index);
                } else if (what.equals("count")) {
                    Integer n = number(v);
                    if (n == null || n < 1 || n > ArenaProfile.MAX_COUNT) {
                        return fail("From 1 to " + ArenaProfile.MAX_COUNT + " of one structure.");
                    }
                    list.set(index, new ArenaProfile.RandomStructure(e.structure(), n, e.tier()));
                } else {
                    if (!ArenaLoot.KEYS.contains(v)) {
                        return fail("No loot tier " + v + ".");
                    }
                    list.set(index, new ArenaProfile.RandomStructure(e.structure(), e.count(), v));
                }
            }
            default -> {
                return fail("Random structures: add, count, tier or del.");
            }
        }
        if (!ArenaProfiles.save(p.withStructures(list), p.id())) {
            return fail("The profile could not be saved; see the server log.");
        }
        return ok(p.name() + "'s random structures changed.");
    }

    @Nullable
    private static Integer number(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ planning a growth

    /**
     * What a growth of {@code profile} with {@code seed} builds (D355, D356): the pins that grow with the profile, then
     * the profile's random structures at spots rolled from the seed. {@code surface} gives the ground's top block in a
     * column, as the terrain will have it.
     */
    public static Plan plan(ServerLevel level, Region r, ArenaProfile profile, long seed, IntBinaryOperator surface) {
        return plan(level, r, profile, seed, surface, level.getChunkSource().getGenerator());
    }

    /** As above, over the natural land {@code gen} makes (the GameTests plan over land of their own). */
    public static Plan plan(ServerLevel level, Region r, ArenaProfile profile, long seed, IntBinaryOperator surface, ChunkGenerator gen) {
        List<Placement> out = new ArrayList<>();
        List<BoundingBox> taken = new ArrayList<>();
        List<Pin> pins = pins(r);
        for (int i = 0; i < pins.size(); i++) {
            Pin p = pins.get(i);
            if (!p.growsWith(profile.id())) {
                continue;
            }
            Generated g = generate(level, r, p.structure(), p.x(), p.z(), p.turn(), seed ^ (0x51ED27L * (i + 1)), surface, new int[]{PIN_TRIES}, gen);
            if (g == null) {
                out.add(new Placement(p.structure(), p.tier(), i, -1, null, false, "can't be made here", null));
                continue;
            }
            BoundingBox box = g.box();
            String why = fitProblem(r, box);
            out.add(new Placement(p.structure(), p.tier(), i, -1, box, why == null, why == null ? "" : why, why == null ? g.start() : null));
            if (why == null) {
                taken.add(box);
            }
        }
        RandomSource rnd = RandomSource.create(seed ^ 0x5EEDL);
        Cuboid b = r.bounds();
        int skipped = 0;
        int[] budget = {RANDOM_BUDGET};
        List<ArenaProfile.RandomStructure> list = profile.structures();
        for (int k = 0; k < list.size(); k++) {
            ArenaProfile.RandomStructure e = list.get(k);
            for (int c = 0; c < e.count(); c++) {
                boolean placed = false;
                for (int t = 0; t < TRIES && !placed && budget[0] > 0; t++) {
                    int x = b.minX() + GAP + rnd.nextInt(Math.max(1, b.sizeX() - 2 * GAP)), z = b.minZ() + GAP + rnd.nextInt(Math.max(1, b.sizeZ() - 2 * GAP));
                    long s0 = rnd.nextLong();
                    if (!r.shape().containsColumn(b, x, z)) {
                        continue;
                    }
                    Generated g = generate(level, r, e.structure(), x, z, -1, s0, surface, budget, gen);
                    if (g == null) {
                        continue;
                    }
                    BoundingBox box = g.box();
                    if (fitProblem(r, box) != null || clashes(box, taken)) {
                        continue;
                    }
                    out.add(new Placement(e.structure(), e.tier(), -1, k, box, true, "", g.start()));
                    taken.add(box);
                    placed = true;
                }
                if (!placed) {
                    skipped++;
                }
            }
        }
        return new Plan(List.copyOf(out), skipped);
    }

    private static boolean clashes(BoundingBox box, List<BoundingBox> taken) {
        BoundingBox grown = box.inflatedBy(GAP);
        for (BoundingBox t : taken) {
            if (grown.intersects(t)) {
                return true;
            }
        }
        return false;
    }

    /** Why a structure with this box can't go in the arena, or null when its whole box fits inside (D343, D356). */
    @Nullable
    static String fitProblem(Region r, BoundingBox box) {
        Cuboid b = r.bounds();
        if (box.minY() < b.minY() || box.maxY() > b.maxY()) {
            return "too tall or too deep for the arena (" + box.getYSpan() + " high)";
        }
        RegionShape shape = r.shape();
        int[][] corners = {{box.minX(), box.minZ()}, {box.maxX(), box.minZ()}, {box.minX(), box.maxZ()}, {box.maxX(), box.maxZ()},
                {(box.minX() + box.maxX()) / 2, box.minZ()}, {(box.minX() + box.maxX()) / 2, box.maxZ()}, {box.minX(), (box.minZ() + box.maxZ()) / 2},
                {box.maxX(), (box.minZ() + box.maxZ()) / 2}};
        for (int[] c : corners) {
            if (!shape.containsColumn(b, c[0], c[1])) {
                return "doesn't fit at this spot (" + box.getXSpan() + " by " + box.getZSpan() + ")";
            }
        }
        return null;
    }

    /** Whether a piece sets its own height from the ground while built (it must not be moved up or down before). */
    static boolean findsGround(StructurePiece p) {
        return p instanceof net.minecraft.world.level.levelgen.structure.ScatteredFeaturePiece
                || p instanceof net.minecraft.world.level.levelgen.structure.structures.IglooPieces.IglooPiece
                || p instanceof net.minecraft.world.level.levelgen.structure.structures.ShipwreckPieces.ShipwreckPiece
                || p instanceof net.minecraft.world.level.levelgen.structure.structures.OceanRuinPieces.OceanRuinPiece;
    }

    /** The box of a generated structure, from its pieces (never the start's cached box, which would be stale once moved). */
    static BoundingBox boxOf(StructureStart s) {
        BoundingBox out = null;
        for (StructurePiece p : s.getPieces()) {
            BoundingBox b = p.getBoundingBox();
            out = out == null ? new BoundingBox(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()) : out.encapsulate(b);
        }
        return out;
    }

    /**
     * Generates structure {@code id} as {@code /place structure} does and moves it so its middle is at (x, z) on the
     * arena's ground: an underground structure just under the ground. A jigsaw structure (the pack's mods: Structory,
     * YUNG's, Towns and Towers) is moved up or down to the ground here; any other (vanilla's pyramids, igloos, huts) finds
     * the ground itself while it is built, through the arena-only world, so only its box is moved to say where it will
     * land. With {@code turn} 0 to 3, seeds are tried until its first piece faces that way. Null when it can't be made here.
     */
    @Nullable
    public static Generated generate(ServerLevel level, Region r, String id, int x, int z, int turn, long seed, IntBinaryOperator surface) {
        return generate(level, r, id, x, z, turn, seed, surface, level.getChunkSource().getGenerator());
    }

    /** As above, over the natural land {@code gen} makes (the GameTests bring land of their own). */
    @Nullable
    public static Generated generate(ServerLevel level, Region r, String id, int x, int z, int turn, long seed, IntBinaryOperator surface, ChunkGenerator gen) {
        return generate(level, r, id, x, z, turn, seed, surface, new int[]{PIN_TRIES}, gen);
    }

    /**
     * As above, each generation attempt taken from {@code budget[0]}; none left, null. A desert pyramid or jungle temple
     * is made whether or not the natural land is under sea level: vanilla only asks to say yes or no, so its box and
     * height are the same either way (B53).
     */
    @Nullable
    static Generated generate(ServerLevel level, Region r, String id, int x, int z, int turn, long seed, IntBinaryOperator surface, int[] budget,
                              ChunkGenerator gen) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        Registry<Structure> reg = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        Structure structure = rl == null ? null : reg.get(rl);
        if (structure == null) {
            return null;
        }
        ChunkGenerator land = structure instanceof SinglePieceStructure ? GeneratorView.dry(gen) : gen;
        RandomState rs = level.getChunkSource().randomState();
        for (int t = 0; t < (turn < 0 ? 4 : 24) && budget[0] > 0; t++) {
            budget[0]--;
            StructureStart s;
            try {
                s = structure.generate(level.registryAccess(), land, land.getBiomeSource(), rs, level.getStructureManager(), seed + t * 0x9E3779B97F4A7C15L,
                        new ChunkPos(x >> 4, z >> 4), 0, level, b -> true);
            } catch (RuntimeException | LinkageError e) {
                BSPRegionGuard.LOGGER.debug("Arena structures: {} could not be generated: {}", id, e.toString());
                return null;
            }
            if (!s.isValid() || s.getPieces().isEmpty()) {
                continue;
            }
            if (turn >= 0 && s.getPieces().get(0).getRotation() != Rotation.values()[turn]) {
                continue;
            }
            BoundingBox box = boxOf(s);
            int cx = (box.minX() + box.maxX()) / 2, cz = (box.minZ() + box.maxZ()) / 2;
            int genGround = gen.getBaseHeight(cx, cz, Heightmap.Types.WORLD_SURFACE_WG, level, rs);
            int ground = surface.applyAsInt(x, z) + 1;
            int dy = box.maxY() < genGround - 2 ? ground - ROOF - 1 - box.maxY() : ground - genGround; // all underground: just under the ground
            int dx = x - cx, dz = z - cz;
            // vanilla's pyramids, huts, igloo, shipwrecks and ocean ruins find the ground themselves while built; everything
            // else (jigsaw structures, ruined portals, ...) is moved onto the arena's ground here (audit)
            boolean selfPlacing = s.getPieces().stream().allMatch(ArenaStructures::findsGround);
            for (StructurePiece p : s.getPieces()) {
                p.move(dx, selfPlacing ? 0 : dy, dz);
            }
            BoundingBox moved = boxOf(s);
            if (!selfPlacing) {
                return new Generated(s, moved);
            }
            // it sets itself on the ground while built: its top piece's floor lands on the ground (vanilla's igloo, pyramids, huts)
            StructurePiece top = s.getPieces().get(0);
            for (StructurePiece p : s.getPieces()) {
                if (p.getBoundingBox().maxY() > top.getBoundingBox().maxY()) {
                    top = p;
                }
            }
            return new Generated(s, moved.moved(0, surface.applyAsInt(x, z) - top.getBoundingBox().minY(), 0));
        }
        return null;
    }

    // ------------------------------------------------------------------ building

    /** What building a structure did: the containers filled, and where its guards will stand (its best chest, or its middle). */
    record Built(int filled, BlockPos guards) {
    }

    /**
     * Builds one placement through the arena-only world: plants and trees above the ground in its box go first; then
     * its pieces, chunk by chunk; then its spawners go and its containers get the tier's loot.
     */
    static Built build(ServerLevel level, WorldGenLevel clipped, Region r, Placement pl, long seed, IntBinaryOperator surface) {
        StructureStart s = pl.start();
        BoundingBox box = pl.box();
        if (s == null || box == null) {
            return new Built(0, BlockPos.ZERO);
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = box.minX(); x <= box.maxX(); x++) {
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                int top = surface.applyAsInt(x, z);
                for (int y = Math.max(top + 1, box.minY()); y <= box.maxY(); y++) {
                    if (!level.getBlockState(pos.set(x, y, z)).isAir()) {
                        clipped.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
                    }
                }
            }
        }
        ChunkGenerator gen = level.getChunkSource().getGenerator();
        RandomSource random = RandomSource.create(seed);
        for (int cx = box.minX() >> 4; cx <= box.maxX() >> 4; cx++) {
            for (int cz = box.minZ() >> 4; cz <= box.maxZ() >> 4; cz++) {
                ChunkPos cp = new ChunkPos(cx, cz);
                BoundingBox chunkBox = new BoundingBox(cp.getMinBlockX(), level.getMinBuildHeight(), cp.getMinBlockZ(), cp.getMaxBlockX(), level.getMaxBuildHeight(),
                        cp.getMaxBlockZ());
                try {
                    s.placeInChunk(clipped, level.structureManager(), gen, random, chunkBox, cp);
                } catch (RuntimeException | LinkageError e) {
                    BSPRegionGuard.LOGGER.warn("Arena structures: part of {} failed in {}: {}", pl.structure(), r.id(), e.toString());
                }
            }
        }
        ArenaLoot.Tier tier = ArenaLoot.tier(pl.tier());
        int filled = 0;
        List<BlockPos> containers = new ArrayList<>();
        BoundingBox scan = scanBox(box);
        for (int cx = scan.minX() >> 4; cx <= scan.maxX() >> 4; cx++) {
            for (int cz = scan.minZ() >> 4; cz <= scan.maxZ() >> 4; cz++) {
                for (BlockEntity be : List.copyOf(level.getChunk(cx, cz).getBlockEntities().values())) { // a copy: removing a spawner changes the map (audit)
                    BlockPos p = be.getBlockPos();
                    if (scan.isInside(p) && r.contains(p)) {
                        if (be instanceof SpawnerBlockEntity) {
                            level.setBlock(p, Blocks.AIR.defaultBlockState(), 2); // D347
                        } else {
                            containers.add(p.immutable());
                        }
                    }
                }
            }
        }
        BlockPos mid = new BlockPos((box.minX() + box.maxX()) / 2, surface.applyAsInt((box.minX() + box.maxX()) / 2, (box.minZ() + box.maxZ()) / 2) + 1,
                (box.minZ() + box.maxZ()) / 2);
        BlockPos best = null;
        for (BlockPos p : containers) {
            if (ArenaLoot.fill(level, p, tier, random)) {
                filled++;
                RaidPoints.maybeAddKey(level, r, p, tier, random); // X2: Raid Keys in Epic loot and up (D410)
                if (best == null || p.distSqr(mid) < best.distSqr(mid)) {
                    best = p; // the guards keep to the chest nearest the structure's middle (D349)
                }
            }
        }
        return new Built(filled, best == null ? mid : best.above());
    }

    /**
     * Where a built structure's spawners and containers are looked for: its box and a little around, and 16 blocks up
     * and down, since some pieces build past their own box (the desert pyramid's hidden room is under it).
     */
    public static BoundingBox scanBox(BoundingBox box) {
        return new BoundingBox(box.minX() - 2, box.minY() - 16, box.minZ() - 2, box.maxX() + 2, box.maxY() + 16, box.maxZ() + 2);
    }

    /** The structures a world offers, sorted, with the ones that suit arenas first (D342). */
    public static List<String> catalogue(ServerLevel level) {
        List<String> fit = new ArrayList<>(), rest = new ArrayList<>();
        for (ResourceLocation id : level.registryAccess().registryOrThrow(Registries.STRUCTURE).keySet()) {
            (fitsArenas(id.toString()) ? fit : rest).add(id.toString());
        }
        fit.sort(null);
        rest.sort(null);
        List<String> out = new ArrayList<>(fit);
        out.addAll(rest);
        return out;
    }

    /** The survey's list of structures that suit an arena (E6 survey, 2026-12-07); any other may still be picked. */
    public static boolean fitsArenas(String id) {
        String s = id.toLowerCase(Locale.ROOT);
        String ns = s.contains(":") ? s.substring(0, s.indexOf(':')) : "minecraft", path = s.substring(s.indexOf(':') + 1);
        return switch (ns) {
            case "structory", "structory_towers", "betterdungeons", "betterwitchhuts", "betterdeserttemples", "betterjungletemples" -> true;
            case "terralith" -> !path.contains("village") && !path.startsWith("on_");
            case "apotheosis" -> path.startsWith("tower");
            case "towns_and_towers" -> path.startsWith("pillager_outpost");
            case "minecraft" -> path.equals("igloo") || path.equals("desert_pyramid") || path.equals("jungle_pyramid") || path.equals("swamp_hut")
                    || path.equals("pillager_outpost") || path.startsWith("ruined_portal") || path.equals("trail_ruins");
            default -> false;
        };
    }
}
