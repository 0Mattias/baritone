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

import baritone.utils.accessor.IChunkArray;
import baritone.utils.accessor.ILoadedChunks;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.concurrent.atomic.AtomicReferenceArray;

/**
 * A copy of the game's array of loaded chunks, which answers what the game's own ClientChunkCache answered when it was
 * made. That used to be copied by making a new one of those, and each of them comes with a light engine and an empty chunk
 * with all of its sections. A third of a megabyte, some times a tick, also while Baritone has nothing to do
 */
public final class LoadedChunks implements ILoadedChunks {

    private final LevelChunk[] chunks;
    private final int centerX;
    private final int centerZ;
    private final int radius;
    private final int width;

    public LoadedChunks(IChunkArray from) {
        AtomicReferenceArray<LevelChunk> loaded = from.getChunks();
        this.centerX = from.centerX();
        this.centerZ = from.centerZ();
        this.radius = from.viewDistance();
        this.width = 2 * this.radius + 1;
        this.chunks = new LevelChunk[this.width * this.width];
        if (loaded.length() != this.chunks.length) {
            throw new IllegalStateException(loaded.length() + " " + this.chunks.length);
        }
        for (int i = 0; i < this.chunks.length; i++) {
            this.chunks[i] = loaded.get(i);
        }
    }

    @Override
    public LevelChunk getChunk(int chunkX, int chunkZ) {
        if (Math.abs(chunkX - this.centerX) > this.radius || Math.abs(chunkZ - this.centerZ) > this.radius) {
            return null; // the game leaves a chunk that is out of range where it was until another one needs its place
        }
        LevelChunk chunk = this.chunks[Math.floorMod(chunkZ, this.width) * this.width + Math.floorMod(chunkX, this.width)];
        return chunk != null && chunk.getPos().x() == chunkX && chunk.getPos().z() == chunkZ ? chunk : null;
    }
}
