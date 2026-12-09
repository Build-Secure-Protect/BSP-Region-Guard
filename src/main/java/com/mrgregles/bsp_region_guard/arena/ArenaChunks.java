package com.mrgregles.bsp_region_guard.arena;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.api.Cuboid;
import com.mrgregles.bsp_region_guard.region.Region;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.world.ForgeChunkManager;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Keeps an arena's chunks loaded, ticking, while its battle runs and while its terrain regrows (D296), so fighters
 * don't get lag from chunks loading under them. Through Forge chunk tickets owned by Region Guard: an admin's
 * {@code /forceload} is never touched, and tickets left by a crash are dropped when the server starts.
 */
public final class ArenaChunks {
    /** At most this many chunks per arena; a bigger arena keeps its middle loaded (D296). */
    public static final int MAX_CHUNKS = 1024;

    /** What one arena holds: the ticket's owner position and the chunks. */
    private record Held(ResourceKey<Level> dimension, BlockPos owner, List<ChunkPos> chunks) {
    }

    private static final Map<String, Held> HELD = new HashMap<>();

    private ArenaChunks() {
    }

    private static String key(Region r) {
        return r.dimension().location() + "|" + r.id();
    }

    /** Register the ticket check once at start-up: every ticket a former run left is dropped. */
    public static void registerValidation() {
        ForgeChunkManager.setForcedChunkLoadingCallback(BSPRegionGuard.MODID, (level, helper) -> {
            int n = helper.getBlockTickets().size();
            for (BlockPos owner : List.copyOf(helper.getBlockTickets().keySet())) {
                helper.removeAllTickets(owner);
            }
            if (n > 0) {
                BSPRegionGuard.LOGGER.info("Arena chunks: dropped {} chunk ticket owner(s) left from the last run in {}", n, level.dimension().location());
            }
        });
    }

    /** The chunks the arena keeps loaded: its box and one around it, the middle {@link #MAX_CHUNKS} at most. */
    public static List<ChunkPos> chunksOf(Cuboid box) {
        List<ChunkPos> all = new ArrayList<>();
        for (int cx = (box.minX() >> 4) - 1; cx <= (box.maxX() >> 4) + 1; cx++) {
            for (int cz = (box.minZ() >> 4) - 1; cz <= (box.maxZ() >> 4) + 1; cz++) {
                all.add(new ChunkPos(cx, cz));
            }
        }
        if (all.size() > MAX_CHUNKS) {
            double mx = (box.minX() + box.maxX()) / 32.0, mz = (box.minZ() + box.maxZ()) / 32.0;
            all.sort(Comparator.comparingDouble(c -> (c.x - mx) * (c.x - mx) + (c.z - mz) * (c.z - mz)));
            return List.copyOf(all.subList(0, MAX_CHUNKS));
        }
        return all;
    }

    /**
     * Loads and holds the arena's chunks. Holding again (battle after regrowth) is a no-op. Returns a sentence for the
     * admin when the arena is too big to hold whole, else null.
     */
    @Nullable
    public static String hold(ServerLevel level, Region r) {
        if (!r.hasCorners() || HELD.containsKey(key(r))) {
            return null;
        }
        Cuboid box = r.bounds();
        List<ChunkPos> chunks = chunksOf(box);
        BlockPos owner = new BlockPos((box.minX() + box.maxX()) / 2, box.minY(), (box.minZ() + box.maxZ()) / 2);
        for (ChunkPos c : chunks) {
            ForgeChunkManager.forceChunk(level, BSPRegionGuard.MODID, owner, c.x, c.z, true, true);
        }
        HELD.put(key(r), new Held(level.dimension(), owner, chunks));
        int whole = ((box.maxX() >> 4) - (box.minX() >> 4) + 3) * ((box.maxZ() >> 4) - (box.minZ() >> 4) + 3);
        return whole > chunks.size() ? " Only its middle " + chunks.size() + " chunks stay loaded (of " + whole + ")." : null;
    }

    /** Lets the arena's chunks go. */
    public static void release(ServerLevel level, Region r) {
        release(level, key(r));
    }

    private static void release(@Nullable ServerLevel level, String key) {
        Held h = HELD.remove(key);
        if (h == null || level == null) {
            return;
        }
        for (ChunkPos c : h.chunks()) {
            ForgeChunkManager.forceChunk(level, BSPRegionGuard.MODID, h.owner(), c.x, c.z, false, true);
        }
    }

    /** Lets go of what an arena held, by its world and id (the arena may be gone). */
    public static void release(@Nullable ServerLevel level, ResourceKey<Level> dimension, String id) {
        release(level, dimension.location() + "|" + id);
    }

    /** For a renamed arena: its hold follows it. */
    static void renamed(ResourceKey<Level> dimension, String oldId, String newId) {
        Held h = HELD.remove(dimension.location() + "|" + oldId);
        if (h != null) {
            HELD.put(dimension.location() + "|" + newId, h);
        }
    }

    /** The chunks an arena holds now (empty when none), for tests and {@code /rg arena info}. */
    public static List<ChunkPos> held(Region r) {
        Held h = HELD.get(key(r));
        return h == null ? List.of() : h.chunks();
    }

    /** A server stop lets every hold go, so no ticket outlives the run. */
    public static void releaseAll(net.minecraft.server.MinecraftServer server) {
        for (String k : List.copyOf(HELD.keySet())) {
            Held h = HELD.get(k);
            release(h == null ? null : server.getLevel(h.dimension()), k);
        }
        HELD.clear();
    }
}
