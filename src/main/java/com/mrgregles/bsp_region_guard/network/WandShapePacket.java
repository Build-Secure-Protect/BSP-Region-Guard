package com.mrgregles.bsp_region_guard.network;

import com.mrgregles.bsp_region_guard.registry.ModItems;
import com.mrgregles.bsp_region_guard.selection.Selections;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Client to server: Shift + scroll with the Region Wand in hand picks the next selection shape (D210). */
public record WandShapePacket(boolean up) {
    public static void encode(WandShapePacket msg, FriendlyByteBuf buf) {
        buf.writeBoolean(msg.up);
    }

    public static WandShapePacket decode(FriendlyByteBuf buf) {
        return new WandShapePacket(buf.readBoolean());
    }

    public static void handle(WandShapePacket msg, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player != null && (player.getMainHandItem().is(ModItems.REGION_WAND.get()) || player.getOffhandItem().is(ModItems.REGION_WAND.get()))) {
            Selections.cycleShape(player, msg.up);
        }
        ctx.get().setPacketHandled(true);
    }
}
