package com.mrgregles.bsp_region_guard.gametest;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.api.Cuboid;
import com.mrgregles.bsp_region_guard.arena.ArenaInsurance;
import com.mrgregles.bsp_region_guard.arena.ArenaViewers;
import com.mrgregles.bsp_region_guard.arena.Arenas;
import com.mrgregles.bsp_region_guard.block.InsuranceStandBlock;
import com.mrgregles.bsp_region_guard.block.InsuranceStandBlockEntity;
import com.mrgregles.bsp_region_guard.claim.PendingCoins;
import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.compat.BspCore;
import com.mrgregles.bsp_region_guard.network.RegionSync;
import com.mrgregles.bsp_region_guard.protection.MovementTracker;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionShape;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import com.mrgregles.bsp_region_guard.region.RegionType;
import com.mrgregles.bsp_region_guard.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/** PvP arenas, step E4: insurance tiers, buying and refunds, battles, copies on death, Insurance Stands (D273 to D275, D288 to D290, D322 to D333). */
@GameTestHolder(BSPRegionGuard.MODID)
@PrefixGameTestTemplate(false)
public class ArenaInsuranceGameTests {
    private static final String EMPTY = "empty";
    /** Battles are kept for the whole server: these run on their own. */
    private static final String BATCH = "arena_insurance";

    private static RegionStore store(GameTestHelper h) {
        return RegionStore.get(h.getLevel());
    }

    private static Region boxArena(GameTestHelper h, String id, BlockPos a, BlockPos b) {
        RegionEdits.Result made = RegionEdits.create(h.getLevel(), id, Cuboid.of(h.absolutePos(a), h.absolutePos(b)), RegionShape.BOX, 0, true);
        if (!made.ok()) {
            throw new IllegalStateException(made.message());
        }
        return store(h).get(id);
    }

    private static void moveTo(GameTestHelper h, ServerPlayer p, BlockPos rel) {
        BlockPos a = h.absolutePos(rel);
        p.setPos(a.getX() + 0.5, a.getY(), a.getZ() + 0.5);
    }

    /** Buys and returns the answer, which on a single server comes at once. */
    private static RegionEdits.Result buy(GameTestHelper h, ServerPlayer p, Region r, int index) {
        AtomicReference<RegionEdits.Result> out = new AtomicReference<>();
        List<ArenaInsurance.Tier> tiers = ArenaInsurance.tiers(r);
        ArenaInsurance.buy(p, r, index, index < tiers.size() ? tiers.get(index).name() : "", out::set);
        h.assertTrue(out.get() != null, "the answer comes at once on a single server");
        return out.get();
    }

    private static ListTag carried(ItemStack... stacks) {
        ListTag out = new ListTag();
        for (ItemStack s : stacks) {
            out.add(s.save(new CompoundTag()));
        }
        return out;
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void tiers_are_made_edited_and_limited(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = store(h);
        Region r = boxArena(h, "ins_tiers", new BlockPos(2, 1, 2), new BlockPos(8, 6, 8));
        try {
            for (int i = 0; i < 3; i++) {
                h.assertTrue(ArenaInsurance.addTier(level, store, r).ok(), "+ TIER");
            }
            List<ArenaInsurance.Tier> t = ArenaInsurance.tiers(r);
            h.assertTrue(t.get(0).name().equals("Bronze") && t.get(0).percent() == 25 && t.get(1).name().equals("Silver") && t.get(2).percent() == 100
                    && t.get(0).price() == 0 && !t.get(0).coins(), "Bronze 25%, Silver 50%, Gold 100%, free in pieces at first");
            h.assertFalse(ArenaInsurance.setTier(level, store, r, 1, "percent", "0").ok(), "at least 1% (D330)");
            h.assertFalse(ArenaInsurance.setTier(level, store, r, 1, "percent", "101").ok(), "at most 100%");
            h.assertTrue(ArenaInsurance.setTier(level, store, r, 1, "percent", "30").ok() && ArenaInsurance.tiers(r).get(0).percent() == 30, "30%");
            h.assertFalse(ArenaInsurance.setTier(level, store, r, 2, "price", "-5").ok(), "no negative price");
            h.assertTrue(ArenaInsurance.setTier(level, store, r, 2, "price", "1,500").ok() && ArenaInsurance.tiers(r).get(1).price() == 1500, "a price, commas allowed");
            h.assertTrue(ArenaInsurance.setTier(level, store, r, 3, "currency", "coins").ok() && ArenaInsurance.tiers(r).get(2).coins(), "paid in coins (D322)");
            h.assertFalse(ArenaInsurance.setTier(level, store, r, 3, "name", "silver").ok(), "names are unique, any capitals");
            h.assertFalse(ArenaInsurance.setTier(level, store, r, 3, "name", "Gold;x").ok(), "no ; in names");
            h.assertTrue(ArenaInsurance.setTier(level, store, r, 3, "name", "Platinum").ok() && ArenaInsurance.tiers(r).get(2).name().equals("Platinum"), "renamed");
            h.assertTrue(ArenaInsurance.addTier(level, store, r).ok() && ArenaInsurance.tiers(r).get(3).name().equals("Gold"), "the free first name comes back");
            while (ArenaInsurance.tiers(r).size() < ArenaInsurance.MAX_TIERS) {
                h.assertTrue(ArenaInsurance.addTier(level, store, r).ok(), "up to 8");
            }
            h.assertFalse(ArenaInsurance.addTier(level, store, r).ok(), "no ninth tier (D330)");
            h.assertTrue(ArenaInsurance.deleteTier(level, store, r, 4).ok() && ArenaInsurance.tiers(r).size() == 7, "deleted");
            h.assertFalse(ArenaInsurance.deleteTier(level, store, r, 9).ok(), "no tier 9");

            Map<String, String> data = new HashMap<>();
            r.typeData().getAllKeys().forEach(k -> data.put(k, "raw"));
            RegionSync.arenaDetail(level.getServer(), r, data);
            h.assertTrue(data.get("arena.insTiers").startsWith("Bronze|30|0|pieces;Silver|50|1500|pieces;Platinum|100|0|coins")
                    && !data.containsKey(ArenaInsurance.TIERS) && "0".equals(data.get("arena.insStands")) && "".equals(data.get("arena.insCovered")),
                    "the page's detail: " + data.get("arena.insTiers"));
            h.assertFalse(ArenaInsurance.addTier(level, store, store.global()).ok(), "only arenas have tiers");
        } finally {
            store.remove("ins_tiers");
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void cover_is_bought_replaced_cancelled_and_paid_back(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = store(h);
        Region r = boxArena(h, "ins_buy", new BlockPos(2, 1, 2), new BlockPos(8, 6, 8));
        ServerPlayer p = TestPlayers.mockServerPlayer(h);
        try {
            ArenaInsurance.addTier(level, store, r);
            ArenaInsurance.addTier(level, store, r);
            ArenaInsurance.setTier(level, store, r, 1, "price", "100");
            ArenaInsurance.setTier(level, store, r, 2, "price", "6");
            ArenaInsurance.setTier(level, store, r, 2, "currency", "coins");
            h.assertFalse(buy(h, p, r, 0).ok(), "no money, no cover");
            h.assertTrue(ArenaInsurance.coverOf(r, p.getUUID()) == null, "nothing bought");
            BspCore.credit(p.server, p.getUUID(), 250, "test", ok -> {
            });
            p.getInventory().add(new ItemStack(Items.DIAMOND_SWORD));
            RegionEdits.Result bought = buy(h, p, r, 0);
            h.assertTrue(bought.ok() && bought.message().contains("at your own risk"), "bought, with the containers warning (D327): " + bought.message());
            h.assertTrue(BspCore.balance(p) == 150, "100 pieces taken");
            ArenaInsurance.Cover c = ArenaInsurance.coverOf(r, p.getUUID());
            h.assertTrue(c != null && !c.active() && c.tier().name().equals("Bronze") && c.carried().size() == 1, "pending cover with what they carry");
            h.assertFalse(buy(h, p, r, 0).ok(), "the same tier twice: refused");

            List<ArenaInsurance.Tier> t = ArenaInsurance.tiers(r);
            AtomicReference<RegionEdits.Result> priced = new AtomicReference<>();
            ArenaInsurance.buy(p, r, 1, t.get(1).name(), t.get(1).price() - 1, t.get(1).percent(), t.get(1).coins(), priced::set);
            h.assertFalse(priced.get().ok(), "a price other than the one on the screen buys nothing (audit)");
            AtomicReference<RegionEdits.Result> stale = new AtomicReference<>();
            ArenaInsurance.buy(p, r, 1, "Bronze", stale::set);
            h.assertFalse(stale.get().ok(), "a tier name that no longer matches buys nothing");

            h.assertFalse(buy(h, p, r, 1).ok(), "no coins, no swap");
            h.assertTrue(BspCore.balance(p) == 150 && ArenaInsurance.coverOf(r, p.getUUID()).tier().name().equals("Bronze"), "the old cover stays when the new one fails");
            BspCore.giveCoins(p, 10);
            h.assertTrue(buy(h, p, r, 1).ok(), "Silver, in coins");
            h.assertTrue(BspCore.coinWorth(p) == 4 && BspCore.balance(p) == 250, "6 copper in coins taken, Bronze's 100 pieces paid back (D324)");
            h.assertTrue(ArenaInsurance.coverOf(r, p.getUUID()).tier().equals(t.get(1)), "now Silver");

            RegionEdits.Result cancelled = ArenaInsurance.cancel(p, r);
            h.assertTrue(cancelled.ok() && ArenaInsurance.coverOf(r, p.getUUID()) == null, "cancelled before the battle (D323)");
            h.assertTrue(BspCore.coinWorth(p) + PendingCoins.owed(level.getServer(), p.getUUID()) == 10, "the coins come back (now, or at the next login)");
            h.assertFalse(ArenaInsurance.cancel(p, r).ok(), "nothing left to cancel");
        } finally {
            PendingCoins.forget(level.getServer(), p.getUUID());
            store.remove("ins_buy");
            p.discard();
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH, timeoutTicks = 200)
    public void a_battle_starts_the_fighters_cover_and_a_death_brings_copies_back(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = store(h);
        Region r = boxArena(h, "ins_battle", new BlockPos(2, 1, 2), new BlockPos(10, 6, 10));
        ServerPlayer fighter = TestPlayers.mockServerPlayer(h), survivor = TestPlayers.mockServerPlayer(h), outside = TestPlayers.mockServerPlayer(h);
        moveTo(h, fighter, new BlockPos(4, 1, 4));
        moveTo(h, survivor, new BlockPos(8, 1, 8));
        moveTo(h, outside, new BlockPos(14, 1, 14));
        for (ServerPlayer p : List.of(fighter, survivor, outside)) {
            level.addNewPlayer(p);
            p.setGameMode(GameType.SURVIVAL);
        }
        try {
            ArenaInsurance.addTier(level, store, r);
            ArenaInsurance.addTier(level, store, r);
            ArenaInsurance.setTier(level, store, r, 1, "percent", "100");
            ArenaInsurance.setTier(level, store, r, 2, "price", "40");
            BspCore.credit(level.getServer(), outside.getUUID(), 40, "test", ok -> {
            });
            fighter.getInventory().add(new ItemStack(Items.IRON_SWORD));
            fighter.getInventory().add(new ItemStack(Items.ARROW, 20));
            h.assertTrue(buy(h, fighter, r, 0).ok() && buy(h, survivor, r, 0).ok() && buy(h, outside, r, 1).ok(), "three buy cover (free for two)");
            h.assertTrue(BspCore.balance(outside) == 0, "the one outside paid 40");
            fighter.getInventory().add(new ItemStack(Items.GOLDEN_APPLE, 3)); // loot: never covered

            MovementTracker.tick(fighter, level.getGameTime());
            MovementTracker.tick(survivor, level.getGameTime());
            h.assertTrue(Arenas.start(level, store, r, 600).ok(), "the battle starts");
            h.assertTrue(ArenaInsurance.coverOf(r, outside.getUUID()) == null && BspCore.balance(outside) == 40, "not a fighter: paid back (D288)");
            h.assertTrue(ArenaInsurance.coverOf(r, fighter.getUUID()).active() && ArenaInsurance.coverOf(r, survivor.getUUID()).active(), "the fighters' cover is live");
            h.assertFalse(buy(h, fighter, r, 0).ok(), "a fighter can't buy during the battle");
            h.assertFalse(ArenaInsurance.cancel(fighter, r).ok(), "nor cancel cover in use");
            h.assertTrue(buy(h, outside, r, 0).ok() && !ArenaInsurance.coverOf(r, outside.getUUID()).active(), "anyone else buys for the next battle (free tier)");

            Arenas.noteLogout(survivor, 1_000L); // audit: a quick log in and out keeps the first log-out
            Arenas.noteLogout(survivor, 900_000L);
            h.assertTrue(Arenas.away(survivor.getUUID()) != null && Arenas.away(survivor.getUUID()).outAt() == 1_000L, "the first log-out's time stays");
            Arenas.checkLogin(survivor, 1_001L); // back in time: no penalty, nothing left waiting
                        Arenas.onDeath(fighter, survivor); // dies inside during the battle, before the drops
            h.assertTrue(ArenaInsurance.coverOf(r, fighter.getUUID()) == null, "the death used the cover up (D329)");
            List<ItemStack> drops = new ArrayList<>();
            for (int i = 0; i < fighter.getInventory().getContainerSize(); i++) {
                if (!fighter.getInventory().getItem(i).isEmpty()) {
                    drops.add(fighter.getInventory().getItem(i).copy());
                }
            }
            fighter.getInventory().clearContent(); // everything dropped
            ArenaInsurance.settle(fighter, drops); // the drops are known: the copies are worked out from them (audit)
            ArenaInsurance.deliver(fighter); // the respawn
            int swords = fighter.getInventory().countItem(Items.IRON_SWORD), arrows = fighter.getInventory().countItem(Items.ARROW),
                    apples = fighter.getInventory().countItem(Items.GOLDEN_APPLE);
            h.assertTrue(swords == 1 && arrows == 20 && apples == 0, "copies of what they had at both times, no loot: " + swords + ", " + arrows + ", " + apples);
            h.assertFalse(fighter.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).contains(ArenaInsurance.WAITING), "nothing left waiting");

            Arenas.stop(level, store, r);
            h.assertTrue(ArenaInsurance.coverOf(r, survivor.getUUID()) == null, "the battle ended: the survivor's cover is gone, no refund (D329)");
            h.assertTrue(ArenaInsurance.coverOf(r, outside.getUUID()) != null, "cover for the next battle stays");
            // audit: removing the arena pays back cover bought for it
            ArenaInsurance.setTier(level, store, r, 1, "price", "25");
            BspCore.credit(level.getServer(), outside.getUUID(), 25, "test", ok -> {
            });
            ArenaInsurance.cancel(outside, r);
            long before = BspCore.balance(outside);
            h.assertTrue(buy(h, outside, r, 0).ok() && BspCore.balance(outside) == before - 25, "paid 25 for the next battle");
            com.mrgregles.bsp_region_guard.command.RegionEdits.remove(store, r);
            h.assertTrue(BspCore.balance(outside) == before, "the arena removed: the 25 came back");
        } finally {
            Region left = store.get("ins_battle");
            if (left != null) {
                Arenas.stop(level, store, left);
            }
            for (ServerPlayer p : List.of(fighter, survivor, outside)) {
                level.removePlayerImmediately(p, Entity.RemovalReason.DISCARDED);
            }
            store.remove("ins_battle");
        }
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void copies_keep_wear_drop_loot_empty_containers_and_skip_vanishing(GameTestHelper h) {
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        sword.enchant(Enchantments.SHARPNESS, 3);
        ItemStack box = new ItemStack(Items.SHULKER_BOX);
        CompoundTag inside = new CompoundTag();
        ListTag items = new ListTag();
        CompoundTag one = new ItemStack(Items.DIAMOND, 64).save(new CompoundTag());
        one.putByte("Slot", (byte) 0);
        items.add(one);
        inside.put("Items", items);
        box.getOrCreateTag().put("BlockEntityTag", inside);
        ItemStack cursed = new ItemStack(Items.DIAMOND_HELMET);
        cursed.enchant(Enchantments.VANISHING_CURSE, 1);
        ListTag had = carried(sword, new ItemStack(Items.ARROW, 64), new ItemStack(Items.BREAD, 10), box, cursed);

        ItemStack worn = sword.copy();
        worn.setDamageValue(500);
        ItemStack renamed = sword.copy();
        renamed.setHoverName(Component.literal("Stolen"));
        List<ItemStack> now = new ArrayList<>(List.of(worn, new ItemStack(Items.ARROW, 20), new ItemStack(Items.BREAD, 30), box.copy(), cursed.copy(),
                new ItemStack(Items.DIRT, 5), renamed));
        ArenaInsurance.Payout all = ArenaInsurance.copies(had, now, 100, RandomSource.create(1));
        h.assertTrue(all.covered() == 4, "covered: the sword, arrows, bread and box; not the curse, the dirt or a renamed sword: " + all.covered());
        h.assertTrue(all.copies().size() == 4, "100%: all four come back");
        ItemStack s0 = all.copies().get(0);
        h.assertTrue(s0.is(Items.DIAMOND_SWORD) && s0.getDamageValue() == 500 && s0.getEnchantmentLevel(Enchantments.SHARPNESS) == 3, "as worn as at the death (D326)");
        h.assertTrue(all.copies().get(1).getCount() == 20, "the arrows they still had");
        h.assertTrue(all.copies().get(2).getCount() == 10, "bread: no more than they had at the purchase");
        ItemStack b = all.copies().get(3);
        h.assertTrue(b.is(Items.SHULKER_BOX) && (b.getTag() == null || !b.getTag().getCompound("BlockEntityTag").contains("Items")), "the box comes back empty (D327)");

        net.minecraft.world.item.Item coinItem = net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("bsp_core", "copper_shatter_coin"));
        if (coinItem != null && coinItem != Items.AIR) {
            ArenaInsurance.Payout coins = ArenaInsurance.copies(carried(new ItemStack(coinItem, 40)), List.of(new ItemStack(coinItem, 40)), 100, RandomSource.create(1));
            h.assertTrue(coins.copies().isEmpty() && coins.covered() == 0, "Shatter Coins are never copied (D374)");
        }
        ItemStack plain = new ItemStack(Items.SHIELD), patterned = new ItemStack(Items.SHIELD);
        CompoundTag pattern = new CompoundTag();
        pattern.putInt("Base", 14);
        patterned.getOrCreateTag().put("BlockEntityTag", pattern);
        h.assertTrue(ArenaInsurance.copies(carried(plain), List.of(patterned), 100, RandomSource.create(1)).copies().isEmpty(),
                "an enemy's patterned shield is not the plain one bought with (audit)");
        ArenaInsurance.Payout some = ArenaInsurance.copies(had, now, 1, RandomSource.create(7));
        h.assertTrue(some.covered() == 4 && some.copies().size() < 4, "1%: the same stacks covered, few or none back");
        int back = 0;
        RandomSource rnd = RandomSource.create(42);
        for (int i = 0; i < 200; i++) {
            back += ArenaInsurance.copies(had, now, 50, rnd).copies().size();
        }
        h.assertTrue(back > 300 && back < 500, "50%: about half the stacks, each whole (D325): " + back + " of 800");
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public void a_stand_links_to_arenas_and_sells_only_to_players_at_it(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = store(h);
        Region near = boxArena(h, "ins_near", new BlockPos(2, 1, 2), new BlockPos(6, 6, 6));
        Region far = boxArena(h, "ins_far", new BlockPos(2, 1, 22), new BlockPos(6, 6, 26));
        ServerPlayer p = TestPlayers.mockServerPlayer(h);
        BlockPos at = h.absolutePos(new BlockPos(10, 1, 4));
        try {
            level.setBlock(at, ModBlocks.INSURANCE_STAND.get().defaultBlockState().setValue(InsuranceStandBlock.FACING, Direction.NORTH), 3);
            InsuranceStandBlock.placeParts(level, at, Direction.NORTH);
            h.assertTrue(level.getBlockState(at.east()).is(ModBlocks.INSURANCE_STAND.get()) && level.getBlockState(at.east().above()).is(ModBlocks.INSURANCE_STAND.get()),
                    "four parts, the wing to the east when facing north");
            InsuranceStandBlockEntity be = (InsuranceStandBlockEntity) level.getBlockEntity(at);
            h.assertTrue(ArenaInsurance.link(level, at, be).ok() && be.arena().equals("ins_near") && ArenaViewers.spots(near, ArenaInsurance.STANDS).contains(at),
                    "linked to the nearest arena (D288)");
            h.assertTrue(ArenaInsurance.link(level, at, be).ok() && !be.arena().equals("ins_near") && ArenaViewers.spots(near, ArenaInsurance.STANDS).isEmpty(),
                    "then the next");
            boolean sawFar = be.arena().equals("ins_far");
            for (int i = 0; i < 50 && !be.arena().equals("ins_near"); i++) { // other tests' arenas may be in the round too
                ArenaInsurance.link(level, at, be);
                sawFar |= be.arena().equals("ins_far");
            }
            h.assertTrue(sawFar && be.arena().equals("ins_near"), "round every arena and back to the first");
            h.assertTrue(be.getUpdateTag().getString("screenName").equals(near.name()), "the stand's screen names the arena");

            moveTo(h, p, new BlockPos(10, 1, 2));
            h.assertTrue(ArenaInsurance.openArena(p, level.dimension().location().toString(), "ins_near") == null, "no screen open: nothing counts");
            ArenaInsurance.use(p, level, at);
            h.assertTrue(ArenaInsurance.openArena(p, level.dimension().location().toString(), "ins_near") != null, "at the stand: its arena");
            h.assertTrue(ArenaInsurance.openArena(p, level.dimension().location().toString(), "ins_far") == null, "never another arena");
            moveTo(h, p, new BlockPos(30, 1, 2));
            h.assertTrue(ArenaInsurance.openArena(p, level.dimension().location().toString(), "ins_near") == null, "walked away: nothing counts");
            ArenaInsurance.closed(p);

            level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(at).inflate(4)).forEach(net.minecraft.world.entity.Entity::discard);
            level.destroyBlock(at.above(), true); // a part broken: the others follow
            h.assertTrue(level.getBlockState(at).isAir() && level.getBlockState(at.east()).isAir(), "a part gone takes the stand down");
            int dropped = level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(at).inflate(4),
                    e -> e.getItem().is(ModBlocks.INSURANCE_STAND_ITEM.get())).stream().mapToInt(e -> e.getItem().getCount()).sum();
            h.assertTrue(dropped == 1, "one stand drops for its four parts (audit): " + dropped);
            h.assertTrue(ArenaViewers.spots(near, ArenaInsurance.STANDS).isEmpty(), "the arena forgets it");
        } finally {
            for (BlockPos q : InsuranceStandBlock.parts(at, Direction.NORTH)) {
                level.setBlock(q, Blocks.AIR.defaultBlockState(), 3);
            }
            ArenaInsurance.closed(p);
            store.remove("ins_near");
            store.remove("ins_far");
            p.discard();
        }
        h.succeed();
    }
}
