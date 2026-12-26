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
import baritone.pathing.movement.Movement;
import baritone.pathing.movement.MovementState;
import baritone.pathing.movement.Moves;
import baritone.utils.pathing.MutableMoveResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.BeforeClass;
import org.junit.Test;

import static baritone.pathing.movement.MadeUpWorld.FLOOR;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * A ladder that ends a few blocks above the floor. We let ourselves down on it and drop the rest.
 */
public class LadderAboveFloorTest {

    @BeforeClass
    public static void setUp() {
        TestSettings.get(); // before anything of the game is touched
    }

    /**
     * With that many blocks of air below the ladder
     */
    private static MadeUpWorld ladder(Block block, int air) {
        MadeUpWorld world = new MadeUpWorld();
        for (int y = 1; y <= 4; y++) {
            world.with(0, FLOOR + air + y, 0, block);
        }
        return world;
    }

    private static MutableMoveResult down(MadeUpWorld world, int fromY) {
        MutableMoveResult result = new MutableMoveResult();
        Moves.DOWNWARD.apply(world.context(), 0, fromY, 0, result);
        return result;
    }

    @Test
    public void letsGoWhereItDoesNotHurt() {
        for (Block block : new Block[]{Blocks.LADDER, Blocks.VINE}) {
            for (int air = 1; air <= 3; air++) {
                int last = FLOOR + air + 1;
                MutableMoveResult onto = down(ladder(block, air), last + 1);
                MutableMoveResult off = down(ladder(block, air), last);
                if (air > 1) { // from further up it's only the way onto the last one
                    assertEquals(FLOOR + 1, onto.y);
                    assertEquals(ActionCosts.LADDER_DOWN_ONE_COST + ActionCosts.FALL_N_BLOCKS_COST[air], onto.cost, 0);
                }
                assertEquals(FLOOR + 1, off.y);
                assertEquals(ActionCosts.FALL_N_BLOCKS_COST[air], off.cost, 0);
            }
            assertTrue("four down", down(ladder(block, 4), FLOOR + 6).cost >= ActionCosts.COST_INF);
        }
    }

    @Test
    public void nothingChangesHigherUp() {
        MutableMoveResult result = down(ladder(Blocks.LADDER, 3), FLOOR + 6);
        assertEquals(FLOOR + 5, result.y);
        assertEquals(ActionCosts.LADDER_DOWN_ONE_COST, result.cost, 0);
    }

    @Test
    public void looksBeforeItLetsGo() {
        for (Block block : new Block[]{Blocks.LAVA, Blocks.CACTUS, Blocks.FIRE, Blocks.STONE_SLAB, Blocks.TURTLE_EGG}) {
            assertTrue(block.toString(), down(ladder(Blocks.LADDER, 3).with(0, FLOOR + 1, 0, block), FLOOR + 5).cost >= ActionCosts.COST_INF);
        }
        assertTrue("no ladder at all", down(new MadeUpWorld().with(0, FLOOR + 5, 0, Blocks.STONE), FLOOR + 6).cost >= ActionCosts.COST_INF);
    }

    @Test
    public void theStepGoesAllTheWay() {
        TestWorld world = new TestWorld();
        Movement step = Moves.DOWNWARD.apply0(ladder(Blocks.LADDER, 3).context(TestBaritone.with(world)), new BetterBlockPos(0, FLOOR + 5, 0));
        assertEquals(new BetterBlockPos(0, FLOOR + 1, 0), step.getDest());
        assertEquals(5, step.getValidPositions().size());
        // where there's no step at all it says so, and doesn't claim to end anywhere else
        assertEquals(new BetterBlockPos(0, 0, 0), Moves.DOWNWARD.apply0(new MadeUpWorld().context(TestBaritone.with(world)), new BetterBlockPos(0, 1, 0)).getDest());
    }

    private static MovementState drop(double x, double y, boolean onGround) {
        TestWorld world = new TestWorld();
        world.set(5, FLOOR, 5, Blocks.STONE.defaultBlockState());
        world.set(5, FLOOR + 4, 5, Blocks.LADDER.defaultBlockState());
        world.standAt(x, y, 5.5);
        TestBaritone.set(Entity.class, world.player(), "onGround", onGround);
        Movement step = new MovementDownward(TestBaritone.with(world), new BetterBlockPos(5, FLOOR + 5, 5), new BetterBlockPos(5, FLOOR + 1, 5));
        MovementState state = new MovementState().setStatus(MovementStatus.WAITING);
        for (int i = 0; i < 20; i++) {
            state.getInputStates().clear();
            step.updateState(state.setStatus(MovementStatus.WAITING));
        }
        return state;
    }

    @Test
    public void isDoneOnTheFloor() {
        assertEquals(MovementStatus.RUNNING, drop(5.5, FLOOR + 1.9, false).getStatus());
        assertEquals(MovementStatus.SUCCESS, drop(5.5, FLOOR + 1, true).getStatus());
    }

    @Test
    public void doesNotClimbUpAgain() {
        // pushing against the ladder takes us up
        assertFalse(drop(5.55, FLOOR + 4.5, false).getInputStates().getOrDefault(Input.MOVE_FORWARD, false));
        assertTrue("still over the edge", drop(5.2, FLOOR + 4.5, false).getInputStates().getOrDefault(Input.MOVE_FORWARD, false));
    }

    /**
     * The middle of the block is over the edge of the last piece, so it holds us up
     */
    @Test
    public void walksOffTheEdgeOfTheLastPiece() {
        assertTrue(drop(5.4, FLOOR + 5, true).getInputStates().getOrDefault(Input.MOVE_FORWARD, false));
    }
}
