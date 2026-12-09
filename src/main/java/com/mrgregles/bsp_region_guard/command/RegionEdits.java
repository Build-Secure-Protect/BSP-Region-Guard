package com.mrgregles.bsp_region_guard.command;

import com.mrgregles.bsp_region_guard.api.Border;
import com.mrgregles.bsp_region_guard.api.Cuboid;
import com.mrgregles.bsp_region_guard.api.event.RegionTriggerEvent;
import com.mrgregles.bsp_region_guard.claim.ClaimData;
import com.mrgregles.bsp_region_guard.claim.ClaimFlags;
import com.mrgregles.bsp_region_guard.claim.OwnerFlags;
import com.mrgregles.bsp_region_guard.compat.BspCore;
import com.mrgregles.bsp_region_guard.flag.Flag;
import com.mrgregles.bsp_region_guard.flag.FlagContext;
import com.mrgregles.bsp_region_guard.flag.FlagLocation;
import com.mrgregles.bsp_region_guard.flag.Flags;
import com.mrgregles.bsp_region_guard.flag.State;
import com.mrgregles.bsp_region_guard.mine.MineData;
import com.mrgregles.bsp_region_guard.mine.Mines;
import com.mrgregles.bsp_region_guard.protection.TotemRule;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionQuery;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import com.mrgregles.bsp_region_guard.region.RegionType;
import com.mrgregles.bsp_region_guard.region.RegionShape;
import com.mrgregles.bsp_region_guard.arena.Arenas;
import com.mrgregles.bsp_region_guard.selection.Selection;
import com.mrgregles.bsp_region_guard.selection.Selections;
import com.mrgregles.bsp_region_guard.trigger.Trigger;
import com.mrgregles.bsp_region_guard.trigger.Triggers;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * The region edits that both the {@code /rg} commands and the admin screen make. Each one checks its own rules,
 * changes the region and answers with a plain sentence, so the two front ends only find the region and show the
 * answer, and a rule lives in one place.
 */
public final class RegionEdits {
    public static final String NO_SELECTION = "Select two corners first (wand, or /rg pos1 and /rg pos2).";
    public static final String ARENAS_ONLY = "Circles and hexagons are for arenas only. Make it an arena first (/rg type <id> arena).";

    private RegionEdits() {
    }

    /** What happened: {@code ok} false means nothing changed; {@code message} is a sentence for the player. */
    public record Result(boolean ok, String message) {
        static Result ok(String message) {
            return new Result(true, message);
        }

        static Result fail(String message) {
            return new Result(false, message);
        }
    }

    /** The player's wand selection as a box, when both corners are set in the world they stand in; otherwise null. */
    @Nullable
    public static Cuboid selectionIn(ServerPlayer player) {
        Selection sel = Selections.of(player);
        Cuboid box = sel.cuboid();
        return box != null && player.serverLevel().dimension().equals(sel.dimension()) ? box : null;
    }

    // ------------------------------------------------------------------ create, change, remove

    /** The shape of the player's wand selection (D210); boxes for everyone but admins. */
    public static RegionShape selectionShape(ServerPlayer player) {
        return Selections.of(player).shape();
    }

    /** Makes a region from {@code box}; without one it has no corners yet and applies nowhere until it gets some (D73, D74). */
    public static Result create(ServerLevel level, String id, @Nullable Cuboid box, int priority) {
        return create(level, id, box, RegionShape.BOX, priority, false);
    }

    /**
     * Makes a region from the player's wand selection, or without corners when there is none. A circle or hexagon
     * selection makes an arena (D209, D227); {@code arena} makes one of any shape ({@code /rg arena define}).
     */
    public static Result create(ServerPlayer player, String id, int priority, boolean arena) {
        Cuboid box = selectionIn(player);
        return create(player.serverLevel(), id, box, box == null ? RegionShape.BOX : selectionShape(player), priority, arena);
    }

    public static Result create(ServerLevel level, String id, @Nullable Cuboid box, RegionShape shape, int priority, boolean arena) {
        if (id != null && id.trim().equalsIgnoreCase(Region.GLOBAL_ID)) {
            return Result.fail("That id belongs to the world default (D189).");
        }
        String height = box == null ? null : heightProblem(level, box); // D185: /rg define checks the height too
        if (height != null) {
            return Result.fail(height);
        }
        try {
            Region r = new Region(Region.validateId(id), level.dimension(), box == null ? Region.NO_CORNERS : box, RegionType.PROTECTED);
            r.setPriority(priority);
            boolean makeArena = arena || shape != RegionShape.BOX;
            if (box != null) {
                r.setShape(shape);
            }
            RegionStore store = RegionStore.get(level);
            store.add(r);
            if (makeArena) {
                Arenas.makeArena(store, r);
            }
            String kind = makeArena ? "Arena " : "Region ";
            if (box == null) {
                if (makeArena) {
                    return Result.ok("Arena " + r.id() + " created without corners; it protects nothing yet. Select it with the wand and use /rg redefine " + r.id() + ".");
                }
                return Result.ok("Region " + r.id() + " created without corners; it protects nothing yet. Set them on the plot map (SET CORNERS), "
                        + "with the wand and /rg redefine " + r.id() + ", or by typing them: /rg redefine " + r.id() + " <x1 y1 z1> <x2 y2 z2>.");
            }
            if (shape != RegionShape.BOX) {
                return Result.ok(kind + r.id() + " created: a " + shape.key() + " of radius " + RegionShape.radiusOf(box) + " from y " + box.minY() + " to " + box.maxY()
                        + ", " + shape.area(box) * box.sizeY() + " blocks, priority " + priority + ".");
            }
            return Result.ok(kind + r.id() + " created: " + box + ", " + box.volume() + " blocks, priority " + priority + ".");
        } catch (IllegalArgumentException | IllegalStateException e) {
            return Result.fail(e.getMessage());
        }
    }

    /** Null when {@code box} lies within the world's height; otherwise why not. */
    @Nullable
    public static String heightProblem(ServerLevel level, Cuboid box) {
        int bottom = level.getMinBuildHeight(), top = level.getMaxBuildHeight() - 1;
        return box.minY() < bottom || box.maxY() > top ? "Heights in " + level.dimension().location() + " run from " + bottom + " to " + top + "." : null;
    }

    /** New corners, keeping the region's shape. */
    public static Result redefine(ServerLevel level, RegionStore store, Region r, @Nullable Cuboid box) {
        return redefine(level, store, r, box, null);
    }

    /** The region takes the player's wand selection, shape included (a circle or hexagon only for an arena, D209). */
    public static Result redefine(ServerPlayer player, Region r) {
        Cuboid box = selectionIn(player);
        return redefine(player.serverLevel(), RegionStore.get(player.serverLevel()), r, box, box == null ? null : selectionShape(player));
    }

    /** {@code shape} null keeps the region's own. */
    public static Result redefine(ServerLevel level, RegionStore store, Region r, @Nullable Cuboid box, @Nullable RegionShape shape) {
        if (r.isGlobal()) {
            return Result.fail("The world default has no bounds.");
        }
        if (box == null) {
            return Result.fail(NO_SELECTION);
        }
        if (shape != null && shape != RegionShape.BOX && r.type() != RegionType.ARENA) {
            return Result.fail(ARENAS_ONLY);
        }
        String height = heightProblem(level, box);
        if (height != null) {
            return Result.fail(height);
        }
        r.setBounds(box);
        if (shape != null) {
            r.setShape(shape);
        }
        store.touch(r);
        if (r.shape() != RegionShape.BOX) {
            return Result.ok("Arena " + r.id() + " is now a " + r.shape().key() + " of radius " + RegionShape.radiusOf(box) + " from y " + box.minY() + " to " + box.maxY() + ".");
        }
        return Result.ok("Region " + r.id() + " now covers " + box + ": " + box.sizeX() + " x " + box.sizeY() + " x " + box.sizeZ() + ".");
    }

    /** {@code /rg arena shape}: the same box drawn as another shape (D209); a circle or hexagon only for an arena. */
    public static Result arenaShape(RegionStore store, Region r, String shapeKey) {
        RegionShape shape = RegionShape.byKey(shapeKey.trim());
        if (shape == null) {
            return Result.fail("Shapes: box, circle, hexagon.");
        }
        if (r.isGlobal()) {
            return Result.fail("The world default has no shape.");
        }
        if (shape != RegionShape.BOX && r.type() != RegionType.ARENA) {
            return Result.fail(ARENAS_ONLY);
        }
        if (shape == r.shape()) {
            return Result.ok(r.id() + " already is a " + shape.key() + ".");
        }
        r.setShape(shape);
        store.touch(r);
        return Result.ok(r.id() + " is now a " + shape.key() + " in the same box.");
    }

    /** {@code /rg arena height}: the bottom and top of an arena (D213), any region really; the sides stay. */
    public static Result height(ServerLevel level, RegionStore store, Region r, int bottom, int top) {
        if (r.isGlobal()) {
            return Result.fail("The world default covers the whole height.");
        }
        Result corners = needsCorners(r, "change its height");
        if (corners != null) {
            return corners;
        }
        Cuboid b = r.bounds();
        Result done = redefine(level, store, r, new Cuboid(b.minX(), Math.min(bottom, top), b.minZ(), b.maxX(), Math.max(bottom, top), b.maxZ()), null);
        if (!done.ok() || r.type() != RegionType.ARENA) {
            return done;
        }
        int high = Math.abs(top - bottom) + 1; // D234: whether ground this high can have caves
        String tip = high >= com.mrgregles.bsp_region_guard.arena.ArenaProfile.CAVE_DEPTH
                ? " Arena " + high + " high: profiles " + com.mrgregles.bsp_region_guard.arena.ArenaProfile.CAVE_DEPTH + " or more deep get caves."
                : " Arena " + high + " high: too shallow for caves (ground needs " + com.mrgregles.bsp_region_guard.arena.ArenaProfile.CAVE_DEPTH + ").";
        return Result.ok(done.message() + tip);
    }

    /** The size fields of the screen: six whole numbers, "x1 y1 z1 x2 y2 z2", corners in any order. */
    public static Result resize(ServerLevel level, RegionStore store, Region r, String corners) {
        String[] parts = corners.trim().split("[\\s,]+");
        if (parts.length != 6) {
            return Result.fail("Give both corners as six numbers: x1 y1 z1 x2 y2 z2.");
        }
        int[] v = new int[6];
        try {
            for (int i = 0; i < 6; i++) {
                v[i] = Integer.parseInt(parts[i]);
            }
        } catch (NumberFormatException e) {
            return Result.fail("Corners are whole numbers: x1 y1 z1 x2 y2 z2.");
        }
        return redefine(level, store, r, Cuboid.of(new net.minecraft.core.BlockPos(v[0], v[1], v[2]), new net.minecraft.core.BlockPos(v[3], v[4], v[5])));
    }

    /** The box stretched from the world's lowest block to its highest buildable block (D77). */
    public static Cuboid verticalFill(ServerLevel level, Cuboid box) {
        return new Cuboid(box.minX(), level.getMinBuildHeight(), box.minZ(), box.maxX(), level.getMaxBuildHeight() - 1, box.maxZ());
    }

    /** Stretches a region from the bottom to the top of its world. */
    public static Result verticalFill(ServerLevel level, RegionStore store, Region r) {
        if (r.isGlobal()) {
            return Result.fail("The world default already covers the whole world.");
        }
        if (!r.hasCorners()) {
            return Result.fail(r.id() + " has no corners yet. Set them first; corners clicked on the plot map span the whole height anyway.");
        }
        return redefine(level, store, r, verticalFill(level, r.bounds()));
    }

    /** Stretches the player's wand selection from the bottom to the top of the world they stand in. */
    public static Result verticalFillSelection(ServerPlayer player) {
        Cuboid box = selectionIn(player);
        if (box == null) {
            return Result.fail(NO_SELECTION);
        }
        Cuboid tall = verticalFill(player.serverLevel(), box);
        Selections.of(player).set(player.serverLevel().dimension(), tall, selectionShape(player));
        Selections.sync(player);
        return Result.ok("Selection stretched to the whole height: " + tall + ".");
    }

    /** Null when the region has corners; otherwise a refusal for {@code what} (D73). */
    @Nullable
    private static Result needsCorners(Region r, String what) {
        return r.hasCorners() ? null : Result.fail(r.id() + " has no corners yet, so it can't " + what + ". Set its corners first (SET CORNERS on the INFO tab, or /rg redefine).");
    }

    /** Removes a region; a mine takes its shell with it (D184). The world default is never removed. */
    public static Result remove(RegionStore store, Region r) {
        if (r.isGlobal()) {
            return Result.fail("The world default can't be removed.");
        }
        try {
            Region shell = shellOf(store, r);
            if (r.type() == RegionType.ARENA && net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer() != null) {
                com.mrgregles.bsp_region_guard.arena.ArenaInsurance.refundAll(net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer(), store, r,
                        "the arena was removed"); // audit: paid cover never vanishes with its arena
            }
            store.remove(r.id());
            if (shell != null) {
                store.remove(shell.id());
                return Result.ok("Region " + r.id() + " removed, with its shell " + shell.id() + ".");
            }
            return Result.ok("Region " + r.id() + " removed.");
        } catch (IllegalArgumentException | IllegalStateException e) {
            return Result.fail(e.getMessage());
        }
    }

    public static Result priority(RegionStore store, Region r, int priority) {
        if (r.isGlobal()) {
            return Result.fail("The world default always has the lowest priority.");
        }
        r.setPriority(priority);
        store.touch(r);
        return Result.ok("Region " + r.id() + " priority is now " + priority + ".");
    }

    /** {@code parentId} empty, {@code none} or {@code -} removes the parent. */
    public static Result parent(RegionStore store, Region r, String parentId) {
        String p = parentId.trim();
        if (p.isEmpty() || p.equalsIgnoreCase("none") || p.equals("-")) {
            r.setParentId(null);
            store.touch(r);
            return Result.ok("Region " + r.id() + " has no parent now.");
        }
        if (r.isGlobal()) {
            return Result.fail("The world default has no parent.");
        }
        Region parent = store.get(p);
        if (parent == null) {
            return Result.fail("No region named '" + p + "' in this world.");
        }
        if (parent.isGlobal()) {
            return Result.fail("Every region already falls back to the world default; it can't be a parent (D189).");
        }
        if (parent == r || store.isAncestor(r, parent)) {
            return Result.fail("That would make a loop of parents.");
        }
        r.setParentId(parent.id());
        store.touch(r);
        return Result.ok("Region " + r.id() + " now inherits from " + parent.id() + ".");
    }

    public static Result type(ServerLevel level, RegionStore store, Region r, String typeKey) {
        RegionType type = RegionType.byKey(typeKey.trim().toLowerCase(Locale.ROOT));
        if (type == null || type == RegionType.GLOBAL || r.isGlobal()) {
            return Result.fail("Types: protected, plot_for_sale, open_for_buying, claim, mine, arena.");
        }
        if (type != RegionType.ARENA && Arenas.running(r)) {
            return Result.fail("A battle is running in " + r.id() + ". Stop it first: /rg arena stop " + r.id() + ".");
        }
        if (type != RegionType.ARENA && r.shape() != RegionShape.BOX) {
            return Result.fail("A " + r.shape().key() + " can only be an arena. Make it a box first: /rg arena shape " + r.id() + " box.");
        }
        if (type != RegionType.PROTECTED && !r.hasCorners()) {
            return needsCorners(r, "be a " + type.key().replace('_', ' ') + " region");
        }
        if ((type == RegionType.CLAIM || type == RegionType.PLOT_FOR_SALE || type == RegionType.OPEN_FOR_BUYING) && !TotemRule.claimsAllowedIn(level)) {
            return Result.fail(TotemRule.plotsRefused(level));
        }
        if (r.type() == RegionType.ARENA && type != RegionType.ARENA) {
            com.mrgregles.bsp_region_guard.arena.ArenaInsurance.refundAll(level.getServer(), store, r, "it is no longer an arena"); // audit
        }
        if (type == RegionType.MINE) {
            Mines.makeMine(store, r); // the same as MAKE THIS A MINE: a mine has to let people dig (B19)
        } else if (type == RegionType.ARENA) {
            Arenas.makeArena(store, r); // D216: PvP, breaking and placing off between battles
        } else {
            if (type == RegionType.PLOT_FOR_SALE && r.type() != RegionType.PLOT_FOR_SALE) {
                OwnerFlags.resetMembers(r); // D168: back on sale, the next buyer starts from the admin's member values
            }
            r.setType(type);
            store.touch(r);
        }
        return Result.ok("Region " + r.id() + " is now a " + type.key().replace('_', ' ') + " region.");
    }

    /** An empty name goes back to the id. */
    /**
     * Renames a region, and its id with it (bug B16): "Mine-II" becomes the id {@code mine-ii}, "Tadana Plot 1"
     * {@code tadana_plot_1}. A mine's shell, the region map's undo steps and a plot's backup files follow the new id.
     * The world default keeps its id; an empty name goes back to the id.
     */
    public static Result rename(RegionStore store, Region r, String name) {
        String trimmed = name.trim();
        String newId = r.isGlobal() || trimmed.isEmpty() ? r.id() : idFor(trimmed);
        if (newId.isEmpty()) {
            return Result.fail("A name needs at least one letter or digit.");
        }
        String oldId = r.id();
        Region now = r;
        if (!newId.equals(oldId)) {
            String problem = idProblem(store, r, newId);
            if (problem != null) {
                return Result.fail(problem);
            }
            now = moveId(store, r, newId);
        }
        now.setName(trimmed.isEmpty() ? now.id() : trimmed);
        store.touch(now);
        if (now.type() == RegionType.ARENA && net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer() != null) {
            var lvl = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer().getLevel(now.dimension());
            if (lvl != null) {
                com.mrgregles.bsp_region_guard.arena.ArenaViewers.renamed(lvl, oldId, now); // E3: viewers and signs follow, signs show the new name
                com.mrgregles.bsp_region_guard.arena.ArenaInsurance.renamed(lvl, oldId, now); // E4: and the Insurance Stands
            }
        }
        return Result.ok(newId.equals(oldId) ? "Region " + now.id() + " is now called \"" + now.name() + "\"."
                : "Region " + oldId + " is now " + now.id() + ", called \"" + now.name() + "\".");
    }

    /** Null when {@code r} may take the id {@code newId}; otherwise why not (taken, the world default's, a shell that can't follow). */
    @Nullable
    public static String idProblem(RegionStore store, Region r, String newId) {
        if (r.isGlobal()) {
            return "The world default keeps its id.";
        }
        if (r.type() == RegionType.ARENA && com.mrgregles.bsp_region_guard.arena.ArenaTerrain.regrowing(r) && !newId.equals(r.id())) {
            return r.id() + " is regrowing its terrain. Rename it when it's done."; // audit: the job is keyed by the id
        }
        if (newId.equals(Region.GLOBAL_ID)) {
            return "That id belongs to the world default (D189).";
        }
        try {
            Region.validateId(newId);
        } catch (IllegalArgumentException e) {
            return "Ids: " + e.getMessage() + ".";
        }
        if (store.has(newId)) {
            return "A region with the id " + newId + " already exists; pick another name.";
        }
        if (store.get(r.id() + "_shell") != null) {
            if ((newId + "_shell").length() > Region.MAX_ID_LENGTH) {
                return "A mine with a shell takes ids of at most " + (Region.MAX_ID_LENGTH - SHELL.length()) + " characters, so " + newId + "_shell still fits.";
            }
            if (store.has(newId + "_shell")) {
                return "A region with the id " + newId + "_shell already exists, so the mine's shell could not follow.";
            }
        }
        return null;
    }

    private static final String SHELL = "_shell";

    /** A mine's shell: {@code <mine>_shell}, a protected region, next to a mine; otherwise null (a region that only shares the name is not one). */
    @Nullable
    public static Region shellOf(RegionStore store, Region mine) {
        if (mine.type() != RegionType.MINE) {
            return null;
        }
        Region shell = store.get(mine.id() + SHELL);
        return shell != null && shell.type() == RegionType.PROTECTED ? shell : null;
    }

    /**
     * Gives a region a new id (check {@link #idProblem} first): a mine's shell, the region map's undo steps, Land Office
     * lists and a plot's backup files follow. Returns the region under its new id; the name is left as it was.
     */
    public static Region moveId(RegionStore store, Region r, String newId) {
        String oldId = r.id();
        Region now;
        {
            Region shell = store.get(oldId + "_shell");
            now = store.renameId(r, newId);
            if (now.name().equals(oldId)) {
                now.setName(newId); // a name that was just the id follows it (callers that set a name set it after this)
            }
            if (shell != null) {
                Region movedShell = store.renameId(shell, newId + "_shell");
                if (movedShell.name().equals(oldId + "_shell")) {
                    movedShell.setName(newId + "_shell");
                    store.touch(movedShell);
                }
            }
            String dim = now.dimension().location().toString();
            Arenas.renamed(now.dimension(), oldId, newId); // a running battle follows the arena
            com.mrgregles.bsp_region_guard.claim.PlotMap.renameInHistory(dim, oldId, newId);
            if (now.dimension() != null && net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer() != null) {
                var lvl = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer().getLevel(now.dimension());
                if (lvl != null) {
                    com.mrgregles.bsp_region_guard.claim.OfficeLists.get(lvl).renamed(oldId, newId); // D146: offices keep a renamed plot
                }
            }
            com.mrgregles.bsp_region_guard.claim.PlotMap.renameInHistory(dim, oldId + "_shell", newId + "_shell");
            var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
            if (server != null) {
                com.mrgregles.bsp_region_guard.claim.PlotBlocks.renameBackups(server, oldId, newId);
            }
        }
        return now;
    }

    public static String idFor(String name) {
        return Region.idFor(name);
    }

    /** Adds or removes an owner or member; true when something changed. Saves the region. */
    public static boolean person(RegionStore store, Region r, UUID who, boolean owner, boolean add) {
        boolean changed = owner ? (add ? r.addOwner(who) : r.removeOwner(who)) : (add ? r.addMember(who) : r.removeMember(who));
        store.touch(r);
        return changed;
    }

    public static Result rank(RegionStore store, Region r, String rank, boolean add) {
        boolean changed = add ? r.addRank(rank) : r.removeRank(rank);
        store.touch(r);
        return Result.ok(changed ? "Rank " + rank.toLowerCase(Locale.ROOT) + (add ? " may now enter " : " removed from ") + r.id() + "." : "Nothing changed.");
    }

    /** Sets a flag from typed text; null or blank clears it. */
    public static Result flag(RegionStore store, Region r, Flag<?> flag, @Nullable String value, FlagContext context) {
        if (value == null || value.isBlank()) {
            r.setFlag(flag, null);
            store.touch(r);
            return Result.ok(r.id() + " " + flag.name() + " cleared.");
        }
        try {
            setParsed(r, flag, value.trim(), context);
            store.touch(r);
            return Result.ok(r.id() + " " + flag.name() + " set to " + formatAny(flag, r.flag(flag)) + ".");
        } catch (IllegalArgumentException e) {
            return Result.fail(flag.name() + ": " + e.getMessage());
        }
    }

    /**
     * A value in a plot's OWNERS or MEMBERS list (D159 to D167): {@code allow}, {@code deny}, or blank to clear.
     * The MEMBERS list set here is the admin's starting values; owners change theirs on the claim card.
     */
    public static Result listFlag(RegionStore store, Region r, String list, Flag<?> flag, @Nullable String value, FlagContext context) {
        if (list.equals(OwnerFlags.VISITORS)) {
            return flag(store, r, flag, value, context);
        }
        if (!OwnerFlags.hasLists(r)) {
            return Result.fail("Only plots for sale, claims and open areas have owners and members lists.");
        }
        if (!OwnerFlags.isPlayerFlag(flag) || !(flag instanceof com.mrgregles.bsp_region_guard.flag.StateFlag sf)) {
            return Result.fail(flag.name() + " has one value for everyone. Set it without a list.");
        }
        State state = parseState(value);
        if (value != null && !value.isBlank() && state == null) {
            return Result.fail("Use allow, deny or clear.");
        }
        OwnerFlags.set(r, list, sf, state);
        store.touch(r);
        return Result.ok(r.id() + " " + flag.name() + " for " + list + (state == null ? " cleared." : " set to " + state.key() + "."));
    }

    /** A typed state as {@link State#parse} reads it (allow, deny, yes, no, on, off...); blank, clear or anything else as null. */
    @Nullable
    public static State parseState(@Nullable String value) {
        return value == null || value.isBlank() ? null : State.parse(value.trim());
    }

    /**
     * The BUYER chip (D163): adds or removes one flag from the flags a plot's buyer may set. The first change copies
     * the list the plot used until then (its area's or the config's), so the other flags stay as they were.
     */
    public static Result buyerFlag(RegionStore store, Region r, Flag<?> flag) {
        if (!OwnerFlags.hasLists(r)) {
            return Result.fail("Only plots for sale, claims and open areas have a buyer.");
        }
        List<String> now = new java.util.ArrayList<>(ClaimFlags.allowedFor(store, r));
        boolean on = !now.remove(flag.name());
        if (on) {
            now.add(flag.name());
        }
        r.typeData().putString(ClaimData.PLAYER_FLAGS, now.isEmpty() ? ClaimFlags.NONE : String.join(",", now));
        store.touch(r);
        return Result.ok("Buyers of " + r.id() + (on ? " may now set " : " may no longer set ") + flag.name() + ".");
    }

    private static <T> void setParsed(Region r, Flag<T> flag, String value, FlagContext context) {
        r.setFlag(flag, flag.parse(value, context));
    }

    @SuppressWarnings("unchecked")
    static <T> String formatAny(Flag<T> flag, Object value) {
        return flag.format((T) value);
    }

    /** Makes a region's bounds the player's wand selection. */
    public static Result selectBounds(ServerPlayer player, Region r) {
        if (r.bounds() == null) {
            return Result.fail("The world default has no corners to select.");
        }
        if (!r.hasCorners()) {
            return needsCorners(r, "be selected");
        }
        Selections.of(player).set(player.serverLevel().dimension(), r.bounds(), r.shape());
        Selections.sync(player);
        return Result.ok("Selection set to " + r.id() + ": " + r.bounds() + ".");
    }

    /** To the region's teleport point, or onto the surface at its middle. */
    public static Result teleport(ServerPlayer p, RegionStore store, Region r) {
        if (!r.hasCorners()) {
            return needsCorners(r, "be teleported to");
        }
        FlagLocation target = r.flag(Flags.TELEPORT);
        if (target != null) {
            ServerLevel dest = p.server.getLevel(target.dimension());
            if (dest == null) {
                return Result.fail("The teleport point is in a world that does not exist: " + target.dimension().location());
            }
            p.teleportTo(dest, target.x(), target.y(), target.z(), target.yaw(), target.pitch());
        } else if (r.bounds() != null) {
            ServerLevel level = p.serverLevel();
            Cuboid b = r.bounds();
            double x = (b.minX() + b.maxX() + 1) / 2.0, z = (b.minZ() + b.maxZ() + 1) / 2.0;
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z));
            y = Math.max(b.minY(), Math.min(b.maxY() + 1, y));
            p.teleportTo(level, x, y, z, p.getYRot(), p.getXRot());
        } else {
            return Result.fail("The world default has nowhere to teleport to; set its teleport flag.");
        }
        String message = RegionQuery.effective(store, r, Flags.TELEPORT_MESSAGE);
        return Result.ok(message != null ? message : "Teleported to " + r.id() + ".");
    }

    // ------------------------------------------------------------------ claims

    @Nullable
    private static String claimProblem(ServerLevel level, Region r) {
        if (r.isGlobal()) {
            return "The world default cannot be sold or opened for buying.";
        }
        if (!TotemRule.claimsAllowedIn(level)) {
            return TotemRule.plotsRefused(level);
        }
        if (!r.hasCorners()) {
            return r.id() + " has no corners yet, so it can't be sold or opened for buying. Set its corners first.";
        }
        if (r.type() == RegionType.CLAIM) {
            return r.id() + " is already owned; the owner can abandon it, or an admin can with /claim abandon.";
        }
        return null;
    }

    /** Puts a region up for sale at {@code price} pieces; 0 takes a plot off sale. */
    public static Result sale(ServerLevel level, RegionStore store, Region r, long price) {
        String problem = claimProblem(level, r);
        if (problem != null) {
            return Result.fail(problem);
        }
        ClaimData.set(r, ClaimData.PRICE, price);
        if (price > 0) {
            r.setType(RegionType.PLOT_FOR_SALE);
        } else if (r.type() == RegionType.PLOT_FOR_SALE) {
            r.setType(RegionType.PROTECTED);
        }
        store.touch(r);
        return Result.ok(price > 0 ? r.id() + " is for sale at " + com.mrgregles.bsp_region_guard.claim.Prices.text(com.mrgregles.bsp_region_guard.claim.Prices.tier(r), price) + "." : r.id() + " is not for sale.");
    }

    /** Opens a region for players to outline their own plots at {@code cost} pieces per block; 0 closes it. */
    public static Result open(ServerLevel level, RegionStore store, Region r, long cost) {
        String problem = claimProblem(level, r);
        if (problem != null) {
            return Result.fail(problem);
        }
        ClaimData.set(r, ClaimData.COST_PER_BLOCK, cost);
        if (cost > 0) {
            r.setType(RegionType.OPEN_FOR_BUYING);
        } else if (r.type() == RegionType.OPEN_FOR_BUYING) {
            r.setType(RegionType.PROTECTED);
        }
        store.touch(r);
        return Result.ok(cost > 0 ? r.id() + " is open for buying at " + com.mrgregles.bsp_region_guard.claim.Prices.text(com.mrgregles.bsp_region_guard.claim.Prices.tier(r), cost) + " per block." : r.id() + " is closed for buying.");
    }

    /** An open area's own plot size limits; 0 leaves a limit to the config. */
    public static Result plotSizes(RegionStore store, Region r, int min, int max) {
        ClaimData.set(r, ClaimData.MIN_SIZE, min);
        ClaimData.set(r, ClaimData.MAX_SIZE, max);
        store.touch(r);
        return Result.ok(min > 0 || max > 0 ? "Plots in " + r.id() + " are " + min + " to " + max + " blocks a side." : "Plot sizes in " + r.id() + " follow the config.");
    }

    /** The coin tier a plot or open area prices in (D95); {@code default} follows the config's {@code claims.coinTier}. */
    public static Result coinTier(RegionStore store, Region r, String value) {
        String v = value.trim().toLowerCase(Locale.ROOT);
        List<String> tiers = BspCore.coinTiers();
        if (r.isGlobal()) {
            return Result.fail("The world default has no prices.");
        }
        if (v.isEmpty() || v.equals("default")) {
            r.typeData().remove(com.mrgregles.bsp_region_guard.claim.Prices.COIN_TIER);
        } else if (!tiers.contains(v)) {
            return Result.fail(tiers.isEmpty() ? "This BSP Core has no Shatter Coins." : "Coin tiers: " + String.join(", ", tiers) + ", or default.");
        } else {
            r.typeData().putString(com.mrgregles.bsp_region_guard.claim.Prices.COIN_TIER, v);
        }
        store.touch(r);
        String tier = com.mrgregles.bsp_region_guard.claim.Prices.tier(r);
        return Result.ok(tier == null ? r.id() + " will price in " + (v.isEmpty() || v.equals("default") ? "the config's tier" : v) + " coins once claims.currency is coins."
                : r.id() + " prices in " + tier + " coins.");
    }

    /** A plot's whole look from the PLOT LOOK window (D105 to D114), {@code arrow;#FFD23A;1.0;1.0;3}. */
    public static Result plotLook(RegionStore store, Region r, String line) {
        if (r.isGlobal()) {
            return Result.fail("The world default has no look; set it on a plot for sale or an open area.");
        }
        com.mrgregles.bsp_region_guard.claim.PlotLook look = com.mrgregles.bsp_region_guard.claim.PlotLook.parse(line);
        if (look == null) {
            return Result.fail("That look could not be read.");
        }
        look.save(r);
        store.touch(r);
        return Result.ok(r.id() + " now shows " + lookText(look) + ".");
    }

    /** One part of a plot's look by command: marker, colour, size, namesize or height. */
    public static Result plotLookPart(RegionStore store, Region r, String part, String value) {
        if (r.isGlobal()) {
            return Result.fail("The world default has no look; set it on a plot for sale or an open area.");
        }
        var look = com.mrgregles.bsp_region_guard.claim.PlotLook.of(r);
        String v = value.trim().toLowerCase(Locale.ROOT);
        try {
            look = switch (part.toLowerCase(Locale.ROOT)) {
                case "marker" -> {
                    if (!com.mrgregles.bsp_region_guard.claim.PlotLook.MARKERS.contains(v)) {
                        throw new IllegalArgumentException("Markers: " + String.join(", ", com.mrgregles.bsp_region_guard.claim.PlotLook.MARKERS) + ".");
                    }
                    yield look.withMarker(v);
                }
                case "colour", "color" -> {
                    Integer c = com.mrgregles.bsp_region_guard.claim.PlotLook.parseColour(v);
                    if (c == null) {
                        throw new IllegalArgumentException("A colour is six hex digits, for example #FFD23A.");
                    }
                    yield look.withColour(c);
                }
                case "size" -> look.withSize(Float.parseFloat(v));
                case "namesize" -> look.withText(Float.parseFloat(v));
                case "height" -> look.withHeight(Integer.parseInt(v));
                default -> throw new IllegalArgumentException("Parts: marker, colour, size, namesize, height.");
            };
        } catch (NumberFormatException e) {
            return Result.fail("Give a number, for example 1.5 for a size or 4 for a height.");
        } catch (IllegalArgumentException e) {
            return Result.fail(e.getMessage());
        }
        look.save(r);
        store.touch(r);
        return Result.ok(r.id() + " now shows " + lookText(look) + ".");
    }

    public static String lookText(com.mrgregles.bsp_region_guard.claim.PlotLook look) {
        return (look.marker().equals("outline") ? "just the outline" : "the " + look.marker()) + " in " + look.hex() + ", size " + look.size()
                + ", name size " + look.text() + ", " + look.height() + " block" + (look.height() == 1 ? "" : "s") + " above the ground";
    }

    /** The most plots one player may own inside this region (D100); empty or {@code none} removes the limit. */
    public static Result plotLimit(RegionStore store, Region r, String value) {
        String v = value.trim().toLowerCase(Locale.ROOT);
        if (v.isEmpty() || v.equals("none")) {
            r.typeData().remove(ClaimData.PLOT_LIMIT);
            store.touch(r);
            return Result.ok(r.isGlobal() ? "Plots per player in this world follow the config and rank limits again."
                    : "No limit on plots per player inside " + r.id() + ".");
        }
        int n;
        try {
            n = Integer.parseInt(v);
        } catch (NumberFormatException e) {
            return Result.fail("Give a number of plots (0 or more), or none.");
        }
        if (n < 0 || n > 1000) {
            return Result.fail("Give a number of plots from 0 to 1000, or none.");
        }
        r.typeData().putInt(ClaimData.PLOT_LIMIT, n);
        store.touch(r);
        return Result.ok(r.isGlobal() ? "A player may own " + n + " plot" + (n == 1 ? "" : "s") + " in this world (rank limits can raise it)."
                : "A player may own " + n + " plot" + (n == 1 ? "" : "s") + " inside " + r.id() + ".");
    }

    /** The flags buyers of this plot (or of plots in this area) may set; {@code default} means the config's list. */
    public static Result plotFlags(RegionStore store, Region r, String flags) {
        List<String> unknown = ClaimFlags.setAllowed(r, flags);
        store.touch(r);
        String now = String.join(", ", ClaimFlags.allowedFor(store, r));
        return Result.ok("Buyers of " + r.id() + " may set: " + now + (unknown.isEmpty() ? "" : " (not flags, ignored: " + String.join(", ", unknown) + ")"));
    }

    // ------------------------------------------------------------------ triggers

    public static Result addTrigger(@Nullable ServerPlayer player, RegionStore store, Region r, String causeName, String destination) {
        RegionTriggerEvent.Cause cause;
        try {
            cause = RegionTriggerEvent.Cause.valueOf(causeName.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return Result.fail("Causes: enter, exit, timer, shutdown.");
        }
        if (cause == RegionTriggerEvent.Cause.EDGE) {
            return Result.fail("Edge travel is set with /rg border link, not as a trigger. Causes: enter, exit, timer, shutdown.");
        }
        try {
            Trigger trigger = Triggers.parse(player, cause, destination);
            List<Trigger> triggers = Trigger.of(r.typeData());
            triggers.add(trigger);
            Trigger.store(r.typeData(), triggers);
            store.touch(r);
            return Result.ok("Trigger added to " + r.id() + ": " + trigger.describe() + (trigger.server().isEmpty() ? "" : " (cross-server: BSP Teleport carries it out)"));
        } catch (IllegalArgumentException e) {
            return Result.fail(e.getMessage());
        }
    }

    /** {@code index} counts from 1, as {@code /rg trigger list} shows. */
    public static Result removeTrigger(RegionStore store, Region r, int index) {
        List<Trigger> triggers = Trigger.of(r.typeData());
        if (index < 1 || index > triggers.size()) {
            return Result.fail(r.id() + " has " + triggers.size() + " trigger" + (triggers.size() == 1 ? "" : "s") + "; there is no number " + index + ".");
        }
        triggers.remove(index - 1);
        Trigger.store(r.typeData(), triggers);
        store.touch(r);
        return Result.ok("Trigger " + index + " removed from " + r.id() + ".");
    }

    // ------------------------------------------------------------------ mines

    @Nullable
    private static Result notAMine(Region r) {
        return r.type() == RegionType.MINE ? null : Result.fail(r.id() + " is not a mine. Use /rg mine create " + r.id() + " first.");
    }

    /**
     * The whole fill table from the MINE FILL window (D115 to D117): {@code table} is {@code block=tenths;...} adding up
     * to 100.0% ({@link MineData#WHOLE}); {@code rest} is the block that fills the remaining space, or empty.
     */
    public static Result mineFill(RegionStore store, Region r, String table, String rest) {
        Result notMine = notAMine(r);
        if (notMine != null) {
            return notMine;
        }
        List<MineData.Entry> entries = new java.util.ArrayList<>();
        Result bad = readFill(table, rest, entries);
        if (bad != null) {
            return bad;
        }
        ResourceLocation filler = rest.isBlank() ? null : ResourceLocation.tryParse(rest.trim());
        MineData.setFill(r, entries);
        MineData.setFiller(r, filler);
        store.touch(r);
        return Result.ok(r.id() + ": " + entries.size() + " block" + (entries.size() == 1 ? "" : "s") + (filler == null ? "." : ", the rest filled with " + filler + "."));
    }

    /** Reads a fill table ({@code block=tenths;...}) into {@code entries}; null when it is good, otherwise the refusal. */
    @Nullable
    public static Result readFill(String table, String rest, List<MineData.Entry> entries) {
        int total = 0;
        for (String part : table.split(";")) {
            if (part.isBlank()) {
                continue;
            }
            int eq = part.lastIndexOf('=');
            ResourceLocation id = eq < 0 ? null : ResourceLocation.tryParse(part.substring(0, eq).trim());
            if (id == null || !ForgeRegistries.BLOCKS.containsKey(id) || ForgeRegistries.BLOCKS.getValue(id) == net.minecraft.world.level.block.Blocks.AIR) {
                return Result.fail("Not a block: " + part + ".");
            }
            int share;
            try {
                share = Integer.parseInt(part.substring(eq + 1).trim());
            } catch (NumberFormatException e) {
                return Result.fail("Not a share: " + part + ".");
            }
            if (share <= 0 || share > MineData.WHOLE) {
                return Result.fail("Every block needs a share above 0%: " + id + ".");
            }
            if (entries.stream().anyMatch(x -> x.block().equals(id))) {
                return Result.fail(id + " is in the list twice.");
            }
            entries.add(new MineData.Entry(id, share));
            total += share;
        }
        if (entries.isEmpty()) {
            return Result.fail("A mine needs at least one block.");
        }
        if (entries.size() > MineData.MAX_ROWS) {
            return Result.fail("A mine takes at most " + MineData.MAX_ROWS + " blocks.");
        }
        if (total != MineData.WHOLE) {
            return Result.fail(String.format(Locale.ROOT, "The shares add up to %.1f%%; they must make 100%%.", total / 10.0));
        }
        ResourceLocation filler = rest.isBlank() ? null : ResourceLocation.tryParse(rest.trim());
        if (filler != null && entries.stream().noneMatch(x -> x.block().equals(filler))) {
            return Result.fail("The block that fills the rest must be in the list.");
        }
        return null;
    }

    public static Result makeMine(RegionStore store, Region r) {
        if (r.isGlobal()) {
            return Result.fail("The world default cannot be a mine.");
        }
        if (!r.hasCorners()) {
            return needsCorners(r, "be a mine");
        }
        Mines.makeMine(store, r);
        return Result.ok(r.id() + " is now a mine: breaking is allowed inside, placing is not. Add blocks with /rg mine add " + r.id() + " <block> <weight>.");
    }

    /** Sets a block's weight in the fill table; 0 removes it. */
    public static Result mineBlock(RegionStore store, Region r, @Nullable ResourceLocation block, int weight) {
        Result notMine = notAMine(r);
        if (notMine != null) {
            return notMine;
        }
        if (block == null || weight > 0 && !ForgeRegistries.BLOCKS.containsKey(block)) {
            return Result.fail("No block called " + block + ".");
        }
        MineData.put(r, block, weight);
        store.touch(r);
        return Result.ok(weight > 0 ? block + " added to " + r.id() + " with weight " + weight + "." : block + " removed from " + r.id() + ".");
    }

    /** "coal_ore" means "minecraft:coal_ore"; null when the text is not a block id. */
    @Nullable
    public static ResourceLocation blockId(String text) {
        String t = text.trim();
        return ResourceLocation.tryParse(t.contains(":") ? t : "minecraft:" + t);
    }

    public static Result mineInterval(RegionStore store, Region r, int seconds) {
        Result notMine = notAMine(r);
        if (notMine != null) {
            return notMine;
        }
        Mines.schedule(store, r, seconds);
        return Result.ok(seconds > 0 ? r.id() + " resets every " + seconds + " seconds; the first reset is in " + seconds + " seconds." : r.id() + " no longer resets on its own.");
    }

    /** Where players inside are moved on a reset: where the player stands, or (clear) just above the mine. */
    public static Result mineSpawn(ServerPlayer p, RegionStore store, Region r, boolean clear) {
        Result notMine = notAMine(r);
        if (notMine != null) {
            return notMine;
        }
        MineData.setSpawn(r, clear ? null : FlagLocation.of(p.serverLevel(), p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot()));
        store.touch(r);
        return Result.ok(clear ? "Reset spawn of " + r.id() + " cleared." : "Players in " + r.id() + " are moved here when it resets.");
    }

    /** Where players inside are moved on a reset; null clears it (just above the mine). */
    public static Result mineSpawn(RegionStore store, Region r, @Nullable FlagLocation spawn) {
        Result notMine = notAMine(r);
        if (notMine != null) {
            return notMine;
        }
        MineData.setSpawn(r, spawn);
        store.touch(r);
        return Result.ok(spawn == null ? "Reset spawn of " + r.id() + " cleared." : "Players in " + r.id() + " are moved to " + spawn.format() + " when it resets.");
    }

    /** Words that clear a mine's back warp. */
    public static boolean clearsBackWarp(@Nullable String warp) {
        return warp == null || warp.isBlank() || warp.trim().equalsIgnoreCase("none");
    }

    /**
     * The BSP-Teleport warp a {@code /back} out of this mine leads to (TR7, D201); {@code none} or blank clears it.
     * The name is saved as typed. With BSP-Teleport present, a name that is not one of its warps (ignoring capitals)
     * is still saved, with a warning (D204).
     */
    public static Result mineBackWarp(RegionStore store, Region r, @Nullable String warp) {
        Result notMine = notAMine(r);
        if (notMine != null) {
            return notMine;
        }
        // the screen shows an answer on one short line, so the texts stay short (TR7 audit)
        if (clearsBackWarp(warp)) {
            if (!MineData.backWarp(r).isEmpty()) { // an edit that changes nothing does not move the edit version
                MineData.setBackWarp(r, null);
                store.touch(r);
            }
            return Result.ok("Back warp of " + r.id() + " cleared.");
        }
        String name = warp.trim();
        if (name.length() > MineData.MAX_WARP_LENGTH || name.chars().anyMatch(c -> Character.isWhitespace(c) || Character.isISOControl(c))) {
            return Result.fail("A warp name is one word of at most " + MineData.MAX_WARP_LENGTH + " characters.");
        }
        if (!MineData.backWarp(r).equals(name)) {
            MineData.setBackWarp(r, name);
            store.touch(r);
        }
        List<String> warps = com.mrgregles.bsp_region_guard.compat.BspTeleport.warpNames();
        if (warps != null && warps.stream().noneMatch(w -> w.equalsIgnoreCase(name))) {
            return Result.ok("Saved, but there is no warp called " + name + " yet.");
        }
        return Result.ok("/back out of " + r.id() + " leads to the warp " + name + ".");
    }

    public static Result mineShell(ServerLevel level, RegionStore store, Region r, int radius) {
        Result notMine = notAMine(r);
        if (notMine != null) {
            return notMine;
        }
        if ((r.id() + SHELL).length() > Region.MAX_ID_LENGTH) {
            return Result.fail(r.id() + " is too long an id for a shell (" + r.id() + SHELL + " is over " + Region.MAX_ID_LENGTH + " characters). Rename the mine first.");
        }
        int clamped = Math.max(1, Math.min(64, radius));
        Region shell = Mines.makeShell(level, store, r, clamped);
        return Result.ok(shell.id() + " surrounds " + r.id() + " by " + clamped + " blocks: only the mine can be dug there, nothing can be placed.");
    }

    public static Result mineReset(ServerLevel level, RegionStore store, Region r) {
        Result notMine = notAMine(r);
        return notMine != null ? notMine : Result.ok(Mines.reset(level, store, r));
    }

    // ------------------------------------------------------------------ the world border (D36 to D39)

    /** Sets this world's border: a square {@code width} blocks across around {@code (centerX, centerZ)}. */
    public static Result border(ServerLevel level, int width, double centerX, double centerZ) {
        if (width < 16) {
            return Result.fail("A world border must be at least 16 blocks across.");
        }
        Border b = new Border(centerX, centerZ, width);
        com.mrgregles.bsp_region_guard.protection.WorldBorders.set(level, b);
        return Result.ok("World border of " + level.dimension().location() + ": " + b + "."
                + (level.dimension() == net.minecraft.world.level.Level.OVERWORLD ? " The wall shows in game." : ""));
    }

    public static Result borderOff(ServerLevel level) {
        if (com.mrgregles.bsp_region_guard.protection.WorldBorders.of(level) == null) {
            return Result.fail(level.dimension().location() + " has no world border.");
        }
        com.mrgregles.bsp_region_guard.protection.WorldBorders.set(level, null);
        return Result.ok("World border of " + level.dimension().location() + " removed.");
    }

    /** Plots in this world while it counts as a PvP world (D92): allow, deny, or default (the config decides). */
    public static Result plotsInPvp(ServerLevel level, String value) {
        String v = value.trim().toLowerCase(Locale.ROOT);
        if (!v.equals("allow") && !v.equals("deny") && !v.equals("default")) {
            return Result.fail("Use allow, deny or default.");
        }
        RegionStore store = RegionStore.get(level);
        Region global = store.global();
        if (v.equals("default")) {
            global.typeData().remove(TotemRule.PLOTS_IN_PVP);
        } else {
            global.typeData().putString(TotemRule.PLOTS_IN_PVP, v);
        }
        store.touch(global);
        String now = switch (TotemRule.plotRule(level)) {
            case NOT_PVP -> "Plots are allowed: " + level.dimension().location() + " is not a PvP world.";
            case PVP_DENIED -> "Plots are allowed: pvp is denied on the world default.";
            case WORLD_ALLOWS, CONFIG_ALLOWS -> "Plots are allowed in " + level.dimension().location() + ".";
            default -> "Plots are refused in " + level.dimension().location() + " (a PvP world).";
        };
        return Result.ok(now);
    }

    // ------------------------------------------------------------------ edge links (D40 to D42)

    /** Links an edge of this world to an edge of a world on another server; two-way. */
    public static Result edgeLink(ServerLevel level, String side, String server, String world, String theirSide) {
        var mine = com.mrgregles.bsp_region_guard.protection.EdgeLinks.Side.parse(side);
        var theirs = com.mrgregles.bsp_region_guard.protection.EdgeLinks.Side.parse(theirSide);
        if (mine == null || theirs == null) {
            return Result.fail("Sides: north, east, south, west.");
        }
        String dim = world.contains(":") ? world : "minecraft:" + world;
        var out = com.mrgregles.bsp_region_guard.protection.EdgeLinks.link(level, mine, new com.mrgregles.bsp_region_guard.protection.EdgeLinks.Place(server, dim, theirs));
        return new Result(out.ok(), out.message());
    }

    public static Result edgeUnlink(ServerLevel level, String side) {
        var mine = com.mrgregles.bsp_region_guard.protection.EdgeLinks.Side.parse(side);
        if (mine == null) {
            return Result.fail("Sides: north, east, south, west.");
        }
        var out = com.mrgregles.bsp_region_guard.protection.EdgeLinks.unlink(level, mine);
        return new Result(out.ok(), out.message());
    }
}
