package com.mrgregles.bsp_region_guard.network;

import com.mrgregles.bsp_region_guard.arena.RaidGates;
import com.mrgregles.bsp_region_guard.arena.RaidStash;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Client to server: the Raid Gate's and the Stash's screens (X4). Gate: {@code signup}, {@code cancel}, {@code refresh}
 * for the gate at {@code pos}. Stash: {@code page} (a = search, b = "sort page"), {@code take} (a = search, b = "index
 * item count sort page": the stack's place and what it showed, so a stash that changed meanwhile is never taken from
 * wrongly), {@code all} (a = search, b = sort).
 * The server checks the player stands near that block.
 */
public record RaidScreenActionPacket(String action, BlockPos pos, String a, String b) {
    public static final String SIGNUP = "signup", CANCEL = "cancel", REFRESH = "refresh", PAGE = "page", TAKE = "take", ALL = "all";

    public static void encode(RaidScreenActionPacket m, FriendlyByteBuf buf) {
        buf.writeUtf(m.action, 16);
        buf.writeBlockPos(m.pos);
        buf.writeUtf(m.a, 64);
        buf.writeUtf(m.b, 256);
    }

    public static RaidScreenActionPacket decode(FriendlyByteBuf buf) {
        return new RaidScreenActionPacket(buf.readUtf(16), buf.readBlockPos(), buf.readUtf(64), buf.readUtf(256));
    }

    public static void handle(RaidScreenActionPacket m, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player != null) {
            ctx.get().enqueueWork(() -> {
                switch (m.action) {
                    case SIGNUP, CANCEL, REFRESH -> RaidGates.gateAction(player, m.pos, m.action);
                    case PAGE, TAKE, ALL -> RaidStash.action(player, m.pos, m.action, m.a, m.b);
                    default -> {
                    }
                }
            });
        }
        ctx.get().setPacketHandled(true);
    }
}
