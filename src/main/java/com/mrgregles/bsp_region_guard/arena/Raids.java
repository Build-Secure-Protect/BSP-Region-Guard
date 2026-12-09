package com.mrgregles.bsp_region_guard.arena;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.api.Cuboid;
import com.mrgregles.bsp_region_guard.claim.PendingCoins;
import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.compat.BspCore;
import com.mrgregles.bsp_region_guard.compat.Curios;
import com.mrgregles.bsp_region_guard.flag.FlagLocation;
import com.mrgregles.bsp_region_guard.protection.MovementTracker;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import com.mrgregles.bsp_region_guard.region.RegionType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Extraction mode (D280, D381 to D422), step X1: the raid core. An extraction arena's battle is a <b>raid</b>. Players
 * sign up between raids (D382); at the start the signed-up players are brought in from anywhere on this server (D386),
 * their own gear goes into the locker ({@link RaidStore}, D383) and they get their raid kit (D406, from BSP-Core once
 * RG-C18 exists). Loot reaches the stash only up to the raider's allowance: 13 slots, or the pack's (D389, D407).
 * Every way out puts the own gear back: death (at respawn), the timer (everything carried is lost, D411), STOP and
 * server stops (found loot to the stash, D394), logging out (D393). Extraction Chests, gateways and secret doors are
 * step X3; screens X4.
 */
public final class Raids {
    /** Type data keys of an extraction arena (D381, D382, D395). */
    public static final String MODE = "arenaMode", EXTRACTION = "extraction";
    public static final String MIN = "raidMin", MAX = "raidMax", AUTO = "raidAuto", EVERY = "raidEvery", REGROW = "raidRegrow", SPREAD = "raidSpread";
    public static final int DEFAULT_MIN = 2, DEFAULT_MAX = 16, DEFAULT_EVERY = 1800, DEFAULT_SPREAD = 24;
    /** The allowance: 13 slots without a pack (half a 27-slot chest, D407), packs up to 64 (D389). See {@link #baseSlots()}. */
    public static final int BASE_SLOTS = 13, MAX_SLOTS = 64, MAX_PLAYERS = 64;
    /**
     * How long a raider who logged out keeps their place, their raid inventory and their kit (D466, owner 2026-12-09: a
     * crash must not cost the raid; only staying away does).
     */
    public static final int RETURN_SECONDS = 600;
    /** Ticks after the login settles before the raid inventory comes back: BSP-Core removes kit gear at its own settle first. */
    static final int RETURN_DELAY_TICKS = 2;
    /** The warning before raiders are brought in: a 10-second title (D386). */
    public static final int WARN_TICKS = 200;
    /** How long a regrowth after a raid keeps trying while someone is still inside (D395). */
    public static final int REGROW_TRY_TICKS = 60 * 20;
    /** The tag on item entities inside a running raid: thrown over the edge, they vanish (no loot leaves that way). */
    public static final String RAID_ITEM_TAG = "bsp_region_guard_raid_item";
    /** How a raider leaves (X3 adds the gateway and the secret door, which carry found loot out like {@link #CANCELLED}). */
    public enum Exit { CARRIED_OUT, CANCELLED, MISSING }

    /** A player in a raid. Kept in memory: a server stop ends every raid (D394). */
    public static final class Raider {
        final UUID id;
        final String name;
        final ResourceKey<Level> dimension;
        String arena;
        final int slots;
        int used;
        boolean done;
        // logged out during the raid (D393)
        boolean away;
        long outAt;
        Vec3 outPos;
        float yaw, pitch;
        ListTag heldInv, heldCurios;
        boolean crashed;
        boolean endedWhileAway;
        /** How the raid ended for them, for the live view (13C): "" while in, else out, died, missing or stopped. */
        String how = "";
        /** The raid gear BSP-Core handed over, whole, for {@code putBack} if bringing them in fails (X6). */
        @Nullable
        BspCore.RaidGear gear;

        Raider(UUID id, String name, ResourceKey<Level> dimension, String arena, int slots) {
            this.id = id;
            this.name = name;
            this.dimension = dimension;
            this.arena = arena;
            this.slots = slots;
        }

        public int slots() {
            return slots;
        }

        public int used() {
            return used;
        }

        public int room() {
            return Math.max(0, slots - used);
        }

        public boolean done() {
            return done;
        }

        public boolean away() {
            return away;
        }

        public String arena() {
            return arena;
        }

        public UUID id() {
            return id;
        }

        public String name() {
            return name;
        }

        /** "" while in the raid, else out (got out alive), died, missing (the timer, or away too long), crashed or stopped (STOP, a server stop). */
        public String how() {
            return how;
        }
    }

    private record Pending(ResourceKey<Level> dimension, String id, int seconds, long due) {
    }

    private static final Map<UUID, Raider> RAIDERS = new LinkedHashMap<>();
    private static final Map<String, LinkedHashMap<UUID, String>> SIGNUPS = new LinkedHashMap<>();
    private static final Map<String, Pending> PENDING = new LinkedHashMap<>();
    private static final Map<String, Long> NEXT_AUTO = new HashMap<>();
    private static final Map<String, Long> REGROW_DUE = new LinkedHashMap<>();
    private static final Set<UUID> RESTORE_ON_RESPAWN = new LinkedHashSet<>();

    private Raids() {
    }

    // ------------------------------------------------------------------ the mode and its settings

    public static boolean isExtraction(@Nullable Region r) {
        return r != null && r.type() == RegionType.ARENA && EXTRACTION.equals(r.typeData().getString(MODE));
    }

    /** The stacks a raider gets out without a pack: BSP-Core's {@code raidKits.baseSlots}, the number its shop shows (D464). */
    public static int baseSlots() {
        return BspCore.raidBaseSlots();
    }

    /** A pack's allowance: its slots, never below the base nor above {@link #MAX_SLOTS}; the base without a pack. */
    public static int allowance(int packSlots) {
        int base = baseSlots();
        return packSlots > 0 ? Math.max(base, Math.min(MAX_SLOTS, packSlots)) : base;
    }

    public static int min(Region r) {
        int v = r.typeData().getInt(MIN);
        return v > 0 ? v : DEFAULT_MIN;
    }

    public static int max(Region r) {
        int v = r.typeData().getInt(MAX);
        return v > 0 ? v : DEFAULT_MAX;
    }

    public static boolean auto(Region r) {
        return r.typeData().getBoolean(AUTO);
    }

    public static int every(Region r) {
        int v = r.typeData().getInt(EVERY);
        return v > 0 ? v : DEFAULT_EVERY;
    }

    public static boolean regrow(Region r) {
        return !r.typeData().contains(REGROW) || r.typeData().getBoolean(REGROW);
    }

    public static int spread(Region r) {
        return r.typeData().contains(SPREAD) ? r.typeData().getInt(SPREAD) : DEFAULT_SPREAD;
    }

    private static RegionEdits.Result ok(String m) {
        return new RegionEdits.Result(true, m);
    }

    private static RegionEdits.Result fail(String m) {
        return new RegionEdits.Result(false, m);
    }

    static boolean pending(Region r) {
        return PENDING.containsKey(Arenas.key(r.dimension(), r.id()));
    }

    /** MODE on BATTLE (D381): PVP BATTLE or EXTRACTION. Not while a battle runs or a raid is starting. */
    public static RegionEdits.Result setMode(ServerLevel level, RegionStore store, Region r, boolean extraction) {
        if (r.type() != RegionType.ARENA) {
            return fail(r.id() + " is not an arena.");
        }
        if (Arenas.running(r) || pending(r)) {
            return fail("Not while a battle or raid is on in " + r.name() + ".");
        }
        if (isExtraction(r) == extraction) {
            return ok(r.name() + " is already " + (extraction ? "an extraction arena." : "a PvP battle arena."));
        }
        String key = Arenas.key(r.dimension(), r.id());
        if (extraction) {
            r.typeData().putString(MODE, EXTRACTION);
            ArenaInsurance.refundAll(level.getServer(), store, r, "Arena insurance refund: " + r.name() + " became an extraction arena"); // D397
        } else {
            r.typeData().remove(MODE);
            SIGNUPS.remove(key);
            NEXT_AUTO.remove(key);
        }
        store.touch(r);
        return ok(extraction ? r.name() + " is now an extraction arena. Players sign up for raids; insurance isn't used here."
                : r.name() + " is a PvP battle arena again. Sign-ups were cleared.");
    }

    /** {@code /rg arena raid <id> set <setting> <value>}: min, max, auto, every, regrow, spread (D382, D395). */
    public static RegionEdits.Result set(RegionStore store, Region r, String setting, String value) {
        if (!isExtraction(r)) {
            return fail(r.name() + " isn't an extraction arena. Switch it first: /rg arena mode " + r.id() + " extraction.");
        }
        String v = value.trim().toLowerCase(Locale.ROOT);
        switch (setting.toLowerCase(Locale.ROOT)) {
            case "min", "max" -> {
                int n;
                try {
                    n = Integer.parseInt(v);
                } catch (NumberFormatException e) {
                    return fail("Players: a number from 1 to " + MAX_PLAYERS + ".");
                }
                boolean isMin = setting.equalsIgnoreCase("min");
                if (n < 1 || n > MAX_PLAYERS) {
                    return fail("Players: a number from 1 to " + MAX_PLAYERS + ".");
                }
                if (isMin ? n > max(r) : n < min(r)) {
                    return fail(isMin ? "The minimum can't be above the maximum (" + max(r) + ")." : "The maximum can't be below the minimum (" + min(r) + ").");
                }
                r.typeData().putInt(isMin ? MIN : MAX, n);
                store.touch(r);
                return ok("Raids in " + r.name() + " take " + min(r) + " to " + max(r) + " players.");
            }
            case "auto", "regrow" -> {
                Boolean on = v.equals("on") || v.equals("true") ? Boolean.TRUE : v.equals("off") || v.equals("false") ? Boolean.FALSE : null;
                if (on == null) {
                    return fail("On or off.");
                }
                boolean auto = setting.equalsIgnoreCase("auto");
                r.typeData().putBoolean(auto ? AUTO : REGROW, on);
                if (auto) {
                    NEXT_AUTO.remove(Arenas.key(r.dimension(), r.id())); // counted afresh from now
                }
                store.touch(r);
                return ok(auto ? "Auto start in " + r.name() + ": " + (on ? "on, every " + Arenas.clock(every(r)) + " when " + min(r) + " have signed up." : "off.")
                        : "Regrowth after each raid in " + r.name() + ": " + (on ? "on." : "off."));
            }
            case "every" -> {
                Integer s = Arenas.parseLength(v);
                if (s == null || s < 60) {
                    return fail("Auto start every: at least 1 minute, as 30m, 1h or 45:00.");
                }
                r.typeData().putInt(EVERY, s);
                NEXT_AUTO.remove(Arenas.key(r.dimension(), r.id()));
                store.touch(r);
                return ok("Auto start in " + r.name() + " every " + Arenas.clock(s) + ".");
            }
            case "spread" -> {
                int n;
                try {
                    n = Integer.parseInt(v);
                } catch (NumberFormatException e) {
                    return fail("Spawn spread: a number of blocks from 0 to 64.");
                }
                if (n < 0 || n > 64) {
                    return fail("Spawn spread: a number of blocks from 0 to 64.");
                }
                r.typeData().putInt(SPREAD, n);
                store.touch(r);
                return ok("Raiders in " + r.name() + " start at least " + n + " blocks apart where the ground allows.");
            }
            case "open-after" -> {
                Integer s = v.matches("[0:]+[hms]?") ? Integer.valueOf(0) : Arenas.parseLength(v); // audit X7: 0:00, 0s and 0m are 0 too
                if (s == null) {
                    return fail("Open after: 0, 90s, 2m or 2:00.");
                }
                r.typeData().putInt(Extraction.OPEN_AFTER, s);
                store.touch(r);
                return ok("Extraction in " + r.name() + " opens " + (s == 0 ? "at the start." : Arenas.clock(s) + " into each raid."));
            }
            case "open-mode" -> {
                if (!v.equals("all") && !v.equals("random")) {
                    return fail("Open mode: all (all at once) or random (one by one after that).");
                }
                r.typeData().putString(Extraction.OPEN_MODE, v);
                store.touch(r);
                return ok(v.equals("all") ? "All extraction points in " + r.name() + " open at once." : "Extraction points in " + r.name()
                        + " open one by one at random after the first, all before the last minute.");
            }
            default -> {
                return fail("Settings: min, max, auto, every, regrow, spread, open-after, open-mode.");
            }
        }
    }

    // ------------------------------------------------------------------ signing up (D382, D386)

    public static final String LEAVE_WARNING = "Don't leave this server before or during the raid. Before it, you're taken off the sign-up. During it, come back within 10 minutes or you lose what you carry, kit included.";

    @Nullable
    private static Raider active(UUID id) {
        Raider rd = RAIDERS.get(id);
        return rd != null && !rd.done ? rd : null;
    }

    /** The arena key a player is signed up for, or null. */
    @Nullable
    public static String signedUpFor(UUID id) {
        for (Map.Entry<String, LinkedHashMap<UUID, String>> e : SIGNUPS.entrySet()) {
            if (e.getValue().containsKey(id)) {
                return e.getKey();
            }
        }
        return null;
    }

    public static RegionEdits.Result signUp(ServerPlayer p, Region r) {
        if (!isExtraction(r)) {
            return fail(r.name() + " isn't an extraction arena.");
        }
        if (Arenas.running(r)) {
            return fail("A raid is on in " + r.name() + ". Sign up for the next one when it ends.");
        }
        if (pending(r)) {
            return fail("The raid in " + r.name() + " is starting. Sign up for the next one.");
        }
        if (active(p.getUUID()) != null) {
            return fail("You're in a raid now.");
        }
        String key = Arenas.key(r.dimension(), r.id());
        String other = signedUpFor(p.getUUID());
        if (key.equals(other)) {
            return ok("You're already signed up for the next raid in " + r.name() + ".");
        }
        if (other != null) {
            return fail("You're signed up for another arena (" + other.substring(other.indexOf('|') + 1) + "). Cancel that first.");
        }
        LinkedHashMap<UUID, String> list = SIGNUPS.computeIfAbsent(key, k -> new LinkedHashMap<>());
        if (list.size() >= max(r)) {
            return fail(r.name() + " is full: " + list.size() + " of " + max(r) + " signed up.");
        }
        list.put(p.getUUID(), p.getGameProfile().getName());
        ArenaEvents.post(new com.mrgregles.bsp_region_guard.api.event.ArenaEvent.SignUp(p.serverLevel().getServer().getLevel(r.dimension()), r.id(), r.name(), p.getUUID(), p.getGameProfile().getName(),
                com.mrgregles.bsp_region_guard.api.event.ArenaEvent.SignUp.Change.SIGNED_UP, list.size())); // X5
        return ok("Signed up for the next raid in " + r.name() + " (" + list.size() + " of " + max(r) + "). " + LEAVE_WARNING);
    }

    /** Takes a player off whatever sign-up list they are on. */
    public static RegionEdits.Result cancel(UUID id) {
        String key = signedUpFor(id);
        if (key == null) {
            return fail("Not signed up for a raid.");
        }
        String name = SIGNUPS.get(key).remove(id);
        signUpChanged(key, id, name, com.mrgregles.bsp_region_guard.api.event.ArenaEvent.SignUp.Change.CANCELLED);
        return ok("Taken off the raid in " + key.substring(key.indexOf('|') + 1) + ".");
    }

    /** The api's sign-up event for a change of the list at {@code key} (X5). */
    private static void signUpChanged(String key, UUID id, String name, com.mrgregles.bsp_region_guard.api.event.ArenaEvent.SignUp.Change change) {
        MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        Region r = server == null ? null : regionOf(server, key);
        if (r != null) {
            ArenaEvents.post(new com.mrgregles.bsp_region_guard.api.event.ArenaEvent.SignUp(server.getLevel(r.dimension()), r.id(), r.name(), id, name == null ? "" : name, change, signups(r).size()));
        }
    }

    public static List<String> signups(Region r) {
        LinkedHashMap<UUID, String> list = SIGNUPS.get(Arenas.key(r.dimension(), r.id()));
        return list == null ? List.of() : List.copyOf(list.values());
    }

    public static List<UUID> signupIds(Region r) {
        LinkedHashMap<UUID, String> list = SIGNUPS.get(Arenas.key(r.dimension(), r.id()));
        return list == null ? List.of() : List.copyOf(list.keySet());
    }

    /** Signed-up players online now (a scheduled raid's minimum counts these, D472). */
    public static int onlineSignupCount(MinecraftServer server, Region r) {
        return onlineSignups(server, Arenas.key(r.dimension(), r.id()));
    }

    private static int onlineSignups(MinecraftServer server, String key) {
        int n = 0;
        LinkedHashMap<UUID, String> list = SIGNUPS.get(key);
        if (list != null) {
            for (UUID u : list.keySet()) {
                if (Arenas.online(server, u) != null) {
                    n++;
                }
            }
        }
        return n;
    }

    // ------------------------------------------------------------------ starting a raid

    /** START for an extraction arena (from {@link Arenas#start}): a 10-second warning, then {@link #begin}. */
    static RegionEdits.Result requestStart(ServerLevel level, Region r, int seconds) {
        String key = Arenas.key(r.dimension(), r.id());
        if (PENDING.containsKey(key)) {
            return fail("The raid in " + r.name() + " is already starting.");
        }
        int online = onlineSignups(level.getServer(), key);
        if (online < min(r)) {
            return fail(online + (online == 1 ? " player is" : " players are") + " signed up and online; " + r.name() + " needs at least " + min(r) + ".");
        }
        PENDING.put(key, new Pending(r.dimension(), r.id(), seconds, level.getServer().getTickCount() + WARN_TICKS));
        for (UUID u : signupIds(r)) {
            ServerPlayer p = Arenas.online(level.getServer(), u);
            if (p != null) {
                title(p, "RAID IN 10", r.name() + ": get ready. You'll be brought in.");
            }
        }
        BSPRegionGuard.LOGGER.info("Arena {}: raid starting in 10 s with {} signed up", r.id(), online);
        return ok("The raid in " + r.name() + " starts in 10 seconds with " + online + " signed up.");
    }

    /** STOP before a raid has started: the warning is cancelled. True when there was one. */
    static boolean cancelPending(Region r) {
        return PENDING.remove(Arenas.key(r.dimension(), r.id())) != null;
    }

    /**
     * Brings the signed-up players in and starts the raid (D386, D406). Public for tests, which skip the 10-second warning.
     * Signed-up players who are offline, spectating, dead, watching or fighting elsewhere are skipped (D386); with fewer
     * than the minimum left the raid doesn't start and the sign-ups stay.
     */
    public static RegionEdits.Result begin(ServerLevel level, RegionStore store, Region r, int seconds) {
        String key = Arenas.key(r.dimension(), r.id());
        PENDING.remove(key);
        MinecraftServer server = level.getServer();
        List<ServerPlayer> go = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        for (UUID u : signupIds(r)) {
            ServerPlayer p = Arenas.online(server, u);
            String why = p == null ? "offline" : p.isSpectator() ? "spectating" : p.isDeadOrDying() ? "dead"
                    : ArenaWatch.isWatching(p) ? "watching an arena" : fightingElsewhere(p) ? "in another battle" : null;
            if (why == null) {
                go.add(p);
            } else {
                skipped.add(Arenas.nameOf(server, u) + " (" + why + ")");
                if (p != null) {
                    p.sendSystemMessage(Component.literal("You couldn't be brought into the raid in " + r.name() + ": " + why + "."));
                }
            }
        }
        if (go.size() < min(r)) {
            for (ServerPlayer p : go) {
                p.sendSystemMessage(Component.literal("The raid in " + r.name() + " didn't start: too few players could come in. You're still signed up."));
            }
            return fail("Only " + go.size() + " of the signed-up players could come in; " + r.name() + " needs " + min(r) + ". The raid didn't start."
                    + (skipped.isEmpty() ? "" : " Skipped: " + String.join(", ", skipped) + "."));
        }
        Set<UUID> fighters = new LinkedHashSet<>();
        for (ServerPlayer p : go) {
            fighters.add(p.getUUID());
        }
        RegionEdits.Result started = Arenas.startBattle(level, store, r, seconds, fighters);
        if (!started.ok()) {
            return started;
        }
        SIGNUPS.remove(key);
        List<Vec3> spots = spawnSpots(level, r, go.size(), spread(r), level.getRandom());
        for (int i = 0; i < go.size(); i++) {
            ServerPlayer p = go.get(i);
            bringIn(p, level, r, spots.get(i % spots.size()), seconds);
        }
        Extraction.start(level, r, seconds); // X3: when the chests and gateways open (D388)
        for (ServerPlayer p : List.copyOf(level.players())) { // anyone else inside is not a raider (D241)
            if (!fighters.contains(p.getUUID()) && r.contains(p.blockPosition())) {
                Arenas.moveOutIfNotFighting(p);
            }
        }
        BSPRegionGuard.LOGGER.info("Arena {}: raid started for {} with {} raiders{}", r.id(), Arenas.clock(seconds), go.size(),
                skipped.isEmpty() ? "" : "; skipped " + String.join(", ", skipped));
        return ok("Raid in " + r.name() + " started: " + go.size() + " raiders, " + Arenas.clock(seconds) + "."
                + (Arenas.exit(r) == null ? " No exit spot is set: raiders leave just outside the edge." : "")
                + (skipped.isEmpty() ? "" : " Skipped: " + String.join(", ", skipped) + "."));
    }

    private static boolean fightingElsewhere(ServerPlayer p) {
        for (Arenas.Battle b : Arenas.battles()) {
            if (b.fighting(p.getUUID())) {
                return true;
            }
        }
        return active(p.getUUID()) != null;
    }

    /** Own gear into the locker, the raid kit in hand, then into the arena (D383, D406). */
    private static void bringIn(ServerPlayer p, ServerLevel level, Region r, Vec3 spot, int seconds) {
        MinecraftServer server = level.getServer();
        BspCore.RaidGear gear = BspCore.takeRaidGear(p); // nothing yet just after login counts as no gear (X6)
        int slots = allowance(gear.packSlots());
        try {
            lockOwnGear(p, r, slots);
            for (ItemStack s : gear.items()) {
                ItemStack c = s.copy();
                if (!p.getInventory().add(c) && !c.isEmpty()) {
                    p.drop(c, false);
                }
            }
        } catch (RuntimeException e) {
            // couldn't bring them in after all: BSP-Core gets the gear back to waiting, their own gear comes back
            BSPRegionGuard.LOGGER.error("Raid in {}: {} could not be brought in; their raid gear goes back to waiting", r.id(), p.getGameProfile().getName(), e);
            BspCore.putBackRaidGear(server, p.getUUID(), gear);
            if (RaidStore.locker(server, p.getUUID()) != null) { // audit X6: only when the own gear is safe in the locker
                p.getInventory().clearContent();
                restoreOwnGear(p);
            } else {
                BspCore.removeRaidKitItems(p); // the own gear never left; only kit items handed out so far go
            }
            Arenas.Battle b = Arenas.battle(r);
            if (b != null) {
                b.die(p.getUUID(), null);
            }
            return;
        }
        p.inventoryMenu.broadcastChanges();
        Raider rd = new Raider(p.getUUID(), p.getGameProfile().getName(), r.dimension(), r.id(), slots);
        rd.gear = gear;
        RAIDERS.put(p.getUUID(), rd);
        RaidStore.count(server, p.getUUID(), RaidStore.RAIDS, 1);
        RaidStore.stamp(server, p.getUUID(), System.currentTimeMillis());
        p.teleportTo(level, spot.x, spot.y, spot.z, p.getYRot(), p.getXRot());
        MovementTracker.resetTracking(p);
        title(p, "RAID", "Get your loot out before " + Arenas.clock(seconds) + " runs out");
        p.sendSystemMessage(Component.literal("Raid in " + r.name() + ": your own gear is safe in the locker. You can get " + slots
                + " stacks out. Anything still on you when you leave, die or run out of time is lost."));
    }

    /** Saves the player's own gear in the locker (on disk first), then empties their inventory and Curios slots. */
    private static void lockOwnGear(ServerPlayer p, Region r, int slots) {
        CompoundTag locker = new CompoundTag();
        locker.put("inv", p.getInventory().save(new ListTag()));
        locker.put("curios", Curios.takeAll(p));
        locker.putString("arena", r.id());
        locker.putString("dim", r.dimension().location().toString());
        locker.putInt("slots", slots);
        locker.putLong("at", System.currentTimeMillis());
        RaidStore.setLocker(p.server, p.getUUID(), locker);
        p.getInventory().clearContent();
        p.inventoryMenu.broadcastChanges();
    }

    /**
     * Puts the locker's gear back on the player, replacing whatever they carry (it has been dealt with by then), and
     * clears the locker. False when there is no locker.
     */
    public static boolean restoreOwnGear(ServerPlayer p) {
        CompoundTag locker = RaidStore.locker(p.server, p.getUUID());
        if (locker == null) {
            return false;
        }
        Curios.clear(p);
        p.getInventory().load(locker.getList("inv", Tag.TAG_COMPOUND));
        for (ItemStack left : Curios.putBack(p, locker.getList("curios", Tag.TAG_COMPOUND))) {
            if (!p.getInventory().add(left) && !left.isEmpty()) {
                p.drop(left, false);
            }
        }
        RaidStore.clearLocker(p.server, p.getUUID());
        p.inventoryMenu.broadcastChanges();
        return true;
    }

    /** Everything the player carries now: inventory, armour, offhand, Curios slots (copies). */
    public static List<ItemStack> carried(ServerPlayer p) {
        List<ItemStack> out = new ArrayList<>();
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (!inv.getItem(i).isEmpty()) {
                out.add(inv.getItem(i).copy());
            }
        }
        for (ItemStack s : Curios.equipped(p)) {
            if (!s.isEmpty()) {
                out.add(s.copy());
            }
        }
        return out;
    }

    private static List<ItemStack> found(List<ItemStack> stacks) {
        List<ItemStack> out = new ArrayList<>();
        for (ItemStack s : stacks) {
            if (!s.isEmpty() && !BspCore.isRaidKitItem(s) && !com.mrgregles.bsp_region_guard.item.RaidKeyItem.isKey(s)) { // keys vanish at the exit (D410)
                out.add(s);
            }
        }
        return out;
    }

    /** Found loot into the stash, up to the raider's room (D389, D396); returns how many stacks went in. */
    static int toStash(MinecraftServer server, Raider rd, List<ItemStack> found) {
        int n = Math.min(rd.room(), found.size());
        if (n > 0) {
            RaidStore.addToStash(server, rd.id, found.subList(0, n));
            rd.used += n;
            RaidStore.count(server, rd.id, RaidStore.EXTRACTED, n);
        }
        return n;
    }

    // ------------------------------------------------------------------ leaving

    /**
     * A raider leaves the raid alive: what they carry is dealt with by {@code how}, their own gear comes back, and they go to
     * the exit spot (just outside the edge without one). {@code r} may be null when the arena is gone.
     */
    static void leave(ServerPlayer p, Raider rd, Exit how, @Nullable Region r) {
        leave(p, rd, how, r, how == Exit.MISSING ? com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Exit.How.MISSING : how == Exit.CANCELLED ? com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Exit.How.STOPPED : com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Exit.How.GATEWAY);
    }

    /** As {@link #leave(ServerPlayer, Raider, Exit, Region)}, saying for the api's event how they went (X5). */
    static void leave(ServerPlayer p, Raider rd, Exit how, @Nullable Region r, com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Exit.How via) {
        MinecraftServer server = p.server;
        closeChestScreen(p); // audit X7: stacks in an open chest screen count as carried, never leave with the raider
        List<ItemStack> all = carried(p);
        int kept = how == Exit.MISSING ? 0 : toStash(server, rd, found(all));
        int lost = all.size() - kept;
        p.getInventory().clearContent();
        Curios.clear(p);
        BspCore.removeRaidKitItems(p); // X6: kit gear in the ender chest, the cursor or the crafting grid goes too (D385)
        restoreOwnGear(p);
        rd.done = true;
        rd.how = switch (how) {
            case MISSING -> "missing";
            case CANCELLED -> "stopped";
            case CARRIED_OUT -> "out";
        };
        RaidStore.count(server, rd.id, RaidStore.LOST, lost);
        Arenas.Battle b = r == null ? null : Arenas.battle(r);
        if (b != null) {
            b.die(rd.id, null); // out of the raid: no longer held in
        }
        if (r != null) {
            ServerLevel level = server.getLevel(r.dimension());
            FlagLocation exit = Arenas.exit(r);
            ServerLevel dest = exit == null ? null : server.getLevel(exit.dimension());
            if (dest != null) {
                p.teleportTo(dest, exit.x(), exit.y(), exit.z(), exit.yaw(), exit.pitch());
            } else if (level != null && r.contains(p.blockPosition())) {
                Vec3 out = Arenas.outside(level, r, p.position());
                p.teleportTo(level, out.x, out.y, out.z, p.getYRot(), p.getXRot());
            }
            MovementTracker.resetTracking(p);
        }
        ServerLevel at = server.getLevel(rd.dimension);
        if (at != null) {
            ArenaEvents.post(new com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Exit(at, rd.arena, r == null ? rd.arena : r.name(), rd.id, rd.name, via, kept, lost)); // X5
        }
        String where = r == null ? "the raid" : "the raid in " + r.name();
        p.sendSystemMessage(Component.literal(switch (how) {
            case MISSING -> "Missing in action: time ran out in " + where + ". Everything you carried is lost (" + lost + (lost == 1 ? " stack" : " stacks")
                    + "). Your own gear is back.";
            case CANCELLED -> where.substring(0, 1).toUpperCase(Locale.ROOT) + where.substring(1) + " was stopped. " + kept + (kept == 1 ? " stack" : " stacks")
                    + " of found loot went to your stash" + (lost > 0 ? "; " + lost + " lost (kit items, or over your " + rd.slots + "-stack allowance)" : "") + ". Your own gear is back.";
            case CARRIED_OUT -> "You got out of " + where + " with " + kept + (kept == 1 ? " stack" : " stacks") + " for your stash"
                    + (lost > 0 ? "; " + lost + " lost" : "") + ". Your own gear is back.";
        }));
        finish(server, rd);
    }

    /**
     * An open Extraction Chest screen gives its stacks back into the inventory and closes, so whatever happens next (an
     * exit, a death, a logout) deals with them as carried (audit X7).
     */
    static void closeChestScreen(ServerPlayer p) {
        if (p.containerMenu instanceof com.mrgregles.bsp_region_guard.menu.ExtractionMenu m) {
            m.giveBack(p);
            p.closeContainer();
        }
    }

    /** A raider's raid is over: the record's "got out with loot". */
    private static void finish(MinecraftServer server, Raider rd) {
        if (rd.used > 0) {
            RaidStore.count(server, rd.id, RaidStore.GOT_OUT, 1);
        }
    }

    /** A raider died in the raid (from {@link Arenas#onDeath}): everything they carried drops (D392); the own gear comes back at respawn. */
    static void onDeath(ServerPlayer p) {
        closeChestScreen(p); // audit X7: they drop with the rest
        Extraction.onDeath(p); // X3: stacks being extracted spill at the chest
        Raider rd = active(p.getUUID());
        if (rd == null) {
            return;
        }
        int lost = carried(p).size();
        RaidStore.count(p.server, rd.id, RaidStore.LOST, lost);
        rd.done = true;
        rd.how = "died";
        ServerLevel at = p.server.getLevel(rd.dimension);
        if (at != null) {
            ArenaEvents.post(new com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Exit(at, rd.arena, ArenaEvents.name(p.server, rd.dimension, rd.arena), rd.id, rd.name, com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Exit.How.DIED, 0, lost)); // X5
        }
        RESTORE_ON_RESPAWN.add(p.getUUID());
        finish(p.server, rd);
    }

    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && !event.isEndConquered()) {
            afterRespawn(p);
        }
    }

    /** Public for tests: a raider who died gets their own gear back (with keepInventory, what they carried in the raid is lost first). */
    public static boolean afterRespawn(ServerPlayer p) {
        boolean died = RESTORE_ON_RESPAWN.remove(p.getUUID());
        if (active(p.getUUID()) != null || !died && RaidStore.locker(p.server, p.getUUID()) == null) {
            return false; // not a raider's death; a locker left over (logged out on the death screen, a restart) is given back here too
        }
        p.getInventory().clearContent();
        Curios.clear(p);
        BspCore.removeRaidKitItems(p); // X6
        restoreOwnGear(p);
        RAIDERS.remove(p.getUUID());
        p.sendSystemMessage(Component.literal("You died in the raid. What you carried is lost; your own gear is back."));
        return true;
    }

    /**
     * A battle ended (from {@link Arenas#end}, or the arena went): every raider still in it leaves. {@code natural} (the
     * timer, or nobody left inside) makes them missing in action (D411); otherwise (STOP, a server stop, the arena gone)
     * their found loot goes to the stash (D394). Away raiders lose what they carried, unless marked crashed.
     */
    static void ended(ServerLevel level, ResourceKey<Level> dimension, String id, @Nullable Region r, Arenas.Battle b, boolean natural) {
        MinecraftServer server = level.getServer();
        String key = Arenas.key(dimension, id);
        Extraction.end(level, dimension, id); // X3: stacks being extracted go back to their raiders first
        boolean any = false;
        for (Raider rd : List.copyOf(RAIDERS.values())) {
            if (!rd.dimension.equals(dimension) || !rd.arena.equals(id)) {
                continue;
            }
            any = true;
            RaidStore.count(server, rd.id, RaidStore.KILLS, b.kills(rd.id));
            if (rd.done) {
                if (!RESTORE_ON_RESPAWN.contains(rd.id)) {
                    RAIDERS.remove(rd.id);
                }
                continue;
            }
            if (rd.away) {
                settleAway(server, rd);
                rd.endedWhileAway = true;
                continue;
            }
            ServerPlayer p = Arenas.online(server, rd.id);
            if (p != null) {
                leave(p, rd, natural ? Exit.MISSING : Exit.CANCELLED, r);
            }
            RAIDERS.remove(rd.id);
        }
        if (!any) {
            return;
        }
        if (r != null && r.hasCorners()) { // audit X6: drops left in the arena (found loot, kit gear) never outlast the raid
            Cuboid c = r.bounds();
            AABB box = new AABB(c.minX(), c.minY(), c.minZ(), c.maxX() + 1, c.maxY() + 1, c.maxZ() + 1);
            for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, box, e -> e.getTags().contains(RAID_ITEM_TAG))) {
                item.discard();
            }
        }
        if (r != null) {
            NEXT_AUTO.put(key, (long) server.getTickCount() + every(r) * 20L);
            if (regrow(r)) {
                REGROW_DUE.put(key, (long) server.getTickCount() + REGROW_TRY_TICKS); // D395
            }
        }
    }

    /** An away raider's held raid inventory: found loot to the stash when marked crashed (D393), the rest lost. */
    private static void settleAway(MinecraftServer server, Raider rd) {
        List<ItemStack> held = new ArrayList<>();
        if (rd.heldInv != null) {
            for (Tag t : rd.heldInv) {
                ItemStack s = ItemStack.of((CompoundTag) t);
                if (!s.isEmpty()) {
                    held.add(s);
                }
            }
        }
        if (rd.heldCurios != null) {
            for (Tag t : rd.heldCurios) {
                ItemStack s = ItemStack.of(((CompoundTag) t).getCompound("item"));
                if (!s.isEmpty()) {
                    held.add(s);
                }
            }
        }
        int kept = rd.crashed ? toStash(server, rd, found(held)) : 0;
        RaidStore.count(server, rd.id, RaidStore.LOST, held.size() - kept);
        ServerLevel at = server.getLevel(rd.dimension);
        if (at != null) {
            ArenaEvents.post(new com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Exit(at, rd.arena, ArenaEvents.name(server, rd.dimension, rd.arena), rd.id, rd.name,
                    rd.crashed ? com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Exit.How.CRASHED : com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Exit.How.MISSING, kept, held.size() - kept)); // X5
        }
        rd.heldInv = null;
        rd.heldCurios = null;
        rd.done = true;
        rd.how = rd.crashed ? "crashed" : "missing";
        finish(server, rd);
    }

    // ------------------------------------------------------------------ logging out and back in (D386, D393)

    /** HIGHEST priority: before BSP-InventorySync saves the player (it listens at LOWEST). */
    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            loggedOut(p, System.currentTimeMillis());
        }
    }

    /** Public for tests. A sign-up is dropped (D386); a raider's raid inventory is held and their own gear put back on (D393). */
    public static void loggedOut(ServerPlayer p, long nowMillis) {
        closeChestScreen(p); // audit X7: before the inventory is held, not dropped in the arena after the save
        Extraction.cancel(p.getUUID(), ""); // X3: stacks being extracted go back into what is held
        String key = signedUpFor(p.getUUID());
        if (key != null) {
            SIGNUPS.get(key).remove(p.getUUID());
            BSPRegionGuard.LOGGER.info("{} left the server and was taken off the raid sign-up in {}", p.getGameProfile().getName(), key);
            signUpChanged(key, p.getUUID(), p.getGameProfile().getName(), com.mrgregles.bsp_region_guard.api.event.ArenaEvent.SignUp.Change.LEFT_SERVER);
        }
        Raider rd = active(p.getUUID());
        if (rd != null && rd.away) {
            RETURNS.remove(p.getUUID()); // logged out again before their raid inventory came back: it stays held
            return;
        }
        if (rd == null) {
            return;
        }
        rd.away = true;
        rd.outAt = nowMillis;
        rd.outPos = p.position();
        rd.yaw = p.getYRot();
        rd.pitch = p.getXRot();
        rd.heldInv = p.getInventory().save(new ListTag());
        rd.heldCurios = Curios.takeAll(p);
        p.getInventory().clearContent();
        restoreOwnGear(p);
        BSPRegionGuard.LOGGER.info("Raid in {}: {} logged out; their raid inventory is held, their own gear put back on", rd.arena, rd.name);
    }

    public static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && !PendingCoins.waitsForRestore()) { // with InventorySync: after its restore
            afterLogin(p, System.currentTimeMillis());
        }
    }

    /**
     * Public for tests; with BSP-InventorySync, called once its restore has run. A raider back within the login time while
     * their raid runs goes back in with their raid inventory (D393); late, they lose it (crashed: found loot to the stash).
     * A locker left from a server crash gives the own gear back.
     */
    public static void afterLogin(ServerPlayer p, long nowMillis) {
        MinecraftServer server = p.server;
        Raider rd = RAIDERS.get(p.getUUID());
        if (rd != null && rd.away) {
            ServerLevel level = server.getLevel(rd.dimension);
            Region r = level == null ? null : RegionStore.get(level).get(rd.arena);
            boolean running = r != null && Arenas.running(r) && !rd.done;
            if (running && nowMillis - rd.outAt <= RETURN_SECONDS * 1000L) {
                // D466: back within 10 minutes, with everything they carried, kit included. A moment later, so BSP-Core's
                // own login removal of kit gear (at its settle) has run before the raid inventory is back on them.
                RETURNS.put(p.getUUID(), (long) server.getTickCount() + RETURN_DELAY_TICKS);
                return;
            }
            boolean ended = rd.endedWhileAway || !running;
            if (!rd.done) {
                settleAway(server, rd);
            }
            Arenas.Battle b = r == null ? null : Arenas.battle(r);
            if (b != null) {
                b.die(rd.id, null);
            }
            RAIDERS.remove(rd.id);
            p.sendSystemMessage(Component.literal((ended ? "The raid" + (r == null ? "" : " in " + r.name()) + " ended while you were away."
                    : "You didn't come back to the raid in " + r.name() + " within " + Arenas.clock(RETURN_SECONDS) + ".")
                    + (rd.crashed ? " You were marked crashed: your found loot went to your stash, up to your allowance." : " What you carried in the raid is lost.")));
            Arenas.moveOutIfNotFighting(p);
            return;
        }
        if (active(p.getUUID()) == null && !p.isDeadOrDying() && RaidStore.locker(server, p.getUUID()) != null) { // dead: the respawn gives it back
            // the server stopped without a clean stop while they raided: their own gear replaces what came back (never both)
            BSPRegionGuard.LOGGER.warn("{} logged in with a raid locker left from a server crash; their own gear replaces their inventory", p.getGameProfile().getName());
            p.getInventory().clearContent();
            restoreOwnGear(p);
            p.sendSystemMessage(Component.literal("The server stopped during your raid. Your own gear is back; what you carried in the raid is lost."));
        }
    }

    /** Raiders back in time whose raid inventory comes back at the given tick (D466). */
    private static final Map<UUID, Long> RETURNS = new LinkedHashMap<>();

    /** Puts a returning raider back into their raid with what they carried (D393, D466). */
    private static void returnToRaid(MinecraftServer server, ServerPlayer p, Raider rd) {
        ServerLevel level = server.getLevel(rd.dimension);
        Region r = level == null ? null : RegionStore.get(level).get(rd.arena);
        if (r == null || !Arenas.running(r) || rd.done || !rd.away) {
            afterLogin(p, rd.outAt + (RETURN_SECONDS + 1) * 1000L); // the raid ended meanwhile: settle as late
            return;
        }
        lockOwnGear(p, r, rd.slots);
        p.getInventory().load(rd.heldInv == null ? new ListTag() : rd.heldInv);
        for (ItemStack left : Curios.putBack(p, rd.heldCurios == null ? new ListTag() : rd.heldCurios)) {
            if (!p.getInventory().add(left) && !left.isEmpty()) {
                p.drop(left, false);
            }
        }
        rd.heldInv = null;
        rd.heldCurios = null;
        rd.away = false;
        p.teleportTo(level, rd.outPos.x, rd.outPos.y, rd.outPos.z, rd.yaw, rd.pitch);
        MovementTracker.resetTracking(p);
        p.inventoryMenu.broadcastChanges();
        p.sendSystemMessage(Component.literal("You're back in the raid in " + r.name() + " with what you carried."));
    }

    /** CRASHED for a raider who logged out (D393): their found loot will go to the stash. Null when they aren't an away raider. */
    @Nullable
    static RegionEdits.Result markCrashed(String name) {
        for (Raider rd : RAIDERS.values()) {
            if (rd.away && !rd.done && rd.name.equalsIgnoreCase(name)) {
                if (rd.crashed) {
                    return ok(rd.name + " is already marked as crashed.");
                }
                rd.crashed = true;
                BSPRegionGuard.LOGGER.info("Raid in {}: {} marked as crashed; their found loot goes to their stash if they don't come back", rd.arena, rd.name);
                return ok(rd.name + " is marked as crashed: if they don't come back in time, their found loot goes to their stash, up to their allowance.");
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ what raiders can't do

    /** Ender chests are shut to raiders: no loot leaves that way. */
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getEntity() instanceof ServerPlayer p && !RAIDERS.isEmpty() && refusesUse(p, event.getLevel().getBlockState(event.getPos()))) {
            event.setCanceled(true);
            p.displayClientMessage(Component.literal("Ender chests are shut during a raid."), true);
        }
    }

    /** Public for tests. */
    public static boolean refusesUse(ServerPlayer p, net.minecraft.world.level.block.state.BlockState state) {
        Raider rd = active(p.getUUID());
        return rd != null && !rd.away && state.getBlock() instanceof EnderChestBlock;
    }

    /** Item entities that appear inside a running raid are tagged; past the edge they vanish ({@link #sweep}). */
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getEntity() instanceof ItemEntity item && event.getLevel() instanceof ServerLevel level && !RAIDERS.isEmpty() && insideRaid(level, item.blockPosition())) {
            item.addTag(RAID_ITEM_TAG);
        }
    }

    static boolean insideRaid(ServerLevel level, BlockPos pos) {
        for (Region r : RegionStore.get(level).at(pos)) {
            if (isExtraction(r) && Arenas.running(r)) {
                return true;
            }
        }
        return false;
    }

    /** Public for tests: removes tagged items outside the shapes of the world's running raids. Returns how many. */
    public static int sweep(ServerLevel level) {
        int n = 0;
        for (Arenas.Battle b : Arenas.battles()) {
            if (!b.dimension.equals(level.dimension())) {
                continue;
            }
            Region r = RegionStore.get(level).get(b.id);
            if (!isExtraction(r) || !r.hasCorners()) {
                continue;
            }
            Cuboid c = r.bounds();
            AABB box = new AABB(c.minX(), c.minY(), c.minZ(), c.maxX() + 1, c.maxY() + 1, c.maxZ() + 1).inflate(48);
            for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, box, e -> e.getTags().contains(RAID_ITEM_TAG) && !r.contains(e.blockPosition()))) {
                item.discard();
                n++;
            }
        }
        return n;
    }

    // ------------------------------------------------------------------ spawn spots (D386)

    /**
     * {@code n} spots on the arena's ground inside its shape, {@code spread} blocks apart where possible (halved until it
     * fits). Never empty: the arena's middle on the ground at worst.
     */
    public static List<Vec3> spawnSpots(ServerLevel level, Region r, int n, int spread, RandomSource random) {
        Cuboid c = r.bounds();
        List<BlockPos> found = new ArrayList<>();
        List<BlockPos> chosen = new ArrayList<>();
        for (int i = 0; i < 400 && found.size() < Math.max(n * 6, 24); i++) {
            int x = c.minX() + random.nextInt(c.sizeX()), z = c.minZ() + random.nextInt(c.sizeZ());
            BlockPos g = ground(level, r, x, z);
            if (g != null) {
                found.add(g);
            }
        }
        for (int s = Math.max(0, spread); chosen.size() < n && !found.isEmpty(); s /= 2) {
            for (BlockPos f : found) {
                if (chosen.size() >= n) {
                    break;
                }
                boolean far = !chosen.contains(f);
                for (BlockPos o : chosen) {
                    if (Math.hypot(o.getX() - f.getX(), o.getZ() - f.getZ()) < s) {
                        far = false;
                        break;
                    }
                }
                if (far) {
                    chosen.add(f);
                }
            }
            if (s == 0) {
                break;
            }
        }
        List<Vec3> out = new ArrayList<>();
        for (BlockPos b : chosen) {
            out.add(new Vec3(b.getX() + 0.5, b.getY(), b.getZ() + 0.5));
        }
        if (out.isEmpty()) {
            int x = (c.minX() + c.maxX()) / 2, z = (c.minZ() + c.maxZ()) / 2;
            out.add(new Vec3(x + 0.5, Math.min(c.maxY(), level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z)), z + 0.5));
        }
        while (out.size() < n) {
            out.add(out.get(out.size() % Math.max(1, chosen.size())));
        }
        return out;
    }

    /** The highest standing spot in the column inside the arena: solid below, two free blocks, no liquid. */
    @Nullable
    static BlockPos ground(ServerLevel level, Region r, int x, int z) {
        Cuboid c = r.bounds();
        for (int y = c.maxY() - 1; y >= c.minY(); y--) {
            BlockPos pos = new BlockPos(x, y, z), below = pos.below();
            if (!r.contains(pos)) {
                continue;
            }
            if (level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)
                    && level.getBlockState(pos).getCollisionShape(level, pos).isEmpty() && level.getFluidState(pos).isEmpty()
                    && level.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty() && level.getFluidState(pos.above()).isEmpty()) {
                return pos;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ the tick: warnings, auto start, regrowth, items

    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            tick(event.getServer(), event.getServer().getTickCount());
        }
    }

    /** Public for tests, with a chosen tick. */
    public static void tick(MinecraftServer server, long now) {
        for (Map.Entry<UUID, Long> e : List.copyOf(RETURNS.entrySet())) {
            if (e.getValue() <= now) {
                RETURNS.remove(e.getKey());
                Raider rd = RAIDERS.get(e.getKey());
                ServerPlayer p = Arenas.online(server, e.getKey());
                if (rd != null && p != null) {
                    returnToRaid(server, p, rd);
                }
            }
        }
        Extraction.tick(server, now); // X3
        for (Pending pd : List.copyOf(PENDING.values())) {
            if (pd.due() <= now) {
                ServerLevel level = server.getLevel(pd.dimension());
                Region r = level == null ? null : RegionStore.get(level).get(pd.id());
                PENDING.remove(Arenas.key(pd.dimension(), pd.id()));
                if (r != null && isExtraction(r) && !Arenas.running(r)) {
                    RegionEdits.Result res = begin(level, RegionStore.get(level), r, pd.seconds());
                    BSPRegionGuard.LOGGER.info("Arena {}: {}", r.id(), res.message());
                }
            }
        }
        if (now % 20 != 0) {
            return;
        }
        for (ServerLevel level : server.getAllLevels()) {
            if (!RAIDERS.isEmpty()) {
                sweep(level);
            }
        }
        RaidHud.tick(server); // X4: the compass strip (14B)
        for (Map.Entry<String, Long> e : List.copyOf(REGROW_DUE.entrySet())) {
            Region r = regionOf(server, e.getKey());
            if (r == null || !isExtraction(r)) {
                REGROW_DUE.remove(e.getKey());
                continue;
            }
            if (Arenas.running(r) || ArenaTerrain.regrowing(r)) {
                continue;
            }
            ServerLevel level = server.getLevel(r.dimension());
            RegionEdits.Result res = ArenaTerrain.regen(level, RegionStore.get(level), r, null, null);
            if (res.ok() || now >= e.getValue()) {
                REGROW_DUE.remove(e.getKey());
                BSPRegionGuard.LOGGER.info("Arena {}: regrowth after the raid: {}", r.id(), res.message());
            }
        }
        autoStart(server, now);
    }

    private static void autoStart(MinecraftServer server, long now) {
        for (ServerLevel level : server.getAllLevels()) {
            for (Region r : RegionStore.get(level).all()) {
                if (!isExtraction(r) || !auto(r)) {
                    continue;
                }
                String key = Arenas.key(r.dimension(), r.id());
                long due = NEXT_AUTO.computeIfAbsent(key, k -> now + every(r) * 20L);
                if (now < due || Arenas.running(r) || PENDING.containsKey(key) || ArenaTerrain.regrowing(r) || REGROW_DUE.containsKey(key)) {
                    continue;
                }
                if (onlineSignups(server, key) < min(r)) {
                    NEXT_AUTO.put(key, now + 30 * 20L); // look again in 30 seconds
                    continue;
                }
                NEXT_AUTO.put(key, now + every(r) * 20L);
                RegionEdits.Result res = Arenas.start(level, RegionStore.get(level), r, null);
                BSPRegionGuard.LOGGER.info("Arena {}: auto start: {}", r.id(), res.message());
            }
        }
    }

    /** Seconds until the next auto start, or -1 when auto start is off (for the Raid Gate, X4). */
    public static int secondsToAutoStart(MinecraftServer server, Region r) {
        if (!isExtraction(r) || !auto(r)) {
            return -1;
        }
        Long due = NEXT_AUTO.get(Arenas.key(r.dimension(), r.id()));
        return due == null ? every(r) : (int) Math.max(0, (due - server.getTickCount()) / 20);
    }

    /** Seconds until a raid that is starting brings its raiders in (the 10-second warning), or -1. */
    public static int secondsToStart(MinecraftServer server, Region r) {
        Pending pd = PENDING.get(Arenas.key(r.dimension(), r.id()));
        return pd == null ? -1 : (int) Math.max(0, (pd.due() - server.getTickCount() + 19) / 20);
    }

    /** Whether the player is in a running raid now (not out, not away). */
    public static boolean inRaid(UUID id) {
        return active(id) != null && !active(id).away;
    }

    @Nullable
    private static Region regionOf(MinecraftServer server, String key) {
        int bar = key.indexOf('|');
        for (ServerLevel level : server.getAllLevels()) {
            if (level.dimension().location().toString().equals(key.substring(0, bar))) {
                return RegionStore.get(level).get(key.substring(bar + 1));
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ reading

    @Nullable
    public static Raider raider(UUID id) {
        return RAIDERS.get(id);
    }

    /** The raiders of an arena's running raid, in the order they came in. */
    public static List<Raider> raidersOf(Region r) {
        List<Raider> out = new ArrayList<>();
        for (Raider rd : RAIDERS.values()) {
            if (rd.dimension.equals(r.dimension()) && rd.arena.equals(r.id())) {
                out.add(rd);
            }
        }
        return out;
    }

    /** A line for {@code /rg arena info}. */
    public static String infoLine(MinecraftServer server, Region r) {
        if (!isExtraction(r)) {
            return "Mode: PvP battle";
        }
        StringBuilder sb = new StringBuilder("Mode: extraction. Players ").append(min(r)).append(" to ").append(max(r))
                .append("; auto start ").append(auto(r) ? "every " + Arenas.clock(every(r)) : "off")
                .append("; regrow after ").append(regrow(r) ? "on" : "off").append("; spawn spread ").append(spread(r))
                .append("\nExtraction opens ").append(Extraction.openAfter(r) == 0 ? "at the start" : Arenas.clock(Extraction.openAfter(r)) + " in")
                .append(Extraction.random(r) ? ", then one by one at random" : ", all at once");
        long open = Extraction.openings(r).stream().filter(Extraction.Opening::isOpen).count();
        if (Arenas.running(r)) {
            sb.append("; ").append(open).append(" of ").append(Extraction.openings(r).size()).append(" open now");
        }
        sb.append("");
        List<String> names = signups(r);
        sb.append("\nSigned up (").append(names.size()).append("): ").append(names.isEmpty() ? "nobody" : String.join(", ", names));
        if (pending(r)) {
            sb.append("\nThe raid is starting.");
        }
        for (Raider rd : raidersOf(r)) {
            sb.append("\n  ").append(rd.name).append(": ").append(rd.done ? "out" : rd.away ? (rd.crashed ? "logged out, marked crashed" : "logged out") : "in the raid")
                    .append(", ").append(rd.used).append(" of ").append(rd.slots).append(" stacks out");
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ housekeeping

    static void renamed(ResourceKey<Level> dimension, String oldId, String newId) {
        String o = Arenas.key(dimension, oldId), n = Arenas.key(dimension, newId);
        LinkedHashMap<UUID, String> s = SIGNUPS.remove(o);
        if (s != null) {
            SIGNUPS.put(n, s);
        }
        Pending pd = PENDING.remove(o);
        if (pd != null) {
            PENDING.put(n, new Pending(dimension, newId, pd.seconds(), pd.due()));
        }
        Long a = NEXT_AUTO.remove(o);
        if (a != null) {
            NEXT_AUTO.put(n, a);
        }
        Extraction.renamed(dimension, oldId, newId);
        Long g = REGROW_DUE.remove(o);
        if (g != null) {
            REGROW_DUE.put(n, g);
        }
        for (Raider rd : RAIDERS.values()) {
            if (rd.dimension.equals(dimension) && rd.arena.equals(oldId)) {
                rd.arena = newId;
            }
        }
    }

    /** A server stop: raids have ended by now (their raiders left through {@link #ended}); the rest is memory. */
    static void onServerStopping() {
        Extraction.clearAll();
        RaidHud.clear();
        SIGNUPS.clear();
        PENDING.clear();
        NEXT_AUTO.clear();
        REGROW_DUE.clear();
        RAIDERS.clear();
        RESTORE_ON_RESPAWN.clear();
        RETURNS.clear();
        RaidStore.dropCache();
    }

    /** For tests. */
    public static void clearAll() {
        onServerStopping();
    }

    private static void title(ServerPlayer p, String title, String subtitle) {
        p.connection.send(new ClientboundSetTitlesAnimationPacket(5, 40, 10));
        p.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal(subtitle)));
        p.connection.send(new ClientboundSetTitleTextPacket(Component.literal(title)));
    }
}
