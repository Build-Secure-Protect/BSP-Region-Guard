package com.mrgregles.bsp_region_guard.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Server to client: one page of a player's stash at the Stash block {@code stash} (12C "stash and record", D447 to D449, X4). The stacks shown with their
 * place in the stash ({@code index}, which a take sends back), how many match the search, the stash's whole size, the page
 * and pages, the search and sort it was built for, the raid record (RaidStore's record keys; {@code last} in epoch
 * milliseconds, 0 for never), and the answer to the last action. {@code open}: a Stash was clicked.
 */
public record StashPacket(boolean open, net.minecraft.core.BlockPos stash, List<Entry> entries, int matching, int size, int page, int pages, String query, String sort,
                          long raids, long gotOut, long extracted, long lost, long kills, long last, String answer, boolean ok) {
    public static final int PAGE = 54;

    public record Entry(int index, ItemStack stack) {
    }

    public static void encode(StashPacket m, FriendlyByteBuf buf) {
        buf.writeBoolean(m.open);
        buf.writeBlockPos(m.stash);
        buf.writeVarInt(Math.min(PAGE, m.entries.size()));
        for (int i = 0; i < m.entries.size() && i < PAGE; i++) {
            buf.writeVarInt(m.entries.get(i).index);
            buf.writeItem(m.entries.get(i).stack);
        }
        buf.writeVarInt(m.matching);
        buf.writeVarInt(m.size);
        buf.writeVarInt(m.page);
        buf.writeVarInt(m.pages);
        buf.writeUtf(m.query, 64);
        buf.writeUtf(m.sort, 16);
        buf.writeVarLong(m.raids);
        buf.writeVarLong(m.gotOut);
        buf.writeVarLong(m.extracted);
        buf.writeVarLong(m.lost);
        buf.writeVarLong(m.kills);
        buf.writeLong(m.last);
        buf.writeUtf(m.answer, 512);
        buf.writeBoolean(m.ok);
    }

    public static StashPacket decode(FriendlyByteBuf buf) {
        boolean open = buf.readBoolean();
        net.minecraft.core.BlockPos stash = buf.readBlockPos();
        int n = buf.readVarInt();
        if (n < 0 || n > PAGE) {
            throw new IllegalArgumentException("too many stash entries: " + n);
        }
        List<Entry> entries = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            entries.add(new Entry(buf.readVarInt(), buf.readItem()));
        }
        return new StashPacket(open, stash, entries, buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readUtf(64), buf.readUtf(16),
                buf.readVarLong(), buf.readVarLong(), buf.readVarLong(), buf.readVarLong(), buf.readVarLong(), buf.readLong(), buf.readUtf(512), buf.readBoolean());
    }

    public static void handle(StashPacket msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.mrgregles.bsp_region_guard.client.StashScreen.receive(msg)));
        ctx.get().setPacketHandled(true);
    }
}
