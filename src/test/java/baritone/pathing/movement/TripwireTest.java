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
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.TripWireBlock;
import net.minecraft.world.level.block.TripWireHookBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.BeforeClass;
import org.junit.Test;

import static baritone.pathing.movement.MadeUpWorld.FLOOR;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Breaking the wire of a trap sets it off as much as walking into it.
 */
public class TripwireTest {

    @BeforeClass
    public static void setUp() {
        TestSettings.get();
    }

    private static BlockState wire(boolean armed) {
        return Blocks.TRIPWIRE.defaultBlockState().setValue(TripWireBlock.ATTACHED, armed);
    }

    private static MadeUpWorld with(BlockState wire) {
        return new MadeUpWorld().with(1, FLOOR + 1, 0, wire);
    }

    private static double cost(BlockState wire) {
        return MovementTraverse.cost(with(wire).context(), 0, FLOOR + 1, 0, 1, 0);
    }

    @Test
    public void theWireOfATrapStaysWhole() {
        assertEquals(ActionCosts.COST_INF, cost(wire(true)), 0);
        assertTrue(MovementHelper.avoidBreaking(with(wire(true)), 1, FLOOR + 1, 0, wire(true)));
    }

    @Test
    public void stringThatBelongsToNoTrapCanGo() {
        assertTrue(cost(wire(false)) < ActionCosts.COST_INF);
        assertFalse(MovementHelper.avoidBreaking(with(wire(false)), 1, FLOOR + 1, 0, wire(false)));
    }

    /**
     * A block that he digs beside it drops onto the wire, and that sets off the trap as well
     */
    @Test
    public void nothingIsDugNextToIt() {
        for (BlockState next : new BlockState[]{wire(true), Blocks.TRIPWIRE_HOOK.defaultBlockState().setValue(TripWireHookBlock.ATTACHED, true)}) {
            assertEquals(ActionCosts.COST_INF, digBeside(next), 0);
        }
        for (BlockState next : new BlockState[]{wire(false), Blocks.TRIPWIRE_HOOK.defaultBlockState()}) {
            assertTrue(digBeside(next) < ActionCosts.COST_INF);
        }
    }

    private static double digBeside(BlockState next) {
        return MovementTraverse.cost(with(next).with(1, FLOOR + 1, 1, Blocks.STONE).context(), 0, FLOOR + 1, 1, 1, 1);
    }

    @Test
    public void weDoNotCutTheCornerOverIt() {
        MutableMoveResult result = new MutableMoveResult();
        MovementDiagonal.cost(with(wire(true)).context(), 0, FLOOR + 1, 0, 1, 1, result);
        assertEquals(ActionCosts.COST_INF, result.cost, 0);
    }
}
