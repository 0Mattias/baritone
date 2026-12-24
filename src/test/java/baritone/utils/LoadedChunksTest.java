/*
 * This file is part of Baritone.
 *
 * Baritone is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Baritone is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with Baritone.  If not, see <https://www.gnu.org/licenses/>.
 */

package baritone.utils;

import baritone.TestBaritone;
import baritone.utils.accessor.IChunkArray;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicReferenceArray;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * What the copy says is loaded
 */
public class LoadedChunksTest {

    private static final int RADIUS = 5;
    private static final int WIDTH = 2 * RADIUS + 1;

    /** Like the game's ClientChunkCache.Storage */
    private static final class Loaded implements IChunkArray {

        private final AtomicReferenceArray<LevelChunk> chunks = new AtomicReferenceArray<>(WIDTH * WIDTH);
        private int centerX;
        private int centerZ;

        private LevelChunk load(int x, int z) {
            LevelChunk chunk = TestBaritone.allocate(LevelChunk.class);
            TestBaritone.set(ChunkAccess.class, chunk, "chunkPos", new ChunkPos(x, z));
            chunks.set(Math.floorMod(z, WIDTH) * WIDTH + Math.floorMod(x, WIDTH), chunk);
            return chunk;
        }

        @Override
        public AtomicReferenceArray<LevelChunk> getChunks() {
            return chunks;
        }

        @Override
        public int centerX() {
            return centerX;
        }

        @Override
        public int centerZ() {
            return centerZ;
        }

        @Override
        public int viewDistance() {
            return RADIUS;
        }
    }

    @Test
    public void whatIsInRange() {
        Loaded loaded = new Loaded();
        loaded.centerX = -3;
        loaded.centerZ = 7;
        LevelChunk middle = loaded.load(-3, 7);
        LevelChunk corner = loaded.load(-3 - RADIUS, 7 + RADIUS);
        LoadedChunks copy = new LoadedChunks(loaded);
        assertSame(middle, copy.getChunk(-3, 7));
        assertSame(corner, copy.getChunk(-3 - RADIUS, 7 + RADIUS));
        assertTrue(copy.hasChunk(-3, 7));
        assertNull("never loaded", copy.getChunk(-2, 7));
        assertFalse(copy.hasChunk(-2, 7));
        assertNull("another one is where it would be", copy.getChunk(-3 + WIDTH, 7));
        assertNull(copy.getChunk(-3, 7 - WIDTH));
    }

    @Test
    public void notWhatWeLeftBehind() {
        Loaded loaded = new Loaded();
        loaded.load(-RADIUS, 0);
        loaded.centerX = 1; // the game keeps it there for now, and doesn't find it either
        LoadedChunks copy = new LoadedChunks(loaded);
        assertNull(copy.getChunk(-RADIUS, 0));
        assertFalse(copy.hasChunk(-RADIUS, 0));
        assertNull("not loaded yet, and that one is in its place", copy.getChunk(-RADIUS + WIDTH, 0));
    }

    @Test
    public void staysTheSame() {
        Loaded loaded = new Loaded();
        LevelChunk before = loaded.load(2, 2);
        LoadedChunks copy = new LoadedChunks(loaded);
        loaded.load(2, 2);
        loaded.load(3, 2);
        loaded.centerX = 1000;
        assertSame(before, copy.getChunk(2, 2));
        assertNull(copy.getChunk(3, 2));
    }
}
