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

package baritone.cache;

import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;

/**
 * Real files with a map in them, a chunk at a time.
 */
final class TestMaps {

    static final long HOUR = 3_600_000;

    private TestMaps() {}

    static CachedChunk chunk(int chunkX, long time) {
        BlockState[] overview = new BlockState[256];
        Arrays.fill(overview, Blocks.SAND.defaultBlockState());
        return new CachedChunk(chunkX, 0, 384, new BitSet(), overview, new HashMap<>(), time);
    }

    private static CachedRegion load(Path world, int region) {
        CachedRegion loaded = new CachedRegion(region, 0, WorldProviderTest.dimension(), Level.OVERWORLD);
        loaded.load(world.resolve("cache").toString());
        return loaded;
    }

    /**
     * What a game does that sees the chunk and saves
     */
    static void see(Path world, int region, int chunk, long time) {
        CachedRegion loaded = load(world, region);
        loaded.updateCachedChunk(chunk, 0, chunk(region * 32 + chunk, time));
        loaded.save(world.resolve("cache").toString());
    }

    static boolean has(Path world, int region, int chunk) {
        return load(world, region).isCached(chunk << 4, 0);
    }
}
