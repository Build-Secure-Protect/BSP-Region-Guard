package com.mrgregles.bsp_region_guard.claim;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import com.mrgregles.bsp_region_guard.region.RegionType;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.UUID;

/**
 * BSP-Core reset a player to brand new ({@code PlayerResetEvent.Forgotten}, owner decision PR16): Region Guard forgets
 * them on this server. Claims are per server (each server owns its own regions), so this runs on every server the reset
 * reaches, origin or not, in every world loaded now:
 * <ul>
 * <li>every claim they alone own is given up with <b>no refund</b> ({@link Claims#abandonWithoutRefund}: an admin plot goes
 * back on sale, an outlined claim is removed), except one bought after the reset;
 * <li>they are taken off claims and plots for sale they share with others or are a member of; on a co-owned claim they
 * bought, the price paid is cleared so a later give-up pays nobody their money back. Other regions (admin areas, open areas,
 * mines) are left alone;
 * <li>a purchase of theirs still waiting for the bank is dropped (nothing bought, nothing paid back);
 * <li>coins waiting for their next login ({@link PendingCoins}) are dropped.
 * </ul>
 * A repeat finds nothing to do.
 */
public final class PlayerForget {
    private PlayerForget() {
    }

    /** What one reset did here. */
    public record Result(int claimsGivenUp, int regionsLeft, long coinsDropped) {
        public boolean nothing() {
            return claimsGivenUp == 0 && regionsLeft == 0 && coinsDropped == 0;
        }
    }

    /** The {@code PlayerResetEvent.Forgotten} handler (registered by class name through {@code compat/BspCore}). */
    public static void onForgotten(MinecraftServer server, UUID player, String name, long resetMs, boolean origin) {
        Result r = forget(server, player, name, resetMs);
        if (!r.nothing()) {
            BSPRegionGuard.LOGGER.info("Player reset of {} ({}): gave up {} claim(s) with no refund, left {} region(s), dropped {} copper of waiting coins",
                    name, player, r.claimsGivenUp(), r.regionsLeft(), r.coinsDropped());
        }
    }

    /**
     * The reset time is the origin server's clock; a claim or purchase counts as after the reset only when it is later than
     * this much past it, so a few seconds of clock difference between servers never keeps a claim from before the reset.
     */
    public static final long CLOCK_GRACE_MS = 10_000;

    public static Result forget(MinecraftServer server, UUID player, String name, long resetMs) {
        int givenUp = 0, left = 0;
        long after = resetMs <= 0 ? Long.MAX_VALUE : resetMs + CLOCK_GRACE_MS;
        com.mrgregles.bsp_region_guard.arena.RaidStore.forget(server, player); // extraction: their stash, locker and raid record (D396)
        if (Claims.INSTANCE.dropHoldForReset(player, after)) {
            BSPRegionGuard.LOGGER.info("Player reset of {} ({}): their purchase waiting for the bank was dropped", name, player);
        }
        for (ServerLevel level : server.getAllLevels()) {
            RegionStore store = RegionStore.get(level);
            for (Region r : new ArrayList<>(store.all())) {
                if (store.get(r.id()) != r) {
                    continue; // gone meanwhile
                }
                if (r.type() != RegionType.CLAIM && r.type() != RegionType.PLOT_FOR_SALE) {
                    continue; // PR16 is about claims: admin areas, open areas and mines keep their lists
                }
                boolean owner = r.isOwner(player);
                if (!owner && !r.isMember(player)) {
                    continue;
                }
                boolean claim = r.type() == RegionType.CLAIM;
                if (claim && ClaimData.boughtAt(r) > after) {
                    continue; // bought after the reset (the event reached this server late): the new player's claim
                }
                if (owner && claim && r.owners().size() == 1) {
                    if (Claims.INSTANCE.abandonWithoutRefund(level, r.id(), player, name)) {
                        givenUp++;
                    }
                    continue;
                }
                if (owner && claim && player.equals(r.owners().iterator().next())) {
                    // they bought it (the buyer is its first owner): what they paid is not the others' to get back
                    r.typeData().remove(ClaimData.BOUGHT_FOR);
                    r.typeData().remove(ClaimData.BOUGHT_COINS);
                }
                r.removeOwner(player);
                r.removeMember(player);
                store.touch(r);
                left++;
            }
        }
        return new Result(givenUp, left, PendingCoins.forget(server, player));
    }
}
