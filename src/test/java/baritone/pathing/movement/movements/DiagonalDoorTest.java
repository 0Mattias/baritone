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
import baritone.pathing.movement.CalculationContext;
import baritone.utils.BlockStateInterface;
import baritone.utils.pathing.BetterWorldBorder;
import baritone.utils.pathing.MutableMoveResult;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.border.WorldBorder;
import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * A door that hangs across a diagonal is in the way of it, whichever of the two ends it is at.
 */
public class DiagonalDoorTest {

    private static final int FLOOR = 60;

    @BeforeClass
    public static void setUp() {
        TestSettings.get();
    }

    private static double cost(BlockState door, int doorX, int doorZ, int x, int z, int destX, int destZ) {
        BlockStateInterface bsi = new BlockStateInterface(new BetterWorldBorder(new WorldBorder()), -64, 384) {
            @Override
            protected BlockState getUncached(int blockX, int y, int blockZ) {
                y += minY;
                if (y > FLOOR && y <= FLOOR + 2 && blockX == doorX && blockZ == doorZ) {
                    return door;
                }
                return (y <= FLOOR ? Blocks.STONE : Blocks.AIR).defaultBlockState();
            }

            @Override
            public boolean isLoaded(int blockX, int blockZ) {
                return true;
            }

            @Override
            public boolean worldContainsLoadedChunk(int blockX, int blockZ) {
                return true;
            }
        };
        CalculationContext context = new CalculationContext(null, true, null, null, bsi, null, false, false, true, 0, 0) {};
        MutableMoveResult result = new MutableMoveResult();
        result.reset();
        MovementDiagonal.cost(context, x, FLOOR + 1, z, destX, destZ, result);
        return result.cost;
    }

    @Test
    public void isInTheWayFromEitherEnd() {
        for (int x : new int[]{-1, 1}) {
            for (int z : new int[]{-1, 1}) {
                int inTheWay = 0;
                for (Direction facing : Direction.Plane.HORIZONTAL) {
                    for (DoorHingeSide hinge : DoorHingeSide.values()) {
                        BlockState door = Blocks.OAK_DOOR.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, facing).setValue(DoorBlock.HINGE, hinge);
                        // the door is at 100, 200, and the other end is next to it
                        double from = cost(door, 100, 200, 100, 200, 100 + x, 200 + z);
                        double to = cost(door, 100, 200, 100 + x, 200 + z, 100, 200);
                        assertEquals("towards " + x + " " + z + " from one that faces " + facing + ", hinge " + hinge, from, to, 0);
                        if (from >= ActionCosts.COST_INF) {
                            inTheWay++;
                        }
                    }
                }
                assertTrue("none of them is in the way", inTheWay > 0);
                assertTrue("all of them are in the way", inTheWay < 8);
            }
        }
    }

    @Test
    public void aDoorThatHangsAcross() {
        BlockState door = Blocks.OAK_DOOR.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.EAST).setValue(DoorBlock.HINGE, DoorHingeSide.LEFT);
        assertEquals(ActionCosts.COST_INF, cost(door, 1, 1, 0, 0, 1, 1), 0);
        assertTrue(cost(Blocks.AIR.defaultBlockState(), 1, 1, 0, 0, 1, 1) < ActionCosts.COST_INF);
    }
}
