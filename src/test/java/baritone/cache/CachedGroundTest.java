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
import baritone.utils.pathing.PathingBlockType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.valueproviders.ConstantInt;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import org.junit.Before;
import org.junit.Test;

import java.util.Optional;
import java.util.OptionalLong;

import static org.junit.Assert.assertSame;

/**
 * Of most blocks in a cached chunk only the kind is known, and what is solid depends on the dimension.
 */
public class CachedGroundTest {

    @Before
    public void setUp() {
        TestSettings.get();
    }

    private static Block solid(boolean natural, boolean ultraWarm, ResourceLocation effects) {
        DimensionType dimension = new DimensionType(OptionalLong.empty(), true, false, ultraWarm, natural, 1, true,
                false, 0, 256, 256, BlockTags.INFINIBURN_OVERWORLD, effects, 0, Optional.empty(),
                new DimensionType.MonsterSettings(false, true, ConstantInt.of(0), 0));
        return ChunkPacker.pathingTypeToBlock(PathingBlockType.SOLID, dimension).getBlock();
    }

    @Test
    public void groundIsSolidInEveryDimension() {
        assertSame(Blocks.STONE, solid(true, false, BuiltinDimensionTypes.OVERWORLD_EFFECTS));
        assertSame(Blocks.NETHERRACK, solid(false, true, BuiltinDimensionTypes.NETHER_EFFECTS));
        assertSame(Blocks.END_STONE, solid(false, false, BuiltinDimensionTypes.END_EFFECTS));
        // one of a mod or a data pack
        assertSame(Blocks.STONE, solid(false, false, BuiltinDimensionTypes.OVERWORLD_EFFECTS));
    }
}
