package com.mrgregles.bsp_region_guard.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

/**
 * Waits for a test's part of the world. A test starts as soon as its blocks are placed; in a new world its chunks may
 * not tick yet then, and entities added to them may not be found yet, for longer on a busy machine.
 */
final class TestWorld {
    private TestWorld() {
    }

    /** Runs the test once scheduled ticks run and entities are found at every one of these spots (relative to the test). */
    static void whenReady(GameTestHelper h, Runnable test, BlockPos... spots) {
        h.startSequence().thenWaitUntil(() -> {
            for (BlockPos p : spots) {
                h.assertTrue(ticking(h.getLevel(), h.absolutePos(p)), "the world is still loading at " + p);
            }
        }).thenIdle(1).thenExecute(() -> {
            try {
                test.run();
            } catch (GameTestAssertException e) {
                throw e;
            } catch (RuntimeException e) { // a sequence only catches failed checks; anything else would stop the server
                throw new GameTestAssertException(e.toString());
            }
        });
    }

    private static boolean ticking(ServerLevel level, BlockPos pos) {
        long chunk = ChunkPos.asLong(pos);
        return level.areEntitiesLoaded(chunk) && level.getChunkSource().isPositionTicking(chunk);
    }
}
