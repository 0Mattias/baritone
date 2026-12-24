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

package baritone.pathing.movement;

import baritone.TestSettings;
import baritone.api.pathing.movement.ActionCosts;
import baritone.pathing.movement.movements.MovementAscend;
import baritone.pathing.movement.movements.MovementDiagonal;
import baritone.pathing.movement.movements.MovementTraverse;
import baritone.utils.pathing.MutableMoveResult;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.BeforeClass;
import org.junit.Test;

import static baritone.pathing.movement.MadeUpWorld.FLOOR;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Some blocks aren't in the way of a mob's path, but we have to step onto them.
 */
public class LowBlocksTest {

    @BeforeClass
    public static void setUp() {
        TestSettings.get();
    }

    private static void assertPassable(String what, boolean expected, MadeUpWorld world) {
        assertEquals(what, expected, MovementHelper.canWalkThrough(world, 0, FLOOR + 1, 0));
        assertEquals(what + " in a search", expected, MovementHelper.canWalkThrough(world.context(), 0, FLOOR + 1, 0));
    }

    private static MadeUpWorld with(Block block) {
        return new MadeUpWorld().with(0, FLOOR + 1, 0, block);
    }

    @Test
    public void steppingOntoThemTakesRoom() {
        for (Block block : new Block[]{Blocks.CANDLE, Blocks.DYED_CANDLE.red(), Blocks.DAYLIGHT_DETECTOR}) {
            assertPassable(block + " in the open", true, with(block));
            assertPassable(block + " beside a wall", true, with(block).with(1, FLOOR + 1, 0, Blocks.STONE).with(1, FLOOR + 2, 0, Blocks.STONE).with(1, FLOOR + 3, 0, Blocks.STONE));
            assertPassable(block + " under a low ceiling", false, with(block).with(0, FLOOR + 3, 0, Blocks.STONE));
            assertPassable(block + " behind a doorway", false, with(block).with(1, FLOOR + 3, 0, Blocks.STONE));
            assertPassable(block + " at the height of our head", false, with(block).with(0, FLOOR, 0, Blocks.AIR));
        }
        assertPassable("a carpet", true, with(Blocks.CARPET.white()).with(0, FLOOR + 3, 0, Blocks.STONE));
    }

    @Test
    public void aStepUpWithADaylightDetectorOnItIsTooHigh() {
        for (Block block : new Block[]{Blocks.AIR, Blocks.CANDLE, Blocks.DAYLIGHT_DETECTOR}) {
            MadeUpWorld world = new MadeUpWorld().with(0, FLOOR + 1, 0, Blocks.STONE).with(0, FLOOR + 2, 0, block);
            assertEquals(block.toString(), block != Blocks.DAYLIGHT_DETECTOR, MovementAscend.cost(world.context(), -1, FLOOR + 1, 0, 0, 0) < ActionCosts.COST_INF);
        }
    }

    @Test
    public void someAreBetterNotSteppedOn() {
        assertPassable("sculk shrieker", false, with(Blocks.SCULK_SHRIEKER));
        assertPassable("turtle egg", false, with(Blocks.TURTLE_EGG));
        MutableMoveResult result = new MutableMoveResult();
        MovementDiagonal.cost(with(Blocks.SCULK_SHRIEKER).context(), -1, FLOOR + 1, 0, 0, 1, result);
        assertEquals("past the corner of a shrieker", ActionCosts.COST_INF, result.cost, 0);
    }

    @Test
    public void eggsAreTheLastThingToBreak() {
        double eggs = MovementTraverse.cost(with(Blocks.TURTLE_EGG).context(), -1, FLOOR + 1, 0, 0, 0);
        double dirt = MovementTraverse.cost(with(Blocks.DIRT).context(), -1, FLOOR + 1, 0, 0, 0);
        assertTrue(eggs + " and " + dirt, eggs > dirt * 5);
        assertTrue(eggs < ActionCosts.COST_INF);
    }
}
