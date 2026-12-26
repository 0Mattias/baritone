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
import baritone.TestSettings;
import baritone.TestWorld;
import baritone.api.event.events.TickEvent;
import baritone.api.event.events.type.EventState;
import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalYLevel;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.CalculationContext;
import baritone.pathing.path.PathExecutor;
import baritone.process.CustomGoalProcess;
import baritone.utils.BlockStateInterface;
import baritone.utils.PathingCommandContext;
import baritone.utils.PathingControlManager;
import baritone.utils.pathing.BetterWorldBorder;
import java.lang.reflect.Proxy;
import java.util.Collections;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.phys.Vec3;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.concurrent.CountDownLatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * In the middle of a fall, or up in the air from a shulker's bullet, there's nothing under us that a path could start on.
 */
public class NoPathFromTheAirTest {

    private final CountDownLatch hold = new CountDownLatch(1);
    private final Abilities abilities = new Abilities();
    private TestWorld world;
    private Baritone baritone;
    private PathingBehavior pathing;
    private Goal goal = new GoalBlock(10, 61, 5);
    private PathingCommandType command = PathingCommandType.SET_GOAL_AND_PATH; // what it says in every tick

    @Before
    public void setUp() {
        world = new TestWorld();
        world.set(5, 60, 5, Blocks.STONE.defaultBlockState());
        TestBaritone.set(Player.class, world.player(), "abilities", abilities);
        baritone = TestBaritone.with(world);
        pathing = baritone.getPathingBehavior();
        TestBaritone.set(Behavior.class, pathing, "ctx", world);
        TestBaritone.set(Behavior.class, baritone.getLookBehavior(), "ctx", world);
        CustomGoalProcess goals = new CustomGoalProcess(baritone);
        goals.onLostControl(); // it isn't active
        TestBaritone.set(Baritone.class, baritone, "customGoalProcess", goals);
        PathingControlManager manager = new PathingControlManager(baritone);
        TestBaritone.set(Baritone.class, baritone, "pathingControlManager", manager);
        // a search in there doesn't end before the test
        BlockStateInterface bsi = new BlockStateInterface(new BetterWorldBorder(new WorldBorder()), -64, 384) {
            @Override
            protected BlockState getUncached(int x, int y, int z) {
                try {
                    hold.await();
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                return Blocks.STONE.defaultBlockState();
            }

            @Override
            public boolean isLoaded(int x, int z) {
                return true;
            }

            @Override
            public boolean worldContainsLoadedChunk(int blockX, int blockZ) {
                return true;
            }
        };
        CalculationContext context = new CalculationContext(baritone, true, null, null, bsi, null, false, false, true, 0, 0) {};
        manager.registerProcess(new IBaritoneProcess() {
            @Override
            public boolean isActive() {
                return true;
            }

            @Override
            public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
                return new PathingCommandContext(goal, command, context);
            }

            @Override
            public boolean isTemporary() {
                return false;
            }

            @Override
            public void onLostControl() {}

            @Override
            public String displayName0() {
                return "Test";
            }
        });
    }

    @After
    public void letItEnd() {
        hold.countDown();
    }

    private void tick() {
        pathing.onTick(new TickEvent(EventState.PRE, TickEvent.Type.IN, 0));
    }

    private void looksForAPath(boolean expected, double y, boolean onGround) {
        world.standAt(5.5, y, 5.5);
        TestBaritone.set(Entity.class, world.player(), "onGround", onGround);
        tick();
        assertEquals("at " + y, expected, pathing.getInProgress().isPresent());
    }

    @Test
    public void waitsUntilWeAreDown() {
        looksForAPath(false, 80, false);
        looksForAPath(false, 63.5, false);
        looksForAPath(true, 61, true);
    }

    @Test
    public void floatsBackToWhereItWasLiftedFrom() {
        looksForAPath(true, 61, true);
        world.levitate(true);
        world.standAt(7.5, 61.5, 5.5);
        TestBaritone.set(Entity.class, world.player(), "onGround", false);
        tick();
        assertTrue(baritone.getInputOverrideHandler().isInputForcedDown(Input.MOVE_FORWARD));
        // it's above that now, but fast
        world.standAt(5.5, 62, 5.5);
        TestBaritone.set(Entity.class, world.player(), "deltaMovement", new Vec3(0.1, 0.045, 0));
        tick();
        assertTrue(baritone.getInputOverrideHandler().isInputForcedDown(Input.MOVE_FORWARD));
        TestBaritone.set(Entity.class, world.player(), "deltaMovement", new Vec3(0, 0.045, 0));
        tick();
        assertFalse(baritone.getInputOverrideHandler().isInputForcedDown(Input.MOVE_FORWARD));
        // no new search until it's down, also when the effect ends before that
        world.levitate(false);
        world.standAt(7.5, 62, 5.5);
        tick();
        assertTrue(baritone.getInputOverrideHandler().isInputForcedDown(Input.MOVE_FORWARD));
        world.standAt(5.5, 61, 5.5);
        TestBaritone.set(Entity.class, world.player(), "onGround", true);
        tick();
        assertFalse(baritone.getInputOverrideHandler().isInputForcedDown(Input.MOVE_FORWARD));
    }

    /**
     * With #goal and no #path after it, the player walks by hand
     */
    @Test
    public void aGoalAloneLeavesTheKeysToThePlayer() {
        command = PathingCommandType.CANCEL_AND_SET_GOAL;
        looksForAPath(false, 61, true);
        world.levitate(true);
        world.standAt(7.5, 63, 5.5);
        TestBaritone.set(Entity.class, world.player(), "onGround", false);
        tick();
        for (Input input : Input.values()) {
            assertFalse(input.toString(), baritone.getInputOverrideHandler().isInputForcedDown(input));
        }
        // and with it they are ours
        command = PathingCommandType.SET_GOAL_AND_PATH;
        tick();
        assertTrue(baritone.getInputOverrideHandler().isInputForcedDown(Input.MOVE_FORWARD));
        command = PathingCommandType.CANCEL_AND_SET_GOAL;
        tick();
        assertFalse("doesn't let go", baritone.getInputOverrideHandler().isInputForcedDown(Input.MOVE_FORWARD));
    }

    private boolean arrives(double y, boolean onGround) {
        CustomGoalProcess goals = (CustomGoalProcess) baritone.getCustomGoalProcess();
        goals.setGoalAndPath(new GoalYLevel((int) y));
        world.standAt(5.5, y, 5.5);
        TestBaritone.set(Entity.class, world.player(), "onGround", onGround);
        goals.onTick(false, true); // asks for a path
        goals.onTick(false, true);
        boolean arrived = !goals.isActive();
        goals.onLostControl();
        return arrived;
    }

    /**
     * Digging down to a level, it can break into a cave there
     */
    @Test
    public void aLevelThatItFallsPastIsNotReached() {
        assertFalse(arrives(80, false));
        assertTrue(arrives(61, true));
        abilities.flying = true;
        assertTrue(arrives(80, false));
    }

    @Test
    public void aJumpIsNoFall() {
        looksForAPath(true, 62.2, false);
    }

    @Test
    public void flyingInCreativeStaysAsItWas() {
        abilities.flying = true;
        looksForAPath(true, 80, false);
    }

    @Test
    public void somethingElseHoldsUsUp() {
        looksForAPath(true, 80, true);
    }

    /**
     * The last step of a path is done as soon as the feet are there, and gravel can fall from under them
     */
    @Test
    public void doesNotLogOffInAFall() {
        TestSettings.get().disconnectOnArrival.value = true;
        try {
            goal = new GoalYLevel(80);
            BetterBlockPos end = new BetterBlockPos(5, 80, 5);
            world.standAt(5.5, 80.6, 5.5);
            TestBaritone.set(Entity.class, world.player(), "onGround", false);
            IPath path = (IPath) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IPath.class}, (proxy, method, args) -> {
                switch (method.getName()) {
                    case "length":
                        return 1;
                    case "positions":
                        return Collections.singletonList(end);
                    case "movements":
                        return Collections.emptyList();
                    case "getDest":
                    case "getSrc":
                        return end;
                    case "getGoal":
                        return goal;
                    default:
                        throw new UnsupportedOperationException(method.getName());
                }
            });
            TestBaritone.set(PathingBehavior.class, pathing, "current", new PathExecutor(pathing, path));
            assertTrue(pathing.isInTheAir());
            tick(); // this world isn't connected to anything, so it throws when it's told to disconnect
        } finally {
            TestSettings.get().disconnectOnArrival.value = false;
        }
    }
}
