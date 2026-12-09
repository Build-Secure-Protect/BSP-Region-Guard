package com.mrgregles.bsp_region_guard.network;

import com.mrgregles.bsp_region_guard.arena.ArenaInsurance;
import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.region.Region;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Client to server, from an Insurance Stand's shop (D274): {@code buy} tier {@code tier} (its name too, so a change in
 * the meantime buys nothing unexpected), {@code cancel}, {@code closed}. Counted only from a player standing at the
 * stand whose screen they opened ({@link ArenaInsurance#openArena}).
 */
public record InsuranceActionPacket(String action, String dimension, String arena, int tier, String tierName, long price, int percent, boolean coins) {
    public InsuranceActionPacket(String action, String dimension, String arena, int tier, String tierName) {
        this(action, dimension, arena, tier, tierName, -1, -1, false);
    }

    public static final String BUY = "buy", CANCEL = "cancel", CLOSED = "closed";

    public static void encode(InsuranceActionPacket m, FriendlyByteBuf buf) {
        buf.writeUtf(m.action, 16);
        buf.writeUtf(m.dimension, 128);
        buf.writeUtf(m.arena, 64);
        buf.writeVarInt(m.tier);
        buf.writeUtf(m.tierName, 64);
        buf.writeLong(m.price);
        buf.writeVarInt(m.percent);
        buf.writeBoolean(m.coins);
    }

    public static InsuranceActionPacket decode(FriendlyByteBuf buf) {
        return new InsuranceActionPacket(buf.readUtf(16), buf.readUtf(128), buf.readUtf(64), buf.readVarInt(), buf.readUtf(64), buf.readLong(), buf.readVarInt(),
                buf.readBoolean());
    }

    public static void handle(InsuranceActionPacket m, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player != null) {
            ctx.get().enqueueWork(() -> apply(player, m));
        }
        ctx.get().setPacketHandled(true);
    }

    static void apply(ServerPlayer player, InsuranceActionPacket m) {
        if (m.action.equals(CLOSED)) {
            ArenaInsurance.closed(player);
            return;
        }
        Region r = ArenaInsurance.openArena(player, m.dimension, m.arena);
        if (r == null) {
            return; // walked away, or the stand changed: the screen's next click does nothing
        }
        switch (m.action) {
            case BUY -> ArenaInsurance.buy(player, r, m.tier, m.tierName, m.price, m.percent, m.price >= 0 ? m.coins : null, res -> answer(player, m, res));
            case CANCEL -> answer(player, m, ArenaInsurance.cancel(player, r));
            default -> {
            }
        }
    }

    private static void answer(ServerPlayer player, InsuranceActionPacket m, RegionEdits.Result res) {
        Region now = ArenaInsurance.openArena(player, m.dimension, m.arena);
        if (now != null) {
            RegionNetwork.sendTo(player, InsuranceShopPacket.update(player, now, res.message(), res.ok()));
        } else {
            player.displayClientMessage(net.minecraft.network.chat.Component.literal(res.message()), false);
        }
    }
}
