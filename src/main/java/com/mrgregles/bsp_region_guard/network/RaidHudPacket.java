package com.mrgregles.bsp_region_guard.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Server to client, once a second to each raider (14B compass strip, X4): the raid's seconds left, the stacks they have
 * got out and their allowance, how many raiders are still in, and the open ways out: Extraction Chests and main gateways,
 * never secret doors (D410). {@code on} false clears the strip (the raider is out).
 */
public record RaidHudPacket(boolean on, int secondsLeft, int used, int slots, int left, List<Point> points) {
    public static final int MAX_POINTS = 64;

    /** An open chest or gateway: its kind, its number on the planner (from 1), where it stands, whether someone is using it. */
    public record Point(String kind, int number, int x, int y, int z, boolean busy) {
    }

    public static final RaidHudPacket OFF = new RaidHudPacket(false, 0, 0, 0, 0, List.of());

    public static void encode(RaidHudPacket m, FriendlyByteBuf buf) {
        buf.writeBoolean(m.on);
        buf.writeVarInt(m.secondsLeft);
        buf.writeVarInt(m.used);
        buf.writeVarInt(m.slots);
        buf.writeVarInt(m.left);
        buf.writeVarInt(Math.min(MAX_POINTS, m.points.size()));
        for (int i = 0; i < m.points.size() && i < MAX_POINTS; i++) {
            Point p = m.points.get(i);
            buf.writeUtf(p.kind, 16);
            buf.writeVarInt(p.number);
            buf.writeInt(p.x);
            buf.writeInt(p.y);
            buf.writeInt(p.z);
            buf.writeBoolean(p.busy);
        }
    }

    public static RaidHudPacket decode(FriendlyByteBuf buf) {
        boolean on = buf.readBoolean();
        int secondsLeft = buf.readVarInt(), used = buf.readVarInt(), slots = buf.readVarInt(), left = buf.readVarInt();
        int n = buf.readVarInt();
        if (n < 0 || n > MAX_POINTS) {
            throw new IllegalArgumentException("too many points: " + n);
        }
        List<Point> points = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            points.add(new Point(buf.readUtf(16), buf.readVarInt(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readBoolean()));
        }
        return new RaidHudPacket(on, secondsLeft, used, slots, left, points);
    }

    public static void handle(RaidHudPacket msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.mrgregles.bsp_region_guard.client.RaidCompass.receive(msg)));
        ctx.get().setPacketHandled(true);
    }
}
