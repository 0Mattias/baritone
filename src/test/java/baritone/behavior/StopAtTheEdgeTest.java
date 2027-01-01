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
package baritone.behavior;

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.TestWorld;
import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.movement.IMovement;
import baritone.api.pathing.movement.MovementStatus;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.CalculationContext;
import baritone.pathing.movement.movements.MovementDescend;
import baritone.pathing.movement.movements.MovementTraverse;
import baritone.pathing.path.PathExecutor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * What happens when a path is over: on ice we slide on, and after a step that didn't work the same one comes again.
 */
public class StopAtTheEdgeTest {

    private TestWorld world;
    private Baritone baritone;
    private PathingBehavior pathing;

    @Before
    public void setUp() {
        world = new TestWorld();
        TestBaritone.set(Player.class, world.player(), "abilities", new Abilities());
        TestBaritone.set(Entity.class, world.player(), "onGround", true);
        baritone = TestBaritone.with(world);
        pathing = baritone.getPathingBehavior();
        TestBaritone.set(Behavior.class, pathing, "ctx", world);
    }

    /**
     * On three blocks of this in a row, with nothing at either end, at the start of the last one
     */
    private void arrive(Block floor, double speed) {
        for (int x = 3; x <= 5; x++) {
            world.set(x, 60, 5, floor.defaultBlockState());
        }
        world.standAt(5.1, 61, 5.5);
        TestBaritone.set(Entity.class, world.player(), "deltaMovement", new Vec3(speed, -0.0784, 0));
    }

    private boolean sneaks() {
        return sneaks(true);
    }

    private boolean sneaks(boolean ended) {
        pathing.stopBeforeTheEdge(ended);
        return baritone.getInputOverrideHandler().isInputForcedDown(Input.SNEAK);
    }

    /**
     * Where a step was to go in front of the wall, that was cancelled, and the last bit of speed carried him over the edge
     */
    @Test
    public void holdsOnWhenItLeansOut() {
        arrive(Blocks.STONE, 0.03);
        assertFalse("in the middle of it", sneaks());
        world.standAt(6.2, 61, 5.5);
        assertTrue(sneaks());
        TestBaritone.set(Entity.class, world.player(), "deltaMovement", new Vec3(0, -0.0784, 0));
        assertFalse(sneaks());
    }

    @Test
    public void sneaksUntilItStands() {
        arrive(Blocks.PACKED_ICE, 0.2);
        assertTrue(sneaks());
        world.standAt(6.2, 61, 5.5); // held at the edge, with our feet on the last bit of it
        TestBaritone.set(Entity.class, world.player(), "deltaMovement", new Vec3(0.01, -0.0784, 0));
        assertTrue("lets go while it still slides", sneaks());
        TestBaritone.set(Entity.class, world.player(), "deltaMovement", new Vec3(0.0027, -0.0784, 0.0027));
        assertTrue("that's still too fast to stand", sneaks());
        TestBaritone.set(Entity.class, world.player(), "deltaMovement", new Vec3(0, -0.0784, 0));
        assertFalse(sneaks());
    }

    @Test
    public void thePlayerCanWalkWhereTheyWant() {
        arrive(Blocks.PACKED_ICE, 0.2);
        assertFalse("with no path that has ended", sneaks(false));
        assertTrue(sneaks(true));
        assertTrue("and not only for a tick", sneaks(false));
    }

    @Test
    public void onlyWhereThatIsNeeded() {
        arrive(Blocks.STONE, 0.2);
        assertFalse("on stone", sneaks());
        arrive(Blocks.PACKED_ICE, 0.02);
        assertFalse("too slow to get there", sneaks());
        arrive(Blocks.PACKED_ICE, -0.1);
        assertFalse("away from it", sneaks());
        arrive(Blocks.PACKED_ICE, 0.2);
        world.set(6, 61, 5, Blocks.STONE.defaultBlockState());
        assertFalse("against a wall", sneaks());
        arrive(Blocks.PACKED_ICE, 0.2);
        world.set(6, 61, 5, Blocks.AIR.defaultBlockState());
        for (int x = 6; x < 9; x++) {
            world.set(x, 60, 5, Blocks.PACKED_ICE.defaultBlockState());
        }
        assertFalse("with room to slide", sneaks());
    }

    @Test
    public void theSameStepIsNotTriedForever() {
        BetterBlockPos at = new BetterBlockPos(5, 61, 5);
        IMovement stuck = new MovementTraverse(baritone, at, at.east());
        IMovement other = new MovementTraverse(baritone, at.east(), at.east(2));
        int tries = 1;
        while (!pathing.triedOftenEnough(new MovementTraverse(baritone, at, at.east()))) {
            assertFalse("another one", pathing.triedOftenEnough(other) && tries < 8);
            tries++;
            assertTrue("never", tries < 50);
        }
        assertEquals(8, tries);
        assertFalse("starts over", pathing.triedOftenEnough(stuck));
    }

    @Test
    public void aStepThatWorkedStartsOver() {
        BetterBlockPos at = new BetterBlockPos(5, 61, 5);
        world.standAt(5.5, 61, 5.5);
        IMovement works = new MovementTraverse(baritone, at, at.east()) {
            @Override
            public double recalculateCost(CalculationContext context) {
                return 5;
            }

            @Override
            public double getCost() {
                return 5;
            }

            @Override
            public boolean calculatedWhileLoaded() {
                return true;
            }

            @Override
            public MovementStatus update() {
                return MovementStatus.SUCCESS;
            }
        };
        for (int tries = 1; tries < 8; tries++) {
            assertFalse(pathing.triedOftenEnough(new MovementTraverse(baritone, at, at.east())));
        }
        IPath path = (IPath) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IPath.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "movements":
                    return Collections.singletonList(works);
                case "length":
                    return 2;
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        PathExecutor executor = new PathExecutor(pathing, path);
        executor.onTick();
        assertTrue(executor.finished());
        assertFalse("what was in the way then is gone", pathing.triedOftenEnough(new MovementTraverse(baritone, at, at.east())));
    }

    /**
     * As on a happy ghast: something holds us, and no block is there
     */
    private boolean holdsOn(IMovement step) {
        TestBaritone.set(PathingBehavior.class, pathing, "current", step == null ? null : new PathExecutor(pathing, new IPath() {
            @Override
            public List<IMovement> movements() {
                return Collections.singletonList(step);
            }

            @Override
            public List<BetterBlockPos> positions() {
                return List.of(step.getSrc(), step.getDest());
            }

            @Override
            public Goal getGoal() {
                return null;
            }

            @Override
            public int getNumNodesConsidered() {
                return 0;
            }
        }));
        TestBaritone.set(PathingBehavior.class, pathing, "expectedSegmentStart", pathing.pathStart());
        baritone.getInputOverrideHandler().setInputForceState(Input.SNEAK, false);
        pathing.holdOn();
        return baritone.getInputOverrideHandler().isInputForcedDown(Input.SNEAK);
    }

    @Test
    public void doesNotWalkOffWhatIsNoBlock() {
        BetterBlockPos at = new BetterBlockPos(5, 80, 5);
        IMovement over = new MovementTraverse(baritone, at, at.east());
        IMovement down = new MovementDescend(baritone, at, at.east().below());
        world.standAt(5.9, 80, 5.5);
        TestBaritone.set(Entity.class, world.player(), "deltaMovement", new Vec3(0.07, -0.0784, 0));
        assertTrue("over nothing", holdsOn(over));
        world.player().getAbilities().invulnerable = true;
        assertFalse("no fall hurts in creative", holdsOn(over));
        world.player().getAbilities().invulnerable = false;
        assertTrue(holdsOn(over));
        assertTrue("and as long as it slides", holdsOn(null));
        TestBaritone.set(Entity.class, world.player(), "deltaMovement", new Vec3(0, -0.0784, 0));
        assertFalse("but no longer", holdsOn(null));
        world.set(7, 79, 5, Blocks.STONE.defaultBlockState());
        assertTrue("a gap", holdsOn(new MovementTraverse(baritone, at, at.east(2))));
        world.set(7, 79, 5, Blocks.AIR.defaultBlockState());
        world.set(6, 78, 5, Blocks.STONE.defaultBlockState());
        assertFalse("down onto a floor", holdsOn(down));
        world.set(6, 78, 5, Blocks.AIR.defaultBlockState());
        world.set(5, 72, 5, Blocks.STONE.defaultBlockState());
        assertFalse("not high up", holdsOn(over));
        world.set(5, 72, 5, Blocks.AIR.defaultBlockState());
        world.set(5, 79, 5, Blocks.STONE.defaultBlockState());
        assertFalse("on a block a bridge works", holdsOn(over));
        world.set(5, 79, 5, Blocks.POWDER_SNOW.defaultBlockState());
        assertFalse("we'd sink into that", holdsOn(over));
    }
}
