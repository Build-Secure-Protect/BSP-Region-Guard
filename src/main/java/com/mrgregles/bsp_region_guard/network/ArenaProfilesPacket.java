package com.mrgregles.bsp_region_guard.network;

import com.mrgregles.bsp_region_guard.arena.ArenaProfile;
import com.mrgregles.bsp_region_guard.arena.ArenaProfiles;
import com.mrgregles.bsp_region_guard.arena.ArenaUse;
import com.mrgregles.bsp_region_guard.region.Region;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Server to client: the terrain profile screen's state (D262): the arena it was opened for (its shape and heights,
 * ticked profiles, ROTATE or RANDOM, next up), every profile, and, when asked, every loaded biome for the picker.
 * {@code biomes} is empty when not sent (the client keeps the last list); {@code open} opens the screen.
 */
public record ArenaProfilesPacket(String arena, String shape, int minY, int maxY, List<String> ticked, boolean random, String next,
                                  List<Profile> profiles, List<String> biomes, boolean open) {

    public record Profile(String id, String name, List<String> biomes, boolean patches, String hills, int depth, int deepslate, boolean caves, boolean plants) {
        static Profile of(ArenaProfile p) {
            return new Profile(p.id(), p.name(), p.biomes(), p.patches(), p.hills().key(), p.depth(), p.deepslate(), p.caves(), p.plants());
        }

        void write(FriendlyByteBuf buf) {
            buf.writeUtf(id, 64);
            buf.writeUtf(name, 128);
            buf.writeCollection(biomes, (b, s) -> b.writeUtf(s, 256));
            buf.writeBoolean(patches);
            buf.writeUtf(hills, 32);
            buf.writeVarInt(depth);
            buf.writeVarInt(deepslate);
            buf.writeBoolean(caves);
            buf.writeBoolean(plants);
        }

        static Profile read(FriendlyByteBuf buf) {
            return new Profile(buf.readUtf(64), buf.readUtf(128), buf.readList(b -> b.readUtf(256)), buf.readBoolean(), buf.readUtf(32),
                    buf.readVarInt(), buf.readVarInt(), buf.readBoolean(), buf.readBoolean());
        }
    }

    /** Sends the screen's state for {@code arena}; {@code biomes} adds every loaded biome id (on opening). */
    public static void send(ServerPlayer player, Region arena, boolean open, boolean biomes) {
        List<Profile> profiles = new ArrayList<>();
        for (ArenaProfile p : ArenaProfiles.all()) {
            profiles.add(Profile.of(p));
        }
        List<String> all = new ArrayList<>();
        if (biomes) {
            player.server.registryAccess().registryOrThrow(Registries.BIOME).keySet().forEach(k -> all.add(k.toString()));
            all.sort(null);
        }
        var b = arena.hasCorners() ? arena.bounds() : null;
        RegionNetwork.sendTo(player, new ArenaProfilesPacket(arena.id(), arena.shape().key(), b == null ? 0 : b.minY(), b == null ? 0 : b.maxY(),
                ArenaUse.ticked(arena), ArenaUse.random(arena), ArenaUse.nextName(arena), profiles, all, open));
    }

    public static void encode(ArenaProfilesPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.arena, 64);
        buf.writeUtf(msg.shape, 16);
        buf.writeVarInt(msg.minY);
        buf.writeVarInt(msg.maxY);
        buf.writeCollection(msg.ticked, (b, s) -> b.writeUtf(s, 64));
        buf.writeBoolean(msg.random);
        buf.writeUtf(msg.next, 128);
        buf.writeCollection(msg.profiles, (b, p) -> p.write(b));
        buf.writeCollection(msg.biomes, (b, s) -> b.writeUtf(s, 256));
        buf.writeBoolean(msg.open);
    }

    public static ArenaProfilesPacket decode(FriendlyByteBuf buf) {
        return new ArenaProfilesPacket(buf.readUtf(64), buf.readUtf(16), buf.readVarInt(), buf.readVarInt(), buf.readList(b -> b.readUtf(64)), buf.readBoolean(),
                buf.readUtf(128), buf.readList(Profile::read), buf.readList(b -> b.readUtf(256)), buf.readBoolean());
    }

    public static void handle(ArenaProfilesPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.mrgregles.bsp_region_guard.client.RegionClient.receive(msg));
        ctx.get().setPacketHandled(true);
    }
}
