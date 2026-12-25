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
import baritone.pathing.movement.movements.MovementDiagonal;
import baritone.pathing.movement.movements.MovementTraverse;
import baritone.utils.pathing.MutableMoveResult;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.BeforeClass;
import org.junit.Test;

import static baritone.pathing.movement.MadeUpWorld.FLOOR;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The chest room of a desert pyramid has a pressure plate in its middle and TNT under the floor. Going straight across
 * costs the least, and that is over the plate.
 */
public class TrapPlateTest {

    private static final int Y = FLOOR + 1; // where the feet are

    @BeforeClass
    public static void setUp() {
        TestSettings.get();
    }

    private static MadeUpWorld plate(Block plate) {
        return new MadeUpWorld().with(1, Y, 0, plate);
    }

    // nine of them, two blocks below the plate
    private static MadeUpWorld pyramid() {
        MadeUpWorld world = plate(Blocks.STONE_PRESSURE_PLATE);
        for (int x = 0; x <= 2; x++) {
            for (int z = -1; z <= 1; z++) {
                world.with(x, Y - 2, z, Blocks.TNT);
            }
        }
        return world;
    }

    private static double across(MadeUpWorld world) {
        return MovementTraverse.cost(world.context(), 0, Y, 0, 1, 0);
    }

    private static double pastTheCorner(MadeUpWorld world) {
        MutableMoveResult result = new MutableMoveResult();
        MovementDiagonal.cost(world.context(), 0, Y, 0, 1, 1, result);
        return result.cost;
    }

    @Test
    public void doesNotStepOnThatOfAPyramid() {
        assertEquals("walks over it, or runs up to it to break it", ActionCosts.COST_INF, across(pyramid()), 0);
        assertFalse(MovementHelper.canWalkThrough(pyramid(), 1, Y, 0));
        assertEquals("touches it", ActionCosts.COST_INF, pastTheCorner(pyramid()), 0);
        assertFalse(MovementHelper.fullyPassable(pyramid().context(), 1, Y, 0));
    }

    @Test
    public void allOthersAreJustThere() {
        for (Block block : new Block[]{Blocks.STONE_PRESSURE_PLATE, Blocks.OAK_PRESSURE_PLATE, Blocks.LIGHT_WEIGHTED_PRESSURE_PLATE}) {
            assertEquals(block.toString(), across(new MadeUpWorld()), across(plate(block)), 0);
            assertEquals(block.toString(), pastTheCorner(new MadeUpWorld()), pastTheCorner(plate(block)), 0);
            assertTrue(block.toString(), MovementHelper.fullyPassable(plate(block).context(), 1, Y, 0));
        }
        assertTrue("too far down for it", MovementHelper.canWalkThrough(plate(Blocks.STONE_PRESSURE_PLATE).with(1, Y - 3, 0, Blocks.TNT), 1, Y, 0));
    }

    @Test
    public void anyTntThatGetsItsPower() {
        for (Direction side : Direction.values()) {
            for (int below = 0; below <= 1; below++) {
                if (below == 0 && side == Direction.UP || below == 1 && side == Direction.UP) {
                    continue; // that's over our heads, and the plate itself
                }
                MadeUpWorld world = plate(Blocks.STONE_PRESSURE_PLATE).with(1 + side.getStepX(), Y - below + side.getStepY(), side.getStepZ(), Blocks.TNT);
                assertFalse(side + " " + below, MovementHelper.canWalkThrough(world, 1, Y, 0));
            }
        }
    }
}
