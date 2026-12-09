package com.mrgregles.bsp_region_guard.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Server to client: an arena's planner (E6, D352, look 7B): the arena's box and shape; the profiles and the one shown
 * ({@code next}: it is the one the arena grows next); the preview of the next growth ({@code w} by {@code h} pixels of
 * {@code step} blocks: a biome index per pixel, -1 outside the arena, and the ground's height 0 to 255 between the
 * arena's floor and the profile's top); the pins, the planned structures' boxes (red when they don't fit), how many
 * random ones found no spot, the profile's random list, the loot tiers, the structures to pick from (the first
 * {@code fit} suit arenas), whether it is busy, and the answer to the last action; for an extraction arena its raid
 * points (X4, D433).
 */
public record ArenaPlanPacket(boolean open, String dimension, String arena, String name, int minX, int minY, int minZ, int maxX, int maxY, int maxZ, String shape,
                              List<Named> profiles, String profile, boolean next, int step, int w, int h, byte[] biome, byte[] height, List<BiomeView> biomes,
                              List<PinView> pins, List<Box> boxes, int skipped, List<RandomView> random, List<TierView> tiers, List<String> catalogue, int fit,
                              String busy, String answer, boolean ok, List<String> bosses, List<String> mobs, boolean apotheosis, boolean extraction,
                              List<PointView> points) {
    /**
     * An extraction arena's raid point (X4, D433): chest, gateway or door, its column, a door's place (any, cave,
     * structure, hill), whether the last growth placed it ({@code grown}), and if it didn't fit, why.
     */
    public record PointView(String kind, int x, int z, String place, boolean grown, boolean fits, String why) {
    }

    public record Named(String id, String name) {
    }

    /** A biome of the preview: its id and how its ground looks (0 grass, 1 sand, 2 snow). */
    public record BiomeView(String id, int kind) {
    }

    public record PinView(String structure, int x, int z, int turn, String tier, String profiles, List<GuardView> guards) {
    }

    /** A pin's guard entry (part 2): {@code boss} or {@code mob}, its id, how many. */
    public record GuardView(String kind, String id, int count) {
    }

    /** A planned structure: from pin {@code pin} or random entry {@code entry} (else -1), its ground box, whether it fits and why not. */
    public record Box(String structure, String tier, int pin, int entry, int minX, int minZ, int maxX, int maxZ, boolean fits, String why) {
    }

    public record RandomView(String structure, int count, String tier) {
    }

    public record TierView(String key, String name, int colour) {
    }

    private static <T> void list(FriendlyByteBuf buf, List<T> l, java.util.function.BiConsumer<FriendlyByteBuf, T> w) {
        buf.writeVarInt(l.size());
        for (T t : l) {
            w.accept(buf, t);
        }
    }

    private static <T> List<T> list(FriendlyByteBuf buf, int max, Function<FriendlyByteBuf, T> r) {
        int n = buf.readVarInt();
        if (n < 0 || n > max) {
            throw new IllegalArgumentException("too many entries: " + n);
        }
        List<T> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            out.add(r.apply(buf));
        }
        return out;
    }

    public static void encode(ArenaPlanPacket m, FriendlyByteBuf buf) {
        buf.writeBoolean(m.open);
        buf.writeUtf(m.dimension, 128);
        buf.writeUtf(m.arena, 64);
        buf.writeUtf(m.name, 128);
        buf.writeInt(m.minX);
        buf.writeInt(m.minY);
        buf.writeInt(m.minZ);
        buf.writeInt(m.maxX);
        buf.writeInt(m.maxY);
        buf.writeInt(m.maxZ);
        buf.writeUtf(m.shape, 16);
        list(buf, m.profiles, (b, x) -> {
            b.writeUtf(x.id, 128);
            b.writeUtf(x.name, 128);
        });
        buf.writeUtf(m.profile, 128);
        buf.writeBoolean(m.next);
        buf.writeVarInt(m.step);
        buf.writeVarInt(m.w);
        buf.writeVarInt(m.h);
        buf.writeByteArray(m.biome);
        buf.writeByteArray(m.height);
        list(buf, m.biomes, (b, x) -> {
            b.writeUtf(x.id, 128);
            b.writeVarInt(x.kind);
        });
        list(buf, m.pins, (b, x) -> {
            b.writeUtf(x.structure, 128);
            b.writeInt(x.x);
            b.writeInt(x.z);
            b.writeInt(x.turn);
            b.writeUtf(x.tier, 32);
            b.writeUtf(x.profiles, 1024);
            list(b, x.guards, (c, g) -> {
                c.writeUtf(g.kind, 8);
                c.writeUtf(g.id, 128);
                c.writeVarInt(g.count);
            });
        });
        list(buf, m.boxes, (b, x) -> {
            b.writeUtf(x.structure, 128);
            b.writeUtf(x.tier, 32);
            b.writeInt(x.pin);
            b.writeInt(x.entry);
            b.writeInt(x.minX);
            b.writeInt(x.minZ);
            b.writeInt(x.maxX);
            b.writeInt(x.maxZ);
            b.writeBoolean(x.fits);
            b.writeUtf(x.why, 256);
        });
        buf.writeVarInt(m.skipped);
        list(buf, m.random, (b, x) -> {
            b.writeUtf(x.structure, 128);
            b.writeVarInt(x.count);
            b.writeUtf(x.tier, 32);
        });
        list(buf, m.tiers, (b, x) -> {
            b.writeUtf(x.key, 32);
            b.writeUtf(x.name, 64);
            b.writeInt(x.colour);
        });
        list(buf, m.catalogue, (b, x) -> b.writeUtf(x, 128));
        buf.writeVarInt(m.fit);
        buf.writeUtf(m.busy, 256);
        buf.writeUtf(m.answer, 512);
        buf.writeBoolean(m.ok);
        list(buf, m.bosses, (b, x) -> b.writeUtf(x, 128));
        list(buf, m.mobs, (b, x) -> b.writeUtf(x, 128));
        buf.writeBoolean(m.apotheosis);
        buf.writeBoolean(m.extraction);
        list(buf, m.points, (b, x) -> {
            b.writeUtf(x.kind, 16);
            b.writeInt(x.x);
            b.writeInt(x.z);
            b.writeUtf(x.place, 16);
            b.writeBoolean(x.grown);
            b.writeBoolean(x.fits);
            b.writeUtf(x.why, 256);
        });
    }

    public static ArenaPlanPacket decode(FriendlyByteBuf buf) {
        boolean open = buf.readBoolean();
        String dim = buf.readUtf(128), arena = buf.readUtf(64), name = buf.readUtf(128);
        int minX = buf.readInt(), minY = buf.readInt(), minZ = buf.readInt(), maxX = buf.readInt(), maxY = buf.readInt(), maxZ = buf.readInt();
        String shape = buf.readUtf(16);
        List<Named> profiles = list(buf, 4096, b -> new Named(b.readUtf(128), b.readUtf(128)));
        String profile = buf.readUtf(128);
        boolean next = buf.readBoolean();
        int step = buf.readVarInt(), w = buf.readVarInt(), h = buf.readVarInt();
        byte[] biome = buf.readByteArray(1 << 17), height = buf.readByteArray(1 << 17);
        List<BiomeView> biomes = list(buf, 256, b -> new BiomeView(b.readUtf(128), b.readVarInt()));
        List<PinView> pins = list(buf, 64, b -> new PinView(b.readUtf(128), b.readInt(), b.readInt(), b.readInt(), b.readUtf(32), b.readUtf(1024),
                list(b, 16, c -> new GuardView(c.readUtf(8), c.readUtf(128), c.readVarInt()))));
        List<Box> boxes = list(buf, 512, b -> new Box(b.readUtf(128), b.readUtf(32), b.readInt(), b.readInt(), b.readInt(), b.readInt(), b.readInt(), b.readInt(),
                b.readBoolean(), b.readUtf(256)));
        int skipped = buf.readVarInt();
        List<RandomView> random = list(buf, 64, b -> new RandomView(b.readUtf(128), b.readVarInt(), b.readUtf(32)));
        List<TierView> tiers = list(buf, 16, b -> new TierView(b.readUtf(32), b.readUtf(64), b.readInt()));
        List<String> catalogue = list(buf, 8192, b -> b.readUtf(128));
        int fit = buf.readVarInt();
        String busy = buf.readUtf(256), answer = buf.readUtf(512);
        boolean ok = buf.readBoolean();
        List<String> bosses = list(buf, 1024, b -> b.readUtf(128)), mobs = list(buf, 4096, b -> b.readUtf(128));
        boolean apotheosis = buf.readBoolean();
        boolean extraction = buf.readBoolean();
        List<PointView> points = list(buf, 64, b -> new PointView(b.readUtf(16), b.readInt(), b.readInt(), b.readUtf(16), b.readBoolean(), b.readBoolean(), b.readUtf(256)));
        return new ArenaPlanPacket(open, dim, arena, name, minX, minY, minZ, maxX, maxY, maxZ, shape, profiles, profile, next, step, w, h, biome, height, biomes, pins,
                boxes, skipped, random, tiers, catalogue, fit, busy, answer, ok, bosses, mobs, apotheosis, extraction, points);
    }

    public static void handle(ArenaPlanPacket msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.mrgregles.bsp_region_guard.client.ArenaPlannerScreen.receive(msg)));
        ctx.get().setPacketHandled(true);
    }
}
