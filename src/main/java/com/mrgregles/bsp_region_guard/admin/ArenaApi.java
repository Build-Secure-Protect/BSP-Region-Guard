package com.mrgregles.bsp_region_guard.admin;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.api.ArenaInfo;
import com.mrgregles.bsp_region_guard.api.ArenaService;
import com.mrgregles.bsp_region_guard.api.RegionAdmin.Result;
import com.mrgregles.bsp_region_guard.api.RegionView;
import com.mrgregles.bsp_region_guard.arena.ArenaCameras;
import com.mrgregles.bsp_region_guard.arena.ArenaGuards;
import com.mrgregles.bsp_region_guard.arena.ArenaInsurance;
import com.mrgregles.bsp_region_guard.arena.ArenaLoot;
import com.mrgregles.bsp_region_guard.arena.ArenaPodium;
import com.mrgregles.bsp_region_guard.arena.ArenaProfile;
import com.mrgregles.bsp_region_guard.arena.ArenaProfileEdits;
import com.mrgregles.bsp_region_guard.arena.ArenaProfiles;
import com.mrgregles.bsp_region_guard.arena.ArenaSky;
import com.mrgregles.bsp_region_guard.arena.ArenaStructures;
import com.mrgregles.bsp_region_guard.arena.ArenaTerrain;
import com.mrgregles.bsp_region_guard.arena.ArenaUse;
import com.mrgregles.bsp_region_guard.arena.ArenaViewers;
import com.mrgregles.bsp_region_guard.arena.Arenas;
import com.mrgregles.bsp_region_guard.arena.Extraction;
import com.mrgregles.bsp_region_guard.arena.RaidPoints;
import com.mrgregles.bsp_region_guard.arena.RaidStore;
import com.mrgregles.bsp_region_guard.arena.Raids;
import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.flag.FlagLocation;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionShape;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import com.mrgregles.bsp_region_guard.region.RegionType;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * The arenas api ({@code RegionGuardApi.get().arenas()}, X5, D401, D414): reads every arena's settings and state, and
 * runs every in-game control through the same code as the screens and {@code /rg arena}, with {@link AdminApi}'s version
 * check and log line.
 */
public final class ArenaApi implements ArenaService {
    public static final ArenaApi INSTANCE = new ArenaApi();

    private ArenaApi() {
    }

    // ------------------------------------------------------------------ reading

    @Override
    public List<ArenaInfo> all(ServerLevel level) {
        List<ArenaInfo> out = new ArrayList<>();
        if (AdminApi.offThread(level) != null) {
            return out;
        }
        for (Region r : RegionStore.get(level).all()) {
            if (r.type() == RegionType.ARENA) {
                out.add(info(level, r));
            }
        }
        out.sort(java.util.Comparator.comparing(ArenaInfo::id));
        return out;
    }

    @Override
    @Nullable
    public ArenaInfo get(ServerLevel level, String arenaId) {
        if (AdminApi.offThread(level) != null || arenaId == null) {
            return null;
        }
        Region r = RegionStore.get(level).get(arenaId);
        return r == null || r.type() != RegionType.ARENA ? null : info(level, r);
    }

    @Nullable
    private static RegionView.Location location(@Nullable FlagLocation l) {
        return l == null ? null : new RegionView.Location(l.dimension().location().toString(), l.x(), l.y(), l.z(), l.yaw(), l.pitch());
    }

    /** One arena as the api shows it. Public for tests. */
    public static ArenaInfo info(ServerLevel level, Region r) {
        MinecraftServer server = level.getServer();
        ArenaInfo.Battle battle = new ArenaInfo.Battle(Arenas.length(r), r.flag(com.mrgregles.bsp_region_guard.flag.Flags.PVP) == com.mrgregles.bsp_region_guard.flag.State.ALLOW,
                location(Arenas.exit(r)), Arenas.combatLog(r), Arenas.loginTime(r));
        ArenaInfo.Podium podium = new ArenaInfo.Podium(location(ArenaPodium.spot(r, 1)), location(ArenaPodium.spot(r, 2)), location(ArenaPodium.spot(r, 3)),
                ArenaPodium.announce(r).key());
        ArenaInfo.Sky sky = new ArenaInfo.Sky(ArenaSky.on(r), ArenaSky.style(r).key(), ArenaSky.height(r), ArenaSky.east(r), ArenaSky.south(r), ArenaSky.size(r));
        List<ArenaInfo.Camera> cameras = new ArrayList<>();
        for (ArenaCameras.Camera c : ArenaCameras.list(r)) {
            cameras.add(new ArenaInfo.Camera(c.name(), location(c.spot()), ArenaCameras.facing(c.spot().yaw(), c.spot().pitch())));
        }
        List<ArenaInfo.InsuranceTier> tiers = new ArrayList<>();
        for (ArenaInsurance.Tier t : ArenaInsurance.tiers(r)) {
            tiers.add(new ArenaInfo.InsuranceTier(t.name(), t.percent(), t.price(), t.coins()));
        }
        List<ArenaInfo.Cover> covered = new ArrayList<>();
        for (ArenaInsurance.Cover c : ArenaInsurance.covers(r)) {
            covered.add(new ArenaInfo.Cover(c.player(), c.name(), c.tier().name(), c.active()));
        }
        String grown = r.typeData().getString(ArenaUse.GROWN);
        ArenaInfo.Terrain terrain = new ArenaInfo.Terrain(List.copyOf(ArenaUse.ticked(r)), ArenaUse.random(r), ArenaUse.nextId(r), grown,
                r.typeData().getLong(ArenaUse.GROWN_AT), ArenaTerrain.progress(r));
        List<ArenaInfo.Pin> pins = new ArrayList<>();
        for (ArenaStructures.Pin p : ArenaStructures.pins(r)) {
            List<ArenaInfo.Guard> guards = new ArrayList<>();
            for (ArenaStructures.Guard g : p.guards()) {
                guards.add(new ArenaInfo.Guard(g.kind(), g.id(), g.count()));
            }
            pins.add(new ArenaInfo.Pin(p.structure(), p.x(), p.z(), p.turn(), p.tier(), List.copyOf(p.profiles()), guards));
        }
        boolean extraction = Raids.isExtraction(r);
        ArenaInfo.Raid raid = extraction ? new ArenaInfo.Raid(Raids.min(r), Raids.max(r), Raids.auto(r), Raids.every(r), Raids.regrow(r), Raids.spread(r),
                Extraction.openAfter(r), Extraction.random(r), points(r)) : null;
        return new ArenaInfo(r.id(), r.name(), r.editVersion(), r.dimension().location().toString(), r.shape().key(),
                r.shape() == RegionShape.BOX || !r.hasCorners() ? 0 : RegionShape.radiusOf(r.bounds()), r.hasCorners() ? r.bounds() : null,
                extraction ? "extraction" : "pvp", battle, podium, sky, cameras, ArenaViewers.spots(r, ArenaViewers.VIEWERS).size(),
                ArenaViewers.spots(r, ArenaViewers.SIGNS).size(), tiers, ArenaViewers.spots(r, ArenaInsurance.STANDS).size(), covered, terrain, pins, raid,
                live(server, r, extraction), schedule(r));
    }

    private static ArenaInfo.Schedule schedule(Region r) {
        List<ArenaInfo.Time> times = new ArrayList<>();
        for (com.mrgregles.bsp_region_guard.arena.ArenaSchedule.Entry e : com.mrgregles.bsp_region_guard.arena.ArenaSchedule.list(r)) {
            times.add(new ArenaInfo.Time(e.time(), e.dayKeys(), e.length()));
        }
        int bits = com.mrgregles.bsp_region_guard.arena.ArenaSchedule.warnings(r);
        List<Integer> warn = new ArrayList<>();
        for (int k = 0; k < com.mrgregles.bsp_region_guard.arena.ArenaSchedule.WARN_MINUTES.length; k++) {
            if ((bits >> k & 1) != 0) {
                warn.add(com.mrgregles.bsp_region_guard.arena.ArenaSchedule.WARN_MINUTES[k]);
            }
        }
        return new ArenaInfo.Schedule(times, warn, (bits & com.mrgregles.bsp_region_guard.arena.ArenaSchedule.NOW_BIT) != 0,
                com.mrgregles.bsp_region_guard.arena.ArenaSchedule.reach(r).key(), com.mrgregles.bsp_region_guard.arena.ArenaSchedule.minPlayers(r),
                com.mrgregles.bsp_region_guard.arena.ArenaSchedule.next(r, System.currentTimeMillis()), com.mrgregles.bsp_region_guard.arena.ArenaSchedule.zone().getId());
    }

    private static String days(List<String> days) {
        return days == null || days.isEmpty() ? "" : String.join(",", days);
    }

    private static String length(int seconds) {
        return seconds <= 0 ? "" : seconds + "s";
    }

    // ------------------------------------------------------------------ SCHEDULE (API 13)

    @Override
    public Result addScheduleTime(ServerLevel level, String arenaId, int expectedVersion, String actor, String time, List<String> days, int lengthSeconds) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> com.mrgregles.bsp_region_guard.arena.ArenaSchedule.add(store, r, time == null ? "" : time,
                days(days), length(lengthSeconds)));
    }

    @Override
    public Result editScheduleTime(ServerLevel level, String arenaId, int expectedVersion, String actor, int number, String time, List<String> days, int lengthSeconds) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> com.mrgregles.bsp_region_guard.arena.ArenaSchedule.edit(store, r, number, time == null ? "" : time,
                days(days), length(lengthSeconds)));
    }

    @Override
    public Result deleteScheduleTime(ServerLevel level, String arenaId, int expectedVersion, String actor, int number) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> com.mrgregles.bsp_region_guard.arena.ArenaSchedule.delete(store, r, number));
    }

    @Override
    public Result setWarnings(ServerLevel level, String arenaId, int expectedVersion, String actor, List<Integer> minutes, boolean atStart) {
        List<String> parts = new ArrayList<>();
        for (Integer m : minutes == null ? List.<Integer>of() : minutes) {
            parts.add(String.valueOf(m));
        }
        if (atStart) {
            parts.add("now");
        }
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> com.mrgregles.bsp_region_guard.arena.ArenaSchedule.setWarnings(store, r,
                parts.isEmpty() ? "none" : String.join(",", parts)));
    }

    @Override
    public Result setReach(ServerLevel level, String arenaId, int expectedVersion, String actor, String reach) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> com.mrgregles.bsp_region_guard.arena.ArenaSchedule.setReach(store, r, reach == null ? "" : reach));
    }

    @Override
    public Result setMinPlayers(ServerLevel level, String arenaId, int expectedVersion, String actor, int players) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> com.mrgregles.bsp_region_guard.arena.ArenaSchedule.setMin(store, r, players));
    }

    @Override
    public List<ArenaInfo.Upcoming> upcoming(MinecraftServer server) {
        List<ArenaInfo.Upcoming> out = new ArrayList<>();
        if (!onThread(server)) {
            return out;
        }
        for (var u : com.mrgregles.bsp_region_guard.arena.ArenaSchedule.network(server, System.currentTimeMillis())) {
            out.add(new ArenaInfo.Upcoming(u.server(), u.dimension(), u.arenaId(), u.arenaName(), u.mode(), u.startMillis()));
        }
        return out;
    }

    private static List<ArenaInfo.RaidPoint> points(Region r) {
        List<ArenaInfo.RaidPoint> out = new ArrayList<>();
        List<RaidPoints.Point> points = RaidPoints.list(r);
        List<RaidPoints.Placed> placed = RaidPoints.placed(r);
        List<Extraction.Opening> openings = Extraction.openings(r);
        for (int i = 0; i < points.size(); i++) {
            RaidPoints.Point p = points.get(i);
            RaidPoints.Placed d = null;
            for (RaidPoints.Placed q : placed) {
                if (q.point() == i && q.kind().equals(p.kind())) {
                    d = q;
                }
            }
            String state = "closed";
            for (Extraction.Opening o : openings) {
                if (o.at().point() == i && o.isOpen()) {
                    state = Extraction.busy(r, o) ? "busy" : "open";
                }
            }
            RegionView.Location at = d == null || !d.fits() ? null
                    : new RegionView.Location(r.dimension().location().toString(), d.pos().getX(), d.pos().getY(), d.pos().getZ(), 0, 0);
            out.add(new ArenaInfo.RaidPoint(p.kind(), p.x(), p.z(), p.place(), d != null, d == null || d.fits(), d == null ? "" : d.why(), at, state));
        }
        return out;
    }

    private static ArenaInfo.Live live(MinecraftServer server, Region r, boolean extraction) {
        Arenas.Battle b = Arenas.battle(r);
        List<ArenaInfo.Fighter> fighters = new ArrayList<>();
        if (b != null) {
            for (UUID u : b.fighters()) {
                ServerPlayer p = Arenas.online(server, u);
                Arenas.Away away = p == null ? Arenas.away(u) : null;
                String state = b.dead().contains(u) ? "died" : p != null ? "in" : away != null && away.crashed() ? "crashed" : away != null && away.penalty() ? "late" : "out";
                fighters.add(new ArenaInfo.Fighter(u, Arenas.nameOf(server, u), state));
            }
        }
        List<RegionView.Person> signed = new ArrayList<>();
        List<ArenaInfo.Raider> raiders = new ArrayList<>();
        List<ArenaInfo.Extracting> extracting = new ArrayList<>();
        if (extraction) {
            List<UUID> ids = Raids.signupIds(r);
            List<String> names = Raids.signups(r);
            for (int i = 0; i < ids.size() && i < names.size(); i++) {
                signed.add(new RegionView.Person(ids.get(i), names.get(i)));
            }
            for (Raids.Raider rd : Raids.raidersOf(r)) {
                raiders.add(new ArenaInfo.Raider(rd.id(), rd.name(), !rd.how().isEmpty() ? rd.how() : rd.away() ? "away" : "in", rd.used(), rd.slots()));
            }
            for (String e : Extraction.extracting(server, r)) {
                String[] bits = e.split("\\|");
                if (bits.length == 3) {
                    extracting.add(new ArenaInfo.Extracting(bits[0], bits[1], Integer.parseInt(bits[2])));
                }
            }
        }
        return new ArenaInfo.Live(Arenas.running(r), b == null ? 0 : Arenas.secondsLeft(server, r), extraction ? Raids.secondsToStart(server, r) : -1,
                extraction ? Raids.secondsToAutoStart(server, r) : -1, fighters, signed, raiders, extracting);
    }

    @Override
    public List<ArenaInfo.Profile> profiles() {
        List<ArenaInfo.Profile> out = new ArrayList<>();
        for (ArenaProfile p : ArenaProfiles.all()) {
            out.add(new ArenaInfo.Profile(p.id(), p.name(), p.toJson().toString()));
        }
        return out;
    }

    @Override
    public List<ArenaInfo.LootTier> lootTiers() {
        List<ArenaInfo.LootTier> out = new ArrayList<>();
        for (ArenaLoot.Tier t : ArenaLoot.tiers()) {
            out.add(new ArenaInfo.LootTier(t.key(), t.name(), t.colour(), t.lootr(), List.copyOf(t.tables()), t.guardScale()));
        }
        return out;
    }

    @Override
    public List<String> structures(ServerLevel level) {
        return AdminApi.offThread(level) != null ? List.of() : List.copyOf(ArenaStructures.catalogue(level));
    }

    @Override
    public List<String> guardChoices(boolean bosses) {
        return List.copyOf(bosses ? ArenaGuards.bosses() : ArenaGuards.mobs());
    }

    // ------------------------------------------------------------------ helpers

    private static RegionEdits.Result no(String message) {
        return new RegionEdits.Result(false, message);
    }

    /** An edit of an arena's settings: the region must be an arena (except {@code make}), at the expected version. */
    private static Result arena(ServerLevel level, String arenaId, int expected, String actor, AdminApi.Op op) {
        return AdminApi.edit(level, arenaId, expected, actor, (store, r) -> r.type() != RegionType.ARENA ? no(r.id() + " is not an arena.") : op.apply(store, r));
    }

    /** An action that changes no setting: no version check, the same log line. */
    private static Result action(ServerLevel level, String arenaId, String actor, AdminApi.Op op) {
        Result wrong = AdminApi.offThread(level);
        if (wrong != null) {
            return wrong;
        }
        RegionStore store = RegionStore.get(level);
        Region r = arenaId == null ? null : store.get(arenaId);
        if (r == null || r.type() != RegionType.ARENA) {
            return new Result(false, false, "No arena named '" + arenaId + "' in " + level.dimension().location() + ".", null, -1);
        }
        return done(level, actor, store, r.id(), run(actor, op, store, r));
    }

    /** Something shared by every arena (profiles, loot tiers, stashes): no region. */
    private static Result shared(@Nullable ServerLevel level, String actor, java.util.function.Supplier<RegionEdits.Result> op) {
        Result wrong = level == null ? null : AdminApi.offThread(level);
        if (wrong != null) {
            return wrong;
        }
        RegionEdits.Result res;
        try {
            res = op.get();
        } catch (RuntimeException e) {
            BSPRegionGuard.LOGGER.warn("Arena api, {}: an edit failed", actor, e);
            res = no("That could not be done: " + e.getMessage());
        }
        if (res.ok() && level != null) {
            AdminApi.log(level, actor, res.message());
        } else if (res.ok()) {
            BSPRegionGuard.LOGGER.info("Arena api, {}: {}", actor == null || actor.isBlank() ? "(no name)" : actor, res.message());
        }
        return new Result(res.ok(), false, res.message(), null, -1);
    }

    private static RegionEdits.Result run(String actor, AdminApi.Op op, RegionStore store, Region r) {
        try {
            return op.apply(store, r);
        } catch (RuntimeException e) {
            BSPRegionGuard.LOGGER.warn("Arena api, {}: an action on {} failed", actor, r.id(), e);
            return no("That could not be done: " + e.getMessage());
        }
    }

    private static Result done(ServerLevel level, String actor, RegionStore store, String id, RegionEdits.Result res) {
        if (res.ok()) {
            AdminApi.log(level, actor, res.message());
        }
        Region after = store.get(id);
        return new Result(res.ok(), false, res.message(), after == null ? null : after.id(), after == null ? -1 : after.editVersion());
    }

    @Nullable
    private static FlagLocation spot(ServerLevel level, @Nullable RegionView.Location l) {
        if (l == null) {
            return null;
        }
        ResourceLocation dim = ResourceLocation.tryParse(l.dimension() == null || l.dimension().isBlank() ? level.dimension().location().toString() : l.dimension());
        if (dim == null || level.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, dim)) == null) {
            return null;
        }
        return new FlagLocation(ResourceKey.create(Registries.DIMENSION, dim), l.x(), l.y(), l.z(), l.yaw(), l.pitch());
    }

    private static boolean badWorld(ServerLevel level, @Nullable RegionView.Location l) {
        return l != null && spot(level, l) == null;
    }

    // ------------------------------------------------------------------ BATTLE

    @Override
    public Result make(ServerLevel level, String regionId, int expectedVersion, String actor) {
        return AdminApi.edit(level, regionId, expectedVersion, actor, (store, r) -> r.type() == RegionType.ARENA ? no(r.id() + " is an arena already.")
                : RegionEdits.type(level, store, r, "arena"));
    }

    @Override
    public Result setMode(ServerLevel level, String arenaId, int expectedVersion, String actor, boolean extraction) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> Raids.setMode(level, store, r, extraction));
    }

    @Override
    public Result setPvp(ServerLevel level, String arenaId, int expectedVersion, String actor, boolean on) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> Arenas.pvp(store, r, on));
    }

    @Override
    public Result setShape(ServerLevel level, String arenaId, int expectedVersion, String actor, String shape) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> RegionEdits.arenaShape(store, r, shape == null ? "" : shape.trim().toLowerCase(Locale.ROOT)));
    }

    @Override
    public Result setHeight(ServerLevel level, String arenaId, int expectedVersion, String actor, int bottom, int top) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> RegionEdits.height(level, store, r, bottom, top));
    }

    @Override
    public Result setExit(ServerLevel level, String arenaId, int expectedVersion, String actor, @Nullable RegionView.Location spot) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> badWorld(level, spot) ? no("No world called " + spot.dimension() + " on this server.")
                : Arenas.setExit(store, r, spot(level, spot)));
    }

    @Override
    public Result setCombatLog(ServerLevel level, String arenaId, int expectedVersion, String actor, boolean on) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> Arenas.setCombatLog(store, r, on));
    }

    @Override
    public Result setLoginTime(ServerLevel level, String arenaId, int expectedVersion, String actor, int seconds) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> Arenas.setLoginTime(store, r, seconds));
    }

    // ------------------------------------------------------------------ PODIUM & SKY

    @Override
    public Result setPodium(ServerLevel level, String arenaId, int expectedVersion, String actor, int place, @Nullable RegionView.Location spot) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> badWorld(level, spot) ? no("No world called " + spot.dimension() + " on this server.")
                : ArenaPodium.setSpot(store, r, place, spot(level, spot)));
    }

    @Override
    public Result setAnnounce(ServerLevel level, String arenaId, int expectedVersion, String actor, String announce) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> ArenaPodium.setAnnounce(store, r, announce == null ? "" : announce));
    }

    @Override
    public Result sky(ServerLevel level, String arenaId, int expectedVersion, String actor, String setting) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> ArenaSky.set(store, r, setting == null ? "" : setting));
    }

    // ------------------------------------------------------------------ CAMERAS

    @Override
    public Result addCamera(ServerLevel level, String arenaId, int expectedVersion, String actor, RegionView.Location spot, @Nullable String name) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> {
            FlagLocation at = spot(level, spot);
            return at == null ? no("A camera needs a spot in a world of this server.") : ArenaCameras.add(level, store, r, at, name);
        });
    }

    @Override
    public Result deleteCamera(ServerLevel level, String arenaId, int expectedVersion, String actor, int number) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> ArenaCameras.delete(level, store, r, String.valueOf(number)));
    }

    @Override
    public Result renameCamera(ServerLevel level, String arenaId, int expectedVersion, String actor, int number, String name) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> ArenaCameras.rename(store, r, String.valueOf(number), name == null ? "" : name));
    }

    // ------------------------------------------------------------------ INSURANCE

    @Override
    public Result addInsuranceTier(ServerLevel level, String arenaId, int expectedVersion, String actor) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> ArenaInsurance.addTier(level, store, r));
    }

    @Override
    public Result setInsuranceTier(ServerLevel level, String arenaId, int expectedVersion, String actor, int number, String field, String value) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> ArenaInsurance.setTier(level, store, r, number, field == null ? "" : field, value == null ? "" : value));
    }

    @Override
    public Result deleteInsuranceTier(ServerLevel level, String arenaId, int expectedVersion, String actor, int number) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> ArenaInsurance.deleteTier(level, store, r, number));
    }

    // ------------------------------------------------------------------ TERRAIN and the planner

    @Override
    public Result useProfile(ServerLevel level, String arenaId, int expectedVersion, String actor, String profile, boolean on) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> ArenaUse.use(store, r, profile == null ? "" : profile, on));
    }

    @Override
    public Result setRandomProfiles(ServerLevel level, String arenaId, int expectedVersion, String actor, boolean random) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> ArenaUse.pick(store, r, random));
    }

    @Override
    public Result reroll(ServerLevel level, String arenaId, int expectedVersion, String actor) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> {
            ArenaTerrain.reroll(store, r);
            return new RegionEdits.Result(true, "A new seed for " + r.name() + "'s next growth.");
        });
    }

    @Override
    public Result pin(ServerLevel level, String arenaId, int expectedVersion, String actor, String structure, int x, int z) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> ArenaStructures.pin(level, store, r, structure == null ? "" : structure, x, z));
    }

    @Override
    public Result editPin(ServerLevel level, String arenaId, int expectedVersion, String actor, int index, String what, String value) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> ArenaStructures.editPin(store, r, index, what == null ? "" : what, value == null ? "" : value));
    }

    @Override
    public Result editGuards(ServerLevel level, String arenaId, int expectedVersion, String actor, int pin, String what, String value) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> ArenaGuards.edit(level, store, r, pin, what == null ? "" : what, value == null ? "" : value));
    }

    // ------------------------------------------------------------------ EXTRACTION

    @Override
    public Result raidSetting(ServerLevel level, String arenaId, int expectedVersion, String actor, String setting, String value) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> Raids.set(store, r, setting == null ? "" : setting, value == null ? "" : value));
    }

    @Override
    public Result addRaidPoint(ServerLevel level, String arenaId, int expectedVersion, String actor, String kind, int x, int z, @Nullable String place) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> RaidPoints.add(store, r, kind == null ? "" : kind, x, z, place == null ? "" : place));
    }

    @Override
    public Result moveRaidPoint(ServerLevel level, String arenaId, int expectedVersion, String actor, int number, int x, int z) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> RaidPoints.move(store, r, number, x, z));
    }

    @Override
    public Result setRaidPointPlace(ServerLevel level, String arenaId, int expectedVersion, String actor, int number, String place) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> RaidPoints.setPlace(store, r, number, place == null ? "" : place));
    }

    @Override
    public Result deleteRaidPoint(ServerLevel level, String arenaId, int expectedVersion, String actor, int number) {
        return arena(level, arenaId, expectedVersion, actor, (store, r) -> RaidPoints.delete(store, r, number));
    }

    // ------------------------------------------------------------------ actions

    @Override
    public Result start(ServerLevel level, String arenaId, String actor, @Nullable Integer seconds) {
        return action(level, arenaId, actor, (store, r) -> Arenas.start(level, store, r, seconds));
    }

    @Override
    public Result stop(ServerLevel level, String arenaId, String actor) {
        return action(level, arenaId, actor, (store, r) -> Arenas.stop(level, store, r));
    }

    @Override
    public Result regrow(ServerLevel level, String arenaId, String actor, @Nullable String profile) {
        return action(level, arenaId, actor, (store, r) -> ArenaTerrain.regen(level, store, r, profile == null || profile.isBlank() ? null : profile, null));
    }

    @Override
    public Result markCrashed(ServerLevel level, String actor, String playerName) {
        return shared(level, actor, () -> Arenas.markCrashed(playerName == null ? "" : playerName));
    }

    @Override
    public Result signUp(ServerLevel level, String arenaId, String actor, UUID player) {
        return action(level, arenaId, actor, (store, r) -> {
            ServerPlayer p = player == null ? null : Arenas.online(level.getServer(), player);
            return p == null ? no("That player isn't on this server.") : Raids.signUp(p, r);
        });
    }

    @Override
    public Result cancelSignUp(ServerLevel level, String actor, UUID player) {
        return shared(level, actor, () -> player == null ? no("No player given.") : Raids.cancel(player));
    }

    // ------------------------------------------------------------------ profiles and loot tiers

    @Override
    public Result createProfile(ServerLevel level, String actor, String name) {
        return shared(level, actor, () -> ArenaProfileEdits.create(name == null ? "" : name));
    }

    @Override
    public Result copyProfile(ServerLevel level, String actor, String from, String name) {
        return shared(level, actor, () -> ArenaProfileEdits.copy(from == null ? "" : from, name == null ? "" : name));
    }

    @Override
    public Result deleteProfile(ServerLevel level, String actor, String profile) {
        return shared(level, actor, () -> ArenaProfileEdits.delete(profile == null ? "" : profile));
    }

    @Override
    public Result setProfile(ServerLevel level, String actor, String profile, String setting) {
        return shared(level, actor, () -> ArenaProfileEdits.set(level.getServer(), profile == null ? "" : profile, setting == null ? "" : setting));
    }

    @Override
    public Result editRandomStructures(ServerLevel level, String actor, String profile, String what, int index, String value) {
        return shared(level, actor, () -> ArenaStructures.editRandom(level, profile == null ? "" : profile, what == null ? "" : what, index, value == null ? "" : value));
    }

    @Override
    public Result editLootTier(ServerLevel level, String actor, String tier, String what, String value) {
        return shared(level, actor, () -> ArenaLoot.edit(tier == null ? "" : tier, what == null ? "" : what, value == null ? "" : value));
    }

    // ------------------------------------------------------------------ the raid stash

    private static boolean onThread(MinecraftServer server) {
        return server != null && server.isSameThread();
    }

    @Override
    public List<ItemStack> stash(MinecraftServer server, UUID player) {
        return onThread(server) && player != null ? RaidStore.stash(server, player) : List.of();
    }

    @Override
    public ArenaInfo.RaidRecord record(MinecraftServer server, UUID player) {
        CompoundTag rec = onThread(server) && player != null ? RaidStore.record(server, player) : new CompoundTag();
        return new ArenaInfo.RaidRecord(rec.getLong(RaidStore.RAIDS), rec.getLong(RaidStore.GOT_OUT), rec.getLong(RaidStore.EXTRACTED), rec.getLong(RaidStore.LOST),
                rec.getLong(RaidStore.KILLS), rec.getLong(RaidStore.LAST));
    }

    private static Result stashEdit(MinecraftServer server, String actor, UUID player, java.util.function.Supplier<RegionEdits.Result> op) {
        if (!onThread(server)) {
            return new Result(false, false, "Region Guard's arena api runs on the server thread only: call it inside server.execute(...).", null, -1);
        }
        if (player == null) {
            return new Result(false, false, "No player given.", null, -1);
        }
        return shared(null, actor, op);
    }

    @Override
    public Result addToStash(MinecraftServer server, String actor, UUID player, List<ItemStack> stacks) {
        return stashEdit(server, actor, player, () -> {
            List<ItemStack> add = new ArrayList<>();
            for (ItemStack s : stacks == null ? List.<ItemStack>of() : stacks) {
                if (s != null && !s.isEmpty()) {
                    add.add(s.copy());
                }
            }
            if (add.isEmpty()) {
                return no("Nothing to give back.");
            }
            RaidStore.addToStash(server, player, add);
            return new RegionEdits.Result(true, add.size() + (add.size() == 1 ? " stack" : " stacks") + " given back into the stash of " + Arenas.nameOf(server, player) + ".");
        });
    }

    @Override
    public Result removeFromStash(MinecraftServer server, String actor, UUID player, int index, ItemStack expected) {
        return stashEdit(server, actor, player, () -> {
            List<ItemStack> all = RaidStore.stash(server, player);
            if (index < 0 || index >= all.size() || expected == null || !ItemStack.matches(all.get(index), expected)) {
                return no("The stash changed meanwhile. Read it again.");
            }
            // stash() leaves out entries that can't be read: find this one's place as saved (audit X7)
            List<ItemStack> saved = RaidStore.stashAsSaved(server, player);
            int at = -1;
            for (int i = 0, seen = -1; i < saved.size(); i++) {
                if (!saved.get(i).isEmpty() && ++seen == index) {
                    at = i;
                    break;
                }
            }
            if (at < 0) {
                return no("The stash changed meanwhile. Read it again.");
            }
            ItemStack gone = RaidStore.takeFromStash(server, player, at);
            return new RegionEdits.Result(true, "Removed " + gone.getCount() + " " + gone.getHoverName().getString() + " from the stash of " + Arenas.nameOf(server, player) + ".");
        });
    }

    @Override
    public Result clearStash(MinecraftServer server, String actor, UUID player) {
        return stashEdit(server, actor, player, () -> {
            int n = RaidStore.clearStash(server, player);
            return new RegionEdits.Result(true, "Cleared the stash of " + Arenas.nameOf(server, player) + " (" + n + (n == 1 ? " stack" : " stacks") + ").");
        });
    }
}
