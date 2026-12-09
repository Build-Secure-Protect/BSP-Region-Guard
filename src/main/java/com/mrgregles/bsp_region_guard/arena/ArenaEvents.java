package com.mrgregles.bsp_region_guard.arena;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.api.event.ArenaEvent;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.MinecraftForge;

import javax.annotation.Nullable;

/**
 * Posts the api's arena events ({@link ArenaEvent}, X5, D414). A listener that throws is logged and never breaks the
 * battle or raid that fired it.
 */
public final class ArenaEvents {
    private ArenaEvents() {
    }

    static void post(ArenaEvent e) {
        try {
            MinecraftForge.EVENT_BUS.post(e);
        } catch (RuntimeException ex) {
            BSPRegionGuard.LOGGER.warn("A listener of {} for arena {} failed", e.getClass().getSimpleName(), e.arenaId(), ex);
        }
    }

    /** The arena's name, or its id when it is gone. */
    static String name(MinecraftServer server, ResourceKey<Level> dimension, String id) {
        ServerLevel level = server.getLevel(dimension);
        Region r = level == null ? null : RegionStore.get(level).get(id);
        return r == null ? id : r.name();
    }

    @Nullable
    static ServerLevel level(MinecraftServer server, ResourceKey<Level> dimension) {
        return server == null ? null : server.getLevel(dimension);
    }
}
