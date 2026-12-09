package com.mrgregles.bsp_region_guard.arena;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.block.InsuranceStandBlock;
import com.mrgregles.bsp_region_guard.block.InsuranceStandBlockEntity;
import com.mrgregles.bsp_region_guard.claim.PendingCoins;
import com.mrgregles.bsp_region_guard.claim.Prices;
import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.compat.BspCore;
import com.mrgregles.bsp_region_guard.network.InsuranceShopPacket;
import com.mrgregles.bsp_region_guard.network.RegionNetwork;
import com.mrgregles.bsp_region_guard.network.RegionSync;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import com.mrgregles.bsp_region_guard.region.RegionType;
import com.mrgregles.bsp_region_guard.registry.ModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.BlockEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Arena insurance (E4: D273 to D275, D288 to D290, D322 to D333). Admins make an arena's tiers (name, the chance each
 * stack comes back, price, pieces or coins); players buy cover at an Insurance Stand linked to the arena. Cover is for
 * the arena's next battle: refunded when the player isn't a fighter as it starts, used up by the fighter's death in it
 * (any death inside the arena while it runs), and gone when the battle ends. A death with cover still drops
 * everything; afterwards the player gets copies of what the cover kept: each stack they had both when they bought and
 * when they died comes back whole with the tier's chance, as worn as it was, containers empty, never one with Curse of
 * Vanishing. Copies wait in the player's persisted data and arrive at the respawn.
 *
 * <p>Kept in the arena's type data: {@code insTiers} (the tiers), {@code insCover} (who is covered, with what they
 * carried when they bought), {@code insStands} (linked stands).
 */
public final class ArenaInsurance {
    public static final String TIERS = "insTiers", COVER = "insCover", STANDS = "insStands";
    public static final int MAX_TIERS = 8, MAX_NAME = 20;
    public static final long MAX_PRICE = 1_000_000_000L;
    /** Copies waiting for the respawn, inside the player's {@link Player#PERSISTED_NBT_TAG} so they survive the death. */
    public static final String WAITING = "bsp_region_guard_insured";
    /** How far from the stand a player may be while buying through its screen. */
    private static final double REACH_SQ = 8 * 8;
    public static final String CONTAINERS = "Shulker boxes and bundles come back empty: take them in at your own risk.";
    private static final String[] FIRST_NAMES = {"Bronze", "Silver", "Gold"};
    private static final int[] FIRST_PERCENTS = {25, 50, 100};

    /** A tier: the chance (1 to 100) each covered stack comes back, its price, and whether it is paid in coins (D273, D322). */
    public record Tier(String name, int percent, long price, boolean coins) {
        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("name", name);
            t.putInt("percent", percent);
            t.putLong("price", price);
            t.putBoolean("coins", coins);
            return t;
        }

        static Tier load(CompoundTag t) {
            return new Tier(t.getString("name"), Math.max(1, Math.min(100, t.getInt("percent"))), Math.max(0, t.getLong("price")), t.getBoolean("coins"));
        }

        /** "500 pieces" or "coins worth 1,500 copper". */
        public String priceText() {
            return price == 0 ? "free" : coins ? Prices.worthText(price) : BspCore.money(price);
        }
    }

    /** A player's cover for the arena's next battle (pending) or the running one (active), with what they carried when they bought. */
    public record Cover(UUID player, String name, Tier tier, boolean active, ListTag carried) {
        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("player", player);
            t.putString("name", name);
            t.put("tier", tier.save());
            t.putBoolean("active", active);
            t.put("carried", carried);
            return t;
        }

        static Cover load(CompoundTag t) {
            return new Cover(t.getUUID("player"), t.getString("name"), Tier.load(t.getCompound("tier")), t.getBoolean("active"),
                    t.getList("carried", Tag.TAG_COMPOUND));
        }
    }

    /** Who has a stand's screen open, and which stand: actions only count from near it (D274: no command for players). */
    private record Open(ResourceKey<Level> dimension, BlockPos stand) {
    }

    private static final Map<UUID, Open> OPEN = new HashMap<>();
    /** Covered fighters who just died: their cover, until their drops are known (audit: copies follow what really drops). */
    private record Dying(Tier tier, ListTag carried, String arena) {
    }

    private static final Map<UUID, Dying> DYING = new HashMap<>();

    private ArenaInsurance() {
    }

    // ------------------------------------------------------------------ tiers (admins, D290, D330)

    public static List<Tier> tiers(Region r) {
        List<Tier> out = new ArrayList<>();
        for (Tag t : r.typeData().getList(TIERS, Tag.TAG_COMPOUND)) {
            out.add(Tier.load((CompoundTag) t));
        }
        return out;
    }

    private static void saveTiers(ServerLevel level, RegionStore store, Region r, List<Tier> tiers) {
        ListTag list = new ListTag();
        tiers.forEach(t -> list.add(t.save()));
        if (list.isEmpty()) {
            r.typeData().remove(TIERS);
        } else {
            r.typeData().put(TIERS, list);
        }
        store.touch(r);
        refreshStands(level, r);
    }

    private static RegionEdits.Result fail(String m) {
        return new RegionEdits.Result(false, m);
    }

    private static RegionEdits.Result ok(String m) {
        return new RegionEdits.Result(true, m);
    }

    @Nullable
    private static RegionEdits.Result notArena(Region r) {
        return r.type() != RegionType.ARENA ? fail(r.id() + " is not an arena.") : null;
    }

    /** + TIER: Bronze 25%, Silver 50% and Gold 100% first, then "Tier N" at 50%; free and in pieces until set. */
    public static RegionEdits.Result addTier(ServerLevel level, RegionStore store, Region r) {
        RegionEdits.Result no = notArena(r);
        if (no != null) {
            return no;
        }
        List<Tier> tiers = tiers(r);
        if (tiers.size() >= MAX_TIERS) {
            return fail(r.name() + " has " + MAX_TIERS + " tiers already. Delete one first.");
        }
        String name = null;
        int percent = 50;
        for (int i = 0; i < FIRST_NAMES.length && name == null; i++) {
            if (find(tiers, FIRST_NAMES[i]) < 0) {
                name = FIRST_NAMES[i];
                percent = FIRST_PERCENTS[i];
            }
        }
        for (int n = tiers.size() + 1; name == null; n++) {
            if (find(tiers, "Tier " + n) < 0) {
                name = "Tier " + n;
            }
        }
        tiers.add(new Tier(name, percent, 0, false));
        saveTiers(level, store, r, tiers);
        return ok("Tier " + name + " added to " + r.name() + ": " + percent + "%, free until you set a price.");
    }

    static int find(List<Tier> tiers, String name) {
        for (int i = 0; i < tiers.size(); i++) {
            if (tiers.get(i).name().equalsIgnoreCase(name.trim())) {
                return i;
            }
        }
        return -1;
    }

    /** Why a tier name can't be used, or null. Names hold no {@code |} or {@code ;} (the screens' detail uses them). */
    @Nullable
    static String nameProblem(String name) {
        if (name.isEmpty()) {
            return "Give the tier a name.";
        }
        if (name.length() > MAX_NAME) {
            return "Tier names have at most " + MAX_NAME + " characters.";
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (!(Character.isLetterOrDigit(c) || c == ' ' || c == '_' || c == '-' || c == '\'')) {
                return "Tier names use letters, digits, spaces, _ and -.";
            }
        }
        return null;
    }

    /**
     * Changes tier {@code number} (from 1): {@code name}, {@code percent} (1 to 100), {@code price} (0 and up) or
     * {@code currency} ({@code pieces} or {@code coins}). Cover already bought keeps the tier as it was (D290).
     */
    public static RegionEdits.Result setTier(ServerLevel level, RegionStore store, Region r, int number, String field, String value) {
        RegionEdits.Result no = notArena(r);
        if (no != null) {
            return no;
        }
        List<Tier> tiers = tiers(r);
        if (number < 1 || number > tiers.size()) {
            return fail(r.name() + " has no tier " + number + ".");
        }
        Tier t = tiers.get(number - 1);
        String v = value.trim();
        Tier changed;
        switch (field) {
            case "name" -> {
                String problem = nameProblem(v);
                if (problem != null) {
                    return fail(problem);
                }
                int other = find(tiers, v);
                if (other >= 0 && other != number - 1) {
                    return fail(r.name() + " already has a tier called " + v + ".");
                }
                changed = new Tier(v, t.percent(), t.price(), t.coins());
            }
            case "percent" -> {
                Integer p = number(v.replace("%", ""));
                if (p == null || p < 1 || p > 100) {
                    return fail("The chance is from 1% to 100%.");
                }
                changed = new Tier(t.name(), p, t.price(), t.coins());
            }
            case "price" -> {
                Long p = longNumber(v.replace(",", ""));
                if (p == null || p < 0 || p > MAX_PRICE) {
                    return fail("A price is a whole number from 0 (free) to " + String.format(java.util.Locale.ROOT, "%,d", MAX_PRICE) + ".");
                }
                changed = new Tier(t.name(), t.percent(), p, t.coins());
            }
            case "currency" -> {
                if (!v.equals("pieces") && !v.equals("coins")) {
                    return fail("Pieces or coins.");
                }
                changed = new Tier(t.name(), t.percent(), t.price(), v.equals("coins"));
            }
            default -> {
                return fail("A tier has a name, percent, price and currency.");
            }
        }
        tiers.set(number - 1, changed);
        saveTiers(level, store, r, tiers);
        return ok("Tier " + changed.name() + " of " + r.name() + ": " + changed.percent() + "%, " + changed.priceText() + ".");
    }

    /** DELETE: cover already bought with it stays as it was. */
    public static RegionEdits.Result deleteTier(ServerLevel level, RegionStore store, Region r, int number) {
        RegionEdits.Result no = notArena(r);
        if (no != null) {
            return no;
        }
        List<Tier> tiers = tiers(r);
        if (number < 1 || number > tiers.size()) {
            return fail(r.name() + " has no tier " + number + ".");
        }
        Tier gone = tiers.remove(number - 1);
        saveTiers(level, store, r, tiers);
        return ok("Tier " + gone.name() + " deleted from " + r.name() + ". Cover already bought with it stays.");
    }

    @Nullable
    private static Integer number(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @Nullable
    private static Long longNumber(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ cover

    public static List<Cover> covers(Region r) {
        List<Cover> out = new ArrayList<>();
        for (Tag t : r.typeData().getList(COVER, Tag.TAG_COMPOUND)) {
            out.add(Cover.load((CompoundTag) t));
        }
        return out;
    }

    private static void saveCovers(RegionStore store, Region r, List<Cover> covers) {
        ListTag list = new ListTag();
        covers.forEach(c -> list.add(c.save()));
        if (list.isEmpty()) {
            r.typeData().remove(COVER);
        } else {
            r.typeData().put(COVER, list);
        }
        store.touch(r);
    }

    @Nullable
    public static Cover coverOf(Region r, UUID player) {
        for (Cover c : covers(r)) {
            if (c.player().equals(player)) {
                return c;
            }
        }
        return null;
    }

    private static void putCover(RegionStore store, Region r, Cover cover) {
        List<Cover> covers = covers(r);
        covers.removeIf(c -> c.player().equals(cover.player()));
        covers.add(cover);
        saveCovers(store, r, covers);
    }

    private static void removeCover(RegionStore store, Region r, UUID player) {
        List<Cover> covers = covers(r);
        if (covers.removeIf(c -> c.player().equals(player))) {
            saveCovers(store, r, covers);
        }
    }

    /** What the player carries now: armour, offhand, hotbar and inventory, each stack saved. */
    static ListTag carried(Player p) {
        ListTag out = new ListTag();
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty()) {
                out.add(s.save(new CompoundTag()));
            }
        }
        return out;
    }

    /** Why this player can't buy cover in this arena now, or null. A fighter in its running battle buys for the next one later. */
    @Nullable
    public static String buyRefusal(ServerPlayer p, Region r) {
        if (Raids.isExtraction(r)) {
            return "There's no insurance in extraction raids: your own gear waits safe in the locker."; // D397
        }
        Arenas.Battle b = Arenas.battle(r);
        if (b != null && b.fighting(p.getUUID())) {
            return "You're fighting in this battle. Buy cover for the next one when it's over.";
        }
        return null;
    }

    /**
     * BUY: pays for tier {@code index} (from 0) and covers the player for the arena's next battle with what they carry
     * now. Another tier already bought is replaced and paid back in full (D324). {@code tierName} must still be that
     * tier's name, so a screen opened before an admin's change buys nothing unexpected. {@code then} runs on the server
     * thread once the money is settled (pieces may take a database round trip).
     */
    public static void buy(ServerPlayer p, Region r, int index, String tierName, Consumer<RegionEdits.Result> then) {
        buy(p, r, index, tierName, -1, -1, null, then);
    }

    /** As above; with {@code price} 0 or more, also the price, chance and currency the player's screen showed (audit). */
    public static void buy(ServerPlayer p, Region r, int index, String tierName, long price, int percent, @Nullable Boolean coins,
                           Consumer<RegionEdits.Result> then) {
        if (r.type() != RegionType.ARENA) {
            then.accept(fail(ArenaViewers.GONE));
            return;
        }
        List<Tier> tiers = tiers(r);
        if (index < 0 || index >= tiers.size() || !tiers.get(index).name().equals(tierName)
                || price >= 0 && (tiers.get(index).price() != price || tiers.get(index).percent() != percent || coins != null && tiers.get(index).coins() != coins)) {
            then.accept(fail("The tiers here just changed. Look again before you buy."));
            return;
        }
        String why = buyRefusal(p, r);
        if (why != null) {
            then.accept(fail(why));
            return;
        }
        Tier t = tiers.get(index);
        Cover old = coverOf(r, p.getUUID());
        if (old != null && old.active()) {
            then.accept(fail("Your cover is in use in this battle."));
            return;
        }
        if (old != null && old.tier().equals(t)) {
            then.accept(fail("You already have " + t.name() + " cover for the next battle in " + r.name() + "."));
            return;
        }
        ResourceKey<Level> dim = r.dimension();
        String id = r.id();
        pay(p, t, "Arena insurance: " + t.name() + " in " + r.name(), paid -> {
            if (!paid) {
                then.accept(fail(t.coins()
                        ? "You need " + t.priceText() + " in your inventory; you carry " + Prices.worthText(BspCore.coinWorth(p)) + ". Nothing was bought."
                        : "You need " + t.priceText() + "; " + Prices.holding(p, null) + ". Nothing was bought."));
                return;
            }
            ServerLevel lv = p.server.getLevel(dim);
            RegionStore store = lv == null ? null : RegionStore.get(lv);
            Region now = store == null ? null : store.get(id);
            if (now == null || now.type() != RegionType.ARENA) { // gone while the bank answered
                refund(p.server, p.getUUID(), t, "Arena insurance refund: the arena is gone");
                then.accept(fail(ArenaViewers.GONE + " Your money was paid back."));
                return;
            }
            Cover before = coverOf(now, p.getUUID());
            Arenas.Battle running = Arenas.battle(now);
            if (before != null && before.active() || running != null && running.fighting(p.getUUID())) {
                // audit: the bank answered after this arena's battle started; the cover in use stays, the money goes back
                refund(p.server, p.getUUID(), t, "Arena insurance refund: the battle started first");
                then.accept(fail("The battle started before your payment went through. Your money was paid back."));
                return;
            }
            if (before != null && !before.active()) {
                refund(p.server, p.getUUID(), before.tier(), "Arena insurance refund: " + before.tier().name() + " replaced");
            }
            putCover(store, now, new Cover(p.getUUID(), p.getGameProfile().getName(), t, false, carried(p)));
            String replaced = before != null && !before.active() ? " Your " + before.tier().name() + " cover was paid back." : "";
            then.accept(ok("Covered: " + t.name() + " (" + t.percent() + "% per stack) for the next battle in " + now.name() + "."
                    + replaced + " Only what you carry now can come back. " + CONTAINERS));
        });
    }

    /** CANCEL: until the battle starts, the cover goes and the money comes back in full (D323). */
    public static RegionEdits.Result cancel(ServerPlayer p, Region r) {
        Cover c = coverOf(r, p.getUUID());
        if (c == null) {
            return fail("You have no cover here.");
        }
        if (c.active()) {
            return fail("Your cover is in use in this battle.");
        }
        removeCover(RegionStore.get(p.serverLevel()), r, p.getUUID());
        refund(p.server, p.getUUID(), c.tier(), "Arena insurance cancelled: " + c.tier().name());
        return ok("Your " + c.tier().name() + " cover was cancelled and " + c.tier().priceText() + " paid back.");
    }

    private static void pay(ServerPlayer p, Tier t, String reason, Consumer<Boolean> then) {
        if (t.price() <= 0) {
            then.accept(true);
        } else if (t.coins()) {
            then.accept(BspCore.payCoins(p, t.price()));
        } else {
            try {
                BspCore.charge(p, t.price(), reason, then);
            } catch (RuntimeException e) {
                BSPRegionGuard.LOGGER.warn("Charging {} for {} failed: {}", p.getGameProfile().getName(), reason, e.toString());
                then.accept(false);
            }
        }
    }

    /** Pays a tier's price back: pieces to the bank (works offline), coins into the inventory or at the next login. */
    static void refund(MinecraftServer server, UUID player, Tier t, String reason) {
        if (t.price() <= 0) {
            return;
        }
        if (t.coins()) {
            PendingCoins.refund(server, player, t.price());
        } else {
            BspCore.credit(server, player, t.price(), reason, done -> {
                if (!done) {
                    BSPRegionGuard.LOGGER.error("Refunding {} pieces to {} failed ({})", t.price(), player, reason);
                }
            });
        }
    }

    // ------------------------------------------------------------------ battles (D288, D329)

    /** The arena is removed or stops being an arena: every cover bought for it is paid back (audit). */
    public static void refundAll(MinecraftServer server, RegionStore store, Region r, String why) {
        List<Cover> covers = covers(r);
        if (covers.isEmpty()) {
            return;
        }
        for (Cover c : covers) {
            refund(server, c.player(), c.tier(), "Arena insurance refund: " + why);
            ServerPlayer online = Arenas.online(server, c.player());
            if (online != null) {
                online.sendSystemMessage(Component.literal("Your " + c.tier().name() + " cover for " + r.name() + " was paid back: " + why + "."));
            }
        }
        saveCovers(store, r, new ArrayList<>());
    }

    /** A battle starts: the fighters' cover goes live; anyone else's is paid back (D288). */
    public static void battleStarted(ServerLevel level, RegionStore store, Region r, Set<UUID> fighters) {
        List<Cover> covers = covers(r);
        if (covers.isEmpty()) {
            return;
        }
        List<Cover> kept = new ArrayList<>();
        for (Cover c : covers) {
            if (c.active()) {
                continue; // left from an earlier battle: gone
            }
            if (fighters.contains(c.player())) {
                kept.add(new Cover(c.player(), c.name(), c.tier(), true, c.carried()));
            } else {
                refund(level.getServer(), c.player(), c.tier(), "Arena insurance refund: not in the battle in " + r.name());
                ServerPlayer online = Arenas.online(level.getServer(), c.player());
                if (online != null) {
                    online.sendSystemMessage(Component.literal("The battle in " + r.name() + " started without you: your " + c.tier().name()
                            + " cover was paid back (" + c.tier().priceText() + ")."));
                }
            }
        }
        saveCovers(store, r, kept);
    }

    /** A battle ended (or the server started after a crash): cover that was in use is gone, used or not (D329). */
    public static void battleEnded(RegionStore store, Region r) {
        List<Cover> covers = covers(r);
        if (covers.removeIf(Cover::active)) {
            saveCovers(store, r, covers);
        }
    }

    // ------------------------------------------------------------------ deaths and copies (D275, D289, D325 to D328)

    /** What a death gave back: the copies, and how many stacks were covered (had at the purchase and at the death). */
    public record Payout(List<ItemStack> copies, int covered) {
    }

    /**
     * A fighter with cover died inside the arena during its battle (Arenas.onDeath, before the drops): the cover is
     * used up and the copies wait for the respawn. With keepInventory on nothing dropped, so nothing is copied.
     */
    public static void onFighterDeath(ServerPlayer p, Region r) {
        Cover c = coverOf(r, p.getUUID());
        if (c == null || !c.active()) {
            return;
        }
        removeCover(RegionStore.get(p.serverLevel()), r, p.getUUID());
        DYING.put(p.getUUID(), new Dying(c.tier(), c.carried(), r.name()));
    }

    /**
     * The player's drops are known (LivingDropsEvent, early, before graves take them): the copies are worked out from
     * what really drops, so items a mod keeps on death (soulbound) are never copied, and a death a mod cancels (or
     * keepInventory) gives nothing. Public for tests.
     */
    public static void settle(ServerPlayer p, List<ItemStack> drops) {
        Dying d = DYING.remove(p.getUUID());
        if (d == null) {
            return;
        }
        Payout out = copies(d.carried(), drops, d.tier().percent(), p.getRandom());
        CompoundTag waiting = new CompoundTag();
        waiting.putString("arena", d.arena());
        waiting.putString("tier", d.tier().name());
        waiting.putInt("covered", out.covered());
        ListTag items = new ListTag();
        out.copies().forEach(s -> items.add(s.save(new CompoundTag())));
        waiting.put("items", items);
        CompoundTag persisted = p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        ListTag all = persisted.getList(WAITING, Tag.TAG_COMPOUND);
        all.add(waiting);
        persisted.put(WAITING, all);
        p.getPersistentData().put(Player.PERSISTED_NBT_TAG, persisted);
    }

    /**
     * The copies a death gives back. Each stack on the player at the death that they also had at the purchase (same
     * item, enchantments and name, wear ignored: D326) is covered for at most the count they had then; it comes back
     * whole with {@code percent} chance (D325), as worn as it is now, containers emptied (D327), never with Curse of
     * Vanishing (D330).
     */
    public static Payout copies(ListTag carried, List<ItemStack> now, int percent, RandomSource random) {
        List<ItemStack> keys = new ArrayList<>();
        List<Integer> left = new ArrayList<>();
        for (Tag t : carried) {
            ItemStack s = ItemStack.of((CompoundTag) t);
            if (s.isEmpty()) {
                continue;
            }
            ItemStack k = key(s);
            int at = indexOf(keys, k);
            if (at < 0) {
                keys.add(k);
                left.add(s.getCount());
            } else {
                left.set(at, left.get(at) + s.getCount());
            }
        }
        List<ItemStack> out = new ArrayList<>();
        int covered = 0;
        for (ItemStack s : now) {
            if (s.isEmpty() || EnchantmentHelper.hasVanishingCurse(s) || coin(s)) {
                continue; // audit: Shatter Coins are money, never copied (D374)
            }
            int at = indexOf(keys, key(s));
            if (at < 0 || left.get(at) <= 0) {
                continue; // picked up in the arena, or more than they had: never covered
            }
            int n = Math.min(s.getCount(), left.get(at));
            left.set(at, left.get(at) - n);
            covered++;
            if (random.nextInt(100) < percent) {
                ItemStack copy = s.copyWithCount(n);
                empty(copy);
                out.add(copy);
            }
        }
        return new Payout(out, covered);
    }

    /** BSP-Core's Shatter Coins ({@code bsp_core:<tier>_shatter_coin}). */
    static boolean coin(ItemStack s) {
        var id = net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(s.getItem());
        return id != null && id.getNamespace().equals("bsp_core") && id.getPath().endsWith("_shatter_coin");
    }

    private static int indexOf(List<ItemStack> keys, ItemStack k) {
        for (int i = 0; i < keys.size(); i++) {
            if (ItemStack.isSameItemSameTags(keys.get(i), k)) {
                return i;
            }
        }
        return -1;
    }

    /** One of the stack with no wear and no container contents: what "the same item" compares (D326). */
    static ItemStack key(ItemStack s) {
        ItemStack k = s.copyWithCount(1);
        CompoundTag t = k.getTag();
        if (t != null) {
            t = t.copy();
            t.remove("Damage");
            t.remove("RepairCost");
            t.remove("Items");
            if (t.contains("BlockEntityTag", Tag.TAG_COMPOUND)) { // audit: a shield's or banner's pattern still counts
                CompoundTag be = t.getCompound("BlockEntityTag").copy();
                be.remove("Items");
                be.remove("Bees");
                if (be.isEmpty()) {
                    t.remove("BlockEntityTag");
                } else {
                    t.put("BlockEntityTag", be);
                }
            }
            k.setTag(t.isEmpty() ? null : t);
        }
        return k;
    }

    /** A shulker box's or bundle's contents taken out (D327). */
    static void empty(ItemStack s) {
        CompoundTag t = s.getTag();
        if (t == null) {
            return;
        }
        t.remove("Items"); // bundles
        if (t.contains("BlockEntityTag", Tag.TAG_COMPOUND)) {
            CompoundTag be = t.getCompound("BlockEntityTag");
            be.remove("Items");
            be.remove("Bees");
            if (be.isEmpty()) {
                t.remove("BlockEntityTag");
            }
        }
        if (t.isEmpty()) {
            s.setTag(null);
        }
    }

    /** At the respawn (and a login, after a crash between death and respawn): the copies go in, the rest drops at their feet (D328). */
    public static void deliver(ServerPlayer p) {
        if (p.isDeadOrDying()) {
            return;
        }
        CompoundTag persisted = p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        if (!persisted.contains(WAITING)) {
            return;
        }
        ListTag all = persisted.getList(WAITING, Tag.TAG_COMPOUND);
        persisted.remove(WAITING);
        p.getPersistentData().put(Player.PERSISTED_NBT_TAG, persisted);
        for (Tag t : all) {
            CompoundTag w = (CompoundTag) t;
            ListTag items = w.getList("items", Tag.TAG_COMPOUND);
            for (Tag it : items) {
                ItemStack s = ItemStack.of((CompoundTag) it);
                if (!s.isEmpty() && !p.getInventory().add(s) && !s.isEmpty()) {
                    p.drop(s, false);
                }
            }
            int covered = w.getInt("covered");
            p.sendSystemMessage(Component.literal(covered == 0
                    ? "Insurance (" + w.getString("tier") + ", " + w.getString("arena") + "): nothing you carried when you bought it was still on you."
                    : "Insurance (" + w.getString("tier") + ", " + w.getString("arena") + "): " + items.size() + " of " + covered
                    + (covered == 1 ? " stack" : " stacks") + " came back."));
        }
        p.inventoryMenu.broadcastChanges();
    }

    public static void onDrops(net.minecraftforge.event.entity.living.LivingDropsEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && DYING.containsKey(p.getUUID())) {
            List<ItemStack> drops = new ArrayList<>();
            for (net.minecraft.world.entity.item.ItemEntity e : event.getDrops()) {
                drops.add(e.getItem());
            }
            settle(p, drops);
        }
    }

    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            DYING.remove(p.getUUID()); // a death whose drops never came (cancelled, keepInventory): nothing to copy
            deliver(p);
        }
    }

    public static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && !PendingCoins.waitsForRestore()) { // with InventorySync: after its restore (audit)
            deliver(p);
        }
    }

    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        OPEN.remove(event.getEntity().getUUID());
    }

    // ------------------------------------------------------------------ Insurance Stands (D274, D288, D331)

    /** A right-click on a stand: admins with the wand link it, everyone else gets the shop. */
    public static void use(ServerPlayer player, ServerLevel level, BlockPos controller) {
        if (!(level.getBlockEntity(controller) instanceof InsuranceStandBlockEntity be)) {
            return;
        }
        boolean admin = RegionSync.mayEdit(player);
        if (admin && player.getMainHandItem().is(ModItems.REGION_WAND.get())) {
            player.displayClientMessage(Component.literal(link(level, controller, be).message()), false);
            return;
        }
        if (be.arena().isEmpty()) {
            player.displayClientMessage(Component.literal("This stand isn't linked to an arena yet."
                    + (admin ? " Link it to an arena: right-click it with the Region Wand." : "")), true);
            return;
        }
        Region r = ArenaViewers.arena(level, be.arena());
        if (r == null) {
            player.displayClientMessage(Component.literal(ArenaViewers.GONE), true);
            return;
        }
        OPEN.put(player.getUUID(), new Open(level.dimension(), controller.immutable()));
        RegionNetwork.sendTo(player, InsuranceShopPacket.open(player, r));
    }

    /** The arena of the stand whose screen this player has open, if they are still near it; null otherwise. */
    @Nullable
    public static Region openArena(ServerPlayer player, String dimension, String arenaId) {
        Open o = OPEN.get(player.getUUID());
        if (o == null || !o.dimension().location().toString().equals(dimension) || player.level().dimension() != o.dimension()
                || player.distanceToSqr(o.stand().getX() + 0.5, o.stand().getY() + 0.5, o.stand().getZ() + 0.5) > REACH_SQ) {
            return null;
        }
        ServerLevel level = player.server.getLevel(o.dimension());
        if (level == null || !(level.getBlockEntity(o.stand()) instanceof InsuranceStandBlockEntity be) || !be.arena().equals(arenaId)) {
            return null;
        }
        return ArenaViewers.arena(level, arenaId);
    }

    public static void closed(ServerPlayer player) {
        OPEN.remove(player.getUUID());
    }

    /** Links a stand to the nearest arena of its world, then the next on each click (D288). */
    public static RegionEdits.Result link(ServerLevel level, BlockPos controller, InsuranceStandBlockEntity be) {
        List<Region> arenas = ArenaViewers.arenasByDistance(level, controller);
        if (arenas.isEmpty()) {
            return fail("No arenas in this world yet.");
        }
        RegionStore store = RegionStore.get(level);
        Region next = ArenaViewers.nextArena(arenas, be.arena());
        ArenaViewers.removeSpot(store, ArenaViewers.arena(level, be.arena()), STANDS, controller);
        be.setArena(next.id());
        ArenaViewers.addSpot(store, next, STANDS, controller);
        int n = tiers(next).size();
        return ok("Insurance Stand linked to " + next.name() + " (" + (n == 1 ? "1 tier" : n + " tiers") + ")."
                + (arenas.size() > 1 ? " Right-click again with the wand for the next arena." : ""));
    }

    /** The stand whose controller was at {@code pos} is gone: its arena forgets it. */
    public static void unlinkStand(ServerLevel level, BlockPos pos, String arenaId) {
        ArenaViewers.removeSpot(RegionStore.get(level), ArenaViewers.arena(level, arenaId), STANDS, pos);
    }

    /** The stands' screens show the tiers: sent again when they change. */
    public static void refreshStands(ServerLevel level, Region r) {
        for (BlockPos pos : ArenaViewers.spots(r, STANDS)) {
            if (level.isLoaded(pos) && level.getBlockEntity(pos) instanceof InsuranceStandBlockEntity be) {
                be.refresh();
            }
        }
    }

    /** A renamed arena keeps its stands. */
    public static void renamed(ServerLevel level, String oldId, Region now) {
        for (BlockPos pos : ArenaViewers.spots(now, STANDS)) {
            if (level.getBlockEntity(pos) instanceof InsuranceStandBlockEntity be && be.arena().equals(oldId)) {
                be.setArena(now.id());
            }
        }
    }

    /** Only admins place a stand, never inside an arena (D274). */
    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getPlacedBlock().getBlock() instanceof InsuranceStandBlock) || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        String why = null;
        if (!(event.getEntity() instanceof ServerPlayer sp) || !RegionSync.mayEdit(sp)) {
            why = "Only admins place Insurance Stands.";
        } else {
            Region in = ArenaViewers.arenaAt(level, event.getPos());
            if (in != null) {
                why = "Insurance Stands stand outside arenas, and this is inside " + in.name() + ".";
            }
        }
        if (why != null) {
            event.setCanceled(true);
            if (event.getEntity() instanceof Player p) {
                p.displayClientMessage(Component.literal(why), true);
            }
        } else if (event.getEntity() instanceof Player p) {
            p.displayClientMessage(Component.literal("Link it to an arena: right-click it with the Region Wand."), true);
        }
    }

    /** Only admins break a stand. */
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (event.getState().getBlock() instanceof InsuranceStandBlock && (!(event.getPlayer() instanceof ServerPlayer sp) || !RegionSync.mayEdit(sp))) {
            event.setCanceled(true);
            event.getPlayer().displayClientMessage(Component.literal("Only admins break Insurance Stands."), true);
        }
    }

    /** "2 stands, 3 covered" for the info line. */
    public static String line(Region r) {
        int t = tiers(r).size(), s = ArenaViewers.spots(r, STANDS).size(), c = covers(r).size();
        return (t == 1 ? "1 tier" : t + " tiers") + ", " + (s == 1 ? "1 stand" : s + " stands") + ", " + c + " covered";
    }

    public static void clearAll() {
        OPEN.clear();
    }
}
