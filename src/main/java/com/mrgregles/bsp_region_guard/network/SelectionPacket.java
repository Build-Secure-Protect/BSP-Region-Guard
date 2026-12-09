package com.mrgregles.bsp_region_guard.network;

import com.mrgregles.bsp_region_guard.api.Cuboid;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/**
 * Server to client: the player's wand selection, so the client can draw it. Either click may be missing. {@code shape}
 * is the wand's shape key (D210); {@code box} the selected box (for a circle or hexagon the box around it), null until
 * both clicks are set.
 */
public record SelectionPacket(@Nullable ResourceLocation dimension, @Nullable BlockPos pos1, @Nullable BlockPos pos2, String shape, @Nullable Cuboid box) {
    public static void encode(SelectionPacket msg, FriendlyByteBuf buf) {
        buf.writeNullable(msg.dimension, FriendlyByteBuf::writeResourceLocation);
        buf.writeNullable(msg.pos1, FriendlyByteBuf::writeBlockPos);
        buf.writeNullable(msg.pos2, FriendlyByteBuf::writeBlockPos);
        buf.writeUtf(msg.shape, 16);
        buf.writeNullable(msg.box, RegionListPacket::writeCuboid);
    }

    public static SelectionPacket decode(FriendlyByteBuf buf) {
        return new SelectionPacket(buf.readNullable(FriendlyByteBuf::readResourceLocation), buf.readNullable(FriendlyByteBuf::readBlockPos), buf.readNullable(FriendlyByteBuf::readBlockPos),
                buf.readUtf(16), buf.readNullable(RegionListPacket::readCuboid));
    }

    public static void handle(SelectionPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.mrgregles.bsp_region_guard.client.RegionClient.receive(msg));
        ctx.get().setPacketHandled(true);
    }
}
