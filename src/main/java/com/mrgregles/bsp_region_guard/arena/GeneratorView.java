package com.mrgregles.bsp_region_guard.arena;

import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * A world's chunk generator, seen through: every answer is the world's own unless a subclass changes it. Only handed to
 * a structure while it is generated ({@link ArenaStructures}); it is never a world's generator and is never saved.
 */
public class GeneratorView extends ChunkGenerator {
    private final ChunkGenerator world;

    public GeneratorView(ChunkGenerator world) {
        super(world.getBiomeSource());
        this.world = world;
    }

    /**
     * The same land with no sea, so none of it is under sea level. Vanilla's desert pyramid and jungle temple refuse to
     * be made where the natural land is under it, which says nothing about an arena's own ground (B53).
     */
    static GeneratorView dry(ChunkGenerator world) {
        return new GeneratorView(world) {
            @Override
            public int getSeaLevel() {
                return Integer.MIN_VALUE;
            }
        };
    }

    @Override
    protected Codec<? extends ChunkGenerator> codec() {
        throw new UnsupportedOperationException("a view of a generator is never saved");
    }

    @Override
    public void applyCarvers(WorldGenRegion region, long seed, RandomState random, BiomeManager biomes, StructureManager structures, ChunkAccess chunk,
                             GenerationStep.Carving step) {
        world.applyCarvers(region, seed, random, biomes, structures, chunk, step);
    }

    @Override
    public void buildSurface(WorldGenRegion region, StructureManager structures, RandomState random, ChunkAccess chunk) {
        world.buildSurface(region, structures, random, chunk);
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion region) {
        world.spawnOriginalMobs(region);
    }

    @Override
    public int getGenDepth() {
        return world.getGenDepth();
    }

    @Override
    public CompletableFuture<ChunkAccess> fillFromNoise(Executor executor, Blender blender, RandomState random, StructureManager structures, ChunkAccess chunk) {
        return world.fillFromNoise(executor, blender, random, structures, chunk);
    }

    @Override
    public int getSeaLevel() {
        return world.getSeaLevel();
    }

    @Override
    public int getMinY() {
        return world.getMinY();
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor level, RandomState random) {
        return world.getBaseHeight(x, z, type, level, random);
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor level, RandomState random) {
        return world.getBaseColumn(x, z, level, random);
    }

    @Override
    public void addDebugScreenInfo(List<String> lines, RandomState random, BlockPos pos) {
        world.addDebugScreenInfo(lines, random, pos);
    }
}
