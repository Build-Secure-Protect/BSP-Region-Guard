package com.mrgregles.bsp_region_guard.arena;

import com.mrgregles.bsp_region_guard.block.RaidBlocks;
import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.network.RaidScreenActionPacket;
import com.mrgregles.bsp_region_guard.network.RegionNetwork;
import com.mrgregles.bsp_region_guard.network.StashPacket;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * The stash screen's server side (12C "stash and record", X4, D447 to D449): a page of 54 stacks at a time, searched by
 * item name or id and sorted NEWEST, OLDEST or NAME; a click takes one stack (whatever fits; the rest stays in place);
 * TAKE ALL takes every stack the search shows, oldest first, until the inventory is full. Take only (D396). Every action
 * needs the player within {@link RaidGates#REACH} of a Stash.
 */
public final class RaidStash {
    public static final List<String> SORTS = List.of("newest", "oldest", "name");

    private RaidStash() {
    }

    /** A Stash was clicked: its screen opens on the first page, newest first. */
    public static void open(ServerPlayer p, BlockPos stash) {
        RegionNetwork.sendTo(p, page(p.server, p.getUUID(), stash, "", "newest", 0, true, "", true));
    }

    /** A stack of the stash with its place in the stash (oldest first, from 0). */
    public record Indexed(int index, ItemStack stack) {
    }

    /** The stacks matching {@code query} (name or id, any case; empty for all), in {@code sort} order. Public for tests. */
    public static List<Indexed> matching(MinecraftServer server, UUID id, String query, String sort) {
        List<ItemStack> all = RaidStore.stashAsSaved(server, id); // the saved indexes, which takes use (audit X7)
        String q = query.trim().toLowerCase(Locale.ROOT);
        List<Indexed> out = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            ItemStack s = all.get(i);
            if (s.isEmpty()) {
                continue; // can't be read: never shown, never taken
            }
            if (q.isEmpty() || s.getHoverName().getString().toLowerCase(Locale.ROOT).contains(q) || itemId(s).contains(q)) {
                out.add(new Indexed(i, s));
            }
        }
        switch (sort) {
            case "oldest" -> {
            }
            case "name" -> out.sort(Comparator.comparing((Indexed x) -> x.stack().getHoverName().getString().toLowerCase(Locale.ROOT)).thenComparingInt(Indexed::index));
            default -> java.util.Collections.reverse(out); // newest first
        }
        return out;
    }

    private static String itemId(ItemStack s) {
        var key = ForgeRegistries.ITEMS.getKey(s.getItem());
        return key == null ? "" : key.toString();
    }

    /** One page for the screen. Public for tests. */
    public static StashPacket page(MinecraftServer server, UUID id, BlockPos stash, String query, String sort, int page, boolean open, String answer, boolean ok) {
        String s = SORTS.contains(sort) ? sort : "newest";
        List<Indexed> all = matching(server, id, query, s);
        int pages = Math.max(1, (all.size() + StashPacket.PAGE - 1) / StashPacket.PAGE);
        int at = Math.max(0, Math.min(page, pages - 1));
        List<StashPacket.Entry> entries = new ArrayList<>();
        for (int i = at * StashPacket.PAGE; i < all.size() && i < (at + 1) * StashPacket.PAGE; i++) {
            entries.add(new StashPacket.Entry(all.get(i).index(), forScreen(all.get(i).stack())));
        }
        CompoundTag rec = RaidStore.record(server, id);
        String text = answer.length() > 500 ? answer.substring(0, 497) + "..." : answer;
        return new StashPacket(open, stash, entries, all.size(), RaidStore.stashSize(server, id), at, pages, query.length() > 64 ? query.substring(0, 64) : query, s,
                rec.getLong(RaidStore.RAIDS), rec.getLong(RaidStore.GOT_OUT), rec.getLong(RaidStore.EXTRACTED), rec.getLong(RaidStore.LOST),
                rec.getLong(RaidStore.KILLS), rec.getLong(RaidStore.LAST), text, ok);
    }

    /** The most a stack may take in the stash's packet: 54 of them stay well under the channel's limit (audit X7). */
    static final int MAX_STACK_BYTES = 16 * 1024;

    /**
     * The stack as the screen gets it: as it is, or, when its NBT is heavy (a shulker box full of books), the item, count
     * and name only. Taking it still takes the real stack by its index. Public for tests.
     */
    public static ItemStack forScreen(ItemStack s) {
        if (!s.hasTag()) {
            return s;
        }
        net.minecraft.network.FriendlyByteBuf buf = new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        try {
            buf.writeItem(s);
            if (buf.readableBytes() <= MAX_STACK_BYTES) {
                return s;
            }
        } finally {
            buf.release();
        }
        ItemStack light = new ItemStack(s.getItem(), s.getCount());
        if (s.hasCustomHoverName()) {
            light.setHoverName(s.getHoverName());
        }
        return light;
    }

    /** Whether the player stands near the Stash at {@code pos}. */
    static boolean near(ServerPlayer p, BlockPos pos) {
        ServerLevel level = p.serverLevel();
        return level.isLoaded(pos) && level.getBlockState(pos).getBlock() instanceof RaidBlocks.Stash
                && p.distanceToSqr(pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5) <= RaidGates.REACH * RaidGates.REACH;
    }

    /**
     * {@code page}, {@code take} or {@code all} from the screen (see {@link RaidScreenActionPacket}); the screen gets the page
     * again with the answer. Public for tests: returns the result, null when refused unseen (not near a Stash).
     */
    public static RegionEdits.Result action(ServerPlayer p, BlockPos stash, String action, String a, String b) {
        if (!near(p, stash)) {
            return null;
        }
        String[] sp = b.trim().split("\\s+");
        String sort = "newest";
        int page = 0;
        String query = a;
        RegionEdits.Result res = new RegionEdits.Result(true, "");
        switch (action) {
            case RaidScreenActionPacket.PAGE -> {
                sort = sp.length > 0 && !sp[0].isEmpty() ? sp[0] : sort;
                page = sp.length > 1 ? number(sp[1], 0) : 0;
            }
            case RaidScreenActionPacket.TAKE -> {
                // b = "index item count sort page": the screen sends its sort and page too, so the answer shows the same page
                res = take(p, number(sp[0], -1), sp.length > 1 ? sp[1] : "", sp.length > 2 ? number(sp[2], -1) : -1);
                sort = sp.length > 3 ? sp[3] : sort;
                page = sp.length > 4 ? number(sp[4], 0) : 0;
            }
            case RaidScreenActionPacket.ALL -> {
                res = takeAll(p, a);
                sort = sp.length > 0 && !sp[0].isEmpty() ? sp[0] : sort;
            }
            default -> {
                return null;
            }
        }
        RegionNetwork.sendTo(p, page(p.server, p.getUUID(), stash, query, sort, page, false, res.message(), res.ok()));
        return res;
    }

    private static int number(String s, int or) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return or;
        }
    }

    /**
     * Takes stack {@code index} into the inventory, if it is still the {@code item} and {@code count} the screen showed.
     * What doesn't fit stays in the stash where it was. Public for tests.
     */
    public static RegionEdits.Result take(ServerPlayer p, int index, String item, int count) {
        MinecraftServer server = p.server;
        List<ItemStack> all = RaidStore.stashAsSaved(server, p.getUUID());
        if (index < 0 || index >= all.size() || all.get(index).isEmpty() || !itemId(all.get(index)).equals(item) || all.get(index).getCount() != count) {
            return new RegionEdits.Result(false, "Your stash changed. Here it is again.");
        }
        ItemStack s = RaidStore.takeFromStash(server, p.getUUID(), index);
        int had = s.getCount();
        p.getInventory().add(s);
        if (!s.isEmpty()) {
            RaidStore.putBackInStash(server, p.getUUID(), index, s);
        }
        p.inventoryMenu.broadcastChanges();
        if (s.getCount() == had) {
            return new RegionEdits.Result(false, "Your inventory is full.");
        }
        return new RegionEdits.Result(true, s.isEmpty() ? "" : "Took " + (had - s.getCount()) + "; the rest didn't fit.");
    }

    /** TAKE ALL: every stack the search shows, oldest first, until the inventory is full. Public for tests. */
    public static RegionEdits.Result takeAll(ServerPlayer p, String query) {
        MinecraftServer server = p.server;
        List<Indexed> want = matching(server, p.getUUID(), query, "oldest");
        int took = 0, left = 0, gone = 0;
        for (Indexed x : want) { // oldest first; a stack taken whole moves the later ones up by one
            int at = x.index() - gone;
            ItemStack s = RaidStore.takeFromStash(server, p.getUUID(), at);
            int had = s.getCount();
            p.getInventory().add(s);
            if (s.isEmpty()) {
                gone++;
            } else {
                RaidStore.putBackInStash(server, p.getUUID(), at, s);
                left++;
            }
            if (s.getCount() < had) {
                took++;
            }
        }
        p.inventoryMenu.broadcastChanges();
        if (want.isEmpty()) {
            return new RegionEdits.Result(false, "Nothing to take.");
        }
        return new RegionEdits.Result(took > 0, took == 0 ? "Your inventory is full." : "Took " + took + (took == 1 ? " stack" : " stacks")
                + (left > 0 ? "; " + left + " didn't fit." : "."));
    }
}
