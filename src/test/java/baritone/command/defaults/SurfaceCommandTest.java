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

package baritone.command.defaults;

import baritone.TestWorld;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.utils.BetterBlockPos;
import baritone.utils.BlockStateInterface;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * #surface goes to where the sky begins, which isn't at sea level in a mountain.
 */
public class SurfaceCommandTest {

    private static final int MAX_Y = 319;

    private TestWorld world;

    @Before
    public void setUp() {
        world = new TestWorld();
    }

    private void fill(int fromY, int toY, Block block) {
        for (int y = fromY; y <= toY; y++) {
            world.set(5, y, 5, block.defaultBlockState());
        }
    }

    private GoalBlock from(int feetY) {
        return (GoalBlock) SurfaceCommand.surfaceAbove(new BlockStateInterface(world), new BetterBlockPos(5, feetY, 5), MAX_Y);
    }

    @Test
    public void outOfAMountain() {
        fill(-64, 120, Blocks.STONE);
        fill(20, 21, Blocks.AIR);
        fill(70, 85, Blocks.AIR); // a cave on the way
        fill(90, 91, Blocks.AIR);
        assertEquals(new GoalBlock(5, 121, 5), from(20));
        assertEquals(new GoalBlock(5, 121, 5), from(90));
        assertNull("there already", from(121));
    }

    @Test
    public void groundBelowSeaLevelIsSurfaceToo() {
        fill(-64, 61, Blocks.STONE);
        fill(20, 21, Blocks.AIR);
        assertEquals(new GoalBlock(5, 62, 5), from(20));
    }

    @Test
    public void whatGrowsOnTheGroundIsNotTheGround() {
        fill(-64, 75, Blocks.STONE);
        fill(20, 21, Blocks.AIR);
        fill(76, 76, Blocks.SNOW);
        fill(80, 83, Blocks.OAK_LEAVES);
        assertEquals(new GoalBlock(5, 76, 5), from(20));
        assertNull("under a tree", from(76));
    }

    @Test
    public void upToTheTopOfTheSea() {
        fill(-64, 40, Blocks.STONE);
        fill(41, 62, Blocks.WATER);
        assertEquals(new GoalBlock(5, 62, 5), from(41));
        assertNull("swimming there already", from(62));
    }

    @Test
    public void upToTheTopOfTheWorld() {
        fill(-64, MAX_Y, Blocks.STONE);
        fill(20, 21, Blocks.AIR);
        assertEquals(new GoalBlock(5, MAX_Y + 1, 5), from(20));
    }
}
