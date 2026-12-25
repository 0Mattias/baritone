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
import baritone.pathing.movement.Movement;
import baritone.pathing.movement.MovementState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * A shut fence gate gets opened, whichever way we go through it.
 */
public class FenceGateTest {

    private static final BetterBlockPos SRC = new BetterBlockPos(5, 61, 5);

    private TestWorld world;

    @Before
    public void setUp() {
        world = new TestWorld();
        for (int x = 3; x <= 7; x++) {
            for (int z = 3; z <= 7; z++) {
                world.set(x, 60, z, Blocks.STONE.defaultBlockState());
            }
        }
        world.standAt(5.5, 61, 5.5);
        world.joinGame();
    }

    @After
    public void leaveGame() {
        TestWorld.leaveGame();
    }

    private void gate(BlockPos pos, Direction facing) {
        world.set(pos.getX(), pos.getY(), pos.getZ(), Blocks.OAK_FENCE_GATE.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, facing));
    }

    /**
     * Whether the movement right clicks when we look at this
     */
    private boolean clicks(Movement movement, BlockPos lookingAt) {
        world.lookAt(lookingAt);
        MovementState state = movement.updateState(new MovementState().setStatus(MovementStatus.WAITING));
        return state.getInputStates().getOrDefault(Input.CLICK_RIGHT, false);
    }

    private boolean traverseClicks(BetterBlockPos dest, BlockPos lookingAt) {
        return clicks(new MovementTraverse(TestBaritone.with(world), SRC, dest), lookingAt);
    }

    private boolean diagonalClicks(BlockPos lookingAt) {
        return clicks(new MovementDiagonal(TestBaritone.with(world), SRC, Direction.SOUTH, Direction.EAST, 0), lookingAt);
    }

    @Test
    public void onTheLevel() {
        BlockPos gate = new BlockPos(6, 61, 5);
        gate(gate, Direction.EAST);
        assertTrue(traverseClicks(SRC.east(), gate));
    }

    @Test
    public void onAStepUp() {
        world.set(6, 61, 5, Blocks.STONE.defaultBlockState());
        BlockPos gate = new BlockPos(6, 62, 5);
        gate(gate, Direction.EAST);
        assertTrue(clicks(new MovementAscend(TestBaritone.with(world), SRC, SRC.east().above()), gate));
    }

    @Test
    public void onAStepDown() {
        world.set(6, 60, 5, Blocks.AIR.defaultBlockState());
        world.set(6, 59, 5, Blocks.STONE.defaultBlockState());
        BlockPos top = new BlockPos(6, 61, 5);
        gate(top, Direction.EAST);
        assertTrue("at our height", clicks(new MovementDescend(TestBaritone.with(world), SRC, SRC.east().below()), top));
        world.set(6, 61, 5, Blocks.AIR.defaultBlockState());
        BlockPos bottom = new BlockPos(6, 60, 5);
        gate(bottom, Direction.EAST);
        assertTrue("at the bottom", clicks(new MovementDescend(TestBaritone.with(world), SRC, SRC.east().below()), bottom));
    }

    @Test
    public void theOneWeStandIn() {
        // up against it, which is in its block already
        gate(SRC, Direction.SOUTH);
        world.standAt(5.5, 61, 5.075);
        assertTrue("to the other side", traverseClicks(SRC.south(), new BlockPos(5, 61, 5)));
        assertFalse("back", traverseClicks(SRC.north(), new BlockPos(5, 61, 5)));
        assertFalse("along it", traverseClicks(SRC.east(), new BlockPos(5, 61, 5)));
    }

    @Test
    public void aroundACorner() {
        BlockPos gate = new BlockPos(5, 61, 6);
        gate(gate, Direction.SOUTH);
        assertFalse("there is room to go past it", diagonalClicks(gate));
        world.set(6, 61, 5, Blocks.STONE.defaultBlockState());
        assertTrue(diagonalClicks(gate));
        world.set(6, 61, 5, Blocks.AIR.defaultBlockState());
        world.set(5, 61, 6, Blocks.AIR.defaultBlockState());
        BlockPos dest = new BlockPos(6, 61, 6);
        gate(dest, Direction.SOUTH);
        assertTrue("at the end", diagonalClicks(dest));
    }
}
