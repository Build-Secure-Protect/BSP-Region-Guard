package com.mrgregles.bsp_region_guard.compat;

import com.mrgregles.bsp_core.BSPConfig;
import com.mrgregles.bsp_core.api.BspBank;
import com.mrgregles.bsp_core.api.BspCoins;
import com.mrgregles.bsp_core.api.BspPlayers;
import com.mrgregles.bsp_core.api.BspZones;
import com.mrgregles.bsp_core.data.TotemLedger;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The only class that touches BSP-Core.
 *
 * <p>Every call the mod makes at run time goes through BSP-Core's {@code api} package (since RG-C5, 2026-10-15). Only
 * the test helpers below still reach BSP-Core's own classes (recording a placed totem, the totem block, the admin
 * list, Anti Totem zones). A rename there breaks this file and nothing else.
 */
public final class BspCore {
    /** BSP-Core's Land Office block id (Region Guard does not compile against BSP-Core's blocks; D144, D148). */
    public static final net.minecraft.resources.ResourceLocation LAND_OFFICE_BLOCK = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("bsp_core", "land_office");
    /** BSP-Core's TEAM and KITS inventory buttons (client/TeamInventoryButton), found by class name; BSP-Core gives no api for them (D136). */
    public static final String TEAM_BUTTON_CLASS = "com.mrgregles.bsp_core.client.TeamInventoryButton$Corner";

    private BspCore() {
    }

    /** BSP-Core's admin level (config list; every operator when the list is empty). */
    public static boolean isAdmin(Player player) {
        return BspPlayers.isAdmin(player);
    }

    public static boolean isModerator(Player player) {
        return BspPlayers.isModerator(player);
    }

    // ------------------------------------------------------------------ money: the bank (owner decision D31)

    /** Who the bank's log names as the other side of claim payments. */
    private static final String BANK_PARTY = "Region Guard";

    /** The player's bank balance in Shatter Pieces (on a network: the last value this server read). */
    public static long balance(ServerPlayer player) {
        return BspBank.balance(player.server, player.getUUID());
    }

    /**
     * Takes {@code pieces} from the player's bank. {@code then} runs on the server thread with true when the money
     * was taken; at once on a single server, once the database answered on a network. Nothing to pay is a success.
     */
    public static void charge(ServerPlayer player, long pieces, String reason, Consumer<Boolean> then) {
        if (pieces <= 0) {
            then.accept(true);
            return;
        }
        List<Runnable> held = heldAnswers;
        if (held != null) {
            BspBank.charge(player.server, player.getUUID(), pieces, BANK_PARTY, reason, paid -> held.add(() -> then.accept(paid)));
            return;
        }
        BspBank.charge(player.server, player.getUUID(), pieces, BANK_PARTY, reason, then);
    }

    /** For tests: while not null, the answers to charges wait here, as they would for a database round trip on a network. */
    @Nullable
    private static List<Runnable> heldAnswers;

    /** For tests: starts or stops holding back the answers to charges (stopping does not deliver the held ones). */
    public static void holdChargeAnswers(boolean on) {
        heldAnswers = on ? new ArrayList<>() : null;
    }

    /** For tests: delivers the answers held so far. */
    public static void releaseChargeAnswers() {
        List<Runnable> held = heldAnswers;
        if (held != null) {
            List<Runnable> now = new ArrayList<>(held);
            held.clear();
            now.forEach(Runnable::run);
        }
    }

    /** Pays {@code pieces} into a player's bank (refunds); works while they are offline. */
    public static void credit(MinecraftServer server, UUID player, long pieces, String reason, Consumer<Boolean> then) {
        if (pieces <= 0) {
            then.accept(true);
            return;
        }
        BspBank.credit(server, player, pieces, BANK_PARTY, reason, then);
    }

    /** Opens BSP Core's Land Office on the map with this ground outlined (y does not matter). */
    public static void openLandOffice(ServerPlayer player, com.mrgregles.bsp_region_guard.api.Cuboid ground) {
        com.mrgregles.bsp_core.api.BspLandOffice.open(player, ground.minX(), ground.minZ(), ground.maxX(), ground.maxZ());
    }

    /** Opens BSP Core's Land Office with no ground outlined. */
    public static void openLandOffice(ServerPlayer player) {
        com.mrgregles.bsp_core.api.BspLandOffice.open(player);
    }

    /** An amount as players read it, for example {@code 12,500 pieces}. */
    public static String money(long pieces) {
        return BspBank.format(pieces);
    }

    // ------------------------------------------------------------------ money: Shatter Coins (D95 to D98, RG-C9)

    /** BSP Core's tiers never change while the game runs, so they are read once. */
    @Nullable
    private static List<String> tiers;

    /** The coin tiers by key, cheapest first (copper, gold, diamond, netherite, illyrium). */
    public static List<String> coinTiers() {
        List<String> t = tiers;
        if (t == null) {
            tiers = t = List.copyOf(BspCoins.tiers());
        }
        return t;
    }

    /** One coin of this tier, in copper-coin units (BSP Core's config); 0 for an unknown tier. */
    public static long coinValue(String tier) {
        return BspCoins.value(tier);
    }

    /** The coins the player carries, in copper-coin units. */
    public static long coinWorth(ServerPlayer player) {
        return BspCoins.worth(player);
    }

    /** Takes coins worth {@code value} copper from the inventory, smallest first, with change; false and nothing taken when short. */
    public static boolean payCoins(ServerPlayer player, long value) {
        if (value <= 0) {
            return true;
        }
        return value <= Integer.MAX_VALUE && BspCoins.pay(player, (int) value);
    }

    /** Gives coins worth {@code value} copper into the inventory, largest first (what does not fit drops at the player's feet). */
    public static boolean giveCoins(ServerPlayer player, long value) {
        for (long left = value; left > 0; left -= Integer.MAX_VALUE) {
            BspCoins.give(player, (int) Math.min(left, Integer.MAX_VALUE));
        }
        player.inventoryMenu.broadcastChanges();
        return true;
    }

    /** Replaces BSP Core's admin name list for the rest of the server run; returns the previous list. For tests. */
    public static List<? extends String> setAdminNames(List<String> names) {
        List<? extends String> previous = BSPConfig.ADMINS.get();
        BSPConfig.ADMINS.set(names);
        return previous;
    }

    // ------------------------------------------------------------------ Anti Totem zones (owner decision D32)

    /** BSP-Core's rule keys for its Anti Totem zones. */
    public static final String ZONE_TOTEM_PLACE = BspZones.TOTEM_PLACE, ZONE_TOTEM_DROP = BspZones.TOTEM_DROP,
            ZONE_TELEPORT_IN = BspZones.TELEPORT_IN, ZONE_TELEPORT_OUT = BspZones.TELEPORT_OUT, ZONE_SET_HOME = BspZones.SET_HOME;

    /** True when one of BSP-Core's Anti Totem zones covering {@code pos} blocks the rule {@code key}. */
    public static boolean zoneBlocks(ServerLevel level, BlockPos pos, String key) {
        try {
            return BspZones.isBlocked(level, pos, key);
        } catch (RuntimeException e) {
            return false; // no overworld yet (very early or very late in the server's life)
        }
    }

    /** For tests: puts an Anti Totem zone reaching {@code reach} blocks in every direction around {@code centre}. */
    public static void putZone(ServerLevel level, BlockPos centre, int reach, Set<String> blocked) {
        com.mrgregles.bsp_core.zone.ZoneLedger.get(level.getServer()).put(GlobalPos.of(level.dimension(), centre),
                new int[]{reach, reach, reach, reach, reach, reach}, blocked);
    }

    public static void removeZone(ServerLevel level, BlockPos centre) {
        com.mrgregles.bsp_core.zone.ZoneLedger.get(level.getServer()).remove(GlobalPos.of(level.dimension(), centre));
    }

    // ------------------------------------------------------------------ totems

    /** A world where Shatter Totems may be placed: the raiding (PvP) worlds. */
    public static boolean isTotemWorld(ResourceKey<Level> dimension) {
        try {
            return BspPlayers.isDimensionAllowed(dimension.location());
        } catch (RuntimeException e) {
            return false; // config not loaded yet
        }
    }

    /** How close a thief must stand to steal, in blocks. */
    public static int stealRadius() {
        try {
            return com.mrgregles.bsp_core.api.BspTotems.stealRadius();
        } catch (RuntimeException e) {
            return 5;
        }
    }

    /** A placed totem: who owns it and where it is. */
    public record PlacedTotem(UUID owner, BlockPos pos) {
    }

    /** Placed totems in this world within {@code radius} blocks (box distance) of a position, from BSP Core's ledger. */
    public static List<PlacedTotem> placedTotemsNear(ServerLevel level, BlockPos pos, int radius) {
        // BspTotems.placedNear measures a sphere; the totem rule has always used a box, so filter allPlaced here
        List<PlacedTotem> out = new ArrayList<>();
        for (com.mrgregles.bsp_core.api.BspTotems.Placed t : com.mrgregles.bsp_core.api.BspTotems.allPlaced(level.getServer())) {
            GlobalPos gp = t.where();
            if (gp.dimension().equals(level.dimension())) {
                BlockPos p = gp.pos();
                if (Math.abs(p.getX() - pos.getX()) <= radius && Math.abs(p.getY() - pos.getY()) <= radius && Math.abs(p.getZ() - pos.getZ()) <= radius) {
                    out.add(new PlacedTotem(t.owner(), p));
                }
            }
        }
        return out;
    }

    /** Whether a block state is a placed Shatter Totem. */
    public static boolean isTotemBlock(net.minecraft.world.level.block.state.BlockState state) {
        return com.mrgregles.bsp_core.api.BspTotems.isTotem(state);
    }

    /** For tests: a totem block to place (no api equivalent; test-only). */
    public static net.minecraft.world.level.block.state.BlockState totemBlockState() {
        return com.mrgregles.bsp_core.registry.ModBlocks.SHATTER_TOTEM.get().defaultBlockState();
    }

    /** Whether a steal is running at a placed totem (the chunk must be loaded). */
    public static Optional<UUID> thiefAt(ServerLevel level, BlockPos pos) {
        return com.mrgregles.bsp_core.api.BspTotems.thiefAt(level, pos).map(com.mrgregles.bsp_core.api.BspTotems.Steal::thief);
    }

    /** For tests: tells BSP Core's ledger about a placed totem (test-only internal call). */
    public static void recordPlacedTotem(ServerLevel level, UUID owner, BlockPos pos, int tier) {
        TotemLedger.get(level.getServer()).recordPlaced(owner, GlobalPos.of(level.dimension(), pos), tier);
    }

    public static void forgetPlacedTotem(ServerLevel level, BlockPos pos) {
        TotemLedger.get(level.getServer()).recordRemoved(GlobalPos.of(level.dimension(), pos));
    }

    // ------------------------------------------------------------------ player reset (BSP-Core PlayerResetEvent, PR16)

    /** BSP-Core's event, found by class name: the jar Region Guard builds against may be older than the event. */
    public static final String PLAYER_RESET_FORGOTTEN = "com.mrgregles.bsp_core.api.event.PlayerResetEvent$Forgotten";

    /** What a reset listener is told. */
    @FunctionalInterface
    public interface PlayerResetListener {
        void forgotten(MinecraftServer server, UUID player, String name, long resetMs, boolean origin);
    }

    /** Class name to the listener registered for it on the Forge bus. */
    private static final java.util.Map<String, java.util.function.Consumer<net.minecraftforge.eventbus.api.Event>> RESET_LISTENING = new java.util.HashMap<>();

    /** Whether the BSP-Core running here has the player reset event. */
    public static boolean hasPlayerResetEvent() {
        try {
            Class.forName(PLAYER_RESET_FORGOTTEN);
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    /**
     * Listens on the Forge bus for the event class {@code className} (BSP-Core's {@link #PLAYER_RESET_FORGOTTEN}),
     * reading {@code getServer}, {@code getPlayer}, {@code getName}, {@code getResetMs} and {@code isOrigin} by
     * reflection. Returns false and registers nothing when the class (or a getter) is missing: an older BSP-Core.
     * Registers once per class name, however many times a server starts in this game.
     */
    @SuppressWarnings("unchecked")
    public static boolean listenForPlayerReset(String className, PlayerResetListener listener) {
        if (RESET_LISTENING.containsKey(className)) {
            return true;
        }
        if (net.minecraftforge.fml.ModList.get() != null && !net.minecraftforge.fml.ModList.get().isLoaded("bsp_core")) {
            return false;
        }
        Class<net.minecraftforge.eventbus.api.Event> type;
        java.lang.reflect.Method server, player, name, resetMs, origin;
        try {
            Class<?> c = Class.forName(className);
            if (!net.minecraftforge.eventbus.api.Event.class.isAssignableFrom(c)) {
                return false;
            }
            type = (Class<net.minecraftforge.eventbus.api.Event>) c;
            server = c.getMethod("getServer");
            player = c.getMethod("getPlayer");
            name = c.getMethod("getName");
            resetMs = c.getMethod("getResetMs");
            origin = c.getMethod("isOrigin");
        } catch (ClassNotFoundException | NoSuchMethodException | LinkageError e) {
            com.mrgregles.bsp_region_guard.BSPRegionGuard.LOGGER.info("BSP-Core has no player reset event ({}): Region Guard will not forget reset players", className);
            return false;
        }
        java.util.function.Consumer<net.minecraftforge.eventbus.api.Event> consumer = e -> {
            try {
                listener.forgotten((MinecraftServer) server.invoke(e), (UUID) player.invoke(e), String.valueOf(name.invoke(e)),
                        ((Number) resetMs.invoke(e)).longValue(), Boolean.TRUE.equals(origin.invoke(e)));
            } catch (ReflectiveOperationException | RuntimeException ex) {
                com.mrgregles.bsp_region_guard.BSPRegionGuard.LOGGER.error("Region Guard could not forget a reset player", ex);
            }
        };
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.NORMAL, false, type, consumer);
        RESET_LISTENING.put(className, consumer);
        return true;
    }

    /** Whether a listener for the event class {@code className} is registered. */
    public static boolean isListeningForPlayerReset(String className) {
        return RESET_LISTENING.containsKey(className);
    }

    /** For tests: takes the listener for {@code className} off the Forge bus, so a test can register it again. */
    public static void stopListeningForPlayerReset(String className) {
        var consumer = RESET_LISTENING.remove(className);
        if (consumer != null) {
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.unregister(consumer);
        }
    }

    // ------------------------------------------------------------------ season reset (BSP-Core SeasonEvent.Ended, SR11)

    /** BSP-Core's season-end event, found by class name like the player reset. */
    public static final String SEASON_ENDED = "com.mrgregles.bsp_core.api.event.SeasonEvent$Ended";

    /** What a season-end listener is told. {@code seasonReset} and {@code origin} are false on a BSP-Core without them. */
    @FunctionalInterface
    public interface SeasonEndListener {
        void ended(MinecraftServer server, int endedNumber, boolean seasonReset, boolean origin);
    }

    /**
     * Listens on the Forge bus for the event class {@code className} (BSP-Core's {@link #SEASON_ENDED}), reading
     * {@code getServer} and {@code getEndedNumber} by reflection, and {@code isSeasonReset} and {@code isOrigin} when the
     * class has them (an older BSP-Core has neither: both read as false). Returns false and registers nothing when the
     * class or a required getter is missing. Registers once per class name.
     */
    @SuppressWarnings("unchecked")
    public static boolean listenForSeasonEnd(String className, SeasonEndListener listener) {
        if (RESET_LISTENING.containsKey(className)) {
            return true;
        }
        if (net.minecraftforge.fml.ModList.get() != null && !net.minecraftforge.fml.ModList.get().isLoaded("bsp_core")) {
            return false;
        }
        Class<net.minecraftforge.eventbus.api.Event> type;
        java.lang.reflect.Method server, ended, seasonReset, origin;
        try {
            Class<?> c = Class.forName(className);
            if (!net.minecraftforge.eventbus.api.Event.class.isAssignableFrom(c)) {
                return false;
            }
            type = (Class<net.minecraftforge.eventbus.api.Event>) c;
            server = c.getMethod("getServer");
            ended = c.getMethod("getEndedNumber");
            seasonReset = optionalMethod(c, "isSeasonReset");
            origin = optionalMethod(c, "isOrigin");
        } catch (ClassNotFoundException | NoSuchMethodException | LinkageError e) {
            com.mrgregles.bsp_region_guard.BSPRegionGuard.LOGGER.info("BSP-Core has no season-end event ({}): Region Guard will not take part in a season reset", className);
            return false;
        }
        if (seasonReset == null) {
            com.mrgregles.bsp_region_guard.BSPRegionGuard.LOGGER.info("This BSP-Core has no season reset: Region Guard keeps claims when a season ends");
        }
        java.util.function.Consumer<net.minecraftforge.eventbus.api.Event> consumer = e -> {
            try {
                listener.ended((MinecraftServer) server.invoke(e), ((Number) ended.invoke(e)).intValue(),
                        seasonReset != null && Boolean.TRUE.equals(seasonReset.invoke(e)), origin != null && Boolean.TRUE.equals(origin.invoke(e)));
            } catch (ReflectiveOperationException | RuntimeException ex) {
                com.mrgregles.bsp_region_guard.BSPRegionGuard.LOGGER.error("Region Guard could not handle the end of a season", ex);
            }
        };
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.NORMAL, false, type, consumer);
        RESET_LISTENING.put(className, consumer);
        return true;
    }

    @Nullable
    private static java.lang.reflect.Method optionalMethod(Class<?> c, String name) {
        try {
            return c.getMethod(name);
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    /** What {@link #seasonRefundClaim} answers when this BSP-Core has no {@code BspStoreCredit.seasonRefundClaim}. */
    public static final int NO_SEASON_REFUND = -2;

    private static final String STORE_CREDIT = "com.mrgregles.bsp_core.api.BspStoreCredit";
    /** The looked-up method; {@code Optional.empty()} once it is known to be missing. */
    private static Optional<java.lang.reflect.Method> seasonRefund;

    /**
     * SR11: a season reset gave this claim up; BSP-Core gives whoever paid for it with store credit a fresh ticket of each
     * kind that paid. Must be called <b>before</b> the claim's {@code ClaimAbandonedEvent}, which makes BSP-Core forget the
     * claim's credit. Returns the tickets given, 0 when credit paid nothing, -1 when the claim was paid before BSP-Core kept
     * the ticket kinds or when BSP-Core's refund failed (staff give the ticket by hand), or {@link #NO_SEASON_REFUND} on an older BSP-Core. Called by reflection: the BSP-Core jar Region
     * Guard builds against may not have it.
     */
    public static int seasonRefundClaim(MinecraftServer server, String dimension, String claimId) {
        if (seasonRefund == null) {
            try {
                seasonRefund = Optional.of(Class.forName(STORE_CREDIT).getMethod("seasonRefundClaim", MinecraftServer.class, String.class, String.class));
            } catch (ClassNotFoundException | NoSuchMethodException | LinkageError e) {
                seasonRefund = Optional.empty();
                com.mrgregles.bsp_region_guard.BSPRegionGuard.LOGGER.info("This BSP-Core has no BspStoreCredit.seasonRefundClaim: a season reset gives no store credit back");
            }
        }
        if (seasonRefund.isEmpty()) {
            return NO_SEASON_REFUND;
        }
        try {
            return ((Number) seasonRefund.get().invoke(null, server, dimension, claimId)).intValue();
        } catch (ReflectiveOperationException | RuntimeException e) {
            com.mrgregles.bsp_region_guard.BSPRegionGuard.LOGGER.error("BSP-Core's store credit refund for claim {} ({}) failed", claimId, dimension, e);
            return -1; // staff check it by hand, like a claim BSP-Core cannot refund
        }
    }

    /** Whether this BSP-Core has {@code BspStoreCredit.seasonRefundClaim}. */
    public static boolean hasSeasonRefund() {
        try {
            Class.forName(STORE_CREDIT).getMethod("seasonRefundClaim", MinecraftServer.class, String.class, String.class);
            return true;
        } catch (ClassNotFoundException | NoSuchMethodException | LinkageError e) {
            return false;
        }
    }

    /** GameTests only: answers {@link #isNoTotemServer()} in place of BSP-Core's config. */
    @Nullable
    public static Boolean noTotemServerForTests;

    /**
     * Whether BSP-Core forbids Shatter Totem placement anywhere on this server ({@code restrictions.noTotemServers}, its
     * request CR-5). False when it can't be read.
     */
    public static boolean isNoTotemServer() {
        Boolean t = noTotemServerForTests;
        if (t != null) {
            return t;
        }
        try {
            return BspZones.isNoTotemServer();
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ raid kits (extraction mode, RG-C18, BSP-Core 1.30.0)

    /**
     * A player's raid gear from BSP-Core's {@code BspRaidKits} (RG-C18, X6): the kit (id, name, items) and the extraction
     * pack (id, name, slots; 0 for none, D408). {@code taken} is BSP-Core's own {@code Taken} when this gear was used up by
     * {@link #takeRaidGear}, kept whole for {@link #putBackRaidGear}; null otherwise.
     */
    public record RaidGear(String kitId, String kitName, List<net.minecraft.world.item.ItemStack> items, String packId, String packName, int packSlots,
                           @Nullable Object taken) {
        /** Gear without names or BSP-Core's receipt (tests). */
        public RaidGear(String kitId, List<net.minecraft.world.item.ItemStack> items, String packId, int packSlots) {
            this(kitId, kitId, items, packId, packId, packSlots, null);
        }

        public boolean isEmpty() {
            return kitId.isEmpty() && packId.isEmpty() && items.isEmpty() && packSlots <= 0;
        }
    }

    public static final RaidGear NO_GEAR = new RaidGear("", List.of(), "", 0);

    /** BSP-Core's KIT mark: the key in a stack's tag ({@code BspRaidKit: {kit: "<id>"}}). */
    public static final String RAID_KIT_MARK = com.mrgregles.bsp_core.api.BspRaidKits.MARK_TAG;

    /** GameTests only: the gear a player has, and what counts as a kit item, in place of BSP-Core's. */
    @Nullable
    public static java.util.function.Function<ServerPlayer, RaidGear> raidGearForTests;
    @Nullable
    public static java.util.function.Predicate<net.minecraft.world.item.ItemStack> raidKitMarkForTests;

    /**
     * Uses up the player's waiting raid kit and pack together (D406, D415): the kit's items come already marked.
     * {@link #NO_GEAR} when nothing waits, including just after login while BSP-Core still reads their gear.
     */
    public static RaidGear takeRaidGear(ServerPlayer player) {
        var f = raidGearForTests;
        if (f != null) {
            return f.apply(player);
        }
        try {
            var t = com.mrgregles.bsp_core.api.BspRaidKits.take(player);
            if (t == null || t.isEmpty()) {
                return NO_GEAR;
            }
            return new RaidGear(t.kitId(), t.kitName(), List.copyOf(t.markedItems()), t.packId(), t.packName(), t.packSlots(), t);
        } catch (RuntimeException e) {
            com.mrgregles.bsp_region_guard.BSPRegionGuard.LOGGER.warn("Raid kits: BSP-Core could not hand {} their raid gear: {}", player.getGameProfile().getName(), e.toString());
            return NO_GEAR;
        }
    }

    /**
     * The player's waiting raid kit and pack, without using them up: the Raid Gate's cards (18A, D417). Cheap (BSP-Core
     * answers from memory); {@link #NO_GEAR} when nothing waits or their gear is still being read after login.
     */
    public static RaidGear waitingRaidGear(ServerPlayer player) {
        var f = raidGearForTests;
        if (f != null) {
            return f.apply(player);
        }
        try {
            var w = com.mrgregles.bsp_core.api.BspRaidKits.waiting(player);
            if (w == null || w.isEmpty()) {
                return NO_GEAR;
            }
            var l = w.get();
            return new RaidGear(l.hasKit() ? l.kitId() : "", l.hasKit() ? l.kitName() : "", l.hasKit() ? List.copyOf(l.kitItems()) : List.of(),
                    l.hasPack() ? l.packId() : "", l.hasPack() ? l.packName() : "", l.hasPack() ? l.packSlots() : 0, null);
        } catch (RuntimeException e) {
            return NO_GEAR;
        }
    }

    /** Returns gear taken by {@link #takeRaidGear} to waiting, unchanged, for a raider who couldn't be brought in after all. */
    public static void putBackRaidGear(MinecraftServer server, UUID player, RaidGear gear) {
        if (gear.taken() instanceof com.mrgregles.bsp_core.api.BspRaidKits.Taken t) {
            try {
                com.mrgregles.bsp_core.api.BspRaidKits.putBack(server, player, t);
            } catch (RuntimeException e) {
                com.mrgregles.bsp_region_guard.BSPRegionGuard.LOGGER.warn("Raid kits: BSP-Core could not take back the raid gear of {}: {}", player, e.toString());
            }
        }
    }

    /** Whether a stack carries BSP-Core's KIT mark (D385), a container holding one included. Safe on the client. */
    public static boolean isRaidKitItem(net.minecraft.world.item.ItemStack stack) {
        var f = raidKitMarkForTests;
        if (f != null) {
            return f.test(stack);
        }
        try {
            return com.mrgregles.bsp_core.api.BspRaidKits.isKitItem(stack);
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    /**
     * Removes every KIT-marked stack the player carries (inventory, armour, offhand, cursor, crafting grid, ender chest,
     * Curios), with no refund (D385). Called at every exit from a raid; BSP-Core also does it at logout and login. Returns
     * how many stacks went.
     */
    public static int removeRaidKitItems(ServerPlayer player) {
        if (raidKitMarkForTests != null) {
            return 0; // tests mark items by their own tag, which BSP-Core doesn't know
        }
        try {
            return com.mrgregles.bsp_core.api.BspRaidKits.removeKitItems(player);
        } catch (RuntimeException e) {
            com.mrgregles.bsp_region_guard.BSPRegionGuard.LOGGER.warn("Raid kits: BSP-Core could not remove the kit gear of {}: {}", player.getGameProfile().getName(), e.toString());
            return 0;
        }
    }

    /** The stacks a raider gets out without a pack: BSP-Core's {@code raidKits.baseSlots} (D464), 13 if it can't be read. */
    public static int raidBaseSlots() {
        try {
            int n = com.mrgregles.bsp_core.api.BspRaidKits.baseSlots();
            return n > 0 ? n : 13;
        } catch (RuntimeException | LinkageError e) {
            return 13;
        }
    }
}
