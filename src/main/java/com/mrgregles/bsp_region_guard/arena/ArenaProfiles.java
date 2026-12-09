package com.mrgregles.bsp_region_guard.arena;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import net.minecraftforge.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * The server's terrain profiles (D223): one JSON file each in {@code config/bsp_region_guard/arena_profiles/}, read
 * once and kept in memory; every change is written at once. Not shared through MySQL in this version.
 */
public final class ArenaProfiles {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    @Nullable
    private static Map<String, ArenaProfile> cache;

    private ArenaProfiles() {
    }

    public static Path dir() {
        return FMLPaths.CONFIGDIR.get().resolve(BSPRegionGuard.MODID).resolve("arena_profiles");
    }

    private static synchronized Map<String, ArenaProfile> profiles() {
        if (cache == null) {
            cache = new LinkedHashMap<>();
            Path dir = dir();
            if (Files.isDirectory(dir)) {
                try (Stream<Path> files = Files.list(dir)) {
                    for (Path f : files.filter(p -> p.getFileName().toString().endsWith(".json")).sorted().toList()) {
                        String id = f.getFileName().toString().replaceFirst("\\.json$", "");
                        try {
                            JsonObject o = GSON.fromJson(Files.readString(f, StandardCharsets.UTF_8), JsonObject.class);
                            cache.put(id, ArenaProfile.fromJson(id, o == null ? new JsonObject() : o));
                        } catch (Exception e) {
                            BSPRegionGuard.LOGGER.warn("Arena profile {} could not be read: {}", f, e.toString());
                        }
                    }
                } catch (IOException e) {
                    BSPRegionGuard.LOGGER.warn("Arena profiles in {} could not be listed: {}", dir, e.toString());
                }
            }
        }
        return cache;
    }

    /** Every profile, by name. */
    public static synchronized List<ArenaProfile> all() {
        List<ArenaProfile> out = new ArrayList<>(profiles().values());
        out.sort(Comparator.comparing(p -> p.name().toLowerCase(java.util.Locale.ROOT)));
        return out;
    }

    /** By id or by name, any capitals. */
    @Nullable
    public static synchronized ArenaProfile get(String idOrName) {
        ArenaProfile p = profiles().get(com.mrgregles.bsp_region_guard.region.Region.idFor(idOrName));
        if (p != null) {
            return p;
        }
        for (ArenaProfile q : profiles().values()) {
            if (q.name().equalsIgnoreCase(idOrName.trim())) {
                return q;
            }
        }
        return null;
    }

    /** Saves a profile under its id; {@code oldId} (a rename) is removed. False when the file could not be written. */
    public static synchronized boolean save(ArenaProfile p, @Nullable String oldId) {
        try {
            Files.createDirectories(dir());
            Files.writeString(dir().resolve(p.id() + ".json"), GSON.toJson(p.toJson()), StandardCharsets.UTF_8);
            if (oldId != null && !oldId.equals(p.id())) {
                Files.deleteIfExists(dir().resolve(oldId + ".json"));
                profiles().remove(oldId);
            }
            profiles().put(p.id(), p);
            return true;
        } catch (IOException e) {
            BSPRegionGuard.LOGGER.warn("Arena profile {} could not be saved: {}", p.id(), e.toString());
            return false;
        }
    }

    public static synchronized boolean delete(String id) {
        try {
            Files.deleteIfExists(dir().resolve(id + ".json"));
        } catch (IOException e) {
            BSPRegionGuard.LOGGER.warn("Arena profile {} could not be deleted: {}", id, e.toString());
            return false;
        }
        return profiles().remove(id) != null;
    }

    /** Read the files again on the next use (a server start, or an admin editing them by hand). */
    public static synchronized void reload() {
        cache = null;
    }
}
