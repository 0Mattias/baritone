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
import net.minecraft.world.level.block.LiquidBlock;
import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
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

    @Test
    public void lavaThatCanFlow() {
        TestWorld world = new TestWorld();
        assertNull(new LandingTerrain(world.world()).looseLava(0, 0));
        // a lake with a shore
        for (int x = 1; x <= 6; x++) {
            for (int z = 1; z <= 6; z++) {
                world.set(x, 30, z, Blocks.NETHERRACK.defaultBlockState());
                world.set(x, 31, z, (x == 1 || x == 6 || z == 1 || z == 6 ? Blocks.NETHERRACK : Blocks.LAVA).defaultBlockState());
            }
        }
        assertNull("stays where it is", new LandingTerrain(world.world()).looseLava(0, 0));
        // a spring in the roof, which hasn't started to flow
        for (BlockPos pos : BlockPos.betweenClosed(9, 92, 2, 11, 94, 4)) {
            world.set(pos.getX(), pos.getY(), pos.getZ(), Blocks.NETHERRACK.defaultBlockState());
        }
        world.set(10, 93, 3, Blocks.LAVA.defaultBlockState());
        assertNull("with rock all round it", new LandingTerrain(world.world()).looseLava(0, 0));
        world.set(10, 92, 3, Blocks.AIR.defaultBlockState());
        int[] lava = new LandingTerrain(world.world()).looseLava(0, 0);
        assertEquals(93, lava[10 * 16 + 3]);
        assertEquals("not the lake", Integer.MIN_VALUE, lava[3 * 16 + 3]);
        // and one that has
        world.set(3, 40, 3, Blocks.LAVA.defaultBlockState().setValue(LiquidBlock.LEVEL, 8));
        assertEquals(40, new LandingTerrain(world.world()).looseLava(0, 0)[3 * 16 + 3]);
    }
}
