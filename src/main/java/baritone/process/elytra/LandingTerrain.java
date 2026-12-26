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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkSource;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.material.LavaFluid;

import java.util.Arrays;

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

    /**
     * How high up lava can start to flow from in each column of a chunk, or already does. Lava that nothing holds back
     * counts too: a spring in a chunk that has only just been made doesn't flow yet. Not the lava that lies in a lake.
     *
     * @return the highest such block by x * 16 + z, {@link Integer#MIN_VALUE} for none, or null if there is none at all
     */
    public int[] looseLava(int chunkX, int chunkZ) {
        final LevelChunkSection[] column = this.sections[this.chunkAt(chunkX, chunkZ)];
        if (column == null) {
            return null;
        }
        int[] highest = null;
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int section = 0; section < column.length; section++) {
            final LevelChunkSection blocks = column[section];
            if (blocks.hasOnlyAir() || !blocks.maybeHas(LandingTerrain::isLava)) {
                continue;
            }
            for (int i = 0; i < 4096; i++) {
                final int x = i >> 4 & 15, y = i >> 8, z = i & 15;
                final BlockState state = blocks.getBlockState(x, y, z);
                if (isLava(state) && this.isLoose(state, pos.set((chunkX << 4) + x, (section + this.minSection << 4) + y, (chunkZ << 4) + z))) {
                    if (highest == null) {
                        highest = new int[256];
                        Arrays.fill(highest, Integer.MIN_VALUE);
                    }
                    highest[x * 16 + z] = pos.getY();
                }
            }
        }
        return highest;
    }

    /**
     * How many of a block there are in a chunk section, by the coordinates of its lowest corner over 16
     */
    public int count(int chunkX, int sectionY, int chunkZ, Block block) {
        final LevelChunkSection[] column = this.sections[this.chunkAt(chunkX, chunkZ)];
        final int section = sectionY - this.minSection;
        if (column == null || section < 0 || section >= column.length || !column[section].maybeHas(state -> state.is(block))) {
            return 0;
        }
        int count = 0;
        for (int i = 0; i < 4096; i++) {
            if (column[section].getBlockState(i >> 4 & 15, i >> 8, i & 15).is(block)) {
                count++;
            }
        }
        return count;
    }

    private static boolean isLava(BlockState state) {
        return state.getFluidState().getType() instanceof LavaFluid;
    }

    private boolean isLoose(BlockState lava, BlockPos pos) {
        return !lava.getFluidState().isSource()
                || this.getBlockState(pos.below()).isAir()
                || this.getBlockState(pos.north()).isAir()
                || this.getBlockState(pos.south()).isAir()
                || this.getBlockState(pos.east()).isAir()
                || this.getBlockState(pos.west()).isAir();
    }
}
