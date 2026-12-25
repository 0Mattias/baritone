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
public class SurfaceSecondLookTest {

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

    /**
     * Ground at 70, a mine at 20, and a platform (a mob farm, somebody's sky base) at 200
     */
    @Test
    public void theGroundNotThePlatformAboveIt() {
        fill(-64, 70, Blocks.STONE);
        fill(20, 21, Blocks.AIR);
        fill(200, 200, Blocks.STONE);
        assertEquals(new GoalBlock(5, 71, 5), from(20));
    }

    /**
     * From the cellar under a house: a floor at 64, a room, a roof at 68
     */
    @Test
    public void theHouseNotItsRoof() {
        fill(-64, 63, Blocks.STONE);
        fill(58, 59, Blocks.AIR);
        fill(64, 64, Blocks.OAK_PLANKS);
        fill(68, 68, Blocks.OAK_PLANKS);
        assertEquals(new GoalBlock(5, 65, 5), from(58));
    }
}
