package com.mrgregles.bsp_region_guard.network;

import com.mrgregles.bsp_region_guard.arena.ArenaLoot;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Server to client: the server's loot tiers for the LOOT TIERS page (E6, D353), with the answer to the last edit; {@code open} opens the page. */
public record LootTiersPacket(boolean open, List<Tier> tiers, String answer, boolean ok) {
    public record Tier(String key, String name, int colour, boolean lootr, List<String> tables, double guardScale) {
    }

    public static LootTiersPacket of(boolean open, String answer, boolean ok) {
        List<Tier> out = new ArrayList<>();
        for (ArenaLoot.Tier t : ArenaLoot.tiers()) {
            out.add(new Tier(t.key(), t.name(), t.colour(), t.lootr(), t.tables(), t.guardScale()));
        }
        return new LootTiersPacket(open, out, answer, ok);
    }

    public static void encode(LootTiersPacket m, FriendlyByteBuf buf) {
        buf.writeBoolean(m.open);
        buf.writeVarInt(m.tiers.size());
        for (Tier t : m.tiers) {
            buf.writeUtf(t.key, 32);
            buf.writeUtf(t.name, 64);
            buf.writeInt(t.colour);
            buf.writeBoolean(t.lootr);
            buf.writeVarInt(t.tables.size());
            t.tables.forEach(x -> buf.writeUtf(x, 256));
            buf.writeDouble(t.guardScale);
        }
        buf.writeUtf(m.answer, 512);
        buf.writeBoolean(m.ok);
    }

    public static LootTiersPacket decode(FriendlyByteBuf buf) {
        boolean open = buf.readBoolean();
        int n = Math.min(buf.readVarInt(), 16);
        List<Tier> tiers = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            String key = buf.readUtf(32), name = buf.readUtf(64);
            int colour = buf.readInt();
            boolean lootr = buf.readBoolean();
            int k = Math.min(buf.readVarInt(), ArenaLoot.MAX_TABLES);
            List<String> tables = new ArrayList<>(k);
            for (int j = 0; j < k; j++) {
                tables.add(buf.readUtf(256));
            }
            tiers.add(new Tier(key, name, colour, lootr, tables, buf.readDouble()));
        }
        return new LootTiersPacket(open, tiers, buf.readUtf(512), buf.readBoolean());
    }

    public static void handle(LootTiersPacket msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.mrgregles.bsp_region_guard.client.LootTiersScreen.receive(msg)));
        ctx.get().setPacketHandled(true);
    }
}
