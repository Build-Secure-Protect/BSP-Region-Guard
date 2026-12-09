package com.mrgregles.bsp_region_guard.arena;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mrgregles.bsp_region_guard.region.Region;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * How an arena's ground is grown (D219 to D223, D230 to D235): its biomes and their layout, the hills, the ground's
 * depth from the arena's floor, the deepslate layer, caves and plants. One list per server, used by any arena.
 *
 * @param id        the file name, from the name ({@link Region#idFor})
 * @param biomes    biome ids, any loaded mod's (D230); at least one
 * @param patches   true: biomes laid out as patches; false: one of them at random each time (D221)
 * @param depth     blocks of ground from the arena's floor (D222); cut to the arena's height when grown
 * @param deepslate blocks of deepslate from the floor, 0 for none (D232)
 * @param caves     caves when the ground is at least {@link #CAVE_DEPTH} deep (D233)
 * @param plants    the biomes' grass, flowers, trees and snow cover, cut at the arena's edge (D220)
 */
public record ArenaProfile(String id, String name, List<String> biomes, boolean patches, Hills hills, int depth, int deepslate, boolean caves, boolean plants,
                           List<RandomStructure> structures) {
    /** E6 (D343, D357): a structure this profile grows at random spots, how many, and the loot tier of its chests. */
    public record RandomStructure(String structure, int count, String tier) {
    }

    /** Random structures a profile may list, and how many of one. */
    public static final int MAX_STRUCTURES = 12, MAX_COUNT = 8;

    /** Caves need this much ground (D233). */
    public static final int CAVE_DEPTH = 24;
    public static final int MAX_DEPTH = 384;
    /** Names fit the screen's field and its packet (audit 2026-12-06). */
    public static final int MAX_NAME = 64;

    /**
     * The hill presets (D219 and the mock-up's default 1). {@code amp} is how far the ground drops below its top as a
     * share of the depth; {@code scale} is the hills' width in blocks.
     */
    public enum Hills {
        FLAT(0, 64), GENTLE(0.15, 56), ROLLING(0.3, 40), HILLY(0.5, 30), EXTREME(0.85, 26), PLATEAUS(0.55, 36), CANYONS(0.75, 34);

        public final double amp;
        public final double scale;

        Hills(double amp, double scale) {
            this.amp = amp;
            this.scale = scale;
        }

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }

        public static Hills byKey(String key) {
            for (Hills h : values()) {
                if (h.key().equalsIgnoreCase(key.trim())) {
                    return h;
                }
            }
            return null;
        }
    }

    /** A new profile (mock-up default 4): plains, rolling, 20 deep, no deepslate, caves and plants on. */
    public static ArenaProfile fresh(String name) {
        return new ArenaProfile(Region.idFor(name), name.trim(), List.of("minecraft:plains"), true, Hills.ROLLING, 20, 0, true, true, List.of());
    }

    public ArenaProfile withName(String name) {
        return new ArenaProfile(Region.idFor(name), name.trim(), biomes, patches, hills, depth, deepslate, caves, plants, structures);
    }

    public ArenaProfile withBiomes(List<String> biomes) {
        return new ArenaProfile(id, name, List.copyOf(biomes), patches, hills, depth, deepslate, caves, plants, structures);
    }

    public ArenaProfile withPatches(boolean patches) {
        return new ArenaProfile(id, name, biomes, patches, hills, depth, deepslate, caves, plants, structures);
    }

    public ArenaProfile withHills(Hills hills) {
        return new ArenaProfile(id, name, biomes, patches, hills, depth, deepslate, caves, plants, structures);
    }

    public ArenaProfile withDepth(int depth) {
        return new ArenaProfile(id, name, biomes, patches, hills, depth, Math.min(deepslate, depth), caves, plants, structures);
    }

    public ArenaProfile withDeepslate(int deepslate) {
        return new ArenaProfile(id, name, biomes, patches, hills, depth, deepslate, caves, plants, structures);
    }

    public ArenaProfile withCaves(boolean caves) {
        return new ArenaProfile(id, name, biomes, patches, hills, depth, deepslate, caves, plants, structures);
    }

    public ArenaProfile withPlants(boolean plants) {
        return new ArenaProfile(id, name, biomes, patches, hills, depth, deepslate, caves, plants, structures);
    }

    public ArenaProfile withStructures(List<RandomStructure> structures) {
        return new ArenaProfile(id, name, biomes, patches, hills, depth, deepslate, caves, plants, List.copyOf(structures));
    }

    /** The cave tip (D234) for ground this deep. */
    public static String caveTip(int depth) {
        return depth >= CAVE_DEPTH ? "Terrain " + depth + " deep: caves possible."
                : "Terrain " + depth + " deep: too shallow for caves (needs " + CAVE_DEPTH + ").";
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("name", name);
        JsonArray b = new JsonArray();
        biomes.forEach(b::add);
        o.add("biomes", b);
        o.addProperty("layout", patches ? "patches" : "one");
        o.addProperty("hills", hills.key());
        o.addProperty("depth", depth);
        o.addProperty("deepslate", deepslate);
        o.addProperty("caves", caves);
        o.addProperty("plants", plants);
        JsonArray st = new JsonArray();
        for (RandomStructure r : structures) {
            JsonObject e = new JsonObject();
            e.addProperty("structure", r.structure());
            e.addProperty("count", r.count());
            e.addProperty("tier", r.tier());
            st.add(e);
        }
        o.add("structures", st);
        return o;
    }

    /** Reads a saved profile; missing values take a new profile's. */
    public static ArenaProfile fromJson(String id, JsonObject o) {
        String saved = o.has("name") ? o.get("name").getAsString().trim() : id;
        ArenaProfile d = fresh(saved.isEmpty() ? id : saved.length() > MAX_NAME ? saved.substring(0, MAX_NAME) : saved); // a file edited by hand
        List<String> biomes = new ArrayList<>();
        if (o.has("biomes") && o.get("biomes").isJsonArray()) {
            for (JsonElement e : o.getAsJsonArray("biomes")) {
                biomes.add(e.getAsString());
            }
        }
        Hills hills = o.has("hills") ? Hills.byKey(o.get("hills").getAsString()) : null;
        int depth = o.has("depth") ? Math.max(1, Math.min(MAX_DEPTH, o.get("depth").getAsInt())) : d.depth;
        int slate = o.has("deepslate") ? Math.max(0, Math.min(depth, o.get("deepslate").getAsInt())) : 0;
        List<RandomStructure> structures = new ArrayList<>();
        if (o.has("structures") && o.get("structures").isJsonArray()) {
            for (JsonElement e : o.getAsJsonArray("structures")) {
                if (e.isJsonObject() && e.getAsJsonObject().has("structure") && structures.size() < MAX_STRUCTURES) {
                    JsonObject x = e.getAsJsonObject();
                    structures.add(new RandomStructure(x.get("structure").getAsString(), x.has("count") ? Math.max(1, Math.min(MAX_COUNT, x.get("count").getAsInt())) : 1,
                            x.has("tier") ? x.get("tier").getAsString() : "common"));
                }
            }
        }
        return new ArenaProfile(id, d.name, biomes.isEmpty() ? d.biomes : List.copyOf(biomes), !o.has("layout") || !"one".equals(o.get("layout").getAsString()),
                hills == null ? d.hills : hills, depth, slate, !o.has("caves") || o.get("caves").getAsBoolean(), !o.has("plants") || o.get("plants").getAsBoolean(),
                List.copyOf(structures));
    }

    /** One line for chat. */
    public String describe() {
        return name + ": " + String.join(", ", biomes) + " (" + (patches ? "patches" : "one at random") + "), " + hills.key() + ", " + depth + " deep, deepslate "
                + deepslate + ", caves " + (caves ? "on" : "off") + ", plants " + (plants ? "on" : "off");
    }
}
