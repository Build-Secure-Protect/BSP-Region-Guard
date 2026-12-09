package com.mrgregles.bsp_region_guard.claim;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.compat.BspCore;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import com.mrgregles.bsp_region_guard.region.RegionType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * BSP-Core's season reset ({@code SeasonEvent.Ended} with {@code isSeasonReset()}, owner decision SR11): every player starts
 * over, so Region Guard gives up every claim on this server. Claims are per server (each server owns its own regions and
 * writes only its own rows), so this runs on every server the reset reaches, origin or not, in every world loaded now:
 * <ul>
 * <li>every claim is given up with <b>no refund</b> ({@link Claims#abandonWithoutRefund}: an admin plot goes back on sale at
 * its original price with owners and members cleared, an outlined claim is removed). Blocks stay as built;
 * <li>for each claim, BSP-Core is asked first to give back the store credit that paid for it
 * ({@code BspStoreCredit.seasonRefundClaim}); a claim paid before BSP-Core kept the ticket kinds is logged for staff;
 * <li>plots for sale lose any owners and members they had. Other regions (protected areas, open areas, mines) keep their
 * lists, as in the player reset;
 * <li>every purchase waiting for the bank is dropped (nothing bought, nothing paid back), and so are all coins waiting
 * for a login ({@link PendingCoins}).
 * </ul>
 * The season number is remembered, so the same reset heard twice (Redis and the season sync) does nothing the second time.
 */
public final class SeasonForget {
    private SeasonForget() {
    }

    /** The owner used for a claim that somehow has none (the abandon event needs a player). */
    private static final UUID NOBODY = new UUID(0L, 0L);

    /** What one season reset did here. {@code creditUnknown}: "dimension claimId" of claims BSP-Core could not refund (-1). */
    public record Result(int claimsGivenUp, int plotsCleared, int holdsDropped, long coinsDropped, int ticketsGiven, List<String> creditUnknown) {
        public boolean nothing() {
            return claimsGivenUp == 0 && plotsCleared == 0 && holdsDropped == 0 && coinsDropped == 0;
        }
    }

    /** BSP-Core's store credit refund for one claim; {@link BspCore#seasonRefundClaim} in play, a recorder in tests. */
    @FunctionalInterface
    public interface Refunder {
        int refund(MinecraftServer server, String dimension, String claimId);
    }

    private static Refunder refunder = BspCore::seasonRefundClaim;

    /** For tests: replaces the store credit refund; returns the one it replaced. */
    public static Refunder setRefunder(Refunder r) {
        Refunder old = refunder;
        refunder = r;
        return old;
    }

    /** The {@code SeasonEvent.Ended} handler (registered by class name through {@code compat/BspCore}). */
    public static void onSeasonEnded(MinecraftServer server, int endedNumber, boolean seasonReset, boolean origin) {
        if (!seasonReset || server == null) {
            return; // a plain season end or a full reset keeps claims
        }
        if (!server.isSameThread()) {
            server.execute(() -> onSeasonEnded(server, endedNumber, true, origin));
            return;
        }
        if (handle(server, endedNumber, origin, region -> true, player -> true) != null) {
            int raiders = com.mrgregles.bsp_region_guard.arena.RaidStore.forgetAll(server); // D396: stashes go with the season
            BSPRegionGuard.LOGGER.info("Season reset: cleared the raid stashes and records of {} player(s)", raiders);
        }
    }

    /**
     * The season reset with the season number check: returns null and does nothing when the reset of season
     * {@code endedNumber} was already done here, else does {@link #reset} over what the two tests pick and logs it.
     */
    @org.jetbrains.annotations.Nullable
    public static Result handle(MinecraftServer server, int endedNumber, boolean origin, Predicate<Region> regions, Predicate<UUID> players) {
        Mark mark = Mark.get(server);
        if (endedNumber > 0 && mark.lastEnded == endedNumber) {
            BSPRegionGuard.LOGGER.info("Season reset (season {} ended) heard again: Region Guard already gave the claims up here", endedNumber);
            return null;
        }
        Result r = reset(server, regions, players);
        mark.lastEnded = endedNumber;
        mark.setDirty();
        BSPRegionGuard.LOGGER.info("Season reset (season {} ended{}): gave up {} claim(s) with no refund, cleared {} plot(s) for sale, dropped {} purchase(s) waiting for the bank "
                        + "and {} copper of waiting coins; BSP-Core gave back {} store credit ticket(s)",
                endedNumber, origin ? ", typed here" : "", r.claimsGivenUp(), r.plotsCleared(), r.holdsDropped(), r.coinsDropped(), r.ticketsGiven());
        for (String claim : r.creditUnknown()) {
            BSPRegionGuard.LOGGER.warn("Season reset: claim {} was paid partly with store credit before BSP-Core kept which tickets paid; give its buyer a ticket by hand", claim);
        }
        return r;
    }

    /**
     * Does the reset over the regions {@code regions} picks and the purchases and waiting coins of the players {@code players}
     * picks (everything in play; tests narrow it so other tests' regions are left alone).
     */
    public static Result reset(MinecraftServer server, Predicate<Region> regions, Predicate<UUID> players) {
        int holds = Claims.INSTANCE.dropHoldsForSeasonReset(players);
        int givenUp = 0, cleared = 0, tickets = 0;
        boolean noRefund = false;
        List<String> unknown = new ArrayList<>();
        for (ServerLevel level : server.getAllLevels()) {
            RegionStore store = RegionStore.get(level);
            String dimension = level.dimension().location().toString();
            for (Region r : new ArrayList<>(store.all())) {
                if (store.get(r.id()) != r || !regions.test(r)) {
                    continue; // gone meanwhile, or not ours to touch
                }
                RegionType was = r.type(); // release turns an admin plot back into a plot for sale
                try {
                    if (was == RegionType.CLAIM) {
                        UUID owner = r.owners().stream().findFirst().orElse(NOBODY);
                        // before the abandon event: BSP-Core forgets the claim's credit when it hears that
                        int back = refunder.refund(server, dimension, r.id());
                        if (back > 0) {
                            tickets += back;
                        } else if (back == -1) {
                            unknown.add(dimension + " " + r.id());
                        } else if (back == BspCore.NO_SEASON_REFUND) {
                            noRefund = true;
                        }
                        if (Claims.INSTANCE.abandonWithoutRefund(level, r.id(), owner, nameOf(server, owner))) {
                            givenUp++;
                        }
                    } else if (was == RegionType.PLOT_FOR_SALE && (!r.owners().isEmpty() || !r.members().isEmpty())) {
                        for (UUID u : new ArrayList<>(r.owners())) {
                            r.removeOwner(u);
                        }
                        for (UUID u : new ArrayList<>(r.members())) {
                            r.removeMember(u);
                        }
                        store.touch(r);
                        cleared++;
                    }
                } catch (RuntimeException e) {
                    // one claim (or a listener on its abandon event) failing must not leave the rest of the server half reset
                    BSPRegionGuard.LOGGER.error("Season reset: could not give up or clear region {} in {}; check it by hand", r.id(), dimension, e);
                    Region now = store.get(r.id());
                    if (was == RegionType.CLAIM && (now == null || now.type() != RegionType.CLAIM)) {
                        givenUp++; // released before the failure (an abandon listener threw)
                    }
                }
            }
        }
        if (noRefund && givenUp > 0) {
            BSPRegionGuard.LOGGER.warn("Season reset: this BSP-Core cannot give store credit back for claims; tickets that paid for claims were not returned");
        }
        return new Result(givenUp, cleared, holds, PendingCoins.forgetAll(server, players), tickets, List.copyOf(unknown));
    }

    private static String nameOf(MinecraftServer server, UUID player) {
        if (NOBODY.equals(player)) {
            return "[season reset]";
        }
        var cache = server.getProfileCache();
        return cache == null ? "" : cache.get(player).map(com.mojang.authlib.GameProfile::getName).orElse("");
    }

    /** The last season reset done here, by the number of the season it ended. Kept with the Overworld's data. */
    static final class Mark extends SavedData {
        private static final String NAME = BSPRegionGuard.MODID + "_season_reset";
        int lastEnded;

        static Mark get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(Mark::load, Mark::new, NAME);
        }

        private static Mark load(CompoundTag tag) {
            Mark m = new Mark();
            m.lastEnded = tag.getInt("lastEnded");
            return m;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            tag.putInt("lastEnded", lastEnded);
            return tag;
        }
    }

    /** For tests: the season number last reset here, and a way to set it back. */
    public static int lastEnded(MinecraftServer server) {
        return Mark.get(server).lastEnded;
    }

    public static void setLastEnded(MinecraftServer server, int ended) {
        Mark m = Mark.get(server);
        m.lastEnded = ended;
        m.setDirty();
    }
}
