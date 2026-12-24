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
import baritone.api.utils.input.Input;
import baritone.pathing.movement.MovementState;
import net.minecraft.core.BlockPos;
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
 * Opening a door is a right click, and that does something with whatever we look at. So look at the door first.
 */
public class DoorClickTest {

    private TestWorld world;

    @Before
    public void setUp() {
        world = new TestWorld();
        for (int x = 3; x <= 8; x++) {
            world.set(x, 60, 5, Blocks.STONE.defaultBlockState());
        }
        BlockState door = Blocks.OAK_DOOR.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.EAST);
        world.set(6, 61, 5, door);
        world.set(6, 62, 5, door);
        world.set(5, 61, 7, Blocks.CHEST.defaultBlockState());
        world.standAt(5.5, 61, 5.5);
    }

    private MovementState walkThroughTheDoor(BlockPos lookingAt) {
        world.lookAt(lookingAt);
        MovementTraverse movement = new MovementTraverse(TestBaritone.with(world), new BetterBlockPos(5, 61, 5), new BetterBlockPos(6, 61, 5));
        return movement.updateState(new MovementState().setStatus(MovementStatus.WAITING));
    }

    @Test
    public void turnsToTheDoorFirst() {
        for (BlockPos elsewhere : new BlockPos[]{null, new BlockPos(5, 61, 7), new BlockPos(6, 60, 5)}) {
            MovementState state = walkThroughTheDoor(elsewhere);
            assertFalse("clicked " + elsewhere, state.getInputStates().getOrDefault(Input.CLICK_RIGHT, false));
            assertFalse("walked into it", state.getInputStates().getOrDefault(Input.MOVE_FORWARD, false));
            // east
            assertEquals(-90, state.getTarget().getRotation().get().normalize().getYaw(), 1);
        }
    }

    @Test
    public void thenClicks() {
        assertTrue(walkThroughTheDoor(new BlockPos(6, 61, 5)).getInputStates().getOrDefault(Input.CLICK_RIGHT, false));
        assertTrue("the other half", walkThroughTheDoor(new BlockPos(6, 62, 5)).getInputStates().getOrDefault(Input.CLICK_RIGHT, false));
    }
}
