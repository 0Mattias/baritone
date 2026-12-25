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

package baritone.pathing.movement.movements;

import baritone.TestSettings;
import baritone.api.pathing.movement.ActionCosts;
import baritone.pathing.movement.MadeUpWorld;
import baritone.utils.pathing.MutableMoveResult;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.BeforeClass;
import org.junit.Test;

import static baritone.pathing.movement.MadeUpWorld.FLOOR;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Coming down on farmland from a block or more up tramples it. Walking over it doesn't.
 */
public class TrampledCropsTest {

    @BeforeClass
    public static void setUp() {
        TestSettings.get();
    }

    private static double down(int height, Block ground) {
        MadeUpWorld world = new MadeUpWorld().with(1, FLOOR, 0, ground);
        MutableMoveResult result = new MutableMoveResult();
        MovementDescend.cost(world.context(), 0, FLOOR + 1 + height, 0, 1, 0, result);
        assertEquals(FLOOR + 1, result.y);
        return result.cost;
    }

    @Test
    public void comingDownOnAFieldIsWorthADetour() {
        for (int height = 1; height <= 3; height++) {
            double field = down(height, Blocks.FARMLAND);
            // a few blocks further along there may be a path
            assertTrue(height + " down", field > down(height, Blocks.STONE) + 5 * ActionCosts.WALK_ONE_BLOCK_COST);
            // but if there isn't, there is still a way to the crops
            assertTrue(height + " down", field < ActionCosts.COST_INF);
        }
    }

    @Test
    public void walkingOverAFieldIsAsGoodAsEver() {
        MadeUpWorld world = new MadeUpWorld().with(1, FLOOR, 0, Blocks.FARMLAND);
        assertEquals(MovementTraverse.cost(new MadeUpWorld().context(), 0, FLOOR + 1, 0, 1, 0), MovementTraverse.cost(world.context(), 0, FLOOR + 1, 0, 1, 0), 0);
    }
}
