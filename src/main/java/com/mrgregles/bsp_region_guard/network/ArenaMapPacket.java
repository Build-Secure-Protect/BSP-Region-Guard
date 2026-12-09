package com.mrgregles.bsp_region_guard.network;

import com.mrgregles.bsp_region_guard.arena.ArenaCameras;
import com.mrgregles.bsp_region_guard.arena.ArenaTerrain;
import com.mrgregles.bsp_region_guard.arena.Arenas;
import com.mrgregles.bsp_region_guard.region.Region;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Server to client: an arena's map from above (D285), opened by an Arena Viewer, a viewing sign or M while watching.
 * The box, shape and heights; each camera's name, spot and facing; the battle's time and how many fighters are left
 * (a count only, never where they are, D301); the camera being watched (-1 for none); the regrowth's percent (-1 for
 * none). The client asks for the terrain tiles itself ({@link MapTilesRequestPacket}).
 */
public record ArenaMapPacket(String dimension, String arena, String name, String shape, int minX, int minY, int minZ, int maxX, int maxY, int maxZ,
                             List<Cam> cameras, int secondsLeft, int fightersLeft, int fighters, int watching, int regrow) {
    public record Cam(String name, double x, double y, double z, float yaw, float pitch) {
    }

    public static ArenaMapPacket of(MinecraftServer server, Region r, int watching) {
        List<Cam> cams = new ArrayList<>();
        for (ArenaCameras.Camera c : ArenaCameras.list(r)) {
            var s = c.spot();
            cams.add(new Cam(c.name(), s.x(), s.y(), s.z(), s.yaw(), s.pitch()));
        }
        var b = r.bounds();
        Arenas.Battle battle = Arenas.battle(r);
        return new ArenaMapPacket(r.dimension().location().toString(), r.id(), r.name(), r.shape().key(), b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ(),
                cams, battle == null ? -1 : Arenas.secondsLeft(server, r), battle == null ? 0 : battle.alive(), battle == null ? 0 : battle.fighters().size(),
                watching, ArenaTerrain.regrowing(r) ? ArenaTerrain.progress(r) : -1);
    }

    public static void encode(ArenaMapPacket m, FriendlyByteBuf buf) {
        buf.writeUtf(m.dimension, 128);
        buf.writeUtf(m.arena, 64);
        buf.writeUtf(m.name, 128);
        buf.writeUtf(m.shape, 16);
        buf.writeInt(m.minX).writeInt(m.minY).writeInt(m.minZ).writeInt(m.maxX).writeInt(m.maxY).writeInt(m.maxZ);
        buf.writeVarInt(m.cameras.size());
        for (Cam c : m.cameras) {
            buf.writeUtf(c.name, 64);
            buf.writeDouble(c.x).writeDouble(c.y).writeDouble(c.z);
            buf.writeFloat(c.yaw).writeFloat(c.pitch);
        }
        buf.writeInt(m.secondsLeft);
        buf.writeVarInt(m.fightersLeft);
        buf.writeVarInt(m.fighters);
        buf.writeInt(m.watching);
        buf.writeInt(m.regrow);
    }

    public static ArenaMapPacket decode(FriendlyByteBuf buf) {
        String dim = buf.readUtf(128), arena = buf.readUtf(64), name = buf.readUtf(128), shape = buf.readUtf(16);
        int minX = buf.readInt(), minY = buf.readInt(), minZ = buf.readInt(), maxX = buf.readInt(), maxY = buf.readInt(), maxZ = buf.readInt();
        int n = Math.min(buf.readVarInt(), ArenaCameras.MAX);
        List<Cam> cams = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            cams.add(new Cam(buf.readUtf(64), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readFloat(), buf.readFloat()));
        }
        return new ArenaMapPacket(dim, arena, name, shape, minX, minY, minZ, maxX, maxY, maxZ, cams, buf.readInt(), buf.readVarInt(), buf.readVarInt(), buf.readInt(), buf.readInt());
    }

    public static void handle(ArenaMapPacket msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.mrgregles.bsp_region_guard.client.ArenaWatchClient.receive(msg)));
        ctx.get().setPacketHandled(true);
    }
}
