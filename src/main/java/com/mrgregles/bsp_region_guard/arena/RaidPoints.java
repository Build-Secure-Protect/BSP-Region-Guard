package com.mrgregles.bsp_region_guard.arena;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.api.Cuboid;
import com.mrgregles.bsp_region_guard.block.GridBlock;
import com.mrgregles.bsp_region_guard.block.RaidBlocks;
import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.item.RaidKeyItem;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import com.mrgregles.bsp_region_guard.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Extraction mode, X2: an arena's raid points (D387, D409, D410, D416), set by admins and placed by every growth after
 * its structures: Extraction Chests on the ground, main gateways (a 5×5 landing pad, D418) and secret doors (a 3×3 vault
 * door, D419) in a cave, a grown structure or a tunnel dug into a slope, never just buried. What the last growth placed
 * is kept ({@code raidPlaced}) for the raid itself (X3) and for the planner, which marks points that didn't fit.
 */
public final class RaidPoints {
    public static final String POINTS = "raidPoints", PLACED = "raidPlaced";
    public static final List<String> KINDS = List.of("chest", "gateway", "door");
    public static final List<String> PLACES = List.of("any", "cave", "structure", "hill");
    public static final int MAX_POINTS = 16;
    /** How far from its point a door looks for a cave wall, a structure's wall or a slope. */
    public static final int DOOR_REACH = 20;
    /** The chance a shared Epic-or-better container also holds a Raid Key (D410), when the arena has secret doors. */
    public static final double KEY_CHANCE = 0.25;

    public record Point(String kind, int x, int z, String place) {
        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("kind", kind);
            t.putInt("x", x);
            t.putInt("z", z);
            if (!place.isEmpty()) {
                t.putString("place", place);
            }
            return t;
        }

        static Point load(CompoundTag t) {
            return new Point(t.getString("kind"), t.getInt("x"), t.getInt("z"), t.getString("place"));
        }
    }

    /** What a growth did with point {@code point}: where its block stands (a door's bottom middle, a pad's middle), facing. */
    public record Placed(String kind, int point, BlockPos pos, Direction facing, boolean fits, String why) {
        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("kind", kind);
            t.putInt("point", point);
            t.putLong("pos", pos.asLong());
            t.putString("facing", facing.getName());
            t.putBoolean("fits", fits);
            if (!why.isEmpty()) {
                t.putString("why", why);
            }
            return t;
        }

        static Placed load(CompoundTag t) {
            Direction f = Direction.byName(t.getString("facing"));
            return new Placed(t.getString("kind"), t.getInt("point"), BlockPos.of(t.getLong("pos")), f == null ? Direction.NORTH : f, t.getBoolean("fits"), t.getString("why"));
        }
    }

    private RaidPoints() {
    }

    // ------------------------------------------------------------------ the points

    public static List<Point> list(Region r) {
        List<Point> out = new ArrayList<>();
        for (Tag t : r.typeData().getList(POINTS, Tag.TAG_COMPOUND)) {
            out.add(Point.load((CompoundTag) t));
        }
        return out;
    }

    private static void save(RegionStore store, Region r, List<Point> points) {
        ListTag l = new ListTag();
        for (Point p : points) {
            l.add(p.save());
        }
        if (l.isEmpty()) {
            r.typeData().remove(POINTS);
        } else {
            r.typeData().put(POINTS, l);
        }
        store.touch(r);
    }

    public static List<Placed> placed(Region r) {
        List<Placed> out = new ArrayList<>();
        for (Tag t : r.typeData().getList(PLACED, Tag.TAG_COMPOUND)) {
            out.add(Placed.load((CompoundTag) t));
        }
        return out;
    }

    private static RegionEdits.Result ok(String m) {
        return new RegionEdits.Result(true, m);
    }

    private static RegionEdits.Result fail(String m) {
        return new RegionEdits.Result(false, m);
    }

    private static String what(String kind) {
        return switch (kind) {
            case "chest" -> "Extraction Chest";
            case "gateway" -> "main gateway";
            default -> "secret door";
        };
    }

    /** {@code /rg arena point <id> add <kind> [place]} at a column inside the arena. */
    public static RegionEdits.Result add(RegionStore store, Region r, String kind, int x, int z, String place) {
        if (!Raids.isExtraction(r) || !r.hasCorners()) {
            return fail(r.name() + " isn't an extraction arena with corners.");
        }
        String k = kind.toLowerCase(Locale.ROOT), pl = place.toLowerCase(Locale.ROOT);
        if (!KINDS.contains(k)) {
            return fail("A point is a chest, a gateway or a door.");
        }
        if (k.equals("door") && pl.isEmpty()) {
            pl = "any";
        }
        if (!pl.isEmpty() && (!k.equals("door") || !PLACES.contains(pl))) {
            return fail(k.equals("door") ? "A door goes in: any, cave, structure or hill." : "Only doors have a place.");
        }
        if (!r.shape().containsColumn(r.bounds(), x, z)) {
            return fail("That spot is outside " + r.name() + ".");
        }
        List<Point> points = list(r);
        if (points.size() >= MAX_POINTS) {
            return fail(r.name() + " has " + MAX_POINTS + " points already.");
        }
        points.add(new Point(k, x, z, pl));
        save(store, r, points);
        return ok(what(k) + " " + points.size() + " added at " + x + " " + z + (pl.isEmpty() ? "" : " (" + pl + ")") + ". It is placed at the next growth.");
    }

    /** {@code del <n>} (from 1). */
    public static RegionEdits.Result delete(RegionStore store, Region r, int number) {
        List<Point> points = list(r);
        if (number < 1 || number > points.size()) {
            return fail("No point " + number + " in " + r.name() + ".");
        }
        Point gone = points.remove(number - 1);
        save(store, r, points);
        return ok(what(gone.kind()) + " " + number + " deleted. It goes at the next growth.");
    }

    /** Moves point {@code number} (from 1) to another column inside the arena (the planner's MOVE, X4). */
    public static RegionEdits.Result move(RegionStore store, Region r, int number, int x, int z) {
        List<Point> points = list(r);
        if (number < 1 || number > points.size()) {
            return fail("No point " + number + " in " + r.name() + ".");
        }
        if (!r.hasCorners() || !r.shape().containsColumn(r.bounds(), x, z)) {
            return fail("That spot is outside " + r.name() + ".");
        }
        Point p = points.get(number - 1);
        points.set(number - 1, new Point(p.kind(), x, z, p.place()));
        save(store, r, points);
        return ok(what(p.kind()) + " " + number + " moved to " + x + " " + z + ". It moves at the next growth.");
    }

    /** {@code place <n> <any|cave|structure|hill>}: where a door goes (D416). */
    public static RegionEdits.Result setPlace(RegionStore store, Region r, int number, String place) {
        List<Point> points = list(r);
        String pl = place.toLowerCase(Locale.ROOT);
        if (number < 1 || number > points.size() || !points.get(number - 1).kind().equals("door")) {
            return fail("Point " + number + " isn't a secret door.");
        }
        if (!PLACES.contains(pl)) {
            return fail("A door goes in: any, cave, structure or hill.");
        }
        Point p = points.get(number - 1);
        points.set(number - 1, new Point(p.kind(), p.x(), p.z(), pl));
        save(store, r, points);
        return ok("Secret door " + number + " goes in: " + pl + ".");
    }

    public static String listText(Region r) {
        List<Point> points = list(r);
        if (points.isEmpty()) {
            return r.name() + " has no raid points. Add them where you stand: /rg arena point " + r.id() + " add chest|gateway|door [any|cave|structure|hill].";
        }
        List<Placed> placed = placed(r);
        StringBuilder sb = new StringBuilder(r.name() + ": " + points.size() + (points.size() == 1 ? " point" : " points"));
        for (int i = 0; i < points.size(); i++) {
            Point p = points.get(i);
            sb.append("\n ").append(i + 1).append(". ").append(what(p.kind())).append(" at ").append(p.x()).append(" ").append(p.z());
            if (!p.place().isEmpty()) {
                sb.append(" (").append(p.place()).append(")");
            }
            for (Placed d : placed) {
                if (d.point() == i) {
                    sb.append(d.fits() ? ": grown at " + d.pos().getX() + " " + d.pos().getY() + " " + d.pos().getZ() : ": didn't fit last growth (" + d.why() + ")");
                }
            }
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ placing them (after a growth's structures)

    /**
     * Places every point in the freshly grown arena and remembers what went where. {@code structures} are the boxes of
     * the structures this growth built (a door's STRUCTURE place). Public for tests.
     */
    public static List<Placed> place(ServerLevel level, Region r, List<BoundingBox> structures) {
        List<Placed> out = new ArrayList<>();
        List<Point> points = list(r);
        for (int i = 0; i < points.size(); i++) {
            Point p = points.get(i);
            Placed d;
            try {
                d = switch (p.kind()) {
                    case "chest" -> chest(level, r, p, i);
                    case "gateway" -> gateway(level, r, p, i);
                    default -> door(level, r, p, i, structures);
                };
            } catch (RuntimeException e) {
                BSPRegionGuard.LOGGER.warn("Arena {}: raid point {} failed: {}", r.id(), i + 1, e.toString());
                d = new Placed(p.kind(), i, new BlockPos(p.x(), r.bounds().minY(), p.z()), Direction.NORTH, false, "an error, see the log");
            }
            out.add(d);
        }
        ListTag l = new ListTag();
        for (Placed d : out) {
            l.add(d.save());
        }
        if (l.isEmpty()) {
            r.typeData().remove(PLACED);
        } else {
            r.typeData().put(PLACED, l);
        }
        RegionStore.get(level).touch(r);
        return out;
    }

    /** The standing spot of a column: above its highest solid block that isn't leaves or a log, inside the arena. */
    @Nullable
    static BlockPos standing(ServerLevel level, Region r, int x, int z) {
        Cuboid c = r.bounds();
        for (int y = c.maxY() - 1; y >= c.minY(); y--) { // the ground may be the block just under the arena
            BlockPos below = new BlockPos(x, y - 1, z);
            BlockState s = level.getBlockState(below);
            if (s.is(BlockTags.LEAVES) || s.is(BlockTags.LOGS) || !s.isFaceSturdy(level, below, Direction.UP) || !level.getFluidState(below.above()).isEmpty()) {
                continue;
            }
            BlockPos at = below.above();
            return r.contains(at) ? at : null;
        }
        return null;
    }

    private static void clearAbove(ServerLevel level, Region r, BlockPos at, int up) {
        for (int i = 0; i < up; i++) {
            BlockPos p = at.above(i);
            if (r.contains(p) && !level.getBlockState(p).isAir()) {
                level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
            }
        }
    }

    private static Placed chest(ServerLevel level, Region r, Point p, int i) {
        BlockPos at = standing(level, r, p.x(), p.z());
        if (at == null) {
            return new Placed("chest", i, new BlockPos(p.x(), r.bounds().minY(), p.z()), Direction.NORTH, false, "no ground there");
        }
        clearAbove(level, r, at, 3);
        level.setBlock(at, ModBlocks.EXTRACTION_CHEST.get().defaultBlockState(), 3);
        return new Placed("chest", i, at, Direction.NORTH, true, "");
    }

    private static Placed gateway(ServerLevel level, Region r, Point p, int i) {
        BlockPos mid = standing(level, r, p.x(), p.z());
        if (mid == null) {
            return new Placed("gateway", i, new BlockPos(p.x(), r.bounds().minY(), p.z()), Direction.NORTH, false, "no ground there");
        }
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (!r.contains(mid.offset(dx, 0, dz)) || !r.contains(mid.offset(dx, 3, dz))) {
                    return new Placed("gateway", i, mid, Direction.NORTH, false, "the 5x5 pad doesn't fit inside the arena there");
                }
            }
        }
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                BlockPos at = mid.offset(dx, 0, dz);
                clearAbove(level, r, at, 4);
                for (int down = 1; down <= 3; down++) { // a pad over a dip gets stone under it
                    BlockPos b = at.below(down);
                    if (!r.contains(b) || level.getBlockState(b).isFaceSturdy(level, b, Direction.UP)) {
                        break;
                    }
                    level.setBlock(b, Blocks.STONE.defaultBlockState(), 2);
                }
            }
        }
        RaidBlocks.GatewayPad pad = (RaidBlocks.GatewayPad) ModBlocks.GATEWAY_PAD.get();
        pad.placeAll(level, mid.offset(-2, 0, -2), Direction.NORTH, pad.defaultBlockState());
        return new Placed("gateway", i, mid, Direction.NORTH, true, "");
    }

    // ------------------------------------------------------------------ doors (D416)

    private static Placed door(ServerLevel level, Region r, Point p, int i, List<BoundingBox> structures) {
        String place = p.place().isEmpty() ? "any" : p.place();
        Wall w = null;
        String why = "";
        if (place.equals("any") || place.equals("structure")) {
            w = inStructure(level, r, p, structures);
            why = structures.isEmpty() ? "no structure grew near it" : "no 3x3 wall with room in front in the structures near it";
        }
        if (w == null && (place.equals("any") || place.equals("cave"))) {
            w = inCave(level, r, p);
            why = "no cave wall near it (caves need terrain 24 deep)";
        }
        if (w == null && (place.equals("any") || place.equals("hill"))) {
            w = dig(level, r, p);
            why = "no slope near it to dig into";
        }
        if (w == null) {
            return new Placed("door", i, new BlockPos(p.x(), r.bounds().minY(), p.z()), Direction.NORTH, false, place.equals("any") ? "nowhere fits: no structure wall, cave wall or slope" : why);
        }
        RaidBlocks.VaultDoor door = (RaidBlocks.VaultDoor) ModBlocks.VAULT_DOOR.get();
        door.placeAll(level, w.bottom().relative(w.face().getCounterClockWise()), w.face(), door.defaultBlockState());
        return new Placed("door", i, w.bottom(), w.face(), true, "");
    }

    /** A door spot: the middle of its bottom row, and the way its front faces (into the open). */
    record Wall(BlockPos bottom, Direction face) {
    }

    private static boolean solid(ServerLevel level, Region r, BlockPos p) {
        BlockState s = level.getBlockState(p);
        return r.contains(p) && !s.isAir() && !s.getCollisionShape(level, p).isEmpty() && level.getFluidState(p).isEmpty() && !s.is(BlockTags.LEAVES)
                && level.getBlockEntity(p) == null;
    }

    /** Something to stand on (it may be just under the arena). */
    private static boolean floor(ServerLevel level, BlockPos p) {
        return level.getBlockState(p).isFaceSturdy(level, p, Direction.UP);
    }

    private static boolean free(ServerLevel level, Region r, BlockPos p) {
        return r.contains(p) && level.getBlockState(p).getCollisionShape(level, p).isEmpty() && level.getFluidState(p).isEmpty();
    }

    /** A 3×3 solid wall at {@code bottom} facing {@code face}, with two rows of standing room in front and a floor. */
    static boolean wallFits(ServerLevel level, Region r, BlockPos bottom, Direction face) {
        Direction side = face.getClockWise();
        for (int s = -1; s <= 1; s++) {
            for (int up = 0; up <= 2; up++) {
                BlockPos p = bottom.relative(side, s).above(up);
                if (!solid(level, r, p) || !free(level, r, p.relative(face))) {
                    return false;
                }
                if (up <= 1 && !free(level, r, p.relative(face, 2))) {
                    return false;
                }
            }
            if (!floor(level, bottom.relative(side, s).relative(face).below())) {
                return false;
            }
        }
        return true;
    }

    private static final Direction[] FACES = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

    @Nullable
    private static Wall inStructure(ServerLevel level, Region r, Point p, List<BoundingBox> structures) {
        List<BoundingBox> near = new ArrayList<>();
        for (BoundingBox b : structures) {
            if (Math.hypot(b.getCenter().getX() - p.x(), b.getCenter().getZ() - p.z()) <= DOOR_REACH + Math.max(b.getXSpan(), b.getZSpan()) / 2.0) {
                near.add(b);
            }
        }
        near.sort(Comparator.comparingDouble(b -> Math.hypot(b.getCenter().getX() - p.x(), b.getCenter().getZ() - p.z())));
        for (BoundingBox b : near) {
            Wall best = null;
            double bestD = Double.MAX_VALUE;
            for (int x = b.minX(); x <= b.maxX(); x++) {
                for (int z = b.minZ(); z <= b.maxZ(); z++) {
                    double d = Math.hypot(x - p.x(), z - p.z());
                    if (d >= bestD) {
                        continue;
                    }
                    for (int y = b.minY(); y <= b.maxY() - 2; y++) {
                        for (Direction f : FACES) {
                            BlockPos at = new BlockPos(x, y, z);
                            if (b.isInside(at.relative(f)) && wallFits(level, r, at, f)) {
                                best = new Wall(at, f);
                                bestD = d;
                            }
                        }
                    }
                }
            }
            if (best != null) {
                return best;
            }
        }
        return null;
    }

    @Nullable
    private static Wall inCave(ServerLevel level, Region r, Point p) {
        Cuboid c = r.bounds();
        for (int[] col : columnsNear(r, p, DOOR_REACH)) {
            int top = Math.min(c.maxY() - 3, level.getHeight(Heightmap.Types.WORLD_SURFACE, col[0], col[1]) - 5);
            for (int y = c.minY() + 1; y <= top; y++) {
                BlockPos at = new BlockPos(col[0], y, col[1]);
                for (Direction f : FACES) {
                    if (!level.canSeeSky(at.relative(f)) && wallFits(level, r, at, f)) {
                        return new Wall(at, f);
                    }
                }
            }
        }
        return null;
    }

    /**
     * A tunnel dug into the nearest slope (D416): 3 wide, 3 tall, 6 deep, its mouth on open ground, the door at its far
     * end facing out, leaves hiding the mouth's top corners. A slope is ground rising at least 4 blocks over the tunnel.
     */
    @Nullable
    private static Wall dig(ServerLevel level, Region r, Point p) {
        final int depth = 6;
        for (int[] col : columnsNear(r, p, DOOR_REACH)) {
            BlockPos mouth = standing(level, r, col[0], col[1]);
            if (mouth == null) {
                continue;
            }
            for (Direction in : FACES) {
                Direction side = in.getClockWise();
                boolean ok = true;
                for (int k = 1; k <= depth + 1 && ok; k++) {
                    for (int s = -1; s <= 1 && ok; s++) {
                        BlockPos base = mouth.relative(in, k).relative(side, s);
                        int roof = k <= 1 ? 2 : 3; // over the tunnel stands at least one block of hill
                        for (int up = 0; up <= roof; up++) {
                            if (!solid(level, r, base.above(up))) {
                                ok = false;
                                break;
                            }
                        }
                        if (ok && !floor(level, base.below())) {
                            ok = false;
                        }
                    }
                }
                for (int s = -1; s <= 1 && ok; s++) { // the mouth itself stands on open ground
                    BlockPos m = mouth.relative(side, s);
                    ok = free(level, r, m) && free(level, r, m.above()) && floor(level, m.below());
                }
                if (!ok) {
                    continue;
                }
                for (int k = 1; k <= depth; k++) {
                    for (int s = -1; s <= 1; s++) {
                        for (int up = 0; up <= 2; up++) {
                            level.setBlock(mouth.relative(in, k).relative(side, s).above(up), Blocks.AIR.defaultBlockState(), 2);
                        }
                    }
                }
                BlockState leaves = Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
                level.setBlock(mouth.relative(in, 1).relative(side, -1).above(2), leaves, 2);
                level.setBlock(mouth.relative(in, 1).relative(side, 1).above(2), leaves, 2);
                return new Wall(mouth.relative(in, depth + 1), in.getOpposite());
            }
        }
        return null;
    }

    /** Columns inside the arena within {@code reach} of the point, nearest first. */
    private static List<int[]> columnsNear(Region r, Point p, int reach) {
        List<int[]> out = new ArrayList<>();
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                if (dx * dx + dz * dz <= reach * reach && r.shape().containsColumn(r.bounds(), p.x() + dx, p.z() + dz)) {
                    out.add(new int[]{p.x() + dx, p.z() + dz, dx * dx + dz * dz});
                }
            }
        }
        out.sort(Comparator.comparingInt(a -> a[2]));
        return out;
    }

    // ------------------------------------------------------------------ Raid Keys in the loot (D410)

    /** After a shared container is filled at growth: in an extraction arena with secret doors, Epic and up may hold a key. */
    static void maybeAddKey(ServerLevel level, Region r, BlockPos container, ArenaLoot.Tier tier, RandomSource random) {
        if (!Raids.isExtraction(r) || tier.lootr() || ArenaLoot.tiers().indexOf(tier) < 2 || random.nextDouble() >= KEY_CHANCE) {
            return;
        }
        if (list(r).stream().anyMatch(p -> p.kind().equals("door"))) {
            addKey(level, r, container, random);
        }
    }

    /** Puts a Raid Key for the arena in a random empty slot of the container. Public for tests. True when it went in. */
    public static boolean addKey(ServerLevel level, Region r, BlockPos container, RandomSource random) {
        if (!(level.getBlockEntity(container) instanceof Container c)) {
            return false;
        }
        List<Integer> empty = new ArrayList<>();
        for (int s = 0; s < c.getContainerSize(); s++) {
            if (c.getItem(s).isEmpty()) {
                empty.add(s);
            }
        }
        if (empty.isEmpty()) {
            return false;
        }
        ItemStack key = RaidKeyItem.forArena(r.dimension().location().toString(), r.id(), r.name());
        c.setItem(empty.get(random.nextInt(empty.size())), key);
        c.setChanged();
        return true;
    }

    /** A grid block of {@code block} with any part at {@code pos}: its controller, or null. */
    @Nullable
    static BlockPos controllerAt(ServerLevel level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        return s.getBlock() instanceof GridBlock g ? g.controller(s, pos) : null;
    }
}
