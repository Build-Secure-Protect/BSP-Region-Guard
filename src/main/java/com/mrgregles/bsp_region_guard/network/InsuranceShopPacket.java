package com.mrgregles.bsp_region_guard.network;

import com.mrgregles.bsp_region_guard.arena.ArenaInsurance;
import com.mrgregles.bsp_region_guard.arena.Arenas;
import com.mrgregles.bsp_region_guard.compat.BspCore;
import com.mrgregles.bsp_region_guard.region.Region;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Server to client: an Insurance Stand's shop (D274, look 5A, D332). The arena, its tiers, the player's cover ("" for
 * none; {@code coverActive} while it is in use in a battle), the battle (seconds left, -1 for none; whether the player
 * fights in it), what they have to pay with, and the answer to their last action (empty for none). {@code open}: the
 * screen opens (a stand was clicked); otherwise an open screen of the same arena takes the new state.
 */
public record InsuranceShopPacket(boolean open, String dimension, String arena, String name, List<Tier> tiers, String cover, int coverPercent,
                                  boolean coverActive, int secondsLeft, boolean fighting, long pieces, long coinWorth, String answer, boolean answerOk) {
    public record Tier(String name, int percent, long price, boolean coins) {
    }

    /** A stand was clicked: the screen opens. */
    public static InsuranceShopPacket open(ServerPlayer p, Region r) {
        return of(p, r, "", true, true);
    }

    private static InsuranceShopPacket of(ServerPlayer p, Region r, String answer, boolean ok, boolean open) {
        List<Tier> tiers = new ArrayList<>();
        for (ArenaInsurance.Tier t : ArenaInsurance.tiers(r)) {
            tiers.add(new Tier(t.name(), t.percent(), t.price(), t.coins()));
        }
        ArenaInsurance.Cover c = ArenaInsurance.coverOf(r, p.getUUID());
        Arenas.Battle b = Arenas.battle(r);
        long pieces;
        try {
            pieces = BspCore.balance(p);
        } catch (RuntimeException e) {
            pieces = -1;
        }
        return new InsuranceShopPacket(open, r.dimension().location().toString(), r.id(), r.name(), tiers, c == null ? "" : c.tier().name(),
                c == null ? 0 : c.tier().percent(), c != null && c.active(), b == null ? -1 : Arenas.secondsLeft(p.server, r),
                b != null && b.fighting(p.getUUID()), pieces, BspCore.coinWorth(p), answer, ok);
    }

    /** The state after an action: never opens a screen that was closed. */
    public static InsuranceShopPacket update(ServerPlayer p, Region r, String answer, boolean ok) {
        return of(p, r, answer, ok, false);
    }

    public static void encode(InsuranceShopPacket m, FriendlyByteBuf buf) {
        buf.writeBoolean(m.open);
        buf.writeUtf(m.dimension, 128);
        buf.writeUtf(m.arena, 64);
        buf.writeUtf(m.name, 128);
        buf.writeVarInt(m.tiers.size());
        for (Tier t : m.tiers) {
            buf.writeUtf(t.name, 64);
            buf.writeVarInt(t.percent);
            buf.writeVarLong(t.price);
            buf.writeBoolean(t.coins);
        }
        buf.writeUtf(m.cover, 64);
        buf.writeVarInt(m.coverPercent);
        buf.writeBoolean(m.coverActive);
        buf.writeInt(m.secondsLeft);
        buf.writeBoolean(m.fighting);
        buf.writeLong(m.pieces);
        buf.writeLong(m.coinWorth);
        buf.writeUtf(m.answer, 512);
        buf.writeBoolean(m.answerOk);
    }

    public static InsuranceShopPacket decode(FriendlyByteBuf buf) {
        boolean open = buf.readBoolean();
        String dim = buf.readUtf(128), arena = buf.readUtf(64), name = buf.readUtf(128);
        int n = Math.min(buf.readVarInt(), ArenaInsurance.MAX_TIERS);
        List<Tier> tiers = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            tiers.add(new Tier(buf.readUtf(64), buf.readVarInt(), buf.readVarLong(), buf.readBoolean()));
        }
        return new InsuranceShopPacket(open, dim, arena, name, tiers, buf.readUtf(64), buf.readVarInt(), buf.readBoolean(), buf.readInt(), buf.readBoolean(),
                buf.readLong(), buf.readLong(), buf.readUtf(512), buf.readBoolean());
    }

    public static void handle(InsuranceShopPacket msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.mrgregles.bsp_region_guard.client.InsuranceShopScreen.receive(msg)));
        ctx.get().setPacketHandled(true);
    }
}
