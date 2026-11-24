package com.mrgregles.bsp_region_guard.gametest;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.RegionGuardConfig;
import com.mrgregles.bsp_region_guard.api.ClaimResult;
import com.mrgregles.bsp_region_guard.api.ClaimService;
import com.mrgregles.bsp_region_guard.api.Cuboid;
import com.mrgregles.bsp_region_guard.claim.ClaimData;
import com.mrgregles.bsp_region_guard.claim.ClaimWipe;
import com.mrgregles.bsp_region_guard.claim.Claims;
import com.mrgregles.bsp_region_guard.claim.PendingCoins;
import com.mrgregles.bsp_region_guard.claim.Prices;
import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.compat.BspCore;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import com.mrgregles.bsp_region_guard.region.RegionType;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The claim rules. The test world is a PvP world, so each test switches {@code claims.allowInPvpWorlds} on and off
 * again. Money comes from BSP Core's bank (D31): the player is funded with {@code fund}; on a single server the bank
 * answers at once, and {@code BspCore.holdChargeAnswers} plays the network's delay.
 */
@GameTestHolder(BSPRegionGuard.MODID)
@PrefixGameTestTemplate(false)
public class ClaimGameTests {
    private static final String EMPTY = "empty";

    private static RegionStore store(GameTestHelper h) {
        return RegionStore.get(h.getLevel());
    }

    private static Cuboid ground(GameTestHelper h, int x1, int z1, int x2, int z2) {
        BlockPos a = h.absolutePos(new BlockPos(x1, 0, z1)), b = h.absolutePos(new BlockPos(x2, 0, z2));
        return new Cuboid(a.getX(), 0, a.getZ(), b.getX(), 0, b.getZ());
    }

    private static void fund(ServerPlayer player, long pieces) {
        BspCore.credit(player.server, player.getUUID(), pieces, "test", ok -> {
        });
    }

    /** Runs a purchase and returns its answer, which on a single server comes at once. */
    private static ClaimResult answer(GameTestHelper h, Consumer<Consumer<ClaimResult>> call) {
        AtomicReference<ClaimResult> out = new AtomicReference<>();
        call.accept(out::set);
        h.assertTrue(out.get() != null, "the bank answers at once on a single server");
        return out.get();
    }

    private static void allowClaims(boolean on) {
        RegionGuardConfig.CLAIMS_IN_PVP_WORLDS.set(on);
    }

    @GameTest(template = EMPTY)
    public void a_plot_is_bought_and_given_back(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        ServerPlayer buyer = TestPlayers.mockServerPlayer(h);
        allowClaims(true);
        Region plot = new Region("cl_plot", level.dimension(), Cuboid.of(h.absolutePos(new BlockPos(1, 1, 1)), h.absolutePos(new BlockPos(8, 8, 8))), RegionType.PLOT_FOR_SALE);
        ClaimData.set(plot, ClaimData.PRICE, 100);
        store(h).add(plot);
        try {
            ClaimResult poor = Claims.INSTANCE.quotePlot(buyer, "cl_plot");
            h.assertTrue(!poor.ok() && poor.price() == 100, "a quote without money fails but names the price");
            h.assertFalse(answer(h, then -> Claims.INSTANCE.purchasePlot(buyer, "cl_plot", then)).ok(), "cannot buy without money");
            fund(buyer, 150);
            h.assertTrue(BspCore.balance(buyer) == 150, "funded with 150 pieces");
            ClaimResult bought = answer(h, then -> Claims.INSTANCE.purchasePlot(buyer, "cl_plot", then));
            h.assertTrue(bought.ok() && "cl_plot".equals(bought.claimId()), "bought: " + bought.message());
            h.assertTrue(BspCore.balance(buyer) == 50, "100 pieces were taken from the bank");
            h.assertTrue(plot.type() == RegionType.CLAIM && plot.isOwner(buyer.getUUID()) && ClaimData.boughtFor(plot) == 100, "the plot is the buyer's claim");
            h.assertTrue(Claims.INSTANCE.claimsOf(level, buyer.getUUID()).contains("cl_plot"), "listed among the buyer's claims");
            h.assertFalse(Claims.INSTANCE.quotePlot(buyer, "cl_plot").ok(), "an owned claim is not for sale");

            ClaimResult gone = Claims.INSTANCE.abandon(buyer, "cl_plot");
            h.assertTrue(gone.ok() && gone.price() == 50, "abandoned with half back: " + gone.message());
            h.assertTrue(BspCore.balance(buyer) == 100, "refund paid into the bank");
            h.assertTrue(plot.type() == RegionType.PLOT_FOR_SALE && ClaimData.price(plot) == 100 && plot.owners().isEmpty(), "an admin plot goes back on sale at its original price");
        } finally {
            allowClaims(false);
            store(h).remove("cl_plot");
            buyer.discard();
        }
        h.succeed();
    }

    /**
     * D95 to D98: with claims.currency = coins, a plot priced 3 in gold costs coins worth 6 copper from the inventory,
     * any tiers, change given back; the bank is not touched; giving it up pays half back in coins. Its own batch,
     * since it changes the currency for every purchase.
     */
    @GameTest(template = EMPTY, batch = "coins")
    public void plots_can_be_paid_in_shatter_coins(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        ServerPlayer buyer = TestPlayers.mockServerPlayer(h);
        allowClaims(true);
        RegionStore store = store(h);
        String currencyWas = RegionGuardConfig.CLAIM_CURRENCY.get();
        RegionGuardConfig.CLAIM_CURRENCY.set("coins");
        Region plot = new Region("coin_plot", level.dimension(), Cuboid.of(h.absolutePos(new BlockPos(1, 1, 1)), h.absolutePos(new BlockPos(8, 8, 8))), RegionType.PLOT_FOR_SALE);
        ClaimData.set(plot, ClaimData.PRICE, 3);
        store.add(plot);
        try {
            h.assertTrue(BspCore.coinTiers().contains("gold") && BspCore.coinValue("gold") == 2, "BSP Core's coins: gold is worth 2 copper");
            h.assertTrue(RegionEdits.coinTier(store, plot, "gold").ok() && "gold".equals(Prices.tier(plot)), "the plot prices in gold");
            h.assertFalse(RegionEdits.coinTier(store, plot, "wood").ok(), "only real tiers");
            fund(buyer, 1000);
            ClaimResult poor = Claims.INSTANCE.quotePlot(buyer, "coin_plot");
            h.assertTrue(!poor.ok() && poor.message().contains("3 gold coins"), "no coins carried: refused, in gold: " + poor.message());
            BspCore.giveCoins(buyer, 10);
            h.assertTrue(BspCore.coinWorth(buyer) == 10, "the buyer carries coins worth 10 copper");
            ClaimResult bought = answer(h, then -> Claims.INSTANCE.purchasePlot(buyer, "coin_plot", then));
            h.assertTrue(bought.ok() && bought.message().contains("3 gold coins"), "bought with coins: " + bought.message());
            h.assertTrue(BspCore.coinWorth(buyer) == 4, "coins worth 6 copper were taken, change given back");
            h.assertTrue(BspCore.balance(buyer) == 1000, "the bank was not touched");
            h.assertTrue(ClaimData.boughtCoins(plot) == 6 && ClaimData.boughtFor(plot) == 0, "the claim records the coins paid");
            ClaimResult gone = Claims.INSTANCE.abandon(buyer, "coin_plot");
            h.assertTrue(gone.ok() && gone.message().contains("coins worth 3 copper"), "half back in coins: " + gone.message());
            h.assertTrue(BspCore.coinWorth(buyer) + PendingCoins.owed(level.getServer(), buyer.getUUID()) == 7, "the refund is in the inventory, or waits for the next login");
            h.assertTrue(plot.type() == RegionType.PLOT_FOR_SALE && ClaimData.price(plot) == 3 && "gold".equals(Prices.tier(plot)), "back on sale at 3 gold coins");
            RegionGuardConfig.CLAIM_CURRENCY.set("pieces");
            h.assertTrue(Prices.tier(plot) == null && Claims.INSTANCE.quotePlot(buyer, "coin_plot").message().contains("pieces"), "pieces again once the config says so");
        } finally {
            allowClaims(false);
            RegionGuardConfig.CLAIM_CURRENCY.set(currencyWas);
            store.remove("coin_plot");
            buyer.getInventory().clearContent();
            buyer.discard();
        }
        h.succeed();
    }

    /**
     * D100 to D102: a region's own plot limit counts the buyer's plots whose ground lies inside it; the world default's
     * limit takes the place of maxPerPlayer. Its own batch, since it changes the world default.
     */
    @GameTest(template = EMPTY, batch = "plot-limits")
    public void a_region_limits_the_plots_one_player_owns_inside_it(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        ServerPlayer buyer = TestPlayers.mockServerPlayer(h);
        allowClaims(true);
        RegionStore store = store(h);
        Region global = store.global();
        int oldLimit = RegionGuardConfig.CLAIM_MAX_PER_PLAYER.get();
        RegionGuardConfig.CLAIM_MAX_PER_PLAYER.set(10);
        Region area = new Region("lim_area", level.dimension(), Cuboid.of(h.absolutePos(new BlockPos(0, 1, 0)), h.absolutePos(new BlockPos(20, 4, 9))), RegionType.PROTECTED);
        store.add(area);
        String[] ids = {"lim_p1", "lim_p2", "lim_p3"};
        int[][] spots = {{1, 1}, {11, 1}, {1, 12}}; // p3 lies outside the area
        for (int i = 0; i < 3; i++) {
            Region plot = new Region(ids[i], level.dimension(), Cuboid.of(h.absolutePos(new BlockPos(spots[i][0], 1, spots[i][1])),
                    h.absolutePos(new BlockPos(spots[i][0] + 6, 30, spots[i][1] + 6))), RegionType.PLOT_FOR_SALE);
            ClaimData.set(plot, ClaimData.PRICE, 10);
            store.add(plot);
        }
        try {
            fund(buyer, 1000);
            h.assertTrue(RegionEdits.plotLimit(store, area, "1").ok() && ClaimData.plotLimit(area) == 1, "the area allows one plot per player");
            h.assertTrue(answer(h, then -> Claims.INSTANCE.purchasePlot(buyer, "lim_p1", then)).ok(), "the first plot inside is bought");
            ClaimResult second = Claims.INSTANCE.quotePlot(buyer, "lim_p2");
            h.assertTrue(!second.ok() && second.message().contains("lim_area"), "a second plot inside the area is refused: " + second.message());
            h.assertTrue(answer(h, then -> Claims.INSTANCE.purchasePlot(buyer, "lim_p3", then)).ok(), "a plot outside the area is not limited by it");
            h.assertTrue(RegionEdits.plotLimit(store, area, "none").ok() && ClaimData.plotLimit(area) == -1, "none removes the limit");
            h.assertTrue(Claims.INSTANCE.quotePlot(buyer, "lim_p2").ok(), "without the area's limit the plot can be bought");
            RegionEdits.plotLimit(store, global, "2");
            h.assertTrue(Claims.INSTANCE.claimLimit(buyer) == 2, "the world default's limit takes the place of maxPerPlayer");
            ClaimResult world = Claims.INSTANCE.quotePlot(buyer, "lim_p2");
            h.assertTrue(!world.ok() && world.message().contains("limit is 2"), "the world's limit of 2 is reached: " + world.message());
            h.assertFalse(RegionEdits.plotLimit(store, area, "lots").ok(), "only numbers or none");
        } finally {
            allowClaims(false);
            RegionGuardConfig.CLAIM_MAX_PER_PLAYER.set(oldLimit);
            global.typeData().remove(ClaimData.PLOT_LIMIT);
            store.touch(global);
            for (String id : ids) {
                store.remove(id);
            }
            store.remove("lim_area");
            buyer.discard();
        }
        h.succeed();
    }

    @GameTest(template = EMPTY)
    public void open_area_rules_size_overlap_limit_enlarge(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        ServerPlayer buyer = TestPlayers.mockServerPlayer(h);
        allowClaims(true);
        int oldLimit = RegionGuardConfig.CLAIM_MAX_PER_PLAYER.get();
        RegionGuardConfig.CLAIM_MAX_PER_PLAYER.set(1);
        Region open = new Region("cl_open", level.dimension(), Cuboid.of(h.absolutePos(new BlockPos(0, 1, 0)), h.absolutePos(new BlockPos(23, 8, 23))), RegionType.OPEN_FOR_BUYING);
        ClaimData.set(open, ClaimData.COST_PER_BLOCK, 2);
        store(h).add(open);
        Region taken = new Region("cl_taken", level.dimension(), Cuboid.of(h.absolutePos(new BlockPos(15, 1, 15)), h.absolutePos(new BlockPos(20, 8, 20))), RegionType.CLAIM);
        store(h).add(taken);
        String claimId = null;
        try {
            fund(buyer, 1000);
            h.assertFalse(Claims.INSTANCE.quoteOpen(buyer, "cl_open", ground(h, 2, 2, 4, 4)).ok(), "3 x 3 is too small (min 5)");
            h.assertFalse(Claims.INSTANCE.quoteOpen(buyer, "cl_open", ground(h, -3, 2, 6, 8)).ok(), "sticking out of the area is refused");
            h.assertFalse(Claims.INSTANCE.quoteOpen(buyer, "cl_open", ground(h, 12, 12, 17, 17)).ok(), "overlapping another claim is refused");
            ClaimResult quote = Claims.INSTANCE.quoteOpen(buyer, "cl_open", ground(h, 2, 2, 7, 7));
            h.assertTrue(quote.ok() && quote.price() == 36 * 2, "6 x 6 at 2 per block costs 72: " + quote.message());
            ClaimResult bought = answer(h, then -> Claims.INSTANCE.purchaseOpen(buyer, "cl_open", ground(h, 2, 2, 7, 7), then));
            h.assertTrue(bought.ok() && bought.claimId() != null, "bought: " + bought.message());
            claimId = bought.claimId();
            Region claim = store(h).get(claimId);
            h.assertTrue(claim != null && claim.type() == RegionType.CLAIM && "cl_open".equals(claim.parentId()) && claim.isOwner(buyer.getUUID()), "a child claim of the open area");
            h.assertTrue(claim.bounds().minY() == level.getMinBuildHeight() && claim.bounds().maxY() == level.getMaxBuildHeight() - 1, "full world height");
            h.assertTrue(BspCore.balance(buyer) == 1000 - 72, "72 pieces taken");
            h.assertFalse(Claims.INSTANCE.quoteOpen(buyer, "cl_open", ground(h, 9, 2, 13, 6)).ok(), "a second plot is over the limit of 1");

            String id = claimId;
            h.assertFalse(answer(h, then -> Claims.INSTANCE.enlarge(buyer, id, ground(h, 3, 3, 9, 9), then)).ok(), "an outline that does not contain the plot is refused");
            ClaimResult grown = answer(h, then -> Claims.INSTANCE.enlarge(buyer, id, ground(h, 2, 2, 9, 9), then));
            h.assertTrue(grown.ok() && grown.price() == (64 - 36) * 2, "8 x 8 adds 28 blocks for 56 pieces: " + grown.message());
            h.assertTrue(claim.bounds().sizeX() == 8 && ClaimData.boughtFor(claim) == 72 + 56, "bounds grew and the price was added");

            ClaimResult gone = Claims.INSTANCE.abandon(buyer, claimId);
            h.assertTrue(gone.ok() && gone.price() == (72 + 56) / 2, "half of everything paid comes back");
            h.assertTrue(BspCore.balance(buyer) == 1000 - 72 - 56 + (72 + 56) / 2, "into the bank");
            h.assertTrue(store(h).get(claimId) == null, "an outlined plot disappears when abandoned");
        } finally {
            allowClaims(false);
            RegionGuardConfig.CLAIM_MAX_PER_PLAYER.set(oldLimit);
            if (claimId != null) {
                store(h).remove(claimId);
            }
            store(h).remove("cl_taken");
            store(h).remove("cl_open");
            buyer.discard();
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = "wipe") // a wipe removes every claim in the world: never beside other tests
    public void wiping_claims_needs_the_code_and_leaves_a_backup(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        ServerPlayer admin = TestPlayers.mockServerPlayer(h);
        // The game-test server gives operators level 0, so name the mock player in BSP Core's admin list instead.
        java.util.List<? extends String> previousAdmins = BspCore.setAdminNames(java.util.List.of(admin.getGameProfile().getName()));
        Region claim = new Region("cl_wipe_me", level.dimension(), Cuboid.of(h.absolutePos(new BlockPos(1, 1, 1)), h.absolutePos(new BlockPos(4, 4, 4))), RegionType.CLAIM);
        claim.addOwner(admin.getUUID());
        claim.typeData().putInt(ClaimData.BOUGHT_FOR, 30);
        store(h).add(claim);
        Region keep = new Region("cl_keep", level.dimension(), Cuboid.of(h.absolutePos(new BlockPos(6, 1, 6)), h.absolutePos(new BlockPos(9, 4, 9))), RegionType.PROTECTED);
        store(h).add(keep);
        try {
            h.assertTrue(BspCore.isAdmin(admin), "the mock player is a BSP Core admin by name");
            String wrong = ClaimWipe.confirm(admin, level, "0000");
            h.assertTrue(wrong.contains("No wipe is waiting") && store(h).has("cl_wipe_me"), "no code without a request");
            String request = ClaimWipe.request(admin, level);
            Matcher m = Pattern.compile("wipe (\\d{4})").matcher(request);
            h.assertTrue(m.find() && request.contains("1 claim"), "the request names the count and a code: " + request);
            String code = m.group(1);
            String bad = ClaimWipe.confirm(admin, level, code.equals("1234") ? "4321" : "1234");
            h.assertTrue(bad.contains("Wrong code") && store(h).has("cl_wipe_me"), "a wrong code wipes nothing");
            String done = ClaimWipe.confirm(admin, level, code);
            h.assertTrue(done.startsWith("Wiped 1 claims") && !store(h).has("cl_wipe_me") && store(h).has("cl_keep"), "the claim is gone, the protected region stays: " + done);
            Matcher f = Pattern.compile("Backup: (claims-[^ ]+\\.nbt)").matcher(done);
            h.assertTrue(f.find(), "a backup file is named");
            String file = f.group(1);
            h.assertTrue(ClaimWipe.backups(level.getServer()).contains(file), "the backup is listed");
            String restored = ClaimWipe.restore(admin, file);
            Region back = store(h).get("cl_wipe_me");
            h.assertTrue(restored.startsWith("Restored 1 claim") && back != null && back.isOwner(admin.getUUID()) && ClaimData.boughtFor(back) == 30, "restored with its owner and price: " + restored);
            h.assertTrue(ClaimWipe.restore(admin, file).contains("skipped 1"), "restoring again skips the existing claim");
        } finally {
            store(h).remove("cl_wipe_me");
            store(h).remove("cl_keep");
            BspCore.setAdminNames(new java.util.ArrayList<>(previousAdmins));
            admin.discard();
        }
        h.succeed();
    }

    @GameTest(template = EMPTY)
    public void a_totem_cannot_stand_in_a_claim_that_hinders_a_steal(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        ServerPlayer owner = TestPlayers.mockServerPlayer(h);
        allowClaims(true);
        Region claim = new Region("cl_totem", level.dimension(), Cuboid.of(h.absolutePos(new BlockPos(1, 1, 1)), h.absolutePos(new BlockPos(8, 8, 8))), RegionType.CLAIM);
        claim.addOwner(owner.getUUID());
        claim.typeData().putString(ClaimData.ORIGIN, ClaimData.ORIGIN_OPEN);
        store(h).add(claim);
        BlockPos inside = h.absolutePos(new BlockPos(4, 2, 4));
        try {
            // an open claim: placing a totem is fine
            var place = new net.minecraftforge.event.level.BlockEvent.EntityPlaceEvent(
                    net.minecraftforge.common.util.BlockSnapshot.create(level.dimension(), level, inside), BspCore.totemBlockState(), owner);
            // the event's placed block is read from the level, so put the totem there first
            level.setBlock(inside, BspCore.totemBlockState(), 3);
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(place);
            h.assertFalse(place.isCanceled(), "a totem may be placed in a claim without hindering rules");
            level.setBlock(inside, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);

            // entry deny on the claim: now the totem is refused
            ClaimResult set = Claims.INSTANCE.setPlayerFlag(owner, "cl_totem", "entry", "deny");
            h.assertTrue(set.ok(), "the owner may deny entry while no totem stands inside: " + set.message());
            level.setBlock(inside, BspCore.totemBlockState(), 3);
            var place2 = new net.minecraftforge.event.level.BlockEvent.EntityPlaceEvent(
                    net.minecraftforge.common.util.BlockSnapshot.create(level.dimension(), level, inside), BspCore.totemBlockState(), owner);
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(place2);
            h.assertTrue(place2.isCanceled(), "a totem is refused in a claim that denies entry");
            level.setBlock(inside, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);

            // a totem inside (per BSP Core's ledger): hindering rules are refused, harmless ones are fine
            Claims.INSTANCE.setPlayerFlag(owner, "cl_totem", "entry", "");
            BspCore.recordPlacedTotem(level, java.util.UUID.randomUUID(), inside, 0);
            ClaimResult refused = Claims.INSTANCE.setPlayerFlag(owner, "cl_totem", "pvp", "deny");
            h.assertTrue(!refused.ok() && refused.message().contains("Totem"), "pvp deny refused while a totem stands inside: " + refused.message());
            ClaimResult fine = Claims.INSTANCE.setPlayerFlag(owner, "cl_totem", "greeting", "hi");
            h.assertTrue(fine.ok(), "a greeting is fine");
            ClaimResult notAllowed = Claims.INSTANCE.setPlayerFlag(owner, "cl_totem", "tnt", "deny");
            h.assertTrue(!notAllowed.ok() && notAllowed.message().contains("may set"), "a flag outside the allowed list is refused");
        } finally {
            BspCore.forgetPlacedTotem(level, inside);
            allowClaims(false);
            store(h).remove("cl_totem");
            owner.discard();
        }
        h.succeed();
    }

    @GameTest(template = EMPTY)
    public void admin_plots_carry_their_own_allowed_flags(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        ServerPlayer buyer = TestPlayers.mockServerPlayer(h);
        allowClaims(true);
        Region plot = new Region("cl_shop", level.dimension(), Cuboid.of(h.absolutePos(new BlockPos(1, 1, 1)), h.absolutePos(new BlockPos(6, 6, 6))), RegionType.PLOT_FOR_SALE);
        ClaimData.set(plot, ClaimData.PRICE, 10);
        var unknown = com.mrgregles.bsp_region_guard.claim.ClaimFlags.setAllowed(plot, "greeting, chest-access, notaflag");
        store(h).add(plot);
        try {
            h.assertTrue(unknown.equals(java.util.List.of("notaflag")), "unknown names are reported");
            h.assertTrue(com.mrgregles.bsp_region_guard.claim.ClaimFlags.allowedFor(store(h), plot).equals(java.util.List.of("greeting", "chest-access")), "the plot's own list");
            fund(buyer, 10);
            h.assertTrue(answer(h, then -> Claims.INSTANCE.purchasePlot(buyer, "cl_shop", then)).ok(), "bought");
            h.assertTrue(Claims.INSTANCE.setPlayerFlag(buyer, "cl_shop", "chest-access", "allow").ok(), "an allowed flag works");
            h.assertFalse(Claims.INSTANCE.setPlayerFlag(buyer, "cl_shop", "entry", "deny").ok(), "entry is not on this plot's list even though the config allows it");
            com.mrgregles.bsp_region_guard.claim.ClaimFlags.setAllowed(plot, "default");
            h.assertTrue(Claims.INSTANCE.setPlayerFlag(buyer, "cl_shop", "entry", "deny").ok(), "back to the config list, entry is allowed");

            // the claim screen's server side refuses strangers
            ServerPlayer stranger = TestPlayers.mockServerPlayer(h);
            String refused = com.mrgregles.bsp_region_guard.network.ClaimSync.apply(stranger, new com.mrgregles.bsp_region_guard.network.ClaimActionPacket(
                    com.mrgregles.bsp_region_guard.network.ClaimActionPacket.FLAG, "cl_shop", "pvp", "deny"));
            h.assertTrue(refused != null && refused.contains("not a claim of yours"), "a stranger cannot edit through the screen");
            String ok = com.mrgregles.bsp_region_guard.network.ClaimSync.apply(buyer, new com.mrgregles.bsp_region_guard.network.ClaimActionPacket(
                    com.mrgregles.bsp_region_guard.network.ClaimActionPacket.ADD_MEMBER, "cl_shop", stranger.getUUID().toString(), ""));
            h.assertTrue(plot.isMember(stranger.getUUID()), "the owner adds a member through the screen: " + ok);
            stranger.discard();
        } finally {
            allowClaims(false);
            store(h).remove("cl_shop");
            buyer.discard();
        }
        h.succeed();
    }

    /**
     * On a network the bank answers a moment later. Meanwhile the plot is held for the buyer, the buyer cannot start a
     * second purchase, and if the plot changed before the money arrived the money goes straight back.
     */
    @GameTest(template = EMPTY)
    public void a_charge_in_flight_holds_the_plot_and_pays_back_when_it_changed(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        ServerPlayer first = TestPlayers.mockServerPlayer(h);
        ServerPlayer second = TestPlayers.mockServerPlayer(h);
        allowClaims(true);
        Region plot = new Region("cl_held", level.dimension(), Cuboid.of(h.absolutePos(new BlockPos(1, 1, 1)), h.absolutePos(new BlockPos(6, 6, 6))), RegionType.PLOT_FOR_SALE);
        ClaimData.set(plot, ClaimData.PRICE, 50);
        store(h).add(plot);
        BspCore.holdChargeAnswers(true);
        try {
            fund(first, 100);
            fund(second, 100);
            AtomicReference<ClaimResult> firstAnswer = new AtomicReference<>();
            Claims.INSTANCE.purchasePlot(first, "cl_held", firstAnswer::set);
            h.assertTrue(firstAnswer.get() == null, "no answer while the bank is busy");
            ClaimResult other = Claims.INSTANCE.quotePlot(second, "cl_held");
            h.assertTrue(!other.ok() && other.message().contains("Someone else is buying"), "the plot is held for the first buyer: " + other.message());
            ClaimResult again = answer(h, then -> Claims.INSTANCE.purchasePlot(first, "cl_held", then));
            h.assertTrue(!again.ok() && again.message().contains("still going through"), "one purchase at a time: " + again.message());

            ClaimData.set(plot, ClaimData.PRICE, 70); // an admin changes the price before the money arrives
            BspCore.releaseChargeAnswers();
            h.assertTrue(firstAnswer.get() != null && !firstAnswer.get().ok() && firstAnswer.get().message().contains("went back"), "refused and paid back: "
                    + (firstAnswer.get() == null ? "no answer" : firstAnswer.get().message()));
            h.assertTrue(BspCore.balance(first) == 100, "the money is back in the bank");
            h.assertTrue(plot.type() == RegionType.PLOT_FOR_SALE && plot.owners().isEmpty(), "the plot is still for sale");

            firstAnswer.set(null);
            Claims.INSTANCE.purchasePlot(first, "cl_held", firstAnswer::set);
            BspCore.releaseChargeAnswers();
            h.assertTrue(firstAnswer.get() != null && firstAnswer.get().ok(), "bought at the new price");
            h.assertTrue(BspCore.balance(first) == 30 && plot.isOwner(first.getUUID()), "70 taken, the plot is theirs");
            h.assertTrue(Claims.INSTANCE.quotePlot(second, "cl_held").message().contains("not for sale"), "and no longer held or for sale");
        } finally {
            BspCore.holdChargeAnswers(false);
            allowClaims(false);
            store(h).remove("cl_held");
            first.discard();
            second.discard();
        }
        h.succeed();
    }

    /** BSP Core's Land Office (CR-1 to CR-4, D46, D47): the selection, claims near some ground, who the wand sends there, event bounds. */
    @GameTest(template = EMPTY)
    public void the_land_office_reads_outlines_and_nearby_claims(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        ServerPlayer player = TestPlayers.mockServerPlayer(h);
        ServerPlayer admin = TestPlayers.mockServerPlayer(h);
        var previousAdmins = BspCore.setAdminNames(java.util.List.of(admin.getGameProfile().getName()));
        allowClaims(true);
        Region claim = new Region("lo_claim", level.dimension(), Cuboid.of(h.absolutePos(new BlockPos(1, 1, 1)), h.absolutePos(new BlockPos(4, 4, 4))), RegionType.CLAIM);
        claim.addOwner(player.getUUID());
        Region plot = new Region("lo_plot", level.dimension(), Cuboid.of(h.absolutePos(new BlockPos(6, 1, 1)), h.absolutePos(new BlockPos(9, 4, 4))), RegionType.PLOT_FOR_SALE);
        ClaimData.set(plot, ClaimData.PRICE, 10);
        Region other = new Region("lo_prot", level.dimension(), Cuboid.of(h.absolutePos(new BlockPos(1, 1, 1)), h.absolutePos(new BlockPos(9, 4, 9))), RegionType.PROTECTED);
        store(h).add(claim);
        store(h).add(plot);
        store(h).add(other);
        AtomicReference<com.mrgregles.bsp_region_guard.api.event.ClaimPurchasedEvent> bought = new AtomicReference<>();
        Consumer<com.mrgregles.bsp_region_guard.api.event.ClaimPurchasedEvent> listener = bought::set;
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.NORMAL, false,
                com.mrgregles.bsp_region_guard.api.event.ClaimPurchasedEvent.class, listener);
        try {
            h.assertTrue(Claims.INSTANCE.selection(player) == null, "no outline yet");
            com.mrgregles.bsp_region_guard.selection.Selections.of(player).setPos1(level.dimension(), h.absolutePos(new BlockPos(2, 1, 2)));
            com.mrgregles.bsp_region_guard.selection.Selections.of(player).setPos2(level.dimension(), h.absolutePos(new BlockPos(7, 1, 3)));
            Cuboid sel = Claims.INSTANCE.selection(player);
            h.assertTrue(sel != null && sel.sizeX() == 6 && sel.sizeZ() == 2, "the outline: " + sel);

            var near = Claims.INSTANCE.claimsNear(level, sel);
            var ids = near.stream().map(ClaimService.Nearby::id).sorted().toList();
            h.assertTrue(ids.equals(java.util.List.of("lo_claim", "lo_plot")), "claims and plots under the outline, not protected regions: " + ids);
            var mine = near.stream().filter(n -> n.id().equals("lo_claim")).findFirst().orElseThrow();
            h.assertTrue(player.getUUID().equals(mine.owner()) && !mine.ownerName().isEmpty() && mine.bounds().equals(claim.bounds()), "with owner and bounds");

            h.assertTrue(Claims.landOfficeOnOutline(player), "a player's finished outline opens the Land Office");
            h.assertFalse(Claims.landOfficeOnOutline(admin), "an admin with bypass on drawing regions is left alone");
            h.assertTrue(!Claims.buysByCommand(player) && Claims.buysByCommand(admin), "players buy at the office; admins keep the commands");
            allowClaims(false);
            h.assertFalse(Claims.landOfficeOnOutline(player), "not where claims are not allowed");
            allowClaims(true);

            fund(player, 10);
            h.assertTrue(answer(h, then -> Claims.INSTANCE.purchasePlot(player, "lo_plot", then)).ok(), "bought");
            h.assertTrue(bought.get() != null && plot.bounds().equals(bought.get().bounds()), "the purchase event carries the claim's bounds");
        } finally {
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.unregister(listener);
            allowClaims(false);
            store(h).remove("lo_claim");
            store(h).remove("lo_plot");
            store(h).remove("lo_prot");
            BspCore.setAdminNames(new java.util.ArrayList<>(previousAdmins));
            player.discard();
            admin.discard();
        }
        h.succeed();
    }

    /**
     * PR16: BSP-Core reset a player. Every claim they alone own, in every world, is given up with no refund (the admin plot
     * back on sale with owners and members cleared, the outlined claim removed), except one bought more than the clock grace
     * after the reset; they leave co-owned claims (what they paid cleared when they bought it) and other players' claims;
     * other regions keep them; their waiting coins are dropped. A repeat finds nothing.
     */
    @GameTest(template = EMPTY)
    public void a_reset_player_is_forgotten_with_no_refund(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        var server = level.getServer();
        ServerLevel nether = server.getLevel(net.minecraft.world.level.Level.NETHER);
        java.util.UUID gone = java.util.UUID.randomUUID(), friend = java.util.UUID.randomUUID();
        long resetMs = System.currentTimeMillis();
        Region plot = new Region("rs_plot", level.dimension(), Cuboid.of(h.absolutePos(new BlockPos(1, 1, 1)), h.absolutePos(new BlockPos(3, 3, 3))), RegionType.CLAIM);
        plot.addOwner(gone);
        plot.addMember(friend);
        plot.typeData().putString(ClaimData.ORIGIN, ClaimData.ORIGIN_PLOT);
        ClaimData.set(plot, ClaimData.ORIGINAL_PRICE, 100);
        ClaimData.set(plot, ClaimData.BOUGHT_FOR, 100);
        ClaimData.set(plot, ClaimData.BOUGHT_AT, resetMs - 60_000);
        Region open = new Region("rs_open", level.dimension(), Cuboid.of(h.absolutePos(new BlockPos(5, 1, 1)), h.absolutePos(new BlockPos(7, 3, 3))), RegionType.CLAIM);
        open.addOwner(gone);
        open.typeData().putString(ClaimData.ORIGIN, ClaimData.ORIGIN_OPEN);
        ClaimData.set(open, ClaimData.BOUGHT_FOR, 50);
        Region shared = new Region("rs_shared", level.dimension(), Cuboid.of(h.absolutePos(new BlockPos(1, 1, 5)), h.absolutePos(new BlockPos(3, 3, 7))), RegionType.CLAIM);
        shared.addOwner(friend);
        shared.addOwner(gone);
        ClaimData.set(shared, ClaimData.BOUGHT_FOR, 40); // the friend bought it
        Region boughtShared = new Region("rs_bought_shared", level.dimension(), Cuboid.of(h.absolutePos(new BlockPos(9, 1, 5)), h.absolutePos(new BlockPos(10, 3, 7))), RegionType.CLAIM);
        boughtShared.addOwner(gone); // the reset player bought it, then the friend was made an owner
        boughtShared.addOwner(friend);
        ClaimData.set(boughtShared, ClaimData.BOUGHT_FOR, 80);
        ClaimData.set(boughtShared, ClaimData.BOUGHT_COINS, 9);
        ClaimData.set(boughtShared, ClaimData.BOUGHT_AT, resetMs - 1_000);
        Region area = new Region("rs_area", level.dimension(), Cuboid.of(h.absolutePos(new BlockPos(1, 1, 9)), h.absolutePos(new BlockPos(3, 3, 10))), RegionType.PROTECTED);
        area.addOwner(gone);
        Region skewed = new Region("rs_skew", level.dimension(), Cuboid.of(h.absolutePos(new BlockPos(5, 1, 9)), h.absolutePos(new BlockPos(7, 3, 10))), RegionType.CLAIM);
        skewed.addOwner(gone);
        ClaimData.set(skewed, ClaimData.BOUGHT_AT, resetMs + 5_000); // "after" only by a clock difference between servers
        Region friends = new Region("rs_friend", level.dimension(), Cuboid.of(h.absolutePos(new BlockPos(5, 1, 5)), h.absolutePos(new BlockPos(7, 3, 7))), RegionType.CLAIM);
        friends.addOwner(friend);
        friends.addMember(gone);
        Region fresh = new Region("rs_new", level.dimension(), Cuboid.of(h.absolutePos(new BlockPos(9, 1, 1)), h.absolutePos(new BlockPos(10, 3, 3))), RegionType.CLAIM);
        fresh.addOwner(gone);
        ClaimData.set(fresh, ClaimData.BOUGHT_AT, resetMs + 60_000); // bought after the reset, before it reached a late server
        Region far = nether == null ? null : new Region("rs_nether", nether.dimension(), Cuboid.of(new BlockPos(9001, 60, 9001), new BlockPos(9003, 62, 9003)), RegionType.CLAIM);
        if (far != null) {
            far.addOwner(gone);
        }
        for (Region r : java.util.List.of(plot, open, shared, boughtShared, area, skewed, friends, fresh)) {
            store(h).add(r);
        }
        if (far != null) {
            RegionStore.get(nether).add(far);
        }
        PendingCoins.refund(server, gone, 7);
        java.util.List<com.mrgregles.bsp_region_guard.api.event.ClaimAbandonedEvent> events = new java.util.ArrayList<>();
        Consumer<com.mrgregles.bsp_region_guard.api.event.ClaimAbandonedEvent> listener = e -> {
            if (e.claimId().startsWith("rs_")) {
                events.add(e);
            }
        };
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.NORMAL, false,
                com.mrgregles.bsp_region_guard.api.event.ClaimAbandonedEvent.class, listener);
        try {
            h.assertTrue(PendingCoins.owed(server, gone) == 7, "coins wait for the offline player");
            var done = com.mrgregles.bsp_region_guard.claim.PlayerForget.forget(server, gone, "rg_reset", resetMs);
            int claims = far != null ? 4 : 3;
            h.assertTrue(done.claimsGivenUp() == claims && done.regionsLeft() == 3 && done.coinsDropped() == 7, "given up " + claims + ", left 3, dropped 7: " + done);
            h.assertTrue(plot.type() == RegionType.PLOT_FOR_SALE && plot.owners().isEmpty() && plot.members().isEmpty() && ClaimData.price(plot) == 100
                    && ClaimData.boughtFor(plot) == 0 && store(h).get("rs_plot") == plot, "the admin plot is back on sale at its price, owners and members cleared");
            h.assertFalse(store(h).has("rs_open"), "the outlined claim is removed");
            h.assertTrue(shared.owners().equals(java.util.Set.of(friend)) && store(h).has("rs_shared") && ClaimData.boughtFor(shared) == 40,
                    "a co-owned claim stays with the other owner, who keeps what they paid");
            h.assertTrue(boughtShared.owners().equals(java.util.Set.of(friend)) && ClaimData.boughtFor(boughtShared) == 0 && ClaimData.boughtCoins(boughtShared) == 0
                    && ClaimData.boughtAt(boughtShared) == resetMs - 1_000, "a co-owned claim the reset player bought: their payment cleared, the date kept");
            h.assertTrue(area.isOwner(gone), "a region that is not a claim keeps them");
            h.assertFalse(store(h).has("rs_skew"), "a claim only seconds 'after' the reset (clocks) is given up");
            h.assertTrue(friends.members().isEmpty() && friends.isOwner(friend), "taken off a friend's claim");
            h.assertTrue(fresh.isOwner(gone) && store(h).has("rs_new"), "a claim bought after the reset is kept");
            h.assertTrue(far == null || !RegionStore.get(nether).has("rs_nether"), "every world, the Nether too");
            h.assertTrue(PendingCoins.owed(server, gone) == 0, "the waiting coins are dropped");
            h.assertTrue(events.size() == claims, "one abandon event per claim given up: " + events.size());
            for (var e : events) {
                h.assertTrue(e.system() && e.refund() == 0 && gone.equals(e.getEntity().getUUID()) && e.getEntity().getServer() != null,
                        "a system abandon, no refund, the owner (a fake player) as its player: " + e.claimId());
            }
            h.assertTrue(com.mrgregles.bsp_region_guard.claim.PlayerForget.forget(server, gone, "rg_reset", resetMs).nothing() && events.size() == claims,
                    "a repeat finds nothing");
        } finally {
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.unregister(listener);
            for (String id : java.util.List.of("rs_plot", "rs_open", "rs_shared", "rs_bought_shared", "rs_area", "rs_skew", "rs_friend", "rs_new")) {
                store(h).remove(id);
            }
            if (far != null) {
                RegionStore.get(nether).remove("rs_nether");
            }
            PendingCoins.forget(server, gone);
        }
        h.succeed();
    }

    /** PR16: a purchase waiting for the bank when its buyer is reset completes nothing and pays nothing back. */
    @GameTest(template = EMPTY)
    public void a_purchase_in_flight_is_dropped_by_a_reset(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        ServerPlayer buyer = TestPlayers.mockServerPlayer(h);
        allowClaims(true);
        Region plot = new Region("rs_inflight", level.dimension(), Cuboid.of(h.absolutePos(new BlockPos(1, 1, 1)), h.absolutePos(new BlockPos(4, 4, 4))), RegionType.PLOT_FOR_SALE);
        ClaimData.set(plot, ClaimData.PRICE, 50);
        store(h).add(plot);
        BspCore.holdChargeAnswers(true);
        try {
            fund(buyer, 100);
            AtomicReference<ClaimResult> got = new AtomicReference<>();
            Claims.INSTANCE.purchasePlot(buyer, "rs_inflight", got::set);
            h.assertTrue(got.get() == null, "waiting for the bank");
            com.mrgregles.bsp_region_guard.claim.PlayerForget.forget(level.getServer(), buyer.getUUID(), buyer.getGameProfile().getName(), System.currentTimeMillis());
            BspCore.releaseChargeAnswers();
            h.assertTrue(got.get() != null && !got.get().ok() && got.get().message().contains("reset"), "answered: nothing bought: " + (got.get() == null ? null : got.get().message()));
            h.assertTrue(plot.type() == RegionType.PLOT_FOR_SALE && plot.owners().isEmpty(), "the plot is still for sale");
            h.assertTrue(BspCore.balance(buyer) == 50, "nothing paid back into the bank (the reset wiped the bank the money came from)");
            ClaimResult next = Claims.INSTANCE.quotePlot(buyer, "rs_inflight");
            h.assertFalse(next.message().contains("still going through"), "no hold left: " + next.message());
        } finally {
            BspCore.holdChargeAnswers(false);
            allowClaims(false);
            store(h).remove("rs_inflight");
            buyer.discard();
        }
        h.succeed();
    }

    /**
     * PR16: the reset listener is found by class name and reads the getters by reflection; a missing class registers nothing;
     * the server's start registered BSP-Core's event exactly when this BSP-Core has it.
     */
    @GameTest(template = EMPTY)
    public void the_reset_listener_is_found_by_class_name(GameTestHelper h) {
        var server = h.getLevel().getServer();
        String fake = FakeResetEvent.class.getName();
        h.assertTrue(BspCore.isListeningForPlayerReset(BspCore.PLAYER_RESET_FORGOTTEN) == BspCore.hasPlayerResetEvent(),
                "the server's start listens to BSP-Core's event when this BSP-Core has it (has it: " + BspCore.hasPlayerResetEvent() + ")");
        java.util.List<Object[]> heard = new java.util.ArrayList<>();
        BspCore.PlayerResetListener record = (s, player, name, resetMs, origin) -> heard.add(new Object[]{s, player, name, resetMs, origin});
        try {
            h.assertFalse(BspCore.listenForPlayerReset("com.mrgregles.bsp_core.api.event.NoSuchResetEvent", record), "no event class: nothing registered");
            h.assertFalse(BspCore.isListeningForPlayerReset("com.mrgregles.bsp_core.api.event.NoSuchResetEvent"), "and nothing remembered");
            h.assertFalse(BspCore.listenForPlayerReset(String.class.getName(), record), "not an event: nothing registered");
            h.assertTrue(BspCore.listenForPlayerReset(fake, record), "registered by class name");
            h.assertTrue(BspCore.listenForPlayerReset(fake, record), "a second start registers nothing more");
            java.util.UUID who = java.util.UUID.randomUUID();
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(new FakeResetEvent(server, who, "rg_reset", 42L, true));
            h.assertTrue(heard.size() == 1, "heard once: " + heard.size());
            Object[] got = heard.get(0);
            h.assertTrue(got[0] == server && who.equals(got[1]) && "rg_reset".equals(got[2]) && Long.valueOf(42L).equals(got[3]) && Boolean.TRUE.equals(got[4]),
                    "the getters are read by reflection");
            BspCore.stopListeningForPlayerReset(fake);
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(new FakeResetEvent(server, who, "rg_reset", 43L, false));
            h.assertTrue(heard.size() == 1 && !BspCore.isListeningForPlayerReset(fake), "unregistered: not heard again");
        } finally {
            BspCore.stopListeningForPlayerReset(fake);
        }
        h.succeed();
    }
}
