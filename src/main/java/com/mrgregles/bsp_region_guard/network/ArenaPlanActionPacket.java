package com.mrgregles.bsp_region_guard.network;

import com.mrgregles.bsp_region_guard.arena.ArenaLoot;
import com.mrgregles.bsp_region_guard.arena.ArenaPlanner;
import com.mrgregles.bsp_region_guard.arena.ArenaWatch;
import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Client to server, admins only (E6): the arena planner's actions ({@link ArenaPlanner#act}) on arena {@code arena} of
 * {@code dimension}, and the LOOT TIERS page's: {@code loot-open}, and {@code loot} with {@code a} the tier's key and
 * {@code b} "what value" ({@link ArenaLoot#edit}).
 */
public record ArenaPlanActionPacket(String action, String dimension, String arena, String a, String b) {
    public static void encode(ArenaPlanActionPacket m, FriendlyByteBuf buf) {
        buf.writeUtf(m.action, 32);
        buf.writeUtf(m.dimension, 128);
        buf.writeUtf(m.arena, 64);
        buf.writeUtf(m.a, 256);
        buf.writeUtf(m.b, 256);
    }

    public static ArenaPlanActionPacket decode(FriendlyByteBuf buf) {
        return new ArenaPlanActionPacket(buf.readUtf(32), buf.readUtf(128), buf.readUtf(64), buf.readUtf(256), buf.readUtf(256));
    }

    public static void handle(ArenaPlanActionPacket m, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player != null) {
            ctx.get().enqueueWork(() -> apply(player, m));
        }
        ctx.get().setPacketHandled(true);
    }

    static void apply(ServerPlayer player, ArenaPlanActionPacket m) {
        if (!RegionSync.mayEdit(player)) {
            return;
        }
        if (m.action.equals("loot-open") || m.action.equals("loot")) {
            RegionEdits.Result res = m.action.equals("loot") ? lootEdit(m.a, m.b) : new RegionEdits.Result(true, "");
            RegionNetwork.sendTo(player, LootTiersPacket.of(m.action.equals("loot-open"), res.message(), res.ok()));
            return;
        }
        var dim = m.dimension.isEmpty() ? player.serverLevel().dimension() : ArenaWatch.dimension(m.dimension);
        ServerLevel level = dim == null ? null : player.server.getLevel(dim);
        Region r = level == null ? null : RegionStore.get(level).get(m.arena);
        if (r == null) {
            player.displayClientMessage(Component.literal("No arena " + m.arena + " here."), false);
            return;
        }
        ArenaPlanner.act(player, level, r, m.action, m.a, m.b);
    }

    private static RegionEdits.Result lootEdit(String key, String whatValue) {
        String[] parts = whatValue.trim().split("\\s+", 2);
        return ArenaLoot.edit(key, parts[0], parts.length > 1 ? parts[1] : "");
    }
}
