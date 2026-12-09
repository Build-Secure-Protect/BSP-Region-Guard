package com.mrgregles.bsp_region_guard.compat;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.fml.ModList;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Apotheosis's bosses for arena guards (E6 part 2, D348, D359), reached by reflection: Region Guard doesn't depend on
 * Apotheosis. Its boss registry ({@code dev.shadowsoffire.apotheosis.adventure.boss.BossRegistry.INSTANCE}) lists the
 * bosses by id, and a boss makes its mob with {@code createBoss(level, pos, random, luck)}, geared and affixed as
 * Apotheosis does. Without Apotheosis, or if its API moved, {@link #present} says no and guards are vanilla mobs.
 */
public final class Apotheosis {
    public static final String MOD_ID = "apotheosis";
    private static final String REGISTRY = "dev.shadowsoffire.apotheosis.adventure.boss.BossRegistry";
    private static final String BOSS = "dev.shadowsoffire.apotheosis.adventure.boss.ApothBoss";
    private static boolean resolved, failedOnce;
    @Nullable
    private static Object registry;
    @Nullable
    private static Method getKeys, getValue, getRandom, createBoss;

    private Apotheosis() {
    }

    private static synchronized void resolve() {
        if (resolved) {
            return;
        }
        resolved = true;
        if (ModList.get() == null || !ModList.get().isLoaded(MOD_ID)) {
            return;
        }
        try {
            Class<?> reg = Class.forName(REGISTRY), boss = Class.forName(BOSS);
            registry = reg.getField("INSTANCE").get(null);
            getKeys = reg.getMethod("getKeys");
            getValue = reg.getMethod("getValue", ResourceLocation.class);
            getRandom = reg.getMethod("getRandomItem", RandomSource.class);
            createBoss = boss.getMethod("createBoss", net.minecraft.world.level.ServerLevelAccessor.class, BlockPos.class, RandomSource.class, float.class);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            registry = null;
            BSPRegionGuard.LOGGER.warn("Apotheosis is installed but its boss API was not found ({}); arena guards will be vanilla mobs", e.toString());
        }
    }

    /** Whether Apotheosis's bosses can be used. */
    public static boolean present() {
        resolve();
        return registry != null;
    }

    /** Every boss id Apotheosis has, sorted; empty without it. */
    public static List<String> bosses() {
        if (!present()) {
            return List.of();
        }
        try {
            List<String> out = new ArrayList<>();
            for (Object k : (Collection<?>) getKeys.invoke(registry)) {
                out.add(k.toString());
            }
            out.sort(null);
            return out;
        } catch (ReflectiveOperationException | RuntimeException e) {
            fail(e);
            return List.of();
        }
    }

    /**
     * A boss's mob at {@code pos}, made but not yet added to the world: the boss {@code id}, or one at random for
     * {@code random}. Null when there is no such boss or Apotheosis failed.
     */
    @Nullable
    public static Mob create(ServerLevel level, String id, BlockPos pos, RandomSource random) {
        if (!present()) {
            return null;
        }
        try {
            Object boss = id.equals("random") ? getRandom.invoke(registry, random) : getValue.invoke(registry, ResourceLocation.tryParse(id));
            if (boss == null) {
                return null;
            }
            Object mob = createBoss.invoke(boss, level, pos, random, 0f);
            return mob instanceof Mob m ? m : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            fail(e);
            return null;
        }
    }

    private static void fail(Throwable e) {
        if (!failedOnce) {
            failedOnce = true;
            BSPRegionGuard.LOGGER.warn("Apotheosis's boss API failed ({}); arena guards fall back to vanilla mobs", e.toString());
        }
    }
}
