package com.mrgregles.bsp_region_guard.arena;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.block.GridBlock;
import com.mrgregles.bsp_region_guard.block.RaidBlocks;
import com.mrgregles.bsp_region_guard.compat.BspCore;
import com.mrgregles.bsp_region_guard.item.RaidKeyItem;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Extraction mode, X3: getting loot and players out (D388 to D391, D409 to D412).
 * <ul>
 * <li><b>Opening:</b> Extraction Chests and main gateways open a set time into the raid (OPEN AFTER, 2:00 at first), all
 * at once or one by one at random moments after that, all before the last minute (D388). Secret doors work from the start.
 * <li><b>Extracting:</b> a raider puts up to 9 stacks (never more than their allowance has left, never kit items or keys)
 * into an open chest; when they close it a 10-second countdown runs while they stay within 4 blocks. Damage doesn't stop
 * it; moving away gives the stacks back; dying spills them at the chest. One raider per chest; its beam turns gold.
 * <li><b>Gateways:</b> 10 seconds standing on an open pad takes a raider out with what they carry (up to the allowance).
 * <li><b>Secret doors:</b> a Raid Key for the arena opens one and takes the holder out at once; the key is used up.
 * </ul>
 * The chest's screen is 11A ({@link com.mrgregles.bsp_region_guard.menu.ExtractionMenu}, X4): EXTRACT starts the
 * countdown, which shows as a boss bar under the raiders' compass strip (14B, {@link RaidHud}).
 */
public final class Extraction {
    public static final String OPEN_AFTER = "raidOpenAfter", OPEN_MODE = "raidOpenMode";
    public static final int DEFAULT_OPEN_AFTER = 120, COUNTDOWN_TICKS = 200, SLOTS_A_GO = 9;
    public static final double REACH = 4.5;

    /** One chest or gateway of a running raid and when it opens (server tick). */
    public static final class Opening {
        final RaidPoints.Placed at;
        final long openAt;
        boolean open;

        Opening(RaidPoints.Placed at, long openAt) {
            this.at = at;
            this.openAt = openAt;
        }

        public RaidPoints.Placed at() {
            return at;
        }

        public long openAt() {
            return openAt;
        }

        public boolean isOpen() {
            return open;
        }
    }

    private static final class Schedule {
        final ResourceKey<Level> dimension;
        final String arena;
        final List<Opening> openings = new ArrayList<>();
        boolean announced;

        Schedule(ResourceKey<Level> dimension, String arena) {
            this.dimension = dimension;
            this.arena = arena;
        }
    }

    /** A countdown at a chest (stacks taken from the raider) or on a pad (stacks still carried). */
    private static final class Countdown {
        final UUID player;
        final String key;
        final BlockPos pos;
        final boolean gateway;
        final long started;
        final List<ItemStack> items;
        final ServerBossEvent bar;

        Countdown(UUID player, String key, BlockPos pos, boolean gateway, long started, List<ItemStack> items, Component title) {
            this.player = player;
            this.key = key;
            this.pos = pos;
            this.gateway = gateway;
            this.started = started;
            this.items = items;
            this.bar = new ServerBossEvent(title, gateway ? BossEvent.BossBarColor.YELLOW : BossEvent.BossBarColor.GREEN, BossEvent.BossBarOverlay.NOTCHED_10);
        }
    }

    private static final Map<String, Schedule> SCHEDULES = new LinkedHashMap<>();
    private static final Map<UUID, Countdown> COUNTDOWNS = new LinkedHashMap<>();

    private Extraction() {
    }

    // ------------------------------------------------------------------ settings (D388)

    public static int openAfter(Region r) {
        return r.typeData().contains(OPEN_AFTER) ? r.typeData().getInt(OPEN_AFTER) : DEFAULT_OPEN_AFTER;
    }

    public static boolean random(Region r) {
        return "random".equals(r.typeData().getString(OPEN_MODE));
    }

    // ------------------------------------------------------------------ the schedule

    /** At a raid's start: when each placed chest and gateway opens. All start closed. Public for tests. */
    public static void start(ServerLevel level, Region r, int seconds) {
        String key = Arenas.key(r.dimension(), r.id());
        Schedule s = new Schedule(r.dimension(), r.id());
        long now = level.getServer().getTickCount();
        long first = now + Math.min(openAfter(r), Math.max(0, seconds - 1)) * 20L;
        long last = Math.max(first, now + Math.max(0, seconds - 60) * 20L); // all open before the last minute
        List<RaidPoints.Placed> points = new ArrayList<>();
        for (RaidPoints.Placed p : RaidPoints.placed(r)) {
            if (p.fits() && !p.kind().equals("door")) {
                points.add(p);
            }
        }
        java.util.Collections.shuffle(points, new java.util.Random(level.getRandom().nextLong()));
        for (int i = 0; i < points.size(); i++) {
            long at = !random(r) || i == 0 ? first : first + (long) (level.getRandom().nextDouble() * (last - first));
            s.openings.add(new Opening(points.get(i), at));
            setPhase(level, points.get(i), RaidBlocks.CLOSED);
        }
        SCHEDULES.put(key, s);
    }

    public static List<Opening> openings(Region r) {
        Schedule s = SCHEDULES.get(Arenas.key(r.dimension(), r.id()));
        return s == null ? List.of() : List.copyOf(s.openings);
    }

    private static void setPhase(ServerLevel level, RaidPoints.Placed p, int phase) {
        BlockState s = level.getBlockState(p.pos());
        if (s.getBlock() instanceof GridBlock g && s.hasProperty(RaidBlocks.PHASE)) {
            g.setAll(level, p.pos(), RaidBlocks.PHASE, phase);
        } else if (s.hasProperty(RaidBlocks.PHASE) && s.getValue(RaidBlocks.PHASE) != phase) {
            level.setBlock(p.pos(), s.setValue(RaidBlocks.PHASE, phase), 3);
        }
    }

    @Nullable
    private static Opening openingAt(Region r, BlockPos pos) {
        Schedule s = SCHEDULES.get(Arenas.key(r.dimension(), r.id()));
        if (s != null) {
            for (Opening o : s.openings) {
                if (o.at.pos().equals(pos)) {
                    return o;
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ chests: depositing and the countdown

    /** Whether a raider may put this stack in an Extraction Chest: never kit items or keys (D385, D439). */
    public static boolean mayDeposit(ItemStack s) {
        return !s.isEmpty() && !BspCore.isRaidKitItem(s) && !RaidKeyItem.isKey(s);
    }

    /** How many stacks a raider can put in now: up to 9, never more than their allowance has left (D389). */
    public static int limit(Raids.Raider rd) {
        return Math.min(SLOTS_A_GO, rd.room());
    }

    /** Why this player can't use the chest at {@code pos} now, or null. */
    @Nullable
    static String chestRefusal(ServerPlayer p, Region r, BlockPos pos) {
        Raids.Raider rd = Raids.raider(p.getUUID());
        if (rd == null || rd.done() || rd.away() || !rd.arena().equals(r.id()) || !Arenas.running(r)) {
            return "Only raiders in this raid can use its Extraction Chests.";
        }
        Opening o = openingAt(r, pos);
        if (o == null || !o.open) {
            return "This Extraction Chest isn't open yet.";
        }
        for (Countdown c : COUNTDOWNS.values()) {
            if (!c.gateway && c.pos.equals(pos)) {
                return c.player.equals(p.getUUID()) ? "You're extracting here." : "In use by " + Arenas.nameOf(p.server, c.player) + ".";
            }
        }
        if (limit(rd) <= 0) {
            return "You've used your whole allowance of " + rd.slots() + " stacks.";
        }
        return null;
    }

    /** A right-click on an Extraction Chest: its screen (11A, X4), with EXTRACT. */
    public static void openChest(ServerPlayer p, ServerLevel level, BlockPos pos) {
        Region r = arenaAt(level, pos);
        String why = r == null ? "This Extraction Chest has no raid." : chestRefusal(p, r, pos);
        if (why != null) {
            p.displayClientMessage(Component.literal(why), true);
            return;
        }
        Raids.Raider rd = Raids.raider(p.getUUID());
        int limit = limit(rd), used = rd.used(), slots = rd.slots();
        Opening o = openingAt(r, pos);
        int point = o == null ? 0 : o.at.point() + 1;
        net.minecraftforge.network.NetworkHooks.openScreen(p, new net.minecraft.world.SimpleMenuProvider(
                        (id, inv, player) -> new com.mrgregles.bsp_region_guard.menu.ExtractionMenu(id, inv, pos, limit, used, slots, point),
                        Component.literal("Extraction Chest")),
                buf -> com.mrgregles.bsp_region_guard.menu.ExtractionMenu.write(buf, pos, limit, used, slots, point));
    }

    /**
     * Starts the countdown with the stacks put in (EXTRACT on the chest screen). Public for tests. Returns false (and
     * gives them back) when the chest can't take them now.
     */
    public static boolean deposit(ServerPlayer p, BlockPos pos, List<ItemStack> stacks) {
        List<ItemStack> in = new ArrayList<>();
        List<ItemStack> back = new ArrayList<>();
        Raids.Raider rd = Raids.raider(p.getUUID());
        ServerLevel level = p.serverLevel();
        Region r = arenaAt(level, pos);
        String why = r == null ? "This Extraction Chest has no raid." : chestRefusal(p, r, pos);
        int limit = rd == null ? 0 : limit(rd);
        for (ItemStack s : stacks) {
            if (s.isEmpty()) {
                continue;
            }
            if (why == null && in.size() < limit && mayDeposit(s)) {
                in.add(s);
            } else {
                back.add(s);
            }
        }
        giveBack(p, back);
        if (in.isEmpty()) {
            if (why != null && !stacks.isEmpty()) {
                p.displayClientMessage(Component.literal(why), true);
            }
            return false;
        }
        Countdown c = new Countdown(p.getUUID(), Arenas.key(r.dimension(), r.id()), pos, false, level.getServer().getTickCount(), in,
                Component.literal("Extracting " + in.size() + (in.size() == 1 ? " stack" : " stacks")));
        c.bar.addPlayer(p);
        COUNTDOWNS.put(p.getUUID(), c);
        Opening o = openingAt(r, pos);
        if (o != null) {
            setPhase(level, o.at, RaidBlocks.BUSY); // D390: the beam turns gold
        }
        level.playSound(null, pos, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.0F, 1.4F);
        p.displayClientMessage(Component.literal("Extracting " + in.size() + (in.size() == 1 ? " stack" : " stacks") + ": stay within 4 blocks for 10 seconds."), true);
        return true;
    }

    private static void giveBack(ServerPlayer p, List<ItemStack> stacks) {
        for (ItemStack s : stacks) {
            ItemStack c = s.copy();
            if (!p.getInventory().add(c) && !c.isEmpty()) {
                p.drop(c, false);
            }
        }
        p.inventoryMenu.broadcastChanges();
    }

    /** The countdown's player gets their stacks back (moved away, logged out, the raid ended). */
    static void cancel(UUID player, String why) {
        Countdown c = COUNTDOWNS.remove(player);
        if (c == null) {
            return;
        }
        c.bar.removeAllPlayers();
        MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        ServerPlayer p = server == null ? null : Arenas.online(server, player);
        if (p != null) {
            giveBack(p, c.items);
            if (!why.isEmpty()) {
                p.displayClientMessage(Component.literal(why), true);
            }
        }
        reopen(server, c);
    }

    private static void reopen(@Nullable MinecraftServer server, Countdown c) {
        if (server == null) {
            return;
        }
        Schedule s = SCHEDULES.get(c.key);
        ServerLevel level = s == null ? null : server.getLevel(s.dimension);
        if (level == null) {
            return;
        }
        for (Opening o : s.openings) {
            if (o.at.pos().equals(c.pos) && o.open && !busy(o)) {
                setPhase(level, o.at, RaidBlocks.OPEN);
            }
        }
    }

    /** Who is extracting or leaving now, for the live view (13C): "name|kind|number" (number from 1). */
    public static List<String> extracting(MinecraftServer server, Region r) {
        List<String> out = new ArrayList<>();
        String key = Arenas.key(r.dimension(), r.id());
        for (Countdown c : COUNTDOWNS.values()) {
            if (!c.key.equals(key)) {
                continue;
            }
            Opening o = openingAt(r, c.pos);
            out.add(Arenas.nameOf(server, c.player) + "|" + (c.gateway ? "gateway" : "chest") + "|" + (o == null ? 0 : o.at.point() + 1));
        }
        return out;
    }

    /** Whether someone is extracting at (or leaving through) this opening now: its beam is gold (D390). */
    public static boolean busy(Region r, Opening o) {
        return busy(o);
    }

    private static boolean busy(Opening o) {
        for (Countdown c : COUNTDOWNS.values()) {
            if (c.pos.equals(o.at.pos())) {
                return true;
            }
        }
        return false;
    }

    /** A raider died: a chest countdown's stacks spill at the chest for others (D389); a pad countdown just stops. */
    static void onDeath(ServerPlayer p) {
        Countdown c = COUNTDOWNS.remove(p.getUUID());
        if (c == null) {
            return;
        }
        c.bar.removeAllPlayers();
        if (!c.gateway) {
            ServerLevel level = p.serverLevel();
            for (ItemStack s : c.items) {
                ItemEntity e = new ItemEntity(level, c.pos.getX() + 0.5, c.pos.getY() + 1.0, c.pos.getZ() + 0.5, s.copy());
                e.setDefaultPickUpDelay();
                level.addFreshEntity(e);
            }
        }
        reopen(p.server, c);
    }

    // ------------------------------------------------------------------ gateways

    /** Whether the player stands on the 5×5 pad round {@code mid}. */
    static boolean onPad(ServerPlayer p, BlockPos mid) {
        double dx = Math.abs(p.getX() - (mid.getX() + 0.5)), dz = Math.abs(p.getZ() - (mid.getZ() + 0.5)), dy = p.getY() - mid.getY();
        return dx <= 2.5 && dz <= 2.5 && dy >= -0.5 && dy <= 2.0;
    }

    // ------------------------------------------------------------------ secret doors

    /** A right-click on a secret door: with this arena's Raid Key in hand, the door opens and the raider is out (D410). */
    public static void useDoor(ServerPlayer p, ServerLevel level, BlockPos controller) {
        Region r = arenaAt(level, controller);
        Raids.Raider rd = Raids.raider(p.getUUID());
        if (r == null || !Arenas.running(r) || rd == null || rd.done() || rd.away() || !rd.arena().equals(r.id())) {
            p.displayClientMessage(Component.literal("This door only opens for raiders, during a raid."), true);
            return;
        }
        ItemStack key = p.getMainHandItem();
        if (!RaidKeyItem.isKey(key)) {
            p.displayClientMessage(Component.literal("This door needs a Raid Key in your hand."), true);
            return;
        }
        if (!RaidKeyItem.opens(key, r.dimension().location().toString(), r.id())) {
            p.displayClientMessage(Component.literal("This key is for another arena."), true);
            return;
        }
        key.shrink(1); // used up (D410)
        cancel(p.getUUID(), "");
        BlockState s = level.getBlockState(controller);
        if (s.getBlock() instanceof RaidBlocks.VaultDoor door) {
            door.setAll(level, controller, RaidBlocks.VaultDoor.OPEN, true);
            SHUT_AT.put(controller.immutable(), new Object[]{level.dimension(), (long) level.getServer().getTickCount() + 60});
        }
        level.playSound(null, controller, SoundEvents.IRON_DOOR_OPEN, SoundSource.BLOCKS, 1.0F, 0.6F);
        BSPRegionGuard.LOGGER.info("Raid in {}: {} left through a secret door", r.id(), p.getGameProfile().getName());
        Raids.leave(p, rd, Raids.Exit.CARRIED_OUT, r, com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Exit.How.DOOR);
    }

    /** Doors opened with a key swing shut after 3 seconds. */
    private static final Map<BlockPos, Object[]> SHUT_AT = new LinkedHashMap<>();

    // ------------------------------------------------------------------ the tick

    /** Public for tests, with a chosen tick. */
    public static void tick(MinecraftServer server, long now) {
        for (Map.Entry<BlockPos, Object[]> e : List.copyOf(SHUT_AT.entrySet())) {
            if ((long) e.getValue()[1] <= now) {
                SHUT_AT.remove(e.getKey());
                @SuppressWarnings("unchecked") ServerLevel level = server.getLevel((ResourceKey<Level>) e.getValue()[0]);
                BlockState s = level == null ? null : level.getBlockState(e.getKey());
                if (s != null && s.getBlock() instanceof RaidBlocks.VaultDoor door) {
                    door.setAll(level, e.getKey(), RaidBlocks.VaultDoor.OPEN, false);
                }
            }
        }
        for (Schedule s : List.copyOf(SCHEDULES.values())) {
            ServerLevel level = server.getLevel(s.dimension);
            Region r = level == null ? null : RegionStore.get(level).get(s.arena);
            if (r == null || !Arenas.running(r)) {
                continue;
            }
            int opened = 0;
            for (Opening o : s.openings) {
                if (!o.open && o.openAt <= now) {
                    o.open = true;
                    opened++;
                    setPhase(level, o.at, RaidBlocks.OPEN);
                }
            }
            if (opened > 0) {
                for (Raids.Raider rd : Raids.raidersOf(r)) {
                    ServerPlayer p = rd.done() || rd.away() ? null : Arenas.online(server, rd.id);
                    if (p == null) {
                        continue;
                    }
                    if (!s.announced) {
                        title(p, "EXTRACTION OPEN", "Follow the beams");
                    } else {
                        p.displayClientMessage(Component.literal("Another way out just opened. Look for its beam."), true);
                    }
                }
                s.announced = true;
            }
            gateways(level, r, s, now);
        }
        for (Countdown c : List.copyOf(COUNTDOWNS.values())) {
            ServerPlayer p = Arenas.online(server, c.player);
            Raids.Raider rd = Raids.raider(c.player);
            if (p == null || rd == null || rd.done() || rd.away()) {
                cancel(c.player, "");
                continue;
            }
            long done = now - c.started;
            boolean near = c.gateway ? onPad(p, c.pos) : p.position().distanceTo(net.minecraft.world.phys.Vec3.atBottomCenterOf(c.pos)) <= REACH;
            if (!near) {
                cancel(c.player, c.gateway ? "You stepped off the gateway." : "You moved away from the Extraction Chest. Your stacks are back.");
                continue;
            }
            c.bar.setProgress(Math.min(1F, done / (float) COUNTDOWN_TICKS));
            if (done >= COUNTDOWN_TICKS) {
                finish(p, rd, c);
            }
        }
    }

    private static void gateways(ServerLevel level, Region r, Schedule s, long now) {
        for (Opening o : s.openings) {
            if (!o.open || !o.at.kind().equals("gateway")) {
                continue;
            }
            for (Raids.Raider rd : Raids.raidersOf(r)) {
                if (rd.done() || rd.away() || COUNTDOWNS.containsKey(rd.id)) {
                    continue;
                }
                ServerPlayer p = Arenas.online(level.getServer(), rd.id);
                if (p != null && p.level() == level && onPad(p, o.at.pos())) {
                    Countdown c = new Countdown(p.getUUID(), Arenas.key(r.dimension(), r.id()), o.at.pos(), true, now, List.of(), Component.literal("Leaving the raid"));
                    c.bar.addPlayer(p);
                    COUNTDOWNS.put(p.getUUID(), c);
                    setPhase(level, o.at, RaidBlocks.BUSY);
                    p.displayClientMessage(Component.literal("Leaving: stay on the gateway for 10 seconds."), true);
                }
            }
        }
    }

    private static void finish(ServerPlayer p, Raids.Raider rd, Countdown c) {
        COUNTDOWNS.remove(c.player);
        c.bar.removeAllPlayers();
        Region r = arenaAt(p.serverLevel(), c.pos);
        if (c.gateway) {
            reopen(p.server, c);
            BSPRegionGuard.LOGGER.info("Raid in {}: {} left through a gateway", r == null ? "?" : r.id(), p.getGameProfile().getName());
            Raids.leave(p, rd, Raids.Exit.CARRIED_OUT, r);
            return;
        }
        int n = Raids.toStash(p.server, rd, c.items);
        if (r != null) {
            Opening o = openingAt(r, c.pos);
            ArenaEvents.post(new com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Extracted(p.serverLevel(), r.id(), r.name(), p.getUUID(), p.getGameProfile().getName(), n, rd.used(), rd.slots(),
                    o == null ? 0 : o.at.point() + 1)); // X5
        }
        if (n < c.items.size()) {
            giveBack(p, c.items.subList(n, c.items.size())); // never expected: deposits keep within the allowance
        }
        reopen(p.server, c);
        p.serverLevel().playSound(null, c.pos, SoundEvents.BEACON_POWER_SELECT, SoundSource.BLOCKS, 1.0F, 1.2F);
        p.displayClientMessage(Component.literal("Extracted " + n + (n == 1 ? " stack" : " stacks") + " to your stash. " + rd.room() + " of " + rd.slots() + " left."), false);
    }

    // ------------------------------------------------------------------ ending

    /** The raid ended: countdowns give their stacks back first (so they count as carried), then everything closes. */
    static void end(ServerLevel level, ResourceKey<Level> dimension, String arena) {
        String key = Arenas.key(dimension, arena);
        for (Countdown c : List.copyOf(COUNTDOWNS.values())) {
            if (c.key.equals(key)) {
                cancel(c.player, "");
            }
        }
        Schedule s = SCHEDULES.remove(key);
        if (s != null) {
            for (Opening o : s.openings) {
                setPhase(level, o.at, RaidBlocks.CLOSED);
            }
        }
    }

    /** A rename keeps the raid's schedule. */
    static void renamed(ResourceKey<Level> dimension, String oldId, String newId) {
        Schedule s = SCHEDULES.remove(Arenas.key(dimension, oldId));
        if (s != null) {
            Schedule n = new Schedule(dimension, newId);
            n.openings.addAll(s.openings);
            n.announced = s.announced;
            SCHEDULES.put(Arenas.key(dimension, newId), n);
        }
    }

    static void clearAll() {
        for (Countdown c : COUNTDOWNS.values()) {
            c.bar.removeAllPlayers();
        }
        COUNTDOWNS.clear();
        SCHEDULES.clear();
        SHUT_AT.clear();
    }

    @Nullable
    private static Region arenaAt(ServerLevel level, BlockPos pos) {
        for (Region r : RegionStore.get(level).at(pos)) {
            if (Raids.isExtraction(r)) {
                return r;
            }
        }
        return null;
    }

    private static void title(ServerPlayer p, String title, String subtitle) {
        p.connection.send(new ClientboundSetTitlesAnimationPacket(5, 40, 10));
        p.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal(subtitle)));
        p.connection.send(new ClientboundSetTitleTextPacket(Component.literal(title)));
    }

    /** Items near a chest, for tests. */
    public static List<ItemEntity> spilled(ServerLevel level, BlockPos pos) {
        return level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2));
    }
}
