package com.mrgregles.bsp_region_guard.claim;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.compat.BspCore;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.entity.player.PlayerEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Coin refunds for players who were offline (D98; arena insurance too, E4): kept with the Overworld's data, in copper-coin units, and given
 * into the inventory at the player's next login on this server.
 */
public final class PendingCoins extends SavedData {
    private static final String NAME = BSPRegionGuard.MODID + "_pending_coins";
    private final Map<UUID, Long> owed = new HashMap<>();

    public static PendingCoins get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(PendingCoins::load, PendingCoins::new, NAME);
    }

    /** Pays coins worth {@code copper} to the player now if they are online, else at their next login. */
    public static void refund(MinecraftServer server, UUID player, long copper) {
        if (copper <= 0) {
            return;
        }
        ServerPlayer online = server.getPlayerList().getPlayer(player);
        if (online != null && !online.isDeadOrDying() && !waitingForRestore(online) && BspCore.giveCoins(online, copper)) {
            return; // audit: a dead player's inventory is lost at the respawn, so they get it at their next login instead
        }
        PendingCoins data = get(server);
        data.owed.merge(player, copper, Claims::saturatedAdd);
        data.setDirty();
    }

    /** What is waiting for this player, in copper-coin units. */
    public static long owed(MinecraftServer server, UUID player) {
        return get(server).owed.getOrDefault(player, 0L);
    }

    /** Drops what was waiting for this player (player reset, PR16); returns what it was, in copper-coin units. */
    public static long forget(MinecraftServer server, UUID player) {
        PendingCoins data = get(server);
        Long copper = data.owed.remove(player);
        if (copper == null) {
            return 0;
        }
        data.setDirty();
        return copper;
    }

    /** Drops what was waiting for every player {@code who} picks (season reset, SR11); returns the total, in copper-coin units. */
    public static long forgetAll(MinecraftServer server, java.util.function.Predicate<UUID> who) {
        PendingCoins data = get(server);
        long total = 0;
        boolean changed = false;
        for (var it = data.owed.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            if (who.test(e.getKey())) {
                total = Claims.saturatedAdd(total, e.getValue());
                it.remove();
                changed = true;
            }
        }
        if (changed) {
            data.setDirty();
        }
        return total;
    }

    /** Players logged in whose BSP-InventorySync restore hasn't run yet: what goes into their inventory waits for it (audit). */
    private static final java.util.Set<UUID> RESTORING = new java.util.HashSet<>();
    public static final String RESTORE_EVENT = "com.mrgregles.bsp_inventorysync.api.event.InventoryRestoredEvent";

    static boolean waitingForRestore(ServerPlayer p) {
        return RESTORING.contains(p.getUUID());
    }

    /**
     * With BSP-InventorySync installed, coins owed (and arena insurance copies) are given when its restore has run, as
     * BSP-Core's LoginSettle does: given at login they would be wiped by the restore. Registered by class name.
     */
    @SuppressWarnings("unchecked")
    public static void registerRestoreListener() {
        if (net.minecraftforge.fml.ModList.get() == null || !net.minecraftforge.fml.ModList.get().isLoaded("bsp_inventorysync")) {
            return;
        }
        try {
            Class<? extends net.minecraftforge.eventbus.api.Event> type = (Class<? extends net.minecraftforge.eventbus.api.Event>) Class.forName(RESTORE_EVENT);
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.NORMAL, false, type, e -> {
                if (e instanceof PlayerEvent pe && pe.getEntity() instanceof ServerPlayer p && RESTORING.remove(p.getUUID())) {
                    settle(p);
                    com.mrgregles.bsp_region_guard.arena.ArenaInsurance.deliver(p);
                    com.mrgregles.bsp_region_guard.arena.Raids.afterLogin(p, System.currentTimeMillis()); // D393: a raider's return, after the restore
                }
            });
            restoreListener = true;
        } catch (ClassNotFoundException | ClassCastException e) {
            BSPRegionGuard.LOGGER.warn("BSP-InventorySync is installed but its InventoryRestoredEvent was not found; coins owed are given at login");
        }
    }

    private static boolean restoreListener;

    /** Whether things given at login wait for BSP-InventorySync's restore. */
    public static boolean waitsForRestore() {
        return restoreListener;
    }

    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        RESTORING.remove(event.getEntity().getUUID());
    }

    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (restoreListener) {
            RESTORING.add(player.getUUID()); // given when the restore has run
            return;
        }
        settle(player);
    }

    private static void settle(ServerPlayer player) {
        PendingCoins data = get(player.server);
        Long copper = data.owed.get(player.getUUID());
        if (copper != null && BspCore.giveCoins(player, copper)) {
            data.owed.remove(player.getUUID());
            data.setDirty();
            player.sendSystemMessage(Component.literal("Region Guard paid you " + Prices.worthText(copper) + " back (a plot you gave up or lost, or arena insurance)."));
        }
    }

    private static PendingCoins load(CompoundTag tag) {
        PendingCoins data = new PendingCoins();
        CompoundTag owed = tag.getCompound("owed");
        for (String key : owed.getAllKeys()) {
            try {
                data.owed.put(UUID.fromString(key), owed.getLong(key));
            } catch (IllegalArgumentException ignored) {
                // a broken entry; skipped
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        CompoundTag owed = new CompoundTag();
        this.owed.forEach((uuid, copper) -> owed.putLong(uuid.toString(), copper));
        tag.put("owed", owed);
        return tag;
    }
}
