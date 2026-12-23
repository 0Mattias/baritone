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
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.valueproviders.ConstantInt;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;

import static org.junit.Assert.assertSame;

/**
 * A cached chunk is asked for blocks by how far they are from the bottom of the world, and remembers where chests and
 * the like are by their y in the world. In the overworld those are 64 apart.
 */
public class CachedChunkHeightTest {

    private static final int MIN_Y = -64;
    private static final int HEIGHT = 384;

    private static DimensionType overworld;

    @BeforeClass
    public static void setUp() {
        TestSettings.get();
        overworld = new DimensionType(OptionalLong.empty(), true, false, false, true, 1, true,
                false, MIN_Y, HEIGHT, HEIGHT, BlockTags.INFINIBURN_OVERWORLD, BuiltinDimensionTypes.OVERWORLD_EFFECTS, 0,
                new DimensionType.MonsterSettings(false, true, ConstantInt.of(0), 0));
    }

    // solid from the bottom of the world up to y 100, with a chest at y 20
    private static CachedChunk chunk() {
        BitSet data = new BitSet(CachedChunk.size(HEIGHT));
        data.set(0, CachedChunk.getPositionIndex(0, 101 - MIN_Y, 0)); // both bits set is solid
        BlockState[] overview = new BlockState[256];
        Arrays.fill(overview, Blocks.GRASS_BLOCK.defaultBlockState());
        Map<String, List<BlockPos>> special = Collections.singletonMap("chest", Collections.singletonList(new BlockPos(5, 20, 5)));
        return new CachedChunk(0, 0, HEIGHT, data, overview, special, 0);
    }

    private static Block at(int x, int y, int z) {
        return chunk().getBlock(x, y - MIN_Y, z, overworld).getBlock();
    }

    @Test
    public void aChestIsWhereItIs() {
        assertSame(Blocks.CHEST, at(5, 20, 5));
        assertSame(Blocks.STONE, at(5, 20 + MIN_Y, 5));
    }

    @Test
    public void theBottomLayersMightBeBedrock() {
        assertSame(Blocks.OBSIDIAN, at(3, -64, 3));
        assertSame(Blocks.OBSIDIAN, at(3, -60, 3));
        assertSame(Blocks.STONE, at(3, -59, 3));
        assertSame(Blocks.GRASS_BLOCK, at(3, 100, 3));
    }
}
