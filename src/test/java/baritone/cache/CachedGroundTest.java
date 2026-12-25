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
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertSame;

/**
 * Of most blocks in a cached chunk only the kind is known, and what is solid depends on the dimension.
 */
public class CachedGroundTest {

    @Before
    public void setUp() {
        TestSettings.get();
    }

    private static Block solid(ResourceKey<Level> dimension) {
        return ChunkPacker.pathingTypeToBlock(PathingBlockType.SOLID, null, dimension).getBlock();
    }

    @Test
    public void groundIsSolidInEveryDimension() {
        assertSame(Blocks.STONE, solid(Level.OVERWORLD));
        assertSame(Blocks.NETHERRACK, solid(Level.NETHER));
        assertSame(Blocks.END_STONE, solid(Level.END));
        // one of a mod or a data pack
        assertSame(Blocks.STONE, solid(ResourceKey.create(Registries.DIMENSION, Identifier.withDefaultNamespace("another"))));
    }
}
