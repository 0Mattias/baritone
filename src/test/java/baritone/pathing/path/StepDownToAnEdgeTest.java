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

package baritone.pathing.path;

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.TestWorld;
import baritone.api.pathing.movement.IMovement;
import baritone.api.pathing.movement.MovementStatus;
import baritone.api.utils.BetterBlockPos;
import baritone.pathing.movement.Movement;
import baritone.pathing.movement.MovementState;
import baritone.pathing.movement.movements.MovementDescend;
import baritone.pathing.movement.movements.MovementDiagonal;
import baritone.pathing.movement.movements.MovementFall;
import baritone.pathing.movement.movements.MovementTraverse;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * One step down to the east, and after that there's nothing. Whoever goes too fast, or lets go of the keys on the way
 * down, falls off.
 */
public class StepDownToAnEdgeTest {

    private static final BetterBlockPos TOP = new BetterBlockPos(5, 62, 5);
    private static final BetterBlockPos BOTTOM = new BetterBlockPos(6, 61, 5);

    private TestWorld world;
    private Baritone baritone;
    private MovementDescend step;

    @Before
    public void setUp() {
        world = new TestWorld();
        world.set(5, 61, 5, Blocks.STONE.defaultBlockState());
        world.set(6, 60, 5, Blocks.STONE.defaultBlockState());
        world.standAt(6.7, 61.7, 5.5); // in the air
        baritone = TestBaritone.with(world);
        step = new MovementDescend(baritone, TOP, BOTTOM);
        TestBaritone.set(Movement.class, step, "currentState", new MovementState().setStatus(MovementStatus.RUNNING));
    }

    private void afterTheStep(int y, Block block) {
        world.set(7, y, 5, block.defaultBlockState());
    }

    private boolean careful(IMovement... next) {
        IMovement[] movements = new IMovement[next.length + 1];
        movements[0] = step;
        System.arraycopy(next, 0, movements, 1, next.length);
        return PathExecutor.mustLandOnDest(Arrays.asList(movements), 0);
    }

    @Test
    public void noLettingGoInTheAir() {
        assertFalse(step.safeToCancel());
        afterTheStep(60, Blocks.STONE);
        assertTrue("there's a floor to slide on", step.safeToCancel());
    }

    /**
     * At a castle's roof of stairs he took the next step, round the corner, while still in the air, and went over the edge
     */
    @Test
    public void notThereBeforeHeLands() {
        world.standAt(6.5, 61.4, 5.5);
        TestBaritone.set(Entity.class, world.player(), "blockPosition", new BlockPos(6, 61, 5));
        assertEquals("goes straight on", MovementStatus.SUCCESS, step.updateState(new MovementState().setStatus(MovementStatus.WAITING)).getStatus());
        step.forceSafeMode();
        assertEquals("the path turns here", MovementStatus.RUNNING, step.updateState(new MovementState().setStatus(MovementStatus.WAITING)).getStatus());
        TestBaritone.set(Entity.class, world.player(), "onGround", true);
        assertEquals("landed", MovementStatus.SUCCESS, step.updateState(new MovementState().setStatus(MovementStatus.WAITING)).getStatus());
        TestBaritone.set(Entity.class, world.player(), "onGround", false);
        afterTheStep(60, Blocks.STONE);
        assertEquals("no edge", MovementStatus.SUCCESS, step.updateState(new MovementState().setStatus(MovementStatus.WAITING)).getStatus());
    }

    @Test
    public void slowIfThePathEndsOrTurns() {
        assertTrue("ends", careful());
        assertTrue("turns", careful(new MovementTraverse(baritone, BOTTOM, BOTTOM.south())));
        assertTrue("half", careful(new MovementDiagonal(baritone, BOTTOM, Direction.EAST, Direction.SOUTH, 0)));
        assertTrue("has to place the floor first", careful(new MovementTraverse(baritone, BOTTOM, BOTTOM.east())));
        // these go straight on over the edge
        assertFalse(careful(new MovementDescend(baritone, BOTTOM, BOTTOM.east().below())));
        assertFalse(careful(new MovementFall(baritone, BOTTOM, BOTTOM.east().below(3))));
    }

    @Test
    public void asFastAsEverIfThereIsNoEdge() {
        afterTheStep(60, Blocks.STONE);
        assertFalse(careful());
        afterTheStep(60, Blocks.WATER);
        assertFalse(careful());
        afterTheStep(60, Blocks.AIR);
        afterTheStep(59, Blocks.STONE);
        assertFalse("one more step down", careful());
        afterTheStep(60, Blocks.LAVA);
        assertTrue("a shallow pool of lava", careful());
    }
}
