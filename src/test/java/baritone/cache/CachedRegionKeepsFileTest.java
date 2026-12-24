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

import baritone.TestSettings;
import baritone.api.utils.BlockUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.valueproviders.ConstantInt;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Saving a region replaces its whole file, so whatever is in there and not in this game's memory is lost by it.
 */
public class CachedRegionKeepsFileTest {

    private static final int MIN_Y = -64;
    private static final int HEIGHT = 384;

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private DimensionType dimension;
    private Path file;

    @Before
    public void setUp() {
        TestSettings.get();
        dimension = new DimensionType(OptionalLong.empty(), true, false, false, true, 1, true,
                false, MIN_Y, HEIGHT, HEIGHT, BlockTags.INFINIBURN_OVERWORLD, BuiltinDimensionTypes.OVERWORLD_EFFECTS, 0,
                new DimensionType.MonsterSettings(false, true, ConstantInt.of(0), 0));
        file = folder.getRoot().toPath().resolve("r.0.0.bcr");
    }

    private static CachedChunk chunk(int x, int height, long time) {
        BitSet data = new BitSet(CachedChunk.size(height));
        data.set(0, CachedChunk.getPositionIndex(0, 100, 0)); // solid up to there
        BlockState[] overview = new BlockState[256];
        Arrays.fill(overview, Blocks.SAND.defaultBlockState());
        Map<String, List<BlockPos>> special = new HashMap<>();
        special.put(BlockUtils.blockToString(Blocks.CHEST), Collections.singletonList(new BlockPos(5, 20, 5)));
        return new CachedChunk(x, 0, height, data, overview, special, time);
    }

    private void see(CachedRegion region, int chunkX, long time) {
        region.updateCachedChunk(chunkX, 0, chunk(chunkX, HEIGHT, time));
    }

    private CachedRegion load() {
        CachedRegion region = new CachedRegion(0, 0, dimension);
        region.load(folder.getRoot().toString());
        return region;
    }

    private void save(CachedRegion region) {
        region.save(folder.getRoot().toString());
    }

    @Test
    public void aChunkOfAnotherHeightDoesNotSpoilTheFile() {
        CachedRegion region = load();
        see(region, 0, 1000);
        region.updateCachedChunk(1, 0, chunk(1, 256, 1000)); // from the nether
        save(region);
        assertTrue(load().isCached(0, 0));
    }
}
