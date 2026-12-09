package com.mrgregles.bsp_region_guard.network;

import com.mrgregles.bsp_region_guard.arena.ArenaWatch;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Client to server, from the arena map and while watching (D285): {@code watch} camera {@code camera} of an arena,
 * {@code next} or {@code prev} camera (right and left click), {@code map} (M) and {@code leave} (sneak, Esc). Anyone may
 * watch (D272); fighters still in a battle are refused ({@link ArenaWatch#refusal}).
 */
public record ArenaWatchPacket(String action, String dimension, String arena, int camera) {
    public static final String WATCH = "watch", NEXT = "next", PREV = "prev", MAP = "map", LEAVE = "leave", CLOSED = "closed";

    public static ArenaWatchPacket of(String action) {
        return new ArenaWatchPacket(action, "", "", -1);
    }

    public static void encode(ArenaWatchPacket m, FriendlyByteBuf buf) {
        buf.writeUtf(m.action, 16);
        buf.writeUtf(m.dimension, 128);
        buf.writeUtf(m.arena, 64);
        buf.writeInt(m.camera);
    }

    public static ArenaWatchPacket decode(FriendlyByteBuf buf) {
        return new ArenaWatchPacket(buf.readUtf(16), buf.readUtf(128), buf.readUtf(64), buf.readInt());
    }

    public static void handle(ArenaWatchPacket m, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player != null) {
            ctx.get().enqueueWork(() -> apply(player, m));
        }
        ctx.get().setPacketHandled(true);
    }

    static void apply(ServerPlayer player, ArenaWatchPacket m) {
        switch (m.action) {
            case NEXT -> ArenaWatch.step(player, 1);
            case PREV -> ArenaWatch.step(player, -1);
            case LEAVE -> ArenaWatch.leave(player);
            case CLOSED -> ArenaWatch.mapClosed(player);
            case MAP -> {
                var w = ArenaWatch.watching(player);
                ServerLevel level = w == null ? null : player.server.getLevel(w.dimension());
                Region r = level == null ? null : RegionStore.get(level).get(w.arena());
                if (r != null) {
                    ArenaWatch.openMap(player, r);
                }
            }
            case WATCH -> {
                var dim = ArenaWatch.dimension(m.dimension);
                ServerLevel level = dim == null ? null : player.server.getLevel(dim);
                Region r = level == null ? null : RegionStore.get(level).get(m.arena);
                if (r != null && !ArenaWatch.mayWatch(player, r)) {
                    return; // audit: only from that arena's map (or an admin)
                }
                var res = r == null ? new com.mrgregles.bsp_region_guard.command.RegionEdits.Result(false, com.mrgregles.bsp_region_guard.arena.ArenaViewers.GONE)
                        : ArenaWatch.watch(player, r, m.camera);
                if (!res.message().isEmpty()) {
                    player.displayClientMessage(Component.literal(res.message()), true);
                }
            }
            default -> {
            }
        }
    }
}
