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
import baritone.TestSettings;
import baritone.TestWorld;
import baritone.api.pathing.movement.ActionCosts;
import baritone.api.pathing.movement.MovementStatus;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.MadeUpWorld;
import baritone.pathing.movement.MovementHelper;
import baritone.pathing.movement.MovementState;
import baritone.utils.pathing.MutableMoveResult;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.BeforeClass;
import org.junit.Test;

import static baritone.pathing.movement.MadeUpWorld.FLOOR;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Scaffolding holds whoever is on top of it, and only lets them down when they sneak. From the side it's open.
 */
public class ScaffoldingTest {

    @BeforeClass
    public static void setUp() {
        TestSettings.get();
    }

    /**
     * A tower on the floor at 0, 0
     */
    private static MadeUpWorld tower(int height) {
        MadeUpWorld world = new MadeUpWorld();
        for (int y = FLOOR + 1; y <= FLOOR + height; y++) {
            world.with(0, y, 0, Blocks.SCAFFOLDING);
        }
        return world;
    }

    private static MutableMoveResult stepOff(MadeUpWorld world, int y) {
        MutableMoveResult result = new MutableMoveResult();
        MovementDescend.cost(world.context(), -1, y, 0, 0, 0, result);
        return result;
    }

    @Test
    public void itIsAFloor() {
        assertTrue(MovementHelper.canWalkOn(tower(1), 0, FLOOR + 1, 0));
        assertTrue(MovementHelper.canWalkOn(tower(1).context(), 0, FLOOR + 1, 0));
        assertTrue("from the side", MovementHelper.canWalkThrough(tower(1).context(), 0, FLOOR + 1, 0));
    }

    @Test
    public void weDoNotFallThroughIt() {
        // level with the top of the tower, so there's no step down there
        assertEquals(ActionCosts.COST_INF, stepOff(tower(5), FLOOR + 6).cost, 0);
        // and from higher up, that's where we land
        MutableMoveResult step = stepOff(tower(5), FLOOR + 7);
        assertTrue(step.cost < ActionCosts.COST_INF);
        assertEquals(FLOOR + 6, step.y);
        MutableMoveResult fall = stepOff(tower(5), FLOOR + 9);
        assertTrue(fall.cost < ActionCosts.COST_INF);
        assertEquals(FLOOR + 6, fall.y);
    }

    @Test
    public void weDoNotJumpOntoItFromTheSide() {
        assertTrue(MovementAscend.cost(new MadeUpWorld().with(0, FLOOR + 1, 0, Blocks.STONE).context(), -1, FLOOR + 1, 0, 0, 0) < ActionCosts.COST_INF);
        assertEquals(ActionCosts.COST_INF, MovementAscend.cost(tower(1).context(), -1, FLOOR + 1, 0, 0, 0), 0);
    }

    @Test
    public void theWayDownIsToSneak() {
        assertEquals(ActionCosts.LADDER_DOWN_ONE_COST, MovementDownward.cost(tower(5).context(), 0, FLOOR + 6, 0), 0);
        assertTrue(downwardSneaks(Blocks.SCAFFOLDING, 5.5));
        assertFalse("still on the block next to it", downwardSneaks(Blocks.SCAFFOLDING, 5.2));
        assertFalse(downwardSneaks(Blocks.AIR, 5.5));
    }

    private static boolean downwardSneaks(Block below, double x) {
        TestWorld world = new TestWorld();
        world.set(5, FLOOR, 5, Blocks.STONE.defaultBlockState());
        world.set(5, FLOOR + 1, 5, below.defaultBlockState());
        world.standAt(x, FLOOR + 2, 5.5);
        BetterBlockPos src = new BetterBlockPos(5, FLOOR + 2, 5);
        MovementState state = new MovementDownward(TestBaritone.with(world), src, src.below()).updateState(new MovementState().setStatus(MovementStatus.WAITING));
        assertEquals(MovementStatus.RUNNING, state.getStatus());
        return state.getInputStates().getOrDefault(Input.SNEAK, false);
    }

    @Test
    public void noPlacingBlocksFromIt() {
        // that takes sneaking, too
        MadeUpWorld world = tower(5);
        assertEquals(ActionCosts.COST_INF, MovementPillar.cost(world.context(), 0, FLOOR + 6, 0), 0);
        assertEquals(ActionCosts.COST_INF, MovementTraverse.cost(world.context(), 0, FLOOR + 6, 0, 1, 0), 0);
        world.with(2, FLOOR + 5, 0, Blocks.STONE).with(2, FLOOR + 6, 0, Blocks.STONE);
        assertEquals("with a block to place against", ActionCosts.COST_INF, MovementTraverse.cost(world.context(), 0, FLOOR + 6, 0, 1, 0), 0);
        assertEquals("and a step up", ActionCosts.COST_INF, MovementAscend.cost(world.context(), 0, FLOOR + 6, 0, 1, 0), 0);
    }
}
