package com.mrgregles.bsp_region_guard.mine;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.RegionGuardConfig;
import com.mrgregles.bsp_region_guard.api.Cuboid;
import com.mrgregles.bsp_region_guard.api.event.MineResetEvent;
import com.mrgregles.bsp_region_guard.flag.FlagLocation;
import com.mrgregles.bsp_region_guard.flag.Flags;
import com.mrgregles.bsp_region_guard.flag.State;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import com.mrgregles.bsp_region_guard.region.RegionType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Runs the mines: schedules resets, warns the players near a mine before one, moves the players inside out, and
 * refills in batches. One check a second; refills are written at {@code mines.blocksPerTick} blocks per tick.
 */
public final class Mines {
    private static final Deque<MineFiller.Job> JOBS = new ArrayDeque<>();
    /** "mine id @ warning seconds" already announced for the current cycle. */
    private static final Set<String> WARNED = new HashSet<>();
    private static long lastCheckMs;

    private Mines() {
    }

    // ------------------------------------------------------------------ setup helpers (commands and the screen)

    /**
     * Turns a region into a mine: type, break allowed and place refused inside. Settings kept from when it was a mine
     * before come back, but a reset that fell due meanwhile does not fire: the timer starts afresh.
     */
    public static void makeMine(RegionStore store, Region r) {
        if (r.type() != RegionType.MINE) {
            r.typeData().remove(MineData.NEXT_RESET);
        }
        r.setType(RegionType.MINE);
        r.setFlag(Flags.BLOCK_BREAK, State.ALLOW);
        r.setFlag(Flags.BLOCK_PLACE, State.DENY);
        store.touch(r);
    }

    /**
     * Creates (or resizes) the shell around a mine: a region {@code <mine>_shell} grown by {@code radius} blocks in
     * every direction, where only the mine's own blocks may be broken and nothing may be placed. The mine sits inside
     * it with a higher priority so the mine's own rules win there.
     */
    public static Region makeShell(ServerLevel level, RegionStore store, Region mine, int radius) {
        Cuboid b = mine.bounds();
        Cuboid grown = new Cuboid(b.minX() - radius, Math.max(level.getMinBuildHeight(), b.minY() - radius), b.minZ() - radius,
                b.maxX() + radius, Math.min(level.getMaxBuildHeight() - 1, b.maxY() + radius), b.maxZ() + radius);
        String id = mine.id() + "_shell";
        Region shell = store.get(id);
        if (shell == null) {
            shell = new Region(id, level.dimension(), grown, RegionType.PROTECTED);
            shell.setName(mine.name() + " shell");
            shell.setPriority(mine.priority() - 1);
            shell.setFlag(Flags.BUILD, State.ALLOW);
            shell.setFlag(Flags.BLOCK_PLACE, State.DENY);
            shell.setFlag(Flags.MINE_ONLY_BREAK, State.ALLOW);
            store.add(shell);
        } else {
            shell.setBounds(grown);
            store.touch(shell);
        }
        if (mine.priority() <= shell.priority()) {
            mine.setPriority(shell.priority() + 1);
            store.touch(mine);
        }
        return shell;
    }

    /**
     * The spawn to send players to on reset: the set point, else just above the top of the mine's centre. A set point in
     * a world this server does not have counts as none, so players are never left inside (TR7 audit).
     */
    public static FlagLocation spawnOf(ServerLevel level, Region mine) {
        FlagLocation set = MineData.spawn(mine);
        if (set != null && level.getServer().getLevel(set.dimension()) != null) {
            return set;
        }
        Cuboid b = mine.bounds();
        double x = (b.minX() + b.maxX() + 1) / 2.0, z = (b.minZ() + b.maxZ() + 1) / 2.0;
        int y = Math.max(b.maxY() + 1, level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z)));
        return FlagLocation.of(level, x, y, z, 0, 0);
    }

    /** The mine's box as an entity test box: the blocks' full extent. */
    private static AABB boxOf(Region mine) {
        Cuboid b = mine.bounds();
        return new AABB(b.minX(), b.minY(), b.minZ(), b.maxX() + 1, b.maxY() + 1, b.maxZ() + 1);
    }

    /**
     * The mine whose box the player's body overlaps: the reset's own test (TR7, D206). The shell is a protected region,
     * not a mine, so it never counts. Overlapping mines: the highest priority, then the lowest id, so the answer is stable.
     */
    @Nullable
    public static Region mineHolding(ServerPlayer player) {
        RegionStore store = RegionStore.get(player.serverLevel());
        if (!store.hasBoundedRegions()) {
            return null;
        }
        AABB body = player.getBoundingBox();
        Region best = null;
        for (Region r : store.all()) {
            if (r.type() != RegionType.MINE || r.bounds() == null || !r.hasCorners() || !body.intersects(boxOf(r))) {
                continue;
            }
            if (best == null || r.priority() > best.priority() || r.priority() == best.priority() && r.id().compareTo(best.id()) < 0) {
                best = r;
            }
        }
        return best;
    }

    /** Players whose body overlaps the mine box. */
    public static List<ServerPlayer> playersInside(ServerLevel level, Region mine) {
        AABB box = boxOf(mine);
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer p : level.players()) {
            if (p.getBoundingBox().intersects(box)) {
                out.add(p);
            }
        }
        return out;
    }

    /** Players inside the mine or within 48 blocks of it: the ones who are told about a reset. */
    static List<ServerPlayer> playersNear(ServerLevel level, Region mine) {
        Cuboid b = mine.bounds();
        AABB box = new AABB(b.minX(), b.minY(), b.minZ(), b.maxX() + 1, b.maxY() + 1, b.maxZ() + 1).inflate(48);
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer p : level.players()) {
            if (box.contains(p.position())) {
                out.add(p);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ resets

    /** Resets a mine now: moves players out, plans the refill, schedules the next reset, tells the other servers. */
    public static String reset(ServerLevel level, RegionStore store, Region mine) {
        String message = resetQuietly(level, store, mine);
        if (com.mrgregles.bsp_region_guard.storage.RegionMirror.active() != null && mine.type() == RegionType.MINE) {
            com.mrgregles.bsp_region_guard.storage.RegionMirror.active().publish(com.mrgregles.bsp_region_guard.storage.RegionMirror.KIND_MINE_RESET,
                    level.dimension().location().toString(), mine.id(), "");
        }
        return message;
    }

    /** A reset that does not tell other servers (used when the reset came from one). */
    public static String resetQuietly(ServerLevel level, RegionStore store, Region mine) {
        if (mine.type() != RegionType.MINE || mine.bounds() == null) {
            return mine.id() + " is not a mine.";
        }
        List<MineData.Entry> fill = MineData.fill(mine);
        if (fill.isEmpty()) {
            return mine.id() + " has no blocks in its fill table yet (/rg mine add).";
        }
        FlagLocation spawn = spawnOf(level, mine);
        ServerLevel dest = level.getServer().getLevel(spawn.dimension());
        for (ServerPlayer p : playersInside(level, mine)) {
            if (dest != null) {
                p.teleportTo(dest, spawn.x(), spawn.y(), spawn.z(), spawn.yaw(), spawn.pitch());
            }
            p.displayClientMessage(Component.literal(mine.name() + " is resetting."), true);
        }
        MineFiller.Job job;
        try {
            job = MineFiller.plan(level, mine.bounds(), fill, level.getRandom(), MineData.filler(mine));
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }
        JOBS.add(job);
        int interval = MineData.intervalSeconds(mine);
        if (interval > 0) {
            MineData.setNextResetAt(mine, System.currentTimeMillis() + interval * 1000L);
            store.touchTimer(mine); // D180: the timer alone does not move the edit version
        }
        WARNED.removeIf(k -> k.startsWith(mine.id() + "@"));
        MinecraftForge.EVENT_BUS.post(new MineResetEvent(level, mine.id(), job.total()));
        for (ServerPlayer p : playersNear(level, mine)) {
            p.displayClientMessage(Component.literal(mine.name() + " has been reset."), false);
        }
        BSPRegionGuard.LOGGER.info("Mine {} in {} resetting: {} blocks", mine.id(), level.dimension().location(), job.total());
        return mine.id() + " is resetting (" + job.total() + " blocks).";
    }

    /** Seconds until the next automatic reset, or -1 when none is scheduled. */
    public static long secondsToReset(Region mine) {
        long at = MineData.nextResetAt(mine);
        return at <= 0 ? -1 : Math.max(0, (at - System.currentTimeMillis()) / 1000);
    }

    /** Called when an interval is set: schedules the first reset from now. */
    public static void schedule(RegionStore store, Region mine, int seconds) {
        MineData.setIntervalSeconds(mine, seconds);
        if (seconds > 0) {
            MineData.setNextResetAt(mine, System.currentTimeMillis() + seconds * 1000L);
        }
        store.touch(mine);
    }

    // ------------------------------------------------------------------ logins inside a reset mine (TR7, D205)

    /** Ticks after a login before the check: after BSP-Teleport's landings, which apply a tick after login or when its database answers. */
    public static final int LOGIN_CHECK_TICKS = 40;
    /** A player waiting for the check, and the server tick it runs at. */
    private record LoginCheck(ServerPlayer player, int dueTick) {
    }

    /** By player id: a new login replaces an older wait. */
    private static final Map<UUID, LoginCheck> LOGIN_CHECKS = new HashMap<>();

    public static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            LOGIN_CHECKS.put(p.getUUID(), new LoginCheck(p, p.server.getTickCount() + LOGIN_CHECK_TICKS));
        }
    }

    /**
     * Moves a player whose body is in a mine and stuck in its blocks to the mine's spawn, as a reset does. Someone in a
     * mined-out part of the box stays where they are, and spectators are left alone. True when the player was moved.
     */
    public static boolean unstick(ServerPlayer p) {
        if (p.isSpectator() || !p.isAlive()) {
            return false;
        }
        Region mine = mineHolding(p);
        if (mine == null) {
            return false;
        }
        ServerLevel level = p.serverLevel();
        if (!inBlocks(level, p)) {
            return false;
        }
        FlagLocation spawn = spawnOf(level, mine);
        ServerLevel dest = level.getServer().getLevel(spawn.dimension());
        if (dest == null) {
            return false;
        }
        p.teleportTo(dest, spawn.x(), spawn.y(), spawn.z(), spawn.yaw(), spawn.pitch());
        p.displayClientMessage(Component.literal(mine.name() + " reset while you were away."), true);
        BSPRegionGuard.LOGGER.info("Moved {} out of the blocks of mine {} after logging in", p.getGameProfile().getName(), mine.id());
        return true;
    }

    /**
     * Whether the player's body is inside solid blocks. Only blocks count: a boat, a shulker or the world border next to
     * a player in a dug-out mine is no reason to move them (TR7 audit). The box is shrunk a hair so standing on a block
     * or against a wall is not "inside".
     */
    static boolean inBlocks(ServerLevel level, ServerPlayer p) {
        for (var shape : level.getBlockCollisions(p, p.getBoundingBox().deflate(1.0E-5))) {
            if (!shape.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static void runLoginChecks(MinecraftServer server) {
        if (LOGIN_CHECKS.isEmpty()) {
            return;
        }
        int now = server.getTickCount();
        var it = LOGIN_CHECKS.entrySet().iterator();
        while (it.hasNext()) {
            LoginCheck check = it.next().getValue();
            if (check.dueTick() > now) {
                continue;
            }
            it.remove();
            ServerPlayer p = check.player();
            // gone again, or respawned as a new player object (a death within the two seconds): nothing to check
            if (!p.isRemoved() && !p.hasDisconnected()) {
                unstick(p);
            }
        }
    }

    /** For tests: whether a login check is waiting for this player. */
    public static boolean loginCheckPending(UUID player) {
        return LOGIN_CHECKS.containsKey(player);
    }

    // ------------------------------------------------------------------ the tick

    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        MinecraftServer server = event.getServer();
        runLoginChecks(server);
        // refills: a budget of blocks per tick, oldest job first
        int budget = RegionGuardConfig.getOr(RegionGuardConfig.MINE_BLOCKS_PER_TICK, 20000);
        while (budget > 0 && !JOBS.isEmpty()) {
            MineFiller.Job job = JOBS.peek();
            budget -= job.apply(budget);
            if (job.done()) {
                JOBS.poll();
            }
        }
        long now = System.currentTimeMillis();
        if (now - lastCheckMs < 1000) {
            return;
        }
        lastCheckMs = now;
        for (ServerLevel level : server.getAllLevels()) {
            RegionStore store = RegionStore.get(level);
            if (!store.hasBoundedRegions()) {
                continue;
            }
            for (Region mine : new ArrayList<>(store.all())) {
                if (mine.type() != RegionType.MINE || MineData.intervalSeconds(mine) <= 0 || mine.bounds() == null) {
                    continue;
                }
                long at = MineData.nextResetAt(mine);
                if (at <= 0) {
                    MineData.setNextResetAt(mine, now + MineData.intervalSeconds(mine) * 1000L);
                    store.touchTimer(mine);
                    continue;
                }
                long left = (at - now) / 1000;
                if (left <= 0) {
                    reset(level, store, mine);
                    continue;
                }
                for (int warn : warnSeconds()) {
                    String key = mine.id() + "@" + warn;
                    if (left <= warn && !WARNED.contains(key)) {
                        WARNED.add(key);
                        for (ServerPlayer p : playersNear(level, mine)) {
                            p.displayClientMessage(Component.literal(mine.name() + " resets in " + left + " seconds."), false);
                            p.displayClientMessage(Component.literal(mine.name() + " resets in " + left + " s"), true);
                        }
                    }
                }
            }
        }
    }

    static List<Integer> warnSeconds() {
        List<? extends Integer> cfg = RegionGuardConfig.getOr(RegionGuardConfig.MINE_WARN_SECONDS, List.of(60, 10));
        return cfg == null ? List.of(60, 10) : new ArrayList<>(cfg);
    }

    /** For tests: whether any refill is still being written. */
    public static boolean busy() {
        return !JOBS.isEmpty();
    }

    /** For tests: writes everything that is queued at once. */
    public static void flush() {
        while (!JOBS.isEmpty()) {
            MineFiller.Job job = JOBS.poll();
            job.apply(Integer.MAX_VALUE);
        }
    }

    public static void clearAll() {
        JOBS.clear();
        WARNED.clear();
        LOGIN_CHECKS.clear();
    }

    @Nullable
    public static Region mineAt(RegionStore store, BlockPos pos) {
        for (Region r : store.at(pos)) {
            if (r.type() == RegionType.MINE) {
                return r;
            }
        }
        return null;
    }
}
