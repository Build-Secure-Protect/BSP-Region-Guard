package com.mrgregles.bsp_region_guard.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.List;
import java.util.function.Supplier;

/**
 * Server to client: the sky timers of the player's world (D267): every arena with a battle running or just over.
 * Sent when one changes and every 5 seconds while one shows; the client counts down in between. An empty list
 * clears them.
 */
public record SkyTimersPacket(ResourceLocation dimension, List<Timer> timers) {

    /**
     * One timer. {@code x, y, z} is the middle of the digits' bottom edge; {@code tall} their height in blocks;
     * {@code secondsLeft} and {@code length} the battle's (0 when over); {@code alive} and {@code fighters} for the
     * SCOREBOARD style; {@code over} true for "BATTLE OVER".
     */
    public record Timer(String arena, String name, double x, double y, double z, float tall, String style, int secondsLeft, int length,
                        int alive, int fighters, boolean over) {
        void write(FriendlyByteBuf buf) {
            buf.writeUtf(arena, 64);
            buf.writeUtf(name, 128);
            buf.writeDouble(x);
            buf.writeDouble(y);
            buf.writeDouble(z);
            buf.writeFloat(tall);
            buf.writeUtf(style, 16);
            buf.writeVarInt(secondsLeft);
            buf.writeVarInt(length);
            buf.writeVarInt(alive);
            buf.writeVarInt(fighters);
            buf.writeBoolean(over);
        }

        static Timer read(FriendlyByteBuf buf) {
            return new Timer(buf.readUtf(64), buf.readUtf(128), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readFloat(), buf.readUtf(16),
                    buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readBoolean());
        }
    }

    public static void encode(SkyTimersPacket msg, FriendlyByteBuf buf) {
        buf.writeResourceLocation(msg.dimension);
        buf.writeCollection(msg.timers, (b, t) -> t.write(b));
    }

    public static SkyTimersPacket decode(FriendlyByteBuf buf) {
        return new SkyTimersPacket(buf.readResourceLocation(), buf.readList(Timer::read));
    }

    public static void handle(SkyTimersPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.mrgregles.bsp_region_guard.client.RegionClient.receive(msg));
        ctx.get().setPacketHandled(true);
    }
}
