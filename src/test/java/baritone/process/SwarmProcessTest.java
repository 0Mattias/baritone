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

package baritone.process;

import baritone.TestWorld;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SwarmProcessTest {

    private final TestWorld world = new TestWorld();

    private double dryGround(final double y) {
        return SwarmProcess.dryGround(this.world.world(), new Vec3(4.5, y, 4.5));
    }

    @Test
    public void dryGroundIsWhatSomebodyFallsOn() {
        assertTrue("the void", Double.isNaN(this.dryGround(90)));
        this.world.set(4, 60, 4, Blocks.STONE.defaultBlockState());
        assertEquals(61, this.dryGround(90), 0);
        this.world.set(4, 61, 4, Blocks.STONE_SLAB.defaultBlockState());
        assertEquals(61.5, this.dryGround(90), 0);
        this.world.set(4, 62, 4, Blocks.SHORT_GRASS.defaultBlockState());
        assertEquals("grass holds nobody", 61.5, this.dryGround(90), 0);
        this.world.set(4, 62, 4, Blocks.LAVA.defaultBlockState());
        assertTrue(Double.isNaN(this.dryGround(90)));
        this.world.set(4, 62, 4, Blocks.WATER.defaultBlockState());
        assertTrue(Double.isNaN(this.dryGround(90)));
    }

    /**
     * The bot takes this for a wall, so it has to be more than where it starts and not just any height
     */
    @Test
    public void insideOfRockItIsAboveWhereItStarted() {
        for (int y = 60; y < 120; y++) {
            this.world.set(4, y, 4, Blocks.STONE.defaultBlockState());
        }
        for (final double y : new double[]{61, 90, 90.6, 119.99}) {
            assertTrue("from " + y, this.dryGround(y) > y);
        }
        assertEquals(120, this.dryGround(120), 0);
        assertEquals(120, this.dryGround(130), 0);
    }

    @Test
    public void knowsWhatHurtsWhoeverStandsThere() {
        for (final Block block : new Block[]{Blocks.MAGMA_BLOCK, Blocks.CACTUS}) {
            this.world.set(4, 60, 4, block.defaultBlockState());
            assertTrue(block.toString(), this.hurts());
        }
        for (final Block block : new Block[]{Blocks.STONE, Blocks.SNOW_BLOCK, Blocks.GRASS_BLOCK, Blocks.STONE_SLAB}) {
            this.world.set(4, 60, 4, block.defaultBlockState());
            assertFalse(block.toString(), this.hurts());
        }
        this.world.set(4, 60, 4, Blocks.STONE.defaultBlockState());
        for (final Block block : new Block[]{Blocks.FIRE, Blocks.SOUL_FIRE, Blocks.CAMPFIRE, Blocks.POWDER_SNOW, Blocks.SWEET_BERRY_BUSH, Blocks.WITHER_ROSE}) {
            this.world.set(4, 61, 4, block.defaultBlockState());
            assertTrue(block.toString(), this.hurts());
        }
        for (final Block block : new Block[]{Blocks.SNOW, Blocks.SHORT_GRASS, Blocks.TORCH}) {
            this.world.set(4, 61, 4, block.defaultBlockState());
            assertFalse(block.toString(), this.hurts());
        }
    }

    private boolean hurts() {
        return SwarmProcess.hurts(this.world.world(), new Vec3(4.5, this.dryGround(90), 4.5));
    }
}
