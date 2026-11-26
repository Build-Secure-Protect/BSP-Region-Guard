package com.mrgregles.bsp_region_guard.compat;

import net.minecraftforge.fml.ModList;

/**
 * The only class that touches BSP-Teleport.
 *
 * <p>BSP-Teleport is optional at runtime and carries out cross-server moves by listening for
 * {@code RegionTriggerEvent} (owner decision D33), so nothing is compiled against it; the one call made here goes
 * through reflection.
 */
public final class BspTeleport {
    public static final String MODID = "bsp_teleport";

    private BspTeleport() {
    }

    public static boolean isPresent() {
        return ModList.get().isLoaded(MODID);
    }

    /** BSP-Teleport's name for this server in the proxy ({@code BspTeleportApi.serverName()}), or null when absent or unreadable. */
    @org.jetbrains.annotations.Nullable
    public static String serverName() {
        if (!isPresent()) {
            return null;
        }
        try {
            Class<?> api = Class.forName("com.mrgregles.bsp_teleport.api.BspTeleportApi");
            Object instance = api.getMethod("get").invoke(null);
            return (String) api.getMethod("serverName").invoke(instance);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
    }

    /**
     * The names of every warp BSP-Teleport knows ({@code BspTeleportApi.warps()}, BSP-Teleport 3.9.0 and later, portal
     * warps included), or null when BSP-Teleport is absent, older or unreadable. Found by reflection; an older
     * BSP-Teleport gives a {@code LinkageError} or a missing method, both read as null (TR7).
     */
    @org.jetbrains.annotations.Nullable
    public static java.util.List<String> warpNames() {
        if (!isPresent()) {
            return null;
        }
        try {
            Class<?> api = Class.forName("com.mrgregles.bsp_teleport.api.BspTeleportApi");
            Object instance = api.getMethod("get").invoke(null);
            Object list = api.getMethod("warps").invoke(instance);
            if (!(list instanceof java.util.List<?> warps)) {
                return null;
            }
            java.util.List<String> out = new java.util.ArrayList<>();
            for (Object w : warps) {
                Object name = w.getClass().getMethod("name").invoke(w);
                if (name instanceof String s && !s.isBlank()) {
                    out.add(s);
                }
            }
            return out;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
    }
}
