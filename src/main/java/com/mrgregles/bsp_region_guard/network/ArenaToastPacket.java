package com.mrgregles.bsp_region_guard.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Server to client: an arena event's toast (look 21C, D481): a title ("CRIMSON PIT · 5 MIN"), the line ("extraction raid,
 * starting on Frostwarf in 5 minutes"), a hint ("Sign up at a Raid Gate", or empty) and whether it is red (started).
 */
public record ArenaToastPacket(String title, String line, String hint, boolean red) {
    public static void encode(ArenaToastPacket m, FriendlyByteBuf buf) {
        buf.writeUtf(m.title, 128);
        buf.writeUtf(m.line, 256);
        buf.writeUtf(m.hint, 128);
        buf.writeBoolean(m.red);
    }

    public static ArenaToastPacket decode(FriendlyByteBuf buf) {
        return new ArenaToastPacket(buf.readUtf(128), buf.readUtf(256), buf.readUtf(128), buf.readBoolean());
    }

    public static void handle(ArenaToastPacket msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.mrgregles.bsp_region_guard.client.ArenaToast.show(msg)));
        ctx.get().setPacketHandled(true);
    }
}
