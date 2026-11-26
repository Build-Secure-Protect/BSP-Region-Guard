package com.mrgregles.bsp_region_guard.region;

import com.mrgregles.bsp_region_guard.api.event.RegionChangedEvent;
import com.mrgregles.bsp_region_guard.api.event.RegionChangedEvent.Change;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Collects region changes during a tick and posts one {@link RegionChangedEvent} per region at its end (D181). The
 * store notes every add, remove, touch and rename here, so no route can miss the event.
 */
public final class RegionChanges {
    private record Pending(ResourceKey<Level> dimension, String id, Change change, int version, boolean timerOnly, @Nullable String renamedFrom) {
    }

    private static final Map<String, Pending> PENDING = new LinkedHashMap<>();
    /** Ids made by a rename and renamed again in the same tick, to the id they came from: A to B to C is told as C renamed from A. */
    private static final Map<String, String> RENAMED_AWAY = new java.util.HashMap<>();

    private RegionChanges() {
    }

    static synchronized void note(ResourceKey<Level> dimension, String id, Change change, int version, boolean timerOnly, @Nullable String renamedFrom) {
        String key = dimension.location() + "|" + id;
        if (renamedFrom != null) {
            renamedFrom = RENAMED_AWAY.getOrDefault(dimension.location() + "|" + renamedFrom, renamedFrom);
        }
        Pending was = PENDING.get(key);
        if (was != null && was.change() == Change.CREATED && change == Change.REMOVED && was.renamedFrom() != null) {
            RENAMED_AWAY.put(key, was.renamedFrom());
        }
        Pending now = new Pending(dimension, id, change, version, timerOnly, renamedFrom);
        if (was != null) {
            now = switch (was.change()) {
                // made this tick: still new, or gone again with nothing to tell
                case CREATED -> change == Change.REMOVED ? null : new Pending(dimension, id, Change.CREATED, version, false, renamedFrom != null ? renamedFrom : was.renamedFrom());
                // removed and back in the same tick (a storage reconcile replacing it): changed
                case REMOVED -> change == Change.CREATED ? new Pending(dimension, id, Change.CHANGED, version, false, renamedFrom) : now;
                case CHANGED -> change == Change.CHANGED ? new Pending(dimension, id, Change.CHANGED, version, was.timerOnly() && timerOnly, null) : now;
            };
        }
        if (now == null) {
            PENDING.remove(key);
        } else {
            PENDING.put(key, now);
        }
    }

    /** Posts what this tick changed. Registered on the Forge bus. */
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            flush(event.getServer());
        }
    }

    /** Posts every pending change now (also used by tests). */
    public static void flush(MinecraftServer server) {
        List<Pending> out;
        synchronized (RegionChanges.class) {
            if (PENDING.isEmpty()) {
                RENAMED_AWAY.clear();
                return;
            }
            out = new ArrayList<>(PENDING.values());
            PENDING.clear();
            RENAMED_AWAY.clear();
        }
        for (Pending p : out) {
            ServerLevel level = server.getLevel(p.dimension());
            if (level != null) {
                MinecraftForge.EVENT_BUS.post(new RegionChangedEvent(level, p.id(), p.change(), p.version(), p.timerOnly(), p.renamedFrom()));
            }
        }
    }

    /** Drops what is pending (server stopping). */
    public static synchronized void clear() {
        PENDING.clear();
        RENAMED_AWAY.clear();
    }
}
