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

package baritone.process.elytra;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkSource;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * The blocks of the world as {@link Level#getBlockState} has them, for as long as we don't let go of the game's thread.
 * The search for a landing spot asks for hundreds of thousands, and mostly for ones right beside each other.
 */
public final class LandingTerrain {

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final int KEPT = 4; // chunks each way. a power of two, and wider than the room around a spot

    private final Level world;
    private final ChunkSource source;
    private final int minSection;
    private final LevelChunk[] chunks = new LevelChunk[KEPT * KEPT];
    private final LevelChunkSection[][] sections = new LevelChunkSection[KEPT * KEPT][];
    private final long[] keys = new long[KEPT * KEPT];
    private final boolean[] known = new boolean[KEPT * KEPT];

    public LandingTerrain(Level world) {
        this.world = world;
        this.source = world.getChunkSource();
        this.minSection = world.dimensionType().minY() >> 4;
    }

    private int chunkAt(int chunkX, int chunkZ) {
        final int i = (chunkX & (KEPT - 1)) * KEPT + (chunkZ & (KEPT - 1));
        final long key = (long) chunkX << 32 | chunkZ & 0xffffffffL;
        if (!this.known[i] || this.keys[i] != key) {
            final LevelChunk chunk = this.source.getChunk(chunkX, chunkZ, false);
            this.known[i] = true;
            this.keys[i] = key;
            this.chunks[i] = chunk;
            this.sections[i] = chunk == null ? null : chunk.getSections();
        }
        return i;
    }

    public boolean isLoaded(int chunkX, int chunkZ) {
        return this.chunks[this.chunkAt(chunkX, chunkZ)] != null || this.source.hasChunk(chunkX, chunkZ);
    }

    public BlockState getBlockState(BlockPos pos) {
        final LevelChunkSection[] column = this.sections[this.chunkAt(pos.getX() >> 4, pos.getZ() >> 4)];
        final int section = (pos.getY() >> 4) - this.minSection;
        if (column == null || section < 0 || section >= column.length) {
            return this.world.getBlockState(pos); // some kind of air
        }
        final LevelChunkSection blocks = column[section];
        return blocks.hasOnlyAir() ? AIR : blocks.getBlockState(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15);
    }
}
