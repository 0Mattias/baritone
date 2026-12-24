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

import baritone.TestWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * The landing search has to see the blocks that the game says are there
 */
public class LandingTerrainTest {

    @Test
    public void whatTheWorldSays() {
        TestWorld world = new TestWorld();
        Random random = new Random(5);
        Block[] blocks = {Blocks.NETHERRACK, Blocks.LAVA, Blocks.BASALT, Blocks.FIRE, Blocks.AIR};
        for (int i = 0; i < 4000; i++) {
            // nothing in the sections above
            world.set(random.nextInt(16), random.nextInt(160) - 64, random.nextInt(16), blocks[random.nextInt(blocks.length)].defaultBlockState());
        }
        Level level = world.world();
        LandingTerrain terrain = new LandingTerrain(level);
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = -64; y < 320; y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    assertSame(level.getBlockState(pos), terrain.getBlockState(pos));
                }
            }
        }
        assertTrue(terrain.isLoaded(0, 0));
        // one that shares its place with the loaded one, in the table that remembers them
        assertFalse(terrain.isLoaded(4, -4));
        assertTrue(terrain.isLoaded(0, 0));
    }
}
