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

import baritone.TestBaritone;
import baritone.TestWorld;
import baritone.api.pathing.movement.MovementStatus;
import baritone.api.utils.BetterBlockPos;
import baritone.pathing.movement.Movement;
import baritone.pathing.movement.MovementState;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Under a low roof, a jump up a flight of stairs ends on the low half of the next one. From there it's half a step up,
 * and no reason to turn around.
 */
public class StairwellTest {

    private static final BetterBlockPos FIRST = new BetterBlockPos(5, 61, 5);
    private static final BetterBlockPos SECOND = new BetterBlockPos(6, 62, 5);
    private static final BetterBlockPos THIRD = new BetterBlockPos(7, 63, 5);

    private TestWorld world;

    @Before
    public void setUp() {
        world = new TestWorld();
        BlockState stair = Blocks.OAK_STAIRS.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.EAST);
        for (BetterBlockPos pos : new BetterBlockPos[]{FIRST, SECOND, THIRD}) {
            world.set(pos.x, pos.y - 1, pos.z, stair);
        }
        // on the low half of the second one
        world.standAt(6.2, 61.5, 5.5);
    }

    private Movement climb(BetterBlockPos from, BetterBlockPos to) {
        return new MovementAscend(TestBaritone.with(world), from, to);
    }

    private MovementStatus status(Movement movement) {
        return movement.updateState(new MovementState().setStatus(MovementStatus.WAITING)).getStatus();
    }

    @Test
    public void goesOnFromTheLowHalf() {
        assertEquals("up from it", MovementStatus.RUNNING, status(climb(SECOND, THIRD)));
        assertEquals("up onto it", MovementStatus.RUNNING, status(climb(FIRST, SECOND)));
    }

    @Test
    public void theLowHalfIsOnTheWay() {
        assertTrue("up from it", climb(SECOND, THIRD).getValidPositions().contains(world.playerFeet()));
        assertTrue("up onto it", climb(FIRST, SECOND).getValidPositions().contains(world.playerFeet()));
    }

    @Test
    public void besideTheStairsIsNot() {
        world.standAt(6.2, 61.5, 6.5);
        assertEquals(MovementStatus.UNREACHABLE, status(climb(SECOND, THIRD)));
        assertFalse(climb(SECOND, THIRD).getValidPositions().contains(world.playerFeet()));
        assertFalse(climb(FIRST, SECOND).getValidPositions().contains(world.playerFeet()));
    }
}
