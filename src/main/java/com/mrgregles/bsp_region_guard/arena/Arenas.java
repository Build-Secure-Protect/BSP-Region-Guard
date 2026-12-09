package com.mrgregles.bsp_region_guard.arena;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.api.Cuboid;
import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.flag.FlagLocation;
import com.mrgregles.bsp_region_guard.flag.Flags;
import com.mrgregles.bsp_region_guard.flag.State;
import com.mrgregles.bsp_region_guard.flag.StateFlag;
import com.mrgregles.bsp_region_guard.protection.MovementTracker;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionQuery;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import com.mrgregles.bsp_region_guard.region.RegionType;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityTeleportEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * PvP arenas (D209 to D248): a region type that may be a circle or hexagon, has battles with a timer, an exit spot
 * for players who die in a battle, and terrain grown again between battles. This class holds the rules shared by the
 * commands, the screen and the tests.
 *
 * <p>A running battle lives in memory ({@link Battle}). While it runs the arena carries a mark in its type data and
 * the values its battle flags had before, so a crash or a restart puts the arena back to its between-battle values
 * when the server starts (D249).
 */
public final class Arenas {
    /** Type data keys. */
    public static final String EXIT = "arenaExit", LENGTH = "arenaBattleSeconds", RUNNING = "arenaBattle", BEFORE = "arenaBefore";
    public static final int DEFAULT_LENGTH = 600, MAX_LENGTH = 24 * 3600;
    /** Combat logging (D242 to D247): the switch and the login time, per arena. */
    public static final String COMBAT_LOG = "arenaCombatLog", LOGIN_TIME = "arenaLoginSeconds";
    public static final int DEFAULT_LOGIN_TIME = 180;
    /** Ticks after a login before a late fighter's penalty is applied, so the game has finished joining (as D205). */
    public static final int LOGIN_CHECK_TICKS = 40;
    /** Seconds left at which players inside are told (D215). */
    private static final int[] COUNTS = {60, 30, 10, 5, 4, 3, 2, 1};
    /**
     * What a battle sets (D214, D216, D238): PvP, breaking and placing on; BSP-Teleport's teleports in and out off. The
     * arena's own values are kept in {@link #BEFORE} and put back at the end.
     */
    private static final Map<StateFlag, State> BATTLE_FLAGS = new LinkedHashMap<>();

    static {
        BATTLE_FLAGS.put(Flags.PVP, State.ALLOW);
        BATTLE_FLAGS.put(Flags.BLOCK_BREAK, State.ALLOW);
        BATTLE_FLAGS.put(Flags.BLOCK_PLACE, State.ALLOW);
        BATTLE_FLAGS.put(Flags.TELEPORT_IN, State.DENY);
        BATTLE_FLAGS.put(Flags.TELEPORT_OUT, State.DENY);
        BATTLE_FLAGS.put(Flags.GRAVES_OPEN, State.ALLOW); // D276: a grave from a death in the battle opens to everyone at once
    }

    /** A running battle. Fighters are the players inside when it started (D241). */
    public static final class Battle {
        final ResourceKey<Level> dimension;
        String id;
        final int length;
        final long endTick;
        final Set<UUID> fighters = new LinkedHashSet<>();
        final Set<UUID> dead = new LinkedHashSet<>();
        /** Fighters in the order they died, and PvP kills by fighter (D264). */
        final List<UUID> deathOrder = new ArrayList<>();
        final Map<UUID, Integer> kills = new java.util.HashMap<>();
        int lastCount = Integer.MAX_VALUE;
        /** An extraction raid's battle (for the api's events when the arena is gone). */
        boolean raid;

        Battle(ResourceKey<Level> dimension, String id, int length, long endTick) {
            this.dimension = dimension;
            this.id = id;
            this.length = length;
            this.endTick = endTick;
        }

        public Set<UUID> fighters() {
            return java.util.Collections.unmodifiableSet(fighters);
        }

        public Set<UUID> dead() {
            return java.util.Collections.unmodifiableSet(dead);
        }

        public int length() {
            return length;
        }

        public List<UUID> deathOrder() {
            return java.util.Collections.unmodifiableList(deathOrder);
        }

        public int kills(UUID fighter) {
            return kills.getOrDefault(fighter, 0);
        }

        /** A fighter died (killed by {@code killer} when another fighter's attack did it). */
        void die(UUID player, @Nullable UUID killer) {
            if (fighters.contains(player) && dead.add(player)) {
                deathOrder.add(player);
                if (killer != null && !killer.equals(player) && fighters.contains(killer)) {
                    kills.merge(killer, 1, Integer::sum);
                }
            }
        }

        /** Fighters not dead (logged-out ones count as alive). */
        public int alive() {
            return fighters.size() - dead.size();
        }

        /** A fighter still in the fight: inside when it started and not dead since. */
        public boolean fighting(UUID player) {
            return fighters.contains(player) && !dead.contains(player);
        }
    }

    private static final Map<String, Battle> BATTLES = new LinkedHashMap<>();
    /** When each arena's last battle ended (server tick), for the sky timer's "BATTLE OVER" (E2). */
    private static final Map<String, Long> ENDED = new java.util.HashMap<>();

    /**
     * A fighter who logged out during a battle (D242 to D247). {@code penalty} is decided at the log-out: only when the
     * battle had more time left than the arena's login time (D247). Kept in memory only, so a server stop clears it
     * (D246).
     */
    public static final class Away {
        final UUID id;
        final String name;
        final ResourceKey<Level> dimension;
        String arena;
        final long outAt;
        final boolean penalty;
        boolean crashed;

        Away(UUID id, String name, ResourceKey<Level> dimension, String arena, long outAt, boolean penalty) {
            this.id = id;
            this.name = name;
            this.dimension = dimension;
            this.arena = arena;
            this.outAt = outAt;
            this.penalty = penalty;
        }

        public String name() {
            return name;
        }

        public boolean penalty() {
            return penalty;
        }

        public boolean crashed() {
            return crashed;
        }

        public long outAt() {
            return outAt;
        }
    }

    private static final Map<UUID, Away> AWAY = new LinkedHashMap<>();
    /** Logged-in fighters waiting for their penalty check, and the tick it is due. */
    private static final Map<UUID, Long> LOGIN_CHECKS = new LinkedHashMap<>();
    /** Where a fighter killed for combat logging comes back: the arena's exit spot (D242). */
    private static final Map<UUID, FlagLocation> PENALTY_RESPAWN = new java.util.HashMap<>();

    private Arenas() {
    }

    static String key(ResourceKey<Level> dimension, String id) {
        return dimension.location() + "|" + id;
    }

    // ------------------------------------------------------------------ making an arena and its settings

    /**
     * Makes {@code r} an arena with the values it has between battles (D214, D216): PvP, breaking and placing denied.
     * A region that already was an arena keeps its own values.
     */
    public static void makeArena(RegionStore store, Region r) {
        if (r.type() != RegionType.ARENA) {
            r.setType(RegionType.ARENA);
            r.setFlag(Flags.PVP, State.DENY);
            r.setFlag(Flags.BLOCK_BREAK, State.DENY);
            r.setFlag(Flags.BLOCK_PLACE, State.DENY);
        }
        store.touch(r);
    }

    @Nullable
    public static FlagLocation exit(Region r) {
        return r.typeData().contains(EXIT) ? FlagLocation.load(r.typeData().getCompound(EXIT)) : null;
    }

    /** The arena's battle time in seconds: the last one used, {@link #DEFAULT_LENGTH} at first (mock-up default 2). */
    public static int length(Region r) {
        int s = r.typeData().getInt(LENGTH);
        return s > 0 ? s : DEFAULT_LENGTH;
    }

    /** "7:42", "1:05:00". */
    public static String clock(int seconds) {
        int s = Math.max(0, seconds);
        return s >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    /**
     * A battle time as typed (mock-up default 2): {@code 10m}, {@code 90s}, {@code 1h}, {@code 5:30}, {@code 1:05:00}, or
     * a plain number of minutes. Null when it doesn't read or is not between 1 second and 24 hours.
     */
    @Nullable
    public static Integer parseLength(String text) {
        String t = text.trim().toLowerCase(Locale.ROOT);
        long s;
        try {
            if (t.contains(":")) {
                String[] p = t.split(":");
                if (p.length > 3) {
                    return null;
                }
                s = 0;
                for (String part : p) {
                    s = s * 60 + Integer.parseInt(part);
                }
            } else if (t.endsWith("h")) {
                s = Long.parseLong(t.substring(0, t.length() - 1)) * 3600;
            } else if (t.endsWith("m")) {
                s = Long.parseLong(t.substring(0, t.length() - 1)) * 60;
            } else if (t.endsWith("s")) {
                s = Long.parseLong(t.substring(0, t.length() - 1));
            } else {
                s = Long.parseLong(t) * 60;
            }
        } catch (NumberFormatException e) {
            return null;
        }
        return s < 1 || s > MAX_LENGTH ? null : (int) s;
    }

    private static RegionEdits.Result ok(String m) {
        return new RegionEdits.Result(true, m);
    }

    private static RegionEdits.Result fail(String m) {
        return new RegionEdits.Result(false, m);
    }

    @Nullable
    private static RegionEdits.Result notArena(Region r) {
        if (r.type() != RegionType.ARENA) {
            return fail(r.id() + " is not an arena. Make it one: /rg type " + r.id() + " arena.");
        }
        return r.hasCorners() ? null : fail(r.id() + " has no corners yet. Set them first.");
    }

    /** {@code /rg arena exit}: where players who die in a battle come back (D218); null clears it. */
    public static RegionEdits.Result setExit(RegionStore store, Region r, @Nullable FlagLocation spot) {
        RegionEdits.Result no = notArena(r);
        if (no != null) {
            return no;
        }
        if (spot == null) {
            if (!r.typeData().contains(EXIT)) {
                return ok(r.id() + " has no exit spot.");
            }
            r.typeData().remove(EXIT);
            store.touch(r);
            return ok("Exit spot of " + r.id() + " cleared. Players who die in a battle respawn as normal.");
        }
        r.typeData().put(EXIT, spot.save());
        store.touch(r);
        String inside = r.dimension().equals(spot.dimension()) && r.contains(BlockPos.containing(spot.x(), spot.y(), spot.z()))
                ? " It is inside the arena: players who die come back into the fight." : "";
        return ok("Exit spot of " + r.id() + " set to " + Math.round(spot.x()) + " " + Math.round(spot.y()) + " " + Math.round(spot.z()) + "." + inside);
    }

    /** Whether combat logging is penalised in this arena (D245): on unless switched off. */
    public static boolean combatLog(Region r) {
        return !r.typeData().contains(COMBAT_LOG) || r.typeData().getBoolean(COMBAT_LOG);
    }

    /** How long a fighter who logged out has to come back, in seconds (D243): 3 minutes unless set. */
    public static int loginTime(Region r) {
        int s = r.typeData().getInt(LOGIN_TIME);
        return s > 0 ? s : DEFAULT_LOGIN_TIME;
    }

    /** {@code /rg arena combatlog}: the penalty on or off (D245). */
    public static RegionEdits.Result setCombatLog(RegionStore store, Region r, boolean on) {
        RegionEdits.Result no = notArena(r);
        if (no != null) {
            return no;
        }
        if (combatLog(r) == on) {
            return ok("The combat-log penalty in " + r.id() + " already is " + (on ? "on." : "off."));
        }
        r.typeData().putBoolean(COMBAT_LOG, on);
        store.touch(r);
        return ok("The combat-log penalty in " + r.id() + " is " + (on ? "on" : "off") + ".");
    }

    /** {@code /rg arena logintime}: how long a fighter has to come back (D243). */
    public static RegionEdits.Result setLoginTime(RegionStore store, Region r, int seconds) {
        RegionEdits.Result no = notArena(r);
        if (no != null) {
            return no;
        }
        if (seconds < 1 || seconds > MAX_LENGTH) {
            return fail("A login time is from 1 second to 24 hours.");
        }
        r.typeData().putInt(LOGIN_TIME, seconds);
        store.touch(r);
        return ok("Fighters who log out of a battle in " + r.id() + " have " + clock(seconds) + " to come back. A battle with less time left than that never penalises.");
    }

    /** {@code /rg arena pvp}: PvP on or off by hand (D214), during a battle too (mock-up default 6). */
    public static RegionEdits.Result pvp(RegionStore store, Region r, boolean on) {
        RegionEdits.Result no = notArena(r);
        if (no != null) {
            return no;
        }
        r.setFlag(Flags.PVP, on ? State.ALLOW : State.DENY);
        store.touch(r);
        Battle b = battle(r);
        return ok("PvP in " + r.id() + " is " + (on ? "on" : "off") + "." + (b != null && !on ? " The battle's timer keeps running." : ""));
    }

    /** GO THERE on the ARENA tab: the admin to the exit spot (mock-up default 8). */
    public static RegionEdits.Result goToExit(ServerPlayer admin, Region r) {
        FlagLocation exit = exit(r);
        ServerLevel dest = exit == null ? null : admin.server.getLevel(exit.dimension());
        if (dest == null) {
            return fail(r.id() + " has no exit spot in a world of this server.");
        }
        admin.teleportTo(dest, exit.x(), exit.y(), exit.z(), exit.yaw(), exit.pitch());
        return ok("At the exit spot of " + r.id() + ".");
    }

    // ------------------------------------------------------------------ battles

    @Nullable
    public static Battle battle(Region r) {
        return BATTLES.get(key(r.dimension(), r.id()));
    }

    public static boolean running(Region r) {
        return battle(r) != null;
    }

    /** Seconds since the arena's last battle ended on this server, or -1 when none has. */
    public static int secondsSinceEnd(MinecraftServer server, Region r) {
        Long at = ENDED.get(key(r.dimension(), r.id()));
        return at == null ? -1 : (int) ((server.getTickCount() - at) / 20);
    }

    /** Whether any sky timer shows: a battle runs, or one ended in the last few seconds. */
    public static boolean anyShowing(MinecraftServer server) {
        if (!BATTLES.isEmpty()) {
            return true;
        }
        long now = server.getTickCount();
        ENDED.values().removeIf(at -> now - at > (ArenaSky.OVER_SECONDS + 2) * 20L);
        return !ENDED.isEmpty();
    }

    /** Seconds left in the arena's battle, or 0 when none runs. */
    public static int secondsLeft(MinecraftServer server, Region r) {
        Battle b = battle(r);
        return b == null ? 0 : (int) Math.max(0, (b.endTick - server.getTickCount() + 19) / 20);
    }

    public static Collection<Battle> battles() {
        return List.copyOf(BATTLES.values());
    }

    /** The running arenas of a world that contain the spot. */
    private static List<Region> runningAt(ServerLevel level, BlockPos pos) {
        List<Region> out = null;
        for (Region r : RegionStore.get(level).at(pos)) {
            if (r.type() == RegionType.ARENA && running(r)) {
                (out == null ? (out = new ArrayList<>(1)) : out).add(r);
            }
        }
        return out == null ? List.of() : out;
    }

    private static List<ServerPlayer> playersInside(ServerLevel level, Region r) {
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer p : level.players()) {
            if (r.contains(p.blockPosition())) {
                out.add(p);
            }
        }
        return out;
    }

    /** Players inside who would fight a battle started now (not spectating): a scheduled battle's minimum (D472). */
    public static int fightersInside(ServerLevel level, Region r) {
        int n = 0;
        for (ServerPlayer p : playersInside(level, r)) {
            if (!p.isSpectator()) {
                n++;
            }
        }
        return n;
    }

    /** Who sees a battle's titles and count: the players inside and its watchers (D300). */
    private static List<ServerPlayer> audience(ServerLevel level, Region r) {
        List<ServerPlayer> out = playersInside(level, r);
        for (ServerPlayer w : ArenaWatch.watchersOf(level.getServer(), r)) {
            if (!out.contains(w)) {
                out.add(w);
            }
        }
        return out;
    }

    /**
     * Whether {@code pos} is at the world's floor or top block in the column of an arena with a running battle (D463):
     * BSP-InventorySync asks {@code gravesOpen} about a void death at the floor below the death (RG-IS1), and an arena's box
     * seldom reaches the floor. Anywhere else, false.
     */
    public static boolean runningAboveOrBelow(ServerLevel level, BlockPos pos) {
        if (BATTLES.isEmpty() || pos.getY() > level.getMinBuildHeight() && pos.getY() < level.getMaxBuildHeight() - 1) {
            return false;
        }
        for (Battle b : BATTLES.values()) {
            if (!b.dimension.equals(level.dimension())) {
                continue;
            }
            Region r = RegionStore.get(level).get(b.id);
            if (r != null && r.hasCorners() && r.shape().containsColumn(r.bounds(), pos.getX(), pos.getZ())) {
                return true;
            }
        }
        return false;
    }

    /** {@code /rg arena start}: a battle of {@code seconds} (null: the arena's last time). */
    public static RegionEdits.Result start(ServerLevel level, RegionStore store, Region r, @Nullable Integer seconds) {
        RegionEdits.Result no = notArena(r);
        if (no != null) {
            return no;
        }
        if (running(r)) {
            return fail("A battle is already running in " + r.id() + ": " + clock(secondsLeft(level.getServer(), r)) + " left.");
        }
        if (ArenaTerrain.regrowing(r)) {
            return fail(r.id() + " is regrowing its terrain: " + ArenaTerrain.progress(r) + "%. Start the battle when it's done.");
        }
        int length = seconds == null ? length(r) : seconds;
        if (length < 1 || length > MAX_LENGTH) {
            return fail("A battle lasts from 1 second to 24 hours.");
        }
        if (Raids.isExtraction(r)) {
            r.typeData().putInt(LENGTH, length);
            store.touch(r);
            return Raids.requestStart(level, r, length); // D382, D386: the signed-up players are brought in after a warning
        }
        return startBattle(level, store, r, length, null);
    }

    /**
     * Starts the battle itself: {@code fighters} are the raiders of an extraction raid, or null for the players inside
     * (D241). Checks are the caller's.
     */
    static RegionEdits.Result startBattle(ServerLevel level, RegionStore store, Region r, int length, @Nullable Set<UUID> fighters) {
        if (running(r)) {
            return fail("A battle is already running in " + r.id() + ".");
        }
        boolean raid = fighters != null;
        Battle b = new Battle(r.dimension(), r.id(), length, level.getServer().getTickCount() + length * 20L);
        b.raid = raid;
        if (raid) {
            b.fighters.addAll(fighters);
        } else {
            for (ServerPlayer p : playersInside(level, r)) {
                if (!p.isSpectator()) {
                    b.fighters.add(p.getUUID()); // D241
                }
            }
        }
        // D249: keep the arena's own values, then switch on the battle's
        CompoundTag before = new CompoundTag();
        for (Map.Entry<StateFlag, State> e : BATTLE_FLAGS.entrySet()) {
            State was = r.flag(e.getKey());
            before.putString(e.getKey().name(), was == null ? "" : was.name());
            r.setFlag(e.getKey(), e.getValue());
        }
        r.typeData().put(BEFORE, before);
        r.typeData().putBoolean(RUNNING, true);
        r.typeData().putInt(LENGTH, length);
        store.touch(r);
        BATTLES.put(key(r.dimension(), r.id()), b);
        ENDED.remove(key(r.dimension(), r.id()));
        ArenaEvents.post(new com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Started(level, r.id(), r.name(), raid, b.fighters, length)); // X5
        ArenaAnnounce.started(level, r, b.fighters.size()); // D474: every start says so, scheduled or not
        ArenaInsurance.battleStarted(level, store, r, b.fighters); // D288: fighters' cover goes live, the rest is paid back
        ArenaGuards.spawn(level, r); // E6 part 2: the pins' guards take their posts (D349)
        ArenaSky.sendSoon(r);
        for (ServerPlayer p : raid ? List.<ServerPlayer>of() : audience(level, r)) { // raiders get their own title when brought in
            title(p, "BATTLE", "PvP on for " + clock(length));
        }
        BSPRegionGuard.LOGGER.info("Arena {}: battle started for {} with {} fighters", r.id(), clock(length), b.fighters.size());
        String warn = exit(r) == null ? " No exit spot is set: players who die respawn as normal." : "";
        String chunks = ArenaChunks.hold(level, r); // D296: no lag from chunks loading during the fight
        return ok("Battle in " + r.id() + " started: " + clock(length) + ", " + b.fighters.size() + (b.fighters.size() == 1 ? " fighter." : " fighters.") + warn
                + (chunks == null ? "" : chunks));
    }

    /** {@code /rg arena stop}: ends the battle now. */
    public static RegionEdits.Result stop(ServerLevel level, RegionStore store, Region r) {
        RegionEdits.Result no = notArena(r);
        if (no != null) {
            return no;
        }
        if (!running(r)) {
            if (Raids.cancelPending(r)) {
                return ok("The raid start in " + r.name() + " was cancelled. The sign-ups stay.");
            }
            return fail("No battle is running in " + r.id() + ".");
        }
        end(level, store, r, true, false, com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Ended.Reason.STOPPED); // D294: STOP is a cancel, without places or podium
        return ok("Battle in " + r.id() + " stopped. PvP is off.");
    }

    /**
     * Ends a battle: the arena's own flag values come back (PvP off by default, D217); nobody else is moved. With
     * {@code crown} (the timer or the last one standing, D263) the winners go to the podium and are announced (D265).
     */
    private static void end(@Nullable ServerLevel level, RegionStore store, Region r, boolean tell, boolean crown,
                            com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Ended.Reason reason) {
        Battle b = BATTLES.remove(key(r.dimension(), r.id()));
        if (level != null) {
            ENDED.put(key(r.dimension(), r.id()), (long) level.getServer().getTickCount());
            ArenaChunks.release(level, r);
        }
        ArenaSky.sendSoon(r);
        boolean raid = Raids.isExtraction(r);
        if (b != null && level != null) {
            Raids.ended(level, r.dimension(), r.id(), r, b, crown); // X1: raiders leave, missing in action on the timer (D411)
        }
        restore(r);
        ArenaInsurance.battleEnded(store, r); // D329: cover in use is gone, used or not
        ArenaSchedule.battleEnded(r); // audit: a scheduled start's own length doesn't stay as the arena's
        if (level != null) {
            ArenaGuards.remove(level, r); // D349: the guards go with the battle
        }
        store.touch(r);
        if (tell && level != null) {
            for (ServerPlayer p : audience(level, r)) {
                title(p, raid ? "RAID OVER" : "BATTLE OVER", "PvP is off");
            }
        }
        List<UUID> places = List.of();
        if (crown && b != null && level != null && !raid) {
            places = ArenaPodium.places(level.getServer(), b);
            places = places.subList(0, Math.min(3, places.size()));
            ArenaPodium.crown(level, r, b);
        }
        if (b != null && level != null) {
            ArenaEvents.post(new com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Ended(level, r.id(), r.name(), raid, reason, places)); // X5
        }
        BSPRegionGuard.LOGGER.info("Arena {}: battle ended", r.id());
    }

    /** Puts back the values the battle flags had before it (D249); a region without the mark is left alone. */
    private static boolean restore(Region r) {
        if (!r.typeData().contains(RUNNING)) {
            return false;
        }
        CompoundTag before = r.typeData().getCompound(BEFORE);
        for (StateFlag f : BATTLE_FLAGS.keySet()) {
            String was = before.contains(f.name()) ? before.getString(f.name()) : State.DENY.name();
            r.setFlag(f, was.isEmpty() ? null : State.valueOf(was));
        }
        r.typeData().remove(BEFORE);
        r.typeData().remove(RUNNING);
        return true;
    }

    /** Once a tick: counts down and ends battles. Public so GameTests can drive it with a chosen tick. */
    public static void tick(MinecraftServer server, long now) {
        if (!LOGIN_CHECKS.isEmpty()) {
            for (Map.Entry<UUID, Long> e : List.copyOf(LOGIN_CHECKS.entrySet())) {
                if (e.getValue() <= now) {
                    LOGIN_CHECKS.remove(e.getKey());
                    ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
                    if (p != null && !p.hasDisconnected()) {
                        checkLogin(p, System.currentTimeMillis());
                    }
                }
            }
        }
        if (BATTLES.isEmpty()) {
            return;
        }
        for (Battle b : List.copyOf(BATTLES.values())) {
            ServerLevel level = server.getLevel(b.dimension);
            Region r = level == null ? null : RegionStore.get(level).get(b.id);
            if (r == null || r.type() != RegionType.ARENA || !r.typeData().contains(RUNNING)) {
                // removed, no longer an arena (its own values come back), or a new arena under the same id without the
                // battle's mark (audit 2026-12-06): the battle is over
                BATTLES.remove(key(b.dimension, b.id));
                if (level != null) {
                    Raids.ended(level, b.dimension, b.id, null, b, false); // X1: raiders get their own gear back and their found loot stashed
                    ArenaEvents.post(new com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Ended(level, b.id, r == null ? b.id : r.name(), b.raid,
                            com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Ended.Reason.ARENA_GONE, List.of())); // X5
                }
                ArenaGuards.remove(server, key(b.dimension, b.id)); // E6: the arena went, its guards go too
                ArenaChunks.release(level, b.dimension, b.id);
                if (r != null && r.type() != RegionType.ARENA && restore(r)) {
                    RegionStore.get(level).touch(r);
                }
                continue;
            }
            int left = (int) Math.max(0, (b.endTick - now + 19) / 20);
            boolean raid = Raids.isExtraction(r);
            if (left <= 0 || (raid ? !b.fighters.isEmpty() && b.alive() == 0 : b.fighters.size() >= 2 && b.alive() <= 1)) { // the timer, one fighter left (D263), or no raider left inside
                end(level, RegionStore.get(level), r, true, true, left <= 0 ? com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Ended.Reason.TIMER
                        : raid ? com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Ended.Reason.NOBODY_LEFT : com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Ended.Reason.LAST_STANDING);
                continue;
            }
            int crossed = -1; // the smallest count just passed, so a skipped second (lag) still gets its line (audit 2026-12-06)
            for (int c : COUNTS) {
                if (left <= c && b.lastCount > c) {
                    crossed = c;
                }
            }
            if (crossed > 0) {
                b.lastCount = crossed;
                for (ServerPlayer p : audience(level, r)) {
                    p.displayClientMessage(Component.literal((raid ? "Raid ends in " : "Battle ends in ") + (left >= 60 ? clock(left) : left + (left == 1 ? " second" : " seconds"))), true);
                }
            }
        }
    }

    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            tick(event.getServer(), event.getServer().getTickCount());
        }
    }

    /** D249: an arena still marked as fighting from before a crash or restart gets its between-battle values back. */
    public static void onServerStarted(net.minecraftforge.event.server.ServerStartedEvent event) {
        BATTLES.clear();
        ArenaGuards.clearAll();
        for (ServerLevel level : event.getServer().getAllLevels()) {
            RegionStore store = RegionStore.get(level);
            for (Region r : List.copyOf(store.all())) {
                if (r.type() == RegionType.ARENA) {
                    ArenaInsurance.battleEnded(store, r); // a crash mid-battle: that battle's cover is gone
                }
                if (restore(r)) {
                    store.touch(r);
                    BSPRegionGuard.LOGGER.info("Arena {}: a battle was running when the server stopped; PvP is off again", r.id());
                }
            }
        }
    }

    /** A server stop ends every battle (D246, D249). */
    public static void onServerStopping(net.minecraftforge.event.server.ServerStoppingEvent event) {
        for (Battle b : List.copyOf(BATTLES.values())) {
            ServerLevel level = event.getServer().getLevel(b.dimension);
            Region r = level == null ? null : RegionStore.get(level).get(b.id);
            if (r != null) {
                end(level, RegionStore.get(level), r, false, false, com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Ended.Reason.SERVER_STOP);
            }
        }
        ArenaChunks.releaseAll(event.getServer());
        BATTLES.clear();
        Raids.onServerStopping();
        ArenaSchedule.clearAll(); // audit: a restart in the same game never catches up missed starts (D476)
        AWAY.clear(); // D246: a server stop never counts
        LOGIN_CHECKS.clear();
        PENALTY_RESPAWN.clear();
    }

    /** A player's name: online, else the profile cache, else the start of their id. */
    public static String nameOf(MinecraftServer server, UUID id) {
        ServerPlayer p = online(server, id);
        if (p != null) {
            return p.getGameProfile().getName();
        }
        Away a = AWAY.get(id);
        if (a != null) {
            return a.name;
        }
        return server.getProfileCache() == null ? id.toString().substring(0, 8)
                : server.getProfileCache().get(id).map(com.mojang.authlib.GameProfile::getName).orElse(id.toString().substring(0, 8));
    }

    /** A player who is on this server now: the player list, else any world's players. */
    @Nullable
    public static ServerPlayer online(MinecraftServer server, UUID id) {
        ServerPlayer p = server.getPlayerList().getPlayer(id);
        if (p == null) {
            for (ServerLevel level : server.getAllLevels()) {
                if (level.getPlayerByUUID(id) instanceof ServerPlayer sp) {
                    return sp;
                }
            }
        }
        return p;
    }

    /** For tests. */
    public static void clearAll() {
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server != null) {
            ArenaChunks.releaseAll(server);
        }
        BATTLES.clear();
        ENDED.clear();
        Raids.clearAll();
        AWAY.clear();
        LOGIN_CHECKS.clear();
        PENALTY_RESPAWN.clear();
    }

    /** A renamed arena keeps its battle (B16 renames change the id). */
    public static void renamed(ResourceKey<Level> dimension, String oldId, String newId) {
        ArenaChunks.renamed(dimension, oldId, newId);
        ArenaWatch.renamed(dimension, oldId, newId);
        ArenaGuards.renamed(key(dimension, oldId), key(dimension, newId));
        Raids.renamed(dimension, oldId, newId);
        for (Away a : AWAY.values()) { // audit: a late fighter's penalty follows the rename
            if (a.dimension.equals(dimension) && a.arena.equals(oldId)) {
                a.arena = newId;
            }
        }
        Battle b = BATTLES.remove(key(dimension, oldId));
        if (b != null) {
            b.id = newId;
            BATTLES.put(key(dimension, newId), b);
        }
    }

    // ------------------------------------------------------------------ held in and out (D225, D237, D238)

    private static String inName(Region r) {
        return r.name();
    }

    /**
     * Why this move is refused because of a running battle, or null. {@code entered} are the regions walked into in
     * {@code level}, {@code left} the regions left in {@code oldLevel}. Admins with bypass on pass (D237).
     */
    @Nullable
    public static String moveRefusal(ServerPlayer player, ServerLevel level, Collection<String> entered, @Nullable ServerLevel oldLevel, Collection<String> left) {
        for (String id : entered) { // mock-up default 6; admins with bypass too, so nobody is buried (audit 2026-12-06)
            Region r = ArenaTerrain.anyRegrowing() ? RegionStore.get(level).get(id) : null;
            if (r != null && r.type() == RegionType.ARENA && ArenaTerrain.regrowing(r)) {
                return inName(r) + " is regrowing its terrain. Wait until it's done.";
            }
        }
        if (BATTLES.isEmpty() || RegionQuery.bypasses(player)) {
            return null;
        }
        for (String id : entered) {
            Region r = RegionStore.get(level).get(id);
            if (r != null && r.type() == RegionType.ARENA && running(r)) {
                return "A battle is on in " + inName(r) + ". Nobody goes in until it ends.";
            }
        }
        if (oldLevel != null) {
            for (String id : left) {
                Region r = RegionStore.get(oldLevel).get(id);
                if (r != null && r.type() == RegionType.ARENA && running(r)) {
                    return "The battle in " + inName(r) + " is on. Nobody leaves until it ends.";
                }
            }
        }
        return null;
    }

    /**
     * Ender pearls, chorus fruit and other mods' teleports into or out of a running arena are refused (D238). Teleports
     * inside the arena, and {@code /tp} and {@code /spreadplayers}, are left alone.
     */
    public static void onTeleport(EntityTeleportEvent event) {
        if (BATTLES.isEmpty() && !ArenaTerrain.anyRegrowing() || event instanceof EntityTeleportEvent.TeleportCommand || event instanceof EntityTeleportEvent.SpreadPlayersCommand) {
            return;
        }
        Entity entity = event.getEntity();
        if (!(entity.level() instanceof ServerLevel level)) {
            return;
        }
        ServerPlayer player = entity instanceof ServerPlayer p ? p : entity.getControllingPassenger() instanceof ServerPlayer p2 ? p2 : null;
        if (player == null) {
            return;
        }
        BlockPos to = BlockPos.containing(event.getTargetX(), event.getTargetY(), event.getTargetZ());
        String why = regrowingAt(level, to); // nobody, bypass or not, lands among blocks being rewritten (audit 2026-12-06)
        if (why == null && !RegionQuery.bypasses(player)) {
            why = crossing(level, player.blockPosition(), to);
        }
        if (why != null) {
            event.setCanceled(true);
            player.displayClientMessage(Component.literal(why), true);
        }
    }

    /** Why nobody may arrive at {@code pos}: an arena regrowing its terrain there; null otherwise. */
    @Nullable
    public static String regrowingAt(ServerLevel level, BlockPos pos) {
        if (!ArenaTerrain.anyRegrowing()) {
            return null;
        }
        for (Region r : RegionStore.get(level).at(pos)) {
            if (r.type() == RegionType.ARENA && ArenaTerrain.regrowing(r)) {
                return inName(r) + " is regrowing its terrain. Wait until it's done.";
            }
        }
        return null;
    }

    /** Why a jump from {@code from} to {@code to} in one world crosses a running arena's edge, or null. */
    @Nullable
    public static String crossing(ServerLevel level, BlockPos from, BlockPos to) {
        if (BATTLES.isEmpty()) {
            return null;
        }
        List<Region> a = runningAt(level, from), b = runningAt(level, to);
        for (Region r : b) {
            if (!a.contains(r)) {
                return "A battle is on in " + inName(r) + ". Nobody goes in until it ends.";
            }
        }
        for (Region r : a) {
            if (!b.contains(r)) {
                return "The battle in " + inName(r) + " is on. Nobody leaves until it ends.";
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ deaths and logins

    /**
     * Called when a player dies: inside a running arena they are marked dead and come back at its exit spot (D218).
     * Returns that spot, or null to leave the respawn alone.
     */
    @Nullable
    public static FlagLocation onDeath(ServerPlayer player) {
        return onDeath(player, null);
    }

    /** As {@link #onDeath(ServerPlayer)}, with what killed them, for the places (D264). */
    @Nullable
    public static FlagLocation onDeath(ServerPlayer player, @Nullable net.minecraft.world.entity.Entity killer) {
        FlagLocation penalty = PENALTY_RESPAWN.remove(player.getUUID());
        if (penalty != null && player.server.getLevel(penalty.dimension()) != null) {
            return penalty; // killed for combat logging: back at the exit spot (D242)
        }
        if (BATTLES.isEmpty()) {
            return null;
        }
        ServerLevel level = player.serverLevel();
        for (Region r : runningAt(level, player.blockPosition())) {
            Battle b = battle(r);
            if (b != null) {
                if (b.fighting(player.getUUID())) {
                    if (Raids.isExtraction(r)) {
                        Raids.onDeath(player); // D392: everything drops; the own gear comes back at respawn
                    } else {
                        ArenaInsurance.onFighterDeath(player, r); // D275, D329: before the drops, the cover's copies are set aside
                    }
                }
                boolean fighter = b.fighting(player.getUUID());
                b.die(player.getUUID(), killer instanceof ServerPlayer k ? k.getUUID() : null);
                if (fighter) {
                    ArenaEvents.post(new com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Death(level, r.id(), r.name(), Raids.isExtraction(r), player.getUUID(),
                            player.getGameProfile().getName(), killer instanceof ServerPlayer k2 ? k2.getUUID() : null)); // X5
                }
            }
            FlagLocation exit = exit(r);
            if (exit != null && level.getServer().getLevel(exit.dimension()) != null) {
                return exit;
            }
        }
        return null;
    }

    /**
     * D240, D241: a player who logs in inside a running arena stays only if they are still in the fight; anyone else
     * goes to the exit spot, or just outside the arena's edge without one.
     */
    public static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            moveOutOfBusyArena(p);
            if (AWAY.containsKey(p.getUUID())) {
                LOGIN_CHECKS.put(p.getUUID(), (long) p.server.getTickCount() + LOGIN_CHECK_TICKS);
            }
        }
    }

    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            LOGIN_CHECKS.remove(p.getUUID());
            noteLogout(p, System.currentTimeMillis());
        }
    }

    // ------------------------------------------------------------------ combat logging (D242 to D247)

    /**
     * A fighter still in a battle logs out: remembered, with whether a late return is penalised. That is only when the
     * battle has more time left than the arena's login time (D247), and only where the penalty is on (D245).
     */
    public static void noteLogout(ServerPlayer p, long nowMillis) {
        if (BATTLES.isEmpty()) {
            return;
        }
        for (Battle b : BATTLES.values()) {
            if (!b.fighting(p.getUUID())) {
                continue;
            }
            ServerLevel level = p.server.getLevel(b.dimension);
            Region r = level == null ? null : RegionStore.get(level).get(b.id);
            if (r == null || !combatLog(r) || Raids.isExtraction(r)) {
                continue; // a raider's log-out is Raids' (D393)
            }
            Away before = AWAY.get(p.getUUID());
            if (before != null && before.dimension.equals(b.dimension) && before.arena.equals(b.id)) {
                return; // audit: a quick log in and out keeps the first log-out's time and penalty
            }
            int left = secondsLeft(p.server, r);
            boolean penalty = left > loginTime(r);
            AWAY.put(p.getUUID(), new Away(p.getUUID(), p.getGameProfile().getName(), b.dimension, b.id, nowMillis, penalty));
            BSPRegionGuard.LOGGER.info("Arena {}: fighter {} logged out with {} left; {}", r.id(), p.getGameProfile().getName(), clock(left),
                    penalty ? "back within " + clock(loginTime(r)) + " or penalised" : "no penalty (less time left than the login time)");
            return;
        }
    }

    @Nullable
    public static Away away(UUID player) {
        return AWAY.get(player);
    }

    /**
     * The penalty check for a fighter who logged out of a battle, run {@link #LOGIN_CHECK_TICKS} after they log back
     * in. Late, not marked crashed, the penalty still on: they die where they stand (where they logged out), their
     * items drop there, and they come back at the exit spot (D242). Public for tests. True when penalised.
     */
    public static boolean checkLogin(ServerPlayer p, long nowMillis) {
        Away a = AWAY.remove(p.getUUID());
        if (a == null || a.crashed || !a.penalty || p.isSpectator()) {
            return false;
        }
        ServerLevel level = p.server.getLevel(a.dimension);
        Region r = level == null ? null : RegionStore.get(level).get(a.arena);
        if (r == null || r.type() != RegionType.ARENA || !combatLog(r)) {
            return false; // removed, no longer an arena, or the penalty switched off meanwhile
        }
        if (nowMillis - a.outAt <= loginTime(r) * 1000L) {
            return false; // back in time (D243)
        }
        FlagLocation exit = exit(r);
        if (exit != null) {
            PENALTY_RESPAWN.put(p.getUUID(), exit);
        }
        Battle b = battle(r);
        if (b != null) {
            b.die(p.getUUID(), null);
        }
        p.sendSystemMessage(Component.literal("You logged out during the battle in " + r.name() + " and didn't come back within "
                + clock(loginTime(r)) + ". You died where you logged out."));
        BSPRegionGuard.LOGGER.info("Arena {}: {} came back {} after logging out of a battle: combat-log penalty", r.id(), p.getGameProfile().getName(),
                clock((int) ((nowMillis - a.outAt) / 1000)));
        p.kill();
        if (!p.isDeadOrDying()) {
            PENALTY_RESPAWN.remove(p.getUUID());
        }
        return true;
    }

    /** {@code /rg arena crashed <player>} and CRASHED: no penalty for this player's log-out (D244). */
    public static RegionEdits.Result markCrashed(String name) {
        RegionEdits.Result raid = Raids.markCrashed(name);
        if (raid != null) {
            return raid;
        }
        for (Away a : AWAY.values()) {
            if (a.name.equalsIgnoreCase(name)) {
                if (a.crashed) {
                    return ok(a.name + " is already marked as crashed.");
                }
                a.crashed = true;
                BSPRegionGuard.LOGGER.info("Arena {}: {} marked as crashed, no combat-log penalty", a.arena, a.name);
                return ok(a.name + " is marked as crashed: no penalty when they come back."
                        + (a.penalty ? "" : " They logged out with less time left than the login time, so none was due anyway."));
            }
        }
        return fail(name + " has no combat-log penalty waiting.");
    }

    /** The names of fighters who logged out of a battle and haven't come back, for suggestions. */
    public static List<String> awayNames() {
        List<String> out = new ArrayList<>();
        for (Away a : AWAY.values()) {
            out.add(a.name);
        }
        return out;
    }

    /** Public for tests. True when the player was moved. */
    public static boolean moveOutIfNotFighting(ServerPlayer p) {
        if (BATTLES.isEmpty() || p.isSpectator()) {
            return false;
        }
        ServerLevel level = p.serverLevel();
        for (Region r : runningAt(level, p.blockPosition())) {
            Battle b = battle(r);
            if (b == null || b.fighting(p.getUUID())) {
                continue;
            }
            FlagLocation exit = exit(r);
            ServerLevel dest = exit == null ? null : level.getServer().getLevel(exit.dimension());
            if (dest != null) {
                p.teleportTo(dest, exit.x(), exit.y(), exit.z(), exit.yaw(), exit.pitch());
            } else {
                Vec3 out = outside(level, r, p.position());
                p.teleportTo(level, out.x, out.y, out.z, p.getYRot(), p.getXRot());
            }
            MovementTracker.resetTracking(p);
            p.displayClientMessage(Component.literal("A battle is on in " + r.name() + ". You were moved out."), true);
            BSPRegionGuard.LOGGER.info("Arena {}: moved {} out after logging in during a battle", r.id(), p.getGameProfile().getName());
            return true;
        }
        return false;
    }

    /**
     * {@link #moveOutIfNotFighting}, and also out of an arena whose terrain is regrowing (audit): to its exit spot, else
     * just outside its edge. True when moved.
     */
    public static boolean moveOutOfBusyArena(ServerPlayer p) {
        if (moveOutIfNotFighting(p)) {
            return true;
        }
        if (!ArenaTerrain.anyRegrowing() || p.isSpectator()) {
            return false;
        }
        ServerLevel level = p.serverLevel();
        for (Region r : RegionStore.get(level).at(p.blockPosition())) {
            if (r.type() == RegionType.ARENA && ArenaTerrain.regrowing(r)) {
                FlagLocation exit = exit(r);
                ServerLevel dest = exit == null ? null : level.getServer().getLevel(exit.dimension());
                if (dest != null) {
                    p.teleportTo(dest, exit.x(), exit.y(), exit.z(), exit.yaw(), exit.pitch());
                } else {
                    Vec3 out = outside(level, r, p.position());
                    p.teleportTo(level, out.x, out.y, out.z, p.getYRot(), p.getXRot());
                }
                MovementTracker.resetTracking(p);
                p.displayClientMessage(Component.literal(r.name() + " is regrowing its terrain. You were moved out."), true);
                return true;
            }
        }
        return false;
    }

    /** The nearest standing spot just outside the arena's shape, on the same side as {@code from}. */
    static Vec3 outside(ServerLevel level, Region r, Vec3 from) {
        Cuboid b = r.bounds();
        double cx = (b.minX() + b.maxX() + 1) / 2.0, cz = (b.minZ() + b.maxZ() + 1) / 2.0;
        double dx = from.x - cx, dz = from.z - cz, len = Math.hypot(dx, dz);
        if (len < 1e-6) {
            dx = 1;
            dz = 0;
            len = 1;
        }
        dx /= len;
        dz /= len;
        double reach = Math.hypot(b.sizeX(), b.sizeZ()) / 2 + 2;
        double x = cx, z = cz;
        for (double d = 0; d <= reach; d += 0.5) {
            x = cx + dx * d;
            z = cz + dz * d;
            if (!r.contains(BlockPos.containing(x, from.y, z)) && !r.contains(BlockPos.containing(x, b.minY(), z))) {
                x += dx;
                z += dz;
                break;
            }
        }
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
        return new Vec3(bx + 0.5, y, bz + 0.5);
    }

    private static void title(ServerPlayer p, String title, String subtitle) {
        p.connection.send(new ClientboundSetTitlesAnimationPacket(5, 40, 10));
        p.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal(subtitle)));
        p.connection.send(new ClientboundSetTitleTextPacket(Component.literal(title)));
    }
}
