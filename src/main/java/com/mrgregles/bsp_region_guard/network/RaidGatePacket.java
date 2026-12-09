package com.mrgregles.bsp_region_guard.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Server to client: a Raid Gate's screen (18A "gear cards", D417, D421, X4). The gate, its arena, the raid's state
 * ({@code open} for sign-ups, {@code starting}, {@code running}), seconds to the start (the warning or auto start; -1 for
 * none), seconds left of a running raid, who has signed up, the raid's length, whether this player is signed up (here, or
 * for {@code elsewhere}), their waiting kit (name and items) and pack (name and slots) from BSP-Core, the stash's size,
 * and the answer to their last action. {@code open}: a gate was clicked; otherwise an open gate screen takes it.
 */
public record RaidGatePacket(boolean open, BlockPos gate, String arena, String state, int startsIn, int secondsLeft, int signed, int min, int max, int length,
                             boolean signedUp, String elsewhere, String kit, List<ItemStack> kitItems, String pack, int packSlots, int baseSlots, int stash,
                             String answer, boolean ok) {
    public static final int MAX_KIT_ITEMS = 41;

    public static void encode(RaidGatePacket m, FriendlyByteBuf buf) {
        buf.writeBoolean(m.open);
        buf.writeBlockPos(m.gate);
        buf.writeUtf(m.arena, 128);
        buf.writeUtf(m.state, 16);
        buf.writeInt(m.startsIn);
        buf.writeInt(m.secondsLeft);
        buf.writeVarInt(m.signed);
        buf.writeVarInt(m.min);
        buf.writeVarInt(m.max);
        buf.writeVarInt(m.length);
        buf.writeBoolean(m.signedUp);
        buf.writeUtf(m.elsewhere, 128);
        buf.writeUtf(m.kit, 64);
        buf.writeVarInt(Math.min(MAX_KIT_ITEMS, m.kitItems.size()));
        for (int i = 0; i < m.kitItems.size() && i < MAX_KIT_ITEMS; i++) {
            buf.writeItem(m.kitItems.get(i));
        }
        buf.writeUtf(m.pack, 64);
        buf.writeVarInt(m.packSlots);
        buf.writeVarInt(m.baseSlots);
        buf.writeVarInt(m.stash);
        buf.writeUtf(m.answer, 512);
        buf.writeBoolean(m.ok);
    }

    public static RaidGatePacket decode(FriendlyByteBuf buf) {
        boolean open = buf.readBoolean();
        BlockPos gate = buf.readBlockPos();
        String arena = buf.readUtf(128), state = buf.readUtf(16);
        int startsIn = buf.readInt(), secondsLeft = buf.readInt(), signed = buf.readVarInt(), min = buf.readVarInt(), max = buf.readVarInt(), length = buf.readVarInt();
        boolean signedUp = buf.readBoolean();
        String elsewhere = buf.readUtf(128), kit = buf.readUtf(64);
        int n = buf.readVarInt();
        if (n < 0 || n > MAX_KIT_ITEMS) {
            throw new IllegalArgumentException("too many kit items: " + n);
        }
        List<ItemStack> items = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            items.add(buf.readItem());
        }
        return new RaidGatePacket(open, gate, arena, state, startsIn, secondsLeft, signed, min, max, length, signedUp, elsewhere, kit, items,
                buf.readUtf(64), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readUtf(512), buf.readBoolean());
    }

    public static void handle(RaidGatePacket msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.mrgregles.bsp_region_guard.client.RaidGateScreen.receive(msg)));
        ctx.get().setPacketHandled(true);
    }
}
