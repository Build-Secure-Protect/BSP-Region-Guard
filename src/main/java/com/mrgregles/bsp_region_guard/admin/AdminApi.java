package com.mrgregles.bsp_region_guard.admin;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.api.Border;
import com.mrgregles.bsp_region_guard.api.ClaimResult;
import com.mrgregles.bsp_region_guard.api.Cuboid;
import com.mrgregles.bsp_region_guard.api.RegionAdmin;
import com.mrgregles.bsp_region_guard.api.RegionView;
import com.mrgregles.bsp_region_guard.claim.ClaimData;
import com.mrgregles.bsp_region_guard.claim.Claims;
import com.mrgregles.bsp_region_guard.claim.OwnerFlags;
import com.mrgregles.bsp_region_guard.claim.PlotMap;
import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.flag.Flag;
import com.mrgregles.bsp_region_guard.flag.FlagContext;
import com.mrgregles.bsp_region_guard.flag.FlagLocation;
import com.mrgregles.bsp_region_guard.flag.FlagRegistry;
import com.mrgregles.bsp_region_guard.mine.MineData;
import com.mrgregles.bsp_region_guard.mine.Mines;
import com.mrgregles.bsp_region_guard.protection.TotemRule;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import com.mrgregles.bsp_region_guard.region.RegionType;
import com.mrgregles.bsp_region_guard.region.RegionViews;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * The admin api ({@code RegionGuardApi.get().admin()}, SU-RG4 and SU-RG5). Each edit finds the region, checks the
 * expected version (D182), runs the same {@link RegionEdits} call as {@code /rg}, and writes one log line naming the
 * actor (D187).
 */
public final class AdminApi implements RegionAdmin {
    public static final AdminApi INSTANCE = new AdminApi();
    /** The kinds a region may be switched between (D190). */
    private static final Set<RegionType> SWITCHABLE = Set.of(RegionType.PROTECTED, RegionType.PLOT_FOR_SALE, RegionType.OPEN_FOR_BUYING);
    private static final int MAX_NAME = 64;

    private AdminApi() {
    }

    @FunctionalInterface
    private interface Op {
        RegionEdits.Result apply(RegionStore store, Region r);
    }

    private static Result fail(String message) {
        return new Result(false, false, message, null, -1);
    }

    private static Result refuse(Region r, String message) {
        return new Result(false, false, message, r.id(), r.editVersion());
    }

    /** Finds the region, checks the version, applies {@code op}, logs. The region keeps its id. */
    /** Null when called on the server thread; otherwise the refusal (the store is not safe to touch from other threads). */
    @Nullable
    static Result offThread(ServerLevel level) {
        return level != null && level.getServer().isSameThread() ? null
                : fail(level == null ? "No world given." : "Region Guard's admin api runs on the server thread only: call it inside server.execute(...).");
    }

    private static Result edit(ServerLevel level, String regionId, int expected, String actor, Op op) {
        Result wrongThread = offThread(level);
        if (wrongThread != null) {
            return wrongThread;
        }
        if (regionId == null || regionId.isBlank()) {
            return fail("No region id given.");
        }
        RegionStore store = RegionStore.get(level);
        Region r = store.get(regionId);
        if (r == null) {
            return fail("No region named '" + regionId + "' in " + level.dimension().location() + ".");
        }
        if (r.editVersion() != expected) {
            return new Result(false, true, r.id() + " changed meanwhile (version " + r.editVersion() + ", not " + expected + "). Read it again.", r.id(), r.editVersion());
        }
        RegionEdits.Result res;
        try {
            res = op.apply(store, r);
        } catch (RuntimeException e) { // a rule the edit did not expect: say so instead of throwing into the caller
            BSPRegionGuard.LOGGER.warn("Region api, {}: an edit of {} failed", actor, r.id(), e);
            res = no("That could not be done: " + e.getMessage());
        }
        Region after = store.get(r.id());
        if (res.ok()) {
            log(level, actor, res.message());
        }
        return new Result(res.ok(), false, res.message(), after == null ? null : after.id(), after == null ? -1 : after.editVersion());
    }

    private static void log(ServerLevel level, String actor, String message) {
        BSPRegionGuard.LOGGER.info("Region api, {} in {}: {}", actor == null || actor.isBlank() ? "(no name)" : actor, level.dimension().location(), message);
    }

    private static RegionEdits.Result ok(String message) {
        return new RegionEdits.Result(true, message);
    }

    private static RegionEdits.Result no(String message) {
        return new RegionEdits.Result(false, message);
    }

    // ------------------------------------------------------------------ flags

    @Override
    public Result setFlag(ServerLevel level, String regionId, int expectedVersion, String actor, String flagName, @Nullable String value, @Nullable String audience) {
        return edit(level, regionId, expectedVersion, actor, (store, r) -> {
            Flag<?> flag = flagName == null ? null : FlagRegistry.get(flagName.trim());
            if (flag == null) {
                return no("No flag named '" + flagName + "'.");
            }
            String list = audience == null || audience.isBlank() ? OwnerFlags.VISITORS : audience.trim().toLowerCase(Locale.ROOT);
            FlagContext context = new FlagContext(level, null);
            return switch (list) {
                case OwnerFlags.VISITORS -> RegionEdits.flag(store, r, flag, value, context);
                case OwnerFlags.OWNERS, OwnerFlags.MEMBERS -> RegionEdits.listFlag(store, r, list, flag, value, context);
                default -> no("Audiences: visitors, owners, members.");
            };
        });
    }

    // ------------------------------------------------------------------ identity and shape

    @Override
    public Result setName(ServerLevel level, String regionId, int expectedVersion, String actor, String name) {
        return edit(level, regionId, expectedVersion, actor, (store, r) -> {
            String n = name == null ? "" : name.trim();
            if (n.length() > MAX_NAME) {
                return no("A name is at most " + MAX_NAME + " characters.");
            }
            r.setName(n.isEmpty() ? r.id() : n);
            store.touch(r);
            return ok("Region " + r.id() + " is now called \"" + r.name() + "\".");
        });
    }

    @Override
    public Result rename(ServerLevel level, String regionId, int expectedVersion, String actor, String newId) {
        Result wrongThread = offThread(level);
        if (wrongThread != null) {
            return wrongThread;
        }
        if (regionId == null || regionId.isBlank()) {
            return fail("No region id given.");
        }
        RegionStore store = RegionStore.get(level);
        Region r = store.get(regionId);
        if (r == null) {
            return fail("No region named '" + regionId + "' in " + level.dimension().location() + ".");
        }
        if (r.editVersion() != expectedVersion) {
            return new Result(false, true, r.id() + " changed meanwhile (version " + r.editVersion() + ", not " + expectedVersion + "). Read it again.", r.id(), r.editVersion());
        }
        String id = newId == null ? "" : newId.trim().toLowerCase(Locale.ROOT);
        if (id.equals(r.id())) {
            return new Result(true, false, "Region " + r.id() + " already has that id.", r.id(), r.editVersion());
        }
        if (RegionViews.shellOf(store, r) != null) {
            return refuse(r, r.id() + " is a mine's shell; it takes its id from the mine. Rename the mine.");
        }
        if (com.mrgregles.bsp_region_guard.claim.PlotBlocks.busy(r.id())) {
            return refuse(r, "The blocks of " + r.id() + " are still being worked on; try again shortly.");
        }
        String problem = RegionEdits.idProblem(store, r, id);
        if (problem != null) {
            return refuse(r, problem);
        }
        String oldId = r.id();
        Region now;
        try {
            now = RegionEdits.moveId(store, r, id);
        } catch (RuntimeException e) {
            BSPRegionGuard.LOGGER.warn("Region api, {}: renaming {} to {} failed", actor, oldId, id, e);
            Region still = store.get(oldId) != null ? store.get(oldId) : store.get(id);
            return new Result(false, false, "That could not be done: " + e.getMessage(), still == null ? null : still.id(), still == null ? -1 : still.editVersion());
        }
        String message = "Region " + oldId + " is now " + now.id() + ".";
        log(level, actor, message);
        return new Result(true, false, message, now.id(), now.editVersion());
    }

    @Override
    public Result setPriority(ServerLevel level, String regionId, int expectedVersion, String actor, int priority) {
        return edit(level, regionId, expectedVersion, actor, (store, r) -> {
            if (PlotMap.isPlot(r) && r.hasCorners()) {
                String overlap = PlotMap.overlapProblem(store, r.bounds(), priority, r.id());
                if (overlap != null) {
                    return no("Priority " + priority + " doesn't fit: " + overlap);
                }
            }
            Region shell = RegionEdits.shellOf(store, r);
            if (shell != null && priority <= shell.priority()) {
                return no(r.id() + " stays above its shell: give it a priority above " + shell.priority() + ".");
            }
            String mineId = RegionViews.shellOf(store, r);
            Region mine = mineId == null ? null : store.get(mineId);
            if (mine != null && priority >= mine.priority()) {
                return no(r.id() + " stays below its mine: give it a priority below " + mine.priority() + ".");
            }
            return RegionEdits.priority(store, r, priority);
        });
    }

    @Override
    public Result setParent(ServerLevel level, String regionId, int expectedVersion, String actor, @Nullable String parentId) {
        return edit(level, regionId, expectedVersion, actor, (store, r) -> RegionEdits.parent(store, r, parentId == null ? "" : parentId));
    }

    @Override
    public Result setType(ServerLevel level, String regionId, int expectedVersion, String actor, String type) {
        return edit(level, regionId, expectedVersion, actor, (store, r) -> {
            RegionType to = type == null ? null : RegionType.byKey(type.trim().toLowerCase(Locale.ROOT));
            if (!SWITCHABLE.contains(r.type())) {
                return no(r.id() + " is a " + r.type().key().replace('_', ' ') + " region and keeps its kind (D190).");
            }
            if (to == null || !SWITCHABLE.contains(to)) {
                return no("Kinds switch only between protected, plot_for_sale and open_for_buying (D190).");
            }
            if (to == r.type()) {
                return ok(r.id() + " already is a " + to.key().replace('_', ' ') + " region.");
            }
            if (to == RegionType.PLOT_FOR_SALE && ClaimData.price(r) <= 0) {
                return no(r.id() + " has no price yet; put it up for sale with a price instead.");
            }
            if (to == RegionType.OPEN_FOR_BUYING && ClaimData.costPerBlock(r) <= 0) {
                return no(r.id() + " has no cost per block yet; open it for buying with a cost instead.");
            }
            if (to != RegionType.PROTECTED) {
                String overlap = PlotMap.overlapProblem(store, r.bounds(), r.priority(), r.id());
                if (overlap != null) {
                    return no(r.id() + " can't be a " + to.key().replace('_', ' ') + " region: " + overlap);
                }
            }
            return RegionEdits.type(level, store, r, to.key());
        });
    }

    /** The region map refuses to change a plot whose blocks are being moved or restored; so does the api. */
    @Nullable
    private static RegionEdits.Result busy(Region r) {
        return com.mrgregles.bsp_region_guard.claim.PlotBlocks.busy(r.id()) ? no("The blocks of " + r.id() + " are still being worked on; try again shortly.") : null;
    }

    @Override
    public Result redefine(ServerLevel level, String regionId, int expectedVersion, String actor, Cuboid box) {
        return edit(level, regionId, expectedVersion, actor, (store, r) -> {
            RegionEdits.Result busy = busy(r);
            if (busy != null) {
                return busy;
            }
            if (box != null && PlotMap.isPlot(r)) {
                String overlap = PlotMap.overlapProblem(store, box, r.priority(), r.id());
                if (overlap != null) {
                    return no("Can't put " + r.id() + " there: " + overlap);
                }
            }
            return RegionEdits.redefine(level, store, r, box);
        });
    }

    // ------------------------------------------------------------------ people

    private Result person(ServerLevel level, String regionId, int expectedVersion, String actor, UUID player, boolean owner, boolean add) {
        return edit(level, regionId, expectedVersion, actor, (store, r) -> {
            if (player == null) {
                return no("No player given.");
            }
            String who = nameOf(level, player);
            if (owner && !add && r.type() == RegionType.CLAIM && r.isOwner(player) && r.owners().size() == 1) {
                return no(who + " is the last owner of " + r.id() + ". Remove the claim instead (D186).");
            }
            boolean changed = owner ? (add ? r.addOwner(player) : r.removeOwner(player)) : (add ? r.addMember(player) : r.removeMember(player));
            if (!changed) {
                return ok("Nothing changed: " + who + (add ? " already is " : " is not ") + (owner ? "an owner" : "a member") + " of " + r.id() + ".");
            }
            store.touch(r);
            return ok(who + (add ? " is now " : " is no longer ") + (owner ? "an owner" : "a member") + " of " + r.id() + ".");
        });
    }

    private static String nameOf(ServerLevel level, UUID id) {
        var online = level.getServer().getPlayerList().getPlayer(id);
        if (online != null) {
            return online.getGameProfile().getName();
        }
        var cache = level.getServer().getProfileCache();
        return cache == null ? id.toString() : cache.get(id).map(com.mojang.authlib.GameProfile::getName).orElse(id.toString());
    }

    @Override
    public Result addOwner(ServerLevel level, String regionId, int expectedVersion, String actor, UUID player) {
        return person(level, regionId, expectedVersion, actor, player, true, true);
    }

    @Override
    public Result removeOwner(ServerLevel level, String regionId, int expectedVersion, String actor, UUID player) {
        return person(level, regionId, expectedVersion, actor, player, true, false);
    }

    @Override
    public Result addMember(ServerLevel level, String regionId, int expectedVersion, String actor, UUID player) {
        return person(level, regionId, expectedVersion, actor, player, false, true);
    }

    @Override
    public Result removeMember(ServerLevel level, String regionId, int expectedVersion, String actor, UUID player) {
        return person(level, regionId, expectedVersion, actor, player, false, false);
    }

    // ------------------------------------------------------------------ plots and open areas

    @Nullable
    private static RegionEdits.Result notSellable(Region r) {
        return SWITCHABLE.contains(r.type()) ? null : no(r.id() + " is a " + r.type().key().replace('_', ' ') + " region and keeps its kind (D190).");
    }

    @Override
    public Result sale(ServerLevel level, String regionId, int expectedVersion, String actor, long price) {
        return edit(level, regionId, expectedVersion, actor, (store, r) -> {
            RegionEdits.Result no = notSellable(r);
            if (no != null) {
                return no;
            }
            if (price < 0) {
                return no("A price is 0 or more.");
            }
            if (price > 0 && r.type() != RegionType.PLOT_FOR_SALE) {
                String overlap = PlotMap.overlapProblem(store, r.bounds(), r.priority(), r.id());
                if (overlap != null) {
                    return no(r.id() + " can't be a plot for sale: " + overlap);
                }
            }
            return RegionEdits.sale(level, store, r, price);
        });
    }

    @Override
    public Result open(ServerLevel level, String regionId, int expectedVersion, String actor, long costPerBlock, int minSize, int maxSize) {
        return edit(level, regionId, expectedVersion, actor, (store, r) -> {
            RegionEdits.Result no = notSellable(r);
            if (no != null) {
                return no;
            }
            String sizes = sizeProblem(costPerBlock, minSize, maxSize);
            if (sizes != null) {
                return no(sizes);
            }
            if (costPerBlock > 0 && r.type() != RegionType.OPEN_FOR_BUYING) {
                String overlap = PlotMap.overlapProblem(store, r.bounds(), r.priority(), r.id());
                if (overlap != null) {
                    return no(r.id() + " can't be an open area: " + overlap);
                }
            }
            RegionEdits.Result opened = RegionEdits.open(level, store, r, costPerBlock);
            if (!opened.ok() || costPerBlock <= 0) {
                return opened;
            }
            RegionEdits.plotSizes(store, r, minSize, maxSize);
            return ok(opened.message() + (minSize > 0 || maxSize > 0 ? " Plots are " + minSize + " to " + maxSize + " blocks a side." : ""));
        });
    }

    @Nullable
    private static String sizeProblem(long cost, int min, int max) {
        if (cost < 0) {
            return "A cost is 0 or more.";
        }
        if (min < 0 || max < 0) {
            return "Plot sides are 0 (the config's) or more.";
        }
        if (min > 0 && max > 0 && min > max) {
            return "The smallest plot side is above the largest.";
        }
        return null;
    }

    @Override
    public Result coinTier(ServerLevel level, String regionId, int expectedVersion, String actor, @Nullable String tier) {
        return edit(level, regionId, expectedVersion, actor, (store, r) -> RegionEdits.coinTier(store, r, tier == null ? "default" : tier));
    }

    @Override
    public Result plotLimit(ServerLevel level, String regionId, int expectedVersion, String actor, int limit) {
        return edit(level, regionId, expectedVersion, actor, (store, r) -> RegionEdits.plotLimit(store, r, limit < 0 ? "none" : Integer.toString(limit)));
    }

    @Override
    public Result look(ServerLevel level, String regionId, int expectedVersion, String actor, String look) {
        return edit(level, regionId, expectedVersion, actor, (store, r) -> RegionEdits.plotLook(store, r, look == null ? "" : look));
    }

    @Override
    public Result buyerFlags(ServerLevel level, String regionId, int expectedVersion, String actor, @Nullable List<String> flags) {
        return edit(level, regionId, expectedVersion, actor, (store, r) -> {
            if (!OwnerFlags.hasLists(r)) {
                return no("Only plots for sale, claims and open areas have a buyer.");
            }
            if (flags != null) {
                for (String f : flags) {
                    if (f == null || FlagRegistry.get(f.trim()) == null) {
                        return no("No flag named '" + f + "'.");
                    }
                }
            }
            String csv = flags == null ? "default" : flags.isEmpty() ? com.mrgregles.bsp_region_guard.claim.ClaimFlags.NONE : String.join(",", flags);
            return RegionEdits.plotFlags(store, r, csv);
        });
    }

    // ------------------------------------------------------------------ mines

    private static String table(List<RegionView.Fill> fill) {
        StringBuilder b = new StringBuilder();
        for (RegionView.Fill f : fill) {
            if (f == null) {
                continue;
            }
            b.append(b.length() == 0 ? "" : ";").append(f.block()).append('=').append(f.weight());
        }
        return b.toString();
    }

    @Override
    public Result mineFill(ServerLevel level, String regionId, int expectedVersion, String actor, List<RegionView.Fill> fill, @Nullable String filler) {
        return edit(level, regionId, expectedVersion, actor, (store, r) -> RegionEdits.mineFill(store, r, table(fill == null ? List.of() : fill), filler == null ? "" : filler));
    }

    @Override
    public Result mineInterval(ServerLevel level, String regionId, int expectedVersion, String actor, int seconds) {
        return edit(level, regionId, expectedVersion, actor, (store, r) -> seconds < 0 ? no("Seconds are 0 (no automatic reset) or more.") : RegionEdits.mineInterval(store, r, seconds));
    }

    @Override
    public Result mineSpawn(ServerLevel level, String regionId, int expectedVersion, String actor, @Nullable RegionView.Location spawn) {
        return edit(level, regionId, expectedVersion, actor, (store, r) -> {
            FlagLocation at = null;
            if (spawn != null) {
                ResourceLocation dim = ResourceLocation.tryParse(spawn.dimension() == null || spawn.dimension().isBlank() ? level.dimension().location().toString() : spawn.dimension());
                if (dim == null || level.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, dim)) == null) {
                    return no("No world called " + spawn.dimension() + " on this server.");
                }
                at = new FlagLocation(ResourceKey.create(Registries.DIMENSION, dim), spawn.x(), spawn.y(), spawn.z(), spawn.yaw(), spawn.pitch());
            }
            return RegionEdits.mineSpawn(store, r, at);
        });
    }

    @Override
    public Result mineBackWarp(ServerLevel level, String regionId, int expectedVersion, String actor, @Nullable String warp) {
        return edit(level, regionId, expectedVersion, actor, (store, r) -> RegionEdits.mineBackWarp(store, r, warp));
    }

    @Override
    public Result mineShell(ServerLevel level, String regionId, int expectedVersion, String actor, int radius) {
        return edit(level, regionId, expectedVersion, actor, (store, r) -> radius < 1 || radius > 64 ? no("A shell is 1 to 64 blocks thick.") : RegionEdits.mineShell(level, store, r, radius));
    }

    @Override
    public Result resetMine(ServerLevel level, String mineId, String actor) {
        Result wrongThread = offThread(level);
        if (wrongThread != null) {
            return wrongThread;
        }
        RegionStore store = RegionStore.get(level);
        Region r = mineId == null ? null : store.get(mineId);
        if (r == null) {
            return fail("No region named '" + mineId + "' in " + level.dimension().location() + ".");
        }
        RegionEdits.Result res = RegionEdits.mineReset(level, store, r);
        if (res.ok()) {
            log(level, actor, res.message());
        }
        return new Result(res.ok(), false, res.message(), r.id(), r.editVersion());
    }

    // ------------------------------------------------------------------ the world default

    @Override
    public Result border(ServerLevel level, int expectedVersion, String actor, @Nullable Border border) {
        Result first = makeWorldDefault(level, expectedVersion);
        if (first != null) {
            return first;
        }
        return edit(level, Region.GLOBAL_ID, expectedVersion, actor, (store, r) -> border == null ? RegionEdits.borderOff(level)
                : RegionEdits.border(level, border.size(), border.centerX(), border.centerZ()));
    }

    @Override
    public Result plotsInPvp(ServerLevel level, int expectedVersion, String actor, String value) {
        Result first = makeWorldDefault(level, expectedVersion);
        if (first != null) {
            return first;
        }
        return edit(level, Region.GLOBAL_ID, expectedVersion, actor, (store, r) -> RegionEdits.plotsInPvp(level, value == null ? "" : value));
    }

    /**
     * A world with no world default yet has none to read; its version counts as 0, and the first edit makes it. Null
     * when the edit may go on; otherwise the refusal.
     */
    @Nullable
    private static Result makeWorldDefault(ServerLevel level, int expectedVersion) {
        Result wrongThread = offThread(level);
        if (wrongThread != null) {
            return wrongThread;
        }
        RegionStore store = RegionStore.get(level);
        if (!store.hasGlobal()) {
            if (expectedVersion != 0) {
                return new Result(false, true, "This world has no world default yet; read it again (its version is 0).", null, 0);
            }
            store.global();
        }
        return null;
    }

    // ------------------------------------------------------------------ triggers

    @Override
    public Result addTrigger(ServerLevel level, String regionId, int expectedVersion, String actor, String cause, String destination) {
        return edit(level, regionId, expectedVersion, actor, (store, r) -> RegionEdits.addTrigger(null, store, r, cause == null ? "" : cause, destination == null ? "" : destination));
    }

    @Override
    public Result removeTrigger(ServerLevel level, String regionId, int expectedVersion, String actor, int index) {
        return edit(level, regionId, expectedVersion, actor, (store, r) -> RegionEdits.removeTrigger(store, r, index));
    }

    // ------------------------------------------------------------------ remove

    @Override
    public Result remove(ServerLevel level, String regionId, int expectedVersion, String actor) {
        return edit(level, regionId, expectedVersion, actor, (store, r) -> {
            if (r.isGlobal()) {
                return no("The world default can't be removed (D184).");
            }
            RegionEdits.Result busy = busy(r);
            if (busy != null) {
                return busy;
            }
            String mine = RegionViews.shellOf(store, r);
            if (mine != null) {
                return no(r.id() + " is the shell of " + mine + "; it goes when the mine is removed (D184).");
            }
            if (r.type() == RegionType.CLAIM) {
                ClaimResult res = Claims.INSTANCE.abandonByStaff(level, r.id());
                return new RegionEdits.Result(res.ok(), res.message());
            }
            return RegionEdits.remove(store, r);
        });
    }

    // ------------------------------------------------------------------ create (D191)

    @Override
    public Result preview(ServerLevel level, NewRegion spec) {
        Result wrongThread = offThread(level);
        if (wrongThread != null) {
            return wrongThread;
        }
        String problem = problem(level, spec);
        return problem != null ? fail(problem)
                : new Result(true, false, spec.id().trim().toLowerCase(Locale.ROOT) + " can be made: " + describe(spec) + ".", null, -1);
    }

    @Override
    public Result create(ServerLevel level, NewRegion spec, String actor) {
        Result wrongThread = offThread(level);
        if (wrongThread != null) {
            return wrongThread;
        }
        String problem = problem(level, spec);
        if (problem != null) {
            return fail(problem);
        }
        RegionStore store = RegionStore.get(level);
        RegionType type = RegionType.byKey(spec.type().trim().toLowerCase(Locale.ROOT));
        Region r = new Region(Region.validateId(spec.id().trim()), level.dimension(), spec.box(), RegionType.PROTECTED);
        r.setPriority(spec.priority());
        if (spec.name() != null && !spec.name().isBlank()) {
            r.setName(spec.name().trim());
        }
        if (spec.parentId() != null && !spec.parentId().isBlank()) {
            r.setParentId(store.get(spec.parentId().trim()).id());
        }
        store.add(r);
        switch (type) {
            case PLOT_FOR_SALE -> RegionEdits.sale(level, store, r, spec.price());
            case OPEN_FOR_BUYING -> {
                RegionEdits.open(level, store, r, spec.costPerBlock());
                if (spec.minSize() > 0 || spec.maxSize() > 0) {
                    RegionEdits.plotSizes(store, r, spec.minSize(), spec.maxSize());
                }
            }
            case MINE -> {
                Mines.makeMine(store, r);
                if (spec.fill() != null && !spec.fill().isEmpty()) {
                    RegionEdits.mineFill(store, r, table(spec.fill()), "");
                }
                if (spec.intervalSeconds() > 0) {
                    Mines.schedule(store, r, spec.intervalSeconds());
                }
            }
            default -> {
            }
        }
        String message = "Region " + r.id() + " made: " + describe(spec) + ".";
        log(level, actor, message);
        return new Result(true, false, message, r.id(), r.editVersion());
    }

    private static String describe(NewRegion spec) {
        Cuboid b = spec.box();
        String kind = spec.type().trim().toLowerCase(Locale.ROOT).replace('_', ' ');
        return kind + ", " + b.sizeX() + " x " + b.sizeY() + " x " + b.sizeZ() + " from " + b.minX() + " " + b.minY() + " " + b.minZ()
                + ", priority " + spec.priority();
    }

    /** Null when {@code spec} may be made here; otherwise why not, as the commands and the region map would say. */
    @Nullable
    static String problem(ServerLevel level, NewRegion spec) {
        if (spec == null || spec.id() == null || spec.id().isBlank()) {
            return "Give the new region an id.";
        }
        RegionStore store = RegionStore.get(level);
        String id = spec.id().trim().toLowerCase(Locale.ROOT);
        if (id.equals(Region.GLOBAL_ID)) {
            return "Each world has one world default; " + Region.GLOBAL_ID + " can't be made.";
        }
        try {
            Region.validateId(id);
        } catch (IllegalArgumentException e) {
            return "Id: " + e.getMessage() + ".";
        }
        if (store.has(id)) {
            return "A region called " + id + " already exists here.";
        }
        RegionType type = spec.type() == null ? null : RegionType.byKey(spec.type().trim().toLowerCase(Locale.ROOT));
        if (type == RegionType.CLAIM) {
            return "Claims are bought by players; make a plot for sale or an open area instead.";
        }
        if (type == RegionType.GLOBAL) {
            return "Each world has one world default; it can't be made.";
        }
        if (type == null) {
            return "Types: protected, mine, plot_for_sale, open_for_buying.";
        }
        Cuboid box = spec.box();
        if (box == null) {
            return "Give the new region's two corners.";
        }
        String height = RegionEdits.heightProblem(level, box);
        if (height != null) {
            return height;
        }
        if (spec.name() != null && spec.name().trim().length() > MAX_NAME) {
            return "A name is at most " + MAX_NAME + " characters.";
        }
        if (spec.parentId() != null && !spec.parentId().isBlank()) {
            Region parent = store.get(spec.parentId().trim());
            if (parent == null) {
                return "No region named '" + spec.parentId().trim() + "' in this world.";
            }
            if (parent.isGlobal()) {
                return "Every region already falls back to the world default; it can't be a parent (D189).";
            }
        }
        if (type == RegionType.PLOT_FOR_SALE || type == RegionType.OPEN_FOR_BUYING) {
            if (!TotemRule.claimsAllowedIn(level)) {
                return TotemRule.plotsRefused(level);
            }
            if (type == RegionType.PLOT_FOR_SALE && spec.price() <= 0) {
                return "A plot for sale needs a price above 0.";
            }
            if (type == RegionType.OPEN_FOR_BUYING) {
                if (spec.costPerBlock() <= 0) {
                    return "An open area needs a cost per block above 0.";
                }
                String sizes = sizeProblem(spec.costPerBlock(), spec.minSize(), spec.maxSize());
                if (sizes != null) {
                    return sizes;
                }
            }
            String overlap = PlotMap.overlapProblem(store, box, spec.priority(), null);
            if (overlap != null) {
                return "Can't put it here: " + overlap;
            }
        }
        if (type == RegionType.MINE) {
            if ((id + "_shell").length() > Region.MAX_ID_LENGTH) {
                return "A mine's id is at most " + (Region.MAX_ID_LENGTH - 6) + " characters, so its shell's id (" + id + "_shell) fits.";
            }
            if (spec.fill() != null && spec.fill().stream().anyMatch(java.util.Objects::isNull)) {
                return "A fill row is empty.";
            }
            if (spec.intervalSeconds() < 0) {
                return "Seconds are 0 (no automatic reset) or more.";
            }
            if (spec.fill() != null && !spec.fill().isEmpty()) {
                RegionEdits.Result bad = RegionEdits.readFill(table(spec.fill()), "", new ArrayList<>());
                if (bad != null) {
                    return bad.message();
                }
            }
        }
        return null;
    }
}
