package com.mrgregles.bsp_region_guard.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Server to client: {@code /rg arena panel [id]} opens the battle panel (D245, D254); an empty id picks the nearest arena. */
public record ArenaPanelPacket(String arena) {
    public static void encode(ArenaPanelPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.arena, 64);
    }

    public static ArenaPanelPacket decode(FriendlyByteBuf buf) {
        return new ArenaPanelPacket(buf.readUtf(64));
    }

    public static void handle(ArenaPanelPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.mrgregles.bsp_region_guard.client.RegionClient.receive(msg));
        ctx.get().setPacketHandled(true);
    }
}
