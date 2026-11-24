package com.mrgregles.bsp_region_guard.gametest;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.RegionGuardConfig;
import com.mrgregles.bsp_region_guard.api.ClaimResult;
import com.mrgregles.bsp_region_guard.api.Cuboid;
import com.mrgregles.bsp_region_guard.api.event.ClaimAbandonedEvent;
import com.mrgregles.bsp_region_guard.claim.ClaimData;
import com.mrgregles.bsp_region_guard.claim.Claims;
import com.mrgregles.bsp_region_guard.claim.PendingCoins;
import com.mrgregles.bsp_region_guard.claim.SeasonForget;
import com.mrgregles.bsp_region_guard.compat.BspCore;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import com.mrgregles.bsp_region_guard.region.RegionType;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * SR11: BSP-Core's season reset ({@code SeasonEvent.Ended} with {@code isSeasonReset()}) gives up every claim on the server.
 * The reset is run over this test's own regions ({@code sr_} ids) and players only, so other tests' regions are left alone.
 */
@GameTestHolder(BSPRegionGuard.MODID)
@PrefixGameTestTemplate(false)
public class SeasonResetGameTests {
    private static final String EMPTY = "empty";
    private static final Predicate<Region> OURS = r -> r.id().startsWith("sr_");

    private static RegionStore store(GameTestHelper h) {
        return RegionStore.get(h.getLevel());
    }

    private static Region claim(GameTestHelper h, String id, int x, int z, RegionType type) {
        return new Region(id, h.getLevel().dimension(), Cuboid.of(h.absolutePos(new BlockPos(x, 1, z)), h.absolutePos(new BlockPos(x + 2, 3, z + 2))), type);
    }

    /**
     * Every claim, in every world, is given up with no refund (the admin plot back on sale at its original price with owners
     * and members cleared, the outlined claim removed, co-owned claims too) and its blocks stay; BSP-Core is asked for each
     * claim's store credit before the claim's abandon event; a -1 answer is listed for staff; plots for sale lose their owners
     * and members; other regions keep theirs; waiting coins are dropped. The same season heard again does nothing.
     */
    @GameTest(template = EMPTY)
    public void every_claim_is_given_up_at_a_season_reset(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        var server = level.getServer();
        ServerLevel nether = server.getLevel(Level.NETHER);
        String dim = level.dimension().location().toString();
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), other = UUID.randomUUID();
        Region plot = claim(h, "sr_plot", 1, 1, RegionType.CLAIM);
        plot.addOwner(a);
        plot.addMember(b);
        plot.typeData().putString(ClaimData.ORIGIN, ClaimData.ORIGIN_PLOT);
        ClaimData.set(plot, ClaimData.ORIGINAL_PRICE, 100);
        ClaimData.set(plot, ClaimData.PRICE, 150);
        ClaimData.set(plot, ClaimData.BOUGHT_FOR, 100);
        ClaimData.set(plot, ClaimData.BOUGHT_AT, System.currentTimeMillis() - 60_000);
        Region outline = claim(h, "sr_outline", 5, 1, RegionType.CLAIM);
        outline.addOwner(b);
        outline.typeData().putString(ClaimData.ORIGIN, ClaimData.ORIGIN_OPEN);
        ClaimData.set(outline, ClaimData.BOUGHT_FOR, 50);
        Region shared = claim(h, "sr_shared", 1, 5, RegionType.CLAIM);
        shared.addOwner(a);
        shared.addOwner(b);
        Region forSale = claim(h, "sr_sale", 5, 5, RegionType.PLOT_FOR_SALE);
        forSale.addMember(a);
        ClaimData.set(forSale, ClaimData.PRICE, 70);
        Region emptySale = claim(h, "sr_sale_empty", 9, 5, RegionType.PLOT_FOR_SALE);
        Region area = claim(h, "sr_area", 9, 1, RegionType.PROTECTED);
        area.addOwner(a);
        area.addMember(b);
        Region far = nether == null ? null : new Region("sr_nether", nether.dimension(), Cuboid.of(new BlockPos(9101, 60, 9101), new BlockPos(9103, 62, 9103)), RegionType.CLAIM);
        if (far != null) {
            far.addOwner(a);
        }
        for (Region r : List.of(plot, outline, shared, forSale, emptySale, area)) {
            store(h).add(r);
        }
        if (far != null) {
            RegionStore.get(nether).add(far);
        }
        BlockPos built = new BlockPos(6, 2, 2);
        h.setBlock(built, Blocks.OAK_PLANKS);
        PendingCoins.refund(server, a, 7);
        PendingCoins.refund(server, b, 5);
        PendingCoins.refund(server, other, 3); // not one of this test's players: left for the filter to keep
        List<ClaimAbandonedEvent> events = new ArrayList<>();
        Consumer<ClaimAbandonedEvent> listener = e -> {
            if (e.claimId().startsWith("sr_")) {
                events.add(e);
            }
        };
        // the refund answers: the plot paid with two tickets, the shared claim before BSP-Core kept the kinds
        Map<String, Integer> answers = Map.of("sr_plot", 2, "sr_shared", -1);
        List<String> asked = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        SeasonForget.Refunder old = SeasonForget.setRefunder((s, dimension, claimId) -> {
            if (!claimId.startsWith("sr_")) {
                return 0;
            }
            asked.add(dimension + " " + claimId);
            ServerLevel where = claimId.equals("sr_nether") ? nether : level;
            Region r = RegionStore.get(where).get(claimId);
            if (s != server || r == null || r.type() != RegionType.CLAIM || events.stream().anyMatch(e -> e.claimId().equals(claimId))) {
                problems.add(claimId + ": asked after the claim was given up");
            }
            return answers.getOrDefault(claimId, 0);
        });
        Set<UUID> players = Set.of(a, b);
        int lastEnded = SeasonForget.lastEnded(server);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ClaimAbandonedEvent.class, listener);
        try {
            SeasonForget.Result done = SeasonForget.handle(server, 9_001, true, OURS, players::contains);
            int claims = far != null ? 4 : 3;
            h.assertTrue(done != null && done.claimsGivenUp() == claims && done.plotsCleared() == 1 && done.coinsDropped() == 12 && done.ticketsGiven() == 2,
                    "gave up " + claims + ", cleared 1 plot for sale, dropped 12 copper, 2 tickets: " + done);
            h.assertTrue(problems.isEmpty(), "BSP-Core is asked while each claim still stands: " + problems);
            h.assertTrue(asked.size() == claims && asked.contains(dim + " sr_plot") && asked.contains(dim + " sr_outline") && asked.contains(dim + " sr_shared"),
                    "asked once per claim given up, with the dimension id: " + asked);
            h.assertTrue(done.creditUnknown().equals(List.of(dim + " sr_shared")), "the claim paid before the kinds were kept is listed for staff: " + done.creditUnknown());
            h.assertTrue(plot.type() == RegionType.PLOT_FOR_SALE && plot.owners().isEmpty() && plot.members().isEmpty() && ClaimData.price(plot) == 100
                    && ClaimData.boughtFor(plot) == 0 && store(h).get("sr_plot") == plot, "the admin plot is back on sale at its original price, owners and members cleared");
            h.assertFalse(store(h).has("sr_outline"), "the outlined claim is removed");
            h.assertFalse(store(h).has("sr_shared"), "a co-owned claim is given up too");
            h.assertTrue(far == null || !RegionStore.get(nether).has("sr_nether"), "every world, the Nether too");
            h.assertTrue(forSale.members().isEmpty() && forSale.type() == RegionType.PLOT_FOR_SALE && ClaimData.price(forSale) == 70, "a plot for sale loses its members, keeps its price");
            h.assertTrue(area.isOwner(a) && area.isMember(b), "a region that is not a claim keeps its lists");
            h.assertTrue(level.getBlockState(h.absolutePos(built)).is(Blocks.OAK_PLANKS), "blocks stay as built");
            h.assertTrue(PendingCoins.owed(server, a) == 0 && PendingCoins.owed(server, b) == 0, "the waiting coins are dropped");
            h.assertTrue(PendingCoins.owed(server, other) == 3, "the filter kept another test's waiting coins");
            h.assertTrue(events.size() == claims, "one abandon event per claim given up: " + events.size());
            for (var e : events) {
                h.assertTrue(e.system() && e.refund() == 0 && e.getEntity().getServer() != null, "a system abandon with no refund: " + e.claimId());
            }
            h.assertTrue(SeasonForget.lastEnded(server) == 9_001, "the season is remembered");
            h.assertTrue(SeasonForget.handle(server, 9_001, false, OURS, players::contains) == null && asked.size() == claims, "the same season heard again does nothing");
            h.assertTrue(SeasonForget.reset(server, OURS, players::contains).nothing() && events.size() == claims, "a repeat finds nothing");
        } finally {
            MinecraftForge.EVENT_BUS.unregister(listener);
            SeasonForget.setRefunder(old);
            SeasonForget.setLastEnded(server, lastEnded);
            for (String id : List.of("sr_plot", "sr_outline", "sr_shared", "sr_sale", "sr_sale_empty", "sr_area")) {
                store(h).remove(id);
            }
            if (far != null) {
                RegionStore.get(nether).remove("sr_nether");
            }
            PendingCoins.forget(server, a);
            PendingCoins.forget(server, b);
            PendingCoins.forget(server, other);
        }
        h.succeed();
    }

    /**
     * A plain season end keeps every claim, and so does an older BSP-Core's event without {@code isSeasonReset}: the real
     * handler, reached through the class-name listener.
     */
    @GameTest(template = EMPTY)
    public void a_plain_season_end_keeps_claims(GameTestHelper h) {
        var server = h.getLevel().getServer();
        Region kept = claim(h, "sr_kept", 1, 1, RegionType.CLAIM);
        kept.addOwner(UUID.randomUUID());
        store(h).add(kept);
        int lastEnded = SeasonForget.lastEnded(server);
        String fake = FakeSeasonEvent.Plain.class.getName(), oldFake = FakeSeasonEvent.OldPlain.class.getName();
        try {
            h.assertTrue(BspCore.listenForSeasonEnd(fake, SeasonForget::onSeasonEnded) && BspCore.listenForSeasonEnd(oldFake, SeasonForget::onSeasonEnded), "the real handler registered");
            MinecraftForge.EVENT_BUS.post(new FakeSeasonEvent.Plain(server, 9_002)); // never a season reset here: that would reset every test's claims
            MinecraftForge.EVENT_BUS.post(new FakeSeasonEvent.OldPlain(server, 9_003));
            h.assertTrue(store(h).get("sr_kept") == kept && kept.type() == RegionType.CLAIM && kept.owners().size() == 1, "the claim stays");
            h.assertTrue(SeasonForget.lastEnded(server) == lastEnded, "nothing remembered");
        } finally {
            BspCore.stopListeningForPlayerReset(fake);
            BspCore.stopListeningForPlayerReset(oldFake);
            store(h).remove("sr_kept");
        }
        h.succeed();
    }

    /** A listener that throws on one claim's abandon event does not stop the rest of the reset. */
    @GameTest(template = EMPTY)
    public void one_failing_claim_does_not_stop_the_reset(GameTestHelper h) {
        var server = h.getLevel().getServer();
        UUID a = UUID.randomUUID();
        Region boom = claim(h, "sr_boom", 1, 1, RegionType.CLAIM);
        boom.addOwner(a);
        Region next = claim(h, "sr_after", 5, 1, RegionType.CLAIM);
        next.addOwner(a);
        Region sale = claim(h, "sr_sale_after", 1, 5, RegionType.PLOT_FOR_SALE);
        sale.addMember(a);
        for (Region r : List.of(boom, next, sale)) {
            store(h).add(r);
        }
        PendingCoins.refund(server, a, 4);
        Consumer<ClaimAbandonedEvent> thrower = e -> {
            if (e.claimId().equals("sr_boom")) {
                throw new IllegalStateException("test: a listener that fails");
            }
        };
        SeasonForget.Refunder old = SeasonForget.setRefunder((s, d, id) -> 0);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ClaimAbandonedEvent.class, thrower);
        try {
            var done = SeasonForget.reset(server, OURS, a::equals);
            h.assertTrue(done.claimsGivenUp() == 2 && done.plotsCleared() == 1 && done.coinsDropped() == 4, "every claim given up, the plot cleared, the coins dropped: " + done);
            h.assertFalse(store(h).has("sr_boom") || store(h).has("sr_after"), "both claims are gone");
            h.assertTrue(sale.members().isEmpty(), "the plot for sale after it is cleared too");
        } finally {
            MinecraftForge.EVENT_BUS.unregister(thrower);
            SeasonForget.setRefunder(old);
            for (String id : List.of("sr_boom", "sr_after", "sr_sale_after")) {
                store(h).remove(id);
            }
            PendingCoins.forget(server, a);
        }
        h.succeed();
    }

    /** A purchase waiting for the bank at a season reset completes nothing and pays nothing back. */
    @GameTest(template = EMPTY)
    public void a_purchase_in_flight_is_dropped_by_a_season_reset(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        ServerPlayer buyer = TestPlayers.mockServerPlayer(h);
        boolean pvpClaims = RegionGuardConfig.getOr(RegionGuardConfig.CLAIMS_IN_PVP_WORLDS, false);
        RegionGuardConfig.CLAIMS_IN_PVP_WORLDS.set(true);
        Region plot = claim(h, "sr_inflight", 1, 1, RegionType.PLOT_FOR_SALE);
        ClaimData.set(plot, ClaimData.PRICE, 50);
        store(h).add(plot);
        BspCore.holdChargeAnswers(true);
        try {
            BspCore.credit(level.getServer(), buyer.getUUID(), 100, "test", ok -> {
            });
            AtomicReference<ClaimResult> got = new AtomicReference<>();
            Claims.INSTANCE.purchasePlot(buyer, "sr_inflight", got::set);
            h.assertTrue(got.get() == null, "waiting for the bank");
            var done = SeasonForget.reset(level.getServer(), OURS, buyer.getUUID()::equals);
            h.assertTrue(done.holdsDropped() == 1, "the purchase in flight is dropped: " + done);
            BspCore.releaseChargeAnswers();
            h.assertTrue(got.get() != null && !got.get().ok() && got.get().message().contains("season"), "answered: nothing bought: " + (got.get() == null ? null : got.get().message()));
            h.assertTrue(plot.type() == RegionType.PLOT_FOR_SALE && plot.owners().isEmpty(), "the plot is still for sale");
            h.assertTrue(BspCore.balance(buyer) == 50, "nothing paid back into the bank (the reset wiped the bank the money came from)");
            ClaimResult next = Claims.INSTANCE.quotePlot(buyer, "sr_inflight");
            h.assertFalse(next.message().contains("still going through"), "no hold left: " + next.message());
        } finally {
            BspCore.holdChargeAnswers(false);
            RegionGuardConfig.CLAIMS_IN_PVP_WORLDS.set(pvpClaims);
            store(h).remove("sr_inflight");
            buyer.discard();
        }
        h.succeed();
    }

    /**
     * The season-end listener is found by class name; {@code isSeasonReset} and {@code isOrigin} are read by reflection and
     * count as false on an event without them; the server's start listens to BSP-Core's event; the store credit refund is
     * reached by reflection, or reports that this BSP-Core has none.
     */
    @GameTest(template = EMPTY)
    public void the_season_listener_is_found_by_class_name(GameTestHelper h) {
        var server = h.getLevel().getServer();
        boolean hasEvent;
        try {
            Class.forName(BspCore.SEASON_ENDED);
            hasEvent = true;
        } catch (ClassNotFoundException e) {
            hasEvent = false;
        }
        h.assertTrue(BspCore.isListeningForPlayerReset(BspCore.SEASON_ENDED) == hasEvent, "the server's start listens to BSP-Core's season end (has it: " + hasEvent + ")");
        String fake = FakeSeasonEvent.class.getName(), oldFake = FakeSeasonEvent.Old.class.getName();
        List<Object[]> heard = new ArrayList<>();
        BspCore.SeasonEndListener record = (s, ended, seasonReset, origin) -> heard.add(new Object[]{s, ended, seasonReset, origin});
        try {
            h.assertFalse(BspCore.listenForSeasonEnd("com.mrgregles.bsp_core.api.event.NoSuchSeasonEvent", record), "no event class: nothing registered");
            h.assertFalse(BspCore.listenForSeasonEnd(String.class.getName(), record), "not an event: nothing registered");
            h.assertTrue(BspCore.listenForSeasonEnd(fake, record) && BspCore.listenForSeasonEnd(fake, record), "registered by class name, once");
            MinecraftForge.EVENT_BUS.post(new FakeSeasonEvent(server, 12, true, true));
            h.assertTrue(heard.size() == 1, "heard once: " + heard.size());
            Object[] got = heard.get(0);
            h.assertTrue(got[0] == server && Integer.valueOf(12).equals(got[1]) && Boolean.TRUE.equals(got[2]) && Boolean.TRUE.equals(got[3]), "the getters are read by reflection");
            h.assertTrue(BspCore.listenForSeasonEnd(oldFake, record), "an older event without the season reset getters still registers");
            MinecraftForge.EVENT_BUS.post(new FakeSeasonEvent.Old(server, 13));
            got = heard.get(heard.size() - 1);
            h.assertTrue(heard.size() == 2 && Integer.valueOf(13).equals(got[1]) && Boolean.FALSE.equals(got[2]) && Boolean.FALSE.equals(got[3]),
                    "a missing isSeasonReset/isOrigin reads as false");
        } finally {
            BspCore.stopListeningForPlayerReset(fake);
            BspCore.stopListeningForPlayerReset(oldFake);
        }
        int refund = BspCore.seasonRefundClaim(server, h.getLevel().dimension().location().toString(), "sr_never_bought");
        h.assertTrue(BspCore.hasSeasonRefund() ? refund == 0 : refund == BspCore.NO_SEASON_REFUND,
                "the store credit refund by reflection (this BSP-Core has it: " + BspCore.hasSeasonRefund() + "): " + refund);
        h.succeed();
    }
}
