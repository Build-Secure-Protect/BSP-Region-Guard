package com.mrgregles.bsp_region_guard.network;

import com.mrgregles.bsp_region_guard.arena.ArenaCameras;
import com.mrgregles.bsp_region_guard.arena.Arenas;
import com.mrgregles.bsp_region_guard.region.Region;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.List;
import java.util.function.Supplier;

/**
 * Server to client: what a watcher sees on their screen (D285, D300): the arena, the camera (number, count, name), the
 * battle's time left (-1 for none) and fighters left. An empty arena means not watching: the client lets go of the
 * keys. Sent when watching starts or switches and every second while it lasts.
 */
public record WatchStatePacket(String dimension, String arena, String arenaName, int camera, int cameras, String cameraName, int secondsLeft,
                               int fightersLeft, int fighters) {
    public static final WatchStatePacket NONE = new WatchStatePacket("", "", "", -1, 0, "", -1, 0, 0);

    public boolean watching() {
        return !arena.isEmpty();
    }

    public static WatchStatePacket of(MinecraftServer server, Region r, int camera) {
        List<ArenaCameras.Camera> cams = ArenaCameras.list(r);
        Arenas.Battle b = Arenas.battle(r);
        return new WatchStatePacket(r.dimension().location().toString(), r.id(), r.name(), camera, cams.size(),
                camera >= 0 && camera < cams.size() ? cams.get(camera).name() : "", b == null ? -1 : Arenas.secondsLeft(server, r),
                b == null ? 0 : b.alive(), b == null ? 0 : b.fighters().size());
    }

    public static void encode(WatchStatePacket m, FriendlyByteBuf buf) {
        buf.writeUtf(m.dimension, 128);
        buf.writeUtf(m.arena, 64);
        buf.writeUtf(m.arenaName, 128);
        buf.writeInt(m.camera);
        buf.writeVarInt(m.cameras);
        buf.writeUtf(m.cameraName, 64);
        buf.writeInt(m.secondsLeft);
        buf.writeVarInt(m.fightersLeft);
        buf.writeVarInt(m.fighters);
    }

    public static WatchStatePacket decode(FriendlyByteBuf buf) {
        return new WatchStatePacket(buf.readUtf(128), buf.readUtf(64), buf.readUtf(128), buf.readInt(), buf.readVarInt(), buf.readUtf(64), buf.readInt(),
                buf.readVarInt(), buf.readVarInt());
    }

    public static void handle(WatchStatePacket msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.mrgregles.bsp_region_guard.client.ArenaWatchClient.receive(msg)));
        ctx.get().setPacketHandled(true);
    }
}
