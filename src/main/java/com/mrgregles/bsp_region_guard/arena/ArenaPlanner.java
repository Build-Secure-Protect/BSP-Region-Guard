package com.mrgregles.bsp_region_guard.arena;

import com.mrgregles.bsp_region_guard.api.Cuboid;
import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.network.ArenaPlanPacket;
import com.mrgregles.bsp_region_guard.network.RegionNetwork;
import com.mrgregles.bsp_region_guard.network.RegionSync;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import com.mrgregles.bsp_region_guard.region.RegionType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The arena planner's server side (E6: D351, D352, D355): what the next growth of an arena will look like, its pins and
 * its profile's random structures, sent to an admin's planner; and the planner's actions. The preview is the real next
 * growth: the arena's next seed, the profile it will grow (or the one the admin picked), the same noise and the same
 * structure plan the growth uses.
 */
public final class ArenaPlanner {
    /** The largest preview side in pixels; a larger arena takes several blocks per pixel. */
    static final int MAX_SIDE = 256;
    /** The profile each admin's planner shows, by arena. */
    private static final Map<UUID, String> SHOWN = new HashMap<>();

    private ArenaPlanner() {
    }

    /** The profile the planner shows: the admin's pick, else the arena's next. */
    @Nullable
    static ArenaProfile shown(ServerPlayer admin, Region r) {
        String id = SHOWN.get(admin.getUUID());
        ArenaProfile p = id == null ? null : ArenaProfiles.get(id);
        return p != null ? p : ArenaUse.next(r) != null ? ArenaUse.next(r) : ArenaProfiles.all().isEmpty() ? null : ArenaProfiles.all().get(0);
    }

    /** Opens (or refreshes) an admin's planner on arena {@code r}, with an answer to show. */
    public static void send(ServerPlayer admin, ServerLevel level, Region r, String answer, boolean ok, boolean open) {
        RegionNetwork.sendTo(admin, build(admin, level, r, answer, ok, open));
    }

    public static ArenaPlanPacket build(ServerPlayer admin, ServerLevel level, Region r, String answer, boolean ok, boolean open) {
        RegionStore store = RegionStore.get(level);
        long seed = ArenaTerrain.nextSeed(store, r);
        ArenaProfile p = shown(admin, r);
        Cuboid b = r.bounds();
        int step = Math.max(1, (int) Math.ceil(Math.max(b.sizeX(), b.sizeZ()) / (double) MAX_SIDE));
        int w = (b.sizeX() + step - 1) / step, h = (b.sizeZ() + step - 1) / step;
        byte[] biome = new byte[w * h], height = new byte[w * h];
        List<ArenaPlanPacket.BiomeView> biomes = new ArrayList<>();
        List<ArenaPlanPacket.Box> boxes = new ArrayList<>();
        int skipped = 0;
        ArenaTerrain.Job j = p == null ? null : ArenaTerrain.preview(level, r, p, seed);
        java.util.Arrays.fill(biome, (byte) -1);
        if (j != null) {
            Map<Holder<Biome>, Integer> index = new HashMap<>();
            int floor = b.minY(), top = floor + Math.max(1, Math.min(p.depth(), b.sizeY())) - 1;
            for (int pz = 0; pz < h; pz++) {
                for (int px = 0; px < w; px++) {
                    int x = b.minX() + px * step, z = b.minZ() + pz * step;
                    if (!j.inside(x, z)) {
                        continue;
                    }
                    Holder<Biome> bh = j.biomeAt(x, z);
                    Integer k = index.get(bh);
                    if (k == null && index.size() < 250) {
                        k = index.size();
                        index.put(bh, k);
                        biomes.add(new ArenaPlanPacket.BiomeView(bh.unwrapKey().map(key -> key.location().toString()).orElse("?"), kind(level, bh, x, top, z)));
                    }
                    biome[pz * w + px] = (byte) (k == null ? 0 : k);
                    int s = j.surfaceAt(x, z);
                    height[pz * w + px] = (byte) Math.max(0, Math.min(255, (s - floor) * 255 / Math.max(1, top - floor)));
                }
            }
            ArenaStructures.Plan plan = ArenaStructures.plan(level, r, p, seed, j::surfaceAt);
            skipped = plan.skipped();
            for (ArenaStructures.Placement pl : plan.placements()) {
                BoundingBox box = pl.box();
                boxes.add(new ArenaPlanPacket.Box(pl.structure(), pl.tier(), pl.pin(), pl.entry(), box == null ? 0 : box.minX(), box == null ? 0 : box.minZ(),
                        box == null ? 0 : box.maxX(), box == null ? 0 : box.maxZ(), pl.fits(), pl.why()));
            }
        }
        List<ArenaPlanPacket.PinView> pins = new ArrayList<>();
        for (ArenaStructures.Pin pin : ArenaStructures.pins(r)) {
            List<ArenaPlanPacket.GuardView> guards = pin.guards().stream().map(g -> new ArenaPlanPacket.GuardView(g.kind(), g.id(), g.count())).toList();
            pins.add(new ArenaPlanPacket.PinView(pin.structure(), pin.x(), pin.z(), pin.turn(), pin.tier(), String.join(",", pin.profiles()), guards));
        }
        List<ArenaPlanPacket.Named> profiles = new ArrayList<>();
        for (ArenaProfile x : ArenaProfiles.all()) {
            profiles.add(new ArenaPlanPacket.Named(x.id(), x.name()));
        }
        List<ArenaPlanPacket.RandomView> random = new ArrayList<>();
        if (p != null) {
            for (ArenaProfile.RandomStructure rs : p.structures()) {
                random.add(new ArenaPlanPacket.RandomView(rs.structure(), rs.count(), rs.tier()));
            }
        }
        List<ArenaPlanPacket.TierView> tiers = new ArrayList<>();
        for (ArenaLoot.Tier t : ArenaLoot.tiers()) {
            tiers.add(new ArenaPlanPacket.TierView(t.key(), t.name(), t.colour()));
        }
        List<String> catalogue = ArenaStructures.catalogue(level);
        int fit = (int) catalogue.stream().filter(ArenaStructures::fitsArenas).count();
        answer = answer.length() > 500 ? answer.substring(0, 497) + "..." : answer; // audit: the packet's limit
        String busy = Arenas.running(r) ? "A battle is running: GROW NOW waits for it to end." : ArenaTerrain.regrowing(r) ? "Regrowing: " + ArenaTerrain.progress(r) + "%." : "";
        ArenaProfile next = ArenaUse.next(r);
        List<ArenaPlanPacket.PointView> points = new ArrayList<>();
        List<RaidPoints.Placed> placed = RaidPoints.placed(r);
        List<RaidPoints.Point> raw = RaidPoints.list(r);
        for (int i = 0; i < raw.size(); i++) {
            RaidPoints.Point pt = raw.get(i);
            RaidPoints.Placed d = null;
            for (RaidPoints.Placed q : placed) {
                if (q.point() == i && q.kind().equals(pt.kind())) {
                    d = q;
                }
            }
            String why = d == null || d.fits() ? "" : d.why();
            points.add(new ArenaPlanPacket.PointView(pt.kind(), pt.x(), pt.z(), pt.place(), d != null, d == null || d.fits(), why.length() > 250 ? why.substring(0, 250) : why));
        }
        return new ArenaPlanPacket(open, level.dimension().location().toString(), r.id(), r.name(), b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ(),
                r.shape().key(), profiles, p == null ? "" : p.id(), next != null && p != null && next.id().equals(p.id()), step, w, h, biome, height, biomes, pins,
                boxes, skipped, random, tiers, catalogue, fit, busy, answer, ok, ArenaGuards.bosses(), ArenaGuards.mobs(), com.mrgregles.bsp_region_guard.compat.Apotheosis.present(),
                Raids.isExtraction(r), points);
    }

    /** 0 grass, 1 sand, 2 snow: how the preview colours a biome's ground. */
    private static int kind(ServerLevel level, Holder<Biome> b, int x, int y, int z) {
        if (b.is(net.minecraft.tags.BiomeTags.IS_BEACH) || b.is(net.minecraft.world.level.biome.Biomes.DESERT) || b.is(net.minecraft.tags.BiomeTags.IS_BADLANDS)) {
            return 1;
        }
        return b.value().coldEnoughToSnow(new BlockPos(x, y, z)) ? 2 : 0;
    }

    /**
     * A planner action (admins only): {@code open} [profile], {@code profile} id, {@code reroll}, {@code grow},
     * {@code pin} structure "x z", {@code pin-move|pin-turn|pin-tier|pin-del} index value, {@code random-add} structure,
     * {@code random-count|random-tier|random-del} index value, and an extraction arena's raid points (X4, D433):
     * {@code point-add} kind "x z", {@code point-move} index "x z", {@code point-place} index place, {@code point-del} index
     * (indexes from 0). The planner gets the new state with the answer.
     */
    public static void act(ServerPlayer admin, ServerLevel level, Region r, String action, String a, String b) {
        if (!RegionSync.mayEdit(admin)) {
            return;
        }
        if (r.type() != RegionType.ARENA || !r.hasCorners()) {
            admin.displayClientMessage(net.minecraft.network.chat.Component.literal(r.id() + " is not an arena with corners."), false);
            return;
        }
        RegionStore store = RegionStore.get(level);
        RegionEdits.Result res = new RegionEdits.Result(true, "");
        boolean open = false;
        switch (action) {
            case "open" -> {
                if (!a.isEmpty()) {
                    SHOWN.put(admin.getUUID(), a);
                } else {
                    SHOWN.remove(admin.getUUID());
                }
                open = true;
            }
            case "profile" -> SHOWN.put(admin.getUUID(), a);
            case "reroll" -> {
                ArenaTerrain.reroll(store, r);
                res = new RegionEdits.Result(true, "A new seed: this is how the next growth would look now.");
            }
            case "grow" -> {
                ArenaProfile p = shown(admin, r);
                res = p == null ? new RegionEdits.Result(false, "No terrain profile yet. Make one in TERRAIN PROFILES.")
                        : ArenaTerrain.regen(level, store, r, p.id(), admin);
            }
            case "pin" -> {
                String[] xz = b.trim().split("\\s+");
                try {
                    res = ArenaStructures.pin(level, store, r, a, Integer.parseInt(xz[0]), Integer.parseInt(xz[1]));
                } catch (RuntimeException e) {
                    res = new RegionEdits.Result(false, "Pick a spot on the map.");
                }
            }
            case "pin-move", "pin-turn", "pin-tier", "pin-only", "pin-del" -> res = ArenaStructures.editPin(store, r, index(a), action.substring(4), b);
            case "point-add" -> { // X4 (D433): a = chest|gateway|door, b = "x z"
                int[] xz = xz(b);
                res = xz == null ? new RegionEdits.Result(false, "Pick a spot on the map.") : RaidPoints.add(store, r, a, xz[0], xz[1], "");
            }
            case "point-move" -> {
                int[] xz = xz(b);
                res = xz == null ? new RegionEdits.Result(false, "Pick a spot on the map.") : RaidPoints.move(store, r, index(a) + 1, xz[0], xz[1]);
            }
            case "point-place" -> res = RaidPoints.setPlace(store, r, index(a) + 1, b);
            case "point-del" -> res = RaidPoints.delete(store, r, index(a) + 1);
            case "guard-add", "guard-count", "guard-del" -> res = ArenaGuards.edit(level, store, r, index(a), action.substring(6), b); // part 2 (D348, D359)
            case "random-add", "random-count", "random-tier", "random-del" -> {
                ArenaProfile p = shown(admin, r);
                res = p == null ? new RegionEdits.Result(false, "No terrain profile yet.")
                        : ArenaStructures.editRandom(level, p.id(), action.substring(7), index(a), action.equals("random-add") ? a : b);
            }
            default -> res = new RegionEdits.Result(false, "Unknown planner action.");
        }
        send(admin, level, r, res.message(), res.ok(), open);
    }

    @Nullable
    private static int[] xz(String s) {
        String[] parts = s.trim().split("\\s+");
        try {
            return parts.length == 2 ? new int[]{Integer.parseInt(parts[0]), Integer.parseInt(parts[1])} : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static int index(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    public static void forget(UUID player) {
        SHOWN.remove(player);
    }
}
