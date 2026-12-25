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
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalXZ;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.pathing.movement.CalculationContext;
import baritone.process.CustomGoalProcess;
import baritone.utils.BlockStateInterface;
import baritone.utils.PathingCommandContext;
import baritone.utils.PathingControlManager;
import baritone.utils.pathing.BetterWorldBorder;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.concurrent.CountDownLatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Flat ground that ends a few blocks in front of us, because the server hasn't sent any more of it yet. A path to there
 * is too short to count as one, but that doesn't mean that there's no way
 */
public class MissingChunksTest {

    private static final Goal GOAL = new GoalXZ(300, 5);

    private boolean allowBreak;
    private Baritone baritone;
    private PathingBehavior pathing;
    private PathingControlManager manager;
    private CustomGoalProcess goals;
    private volatile int loadedTo; // every x below this
    private volatile boolean walls;
    private volatile CountDownLatch hold = new CountDownLatch(1);
    private int searches;

    @Before
    public void setUp() {
        allowBreak = TestSettings.get().allowBreak.value;
        TestSettings.get().allowBreak.value = false; // there is no hotbar to look for a tool in

        TestWorld world = new TestWorld();
        world.set(12, 60, 5, Blocks.STONE.defaultBlockState());
        world.standAt(12.5, 61, 5.5);
        baritone = TestBaritone.with(world);
        pathing = baritone.getPathingBehavior();
        TestBaritone.set(Behavior.class, pathing, "ctx", world);
        goals = new CustomGoalProcess(baritone);
        goals.onLostControl(); // it isn't active, also where it's never registered
        TestBaritone.set(Baritone.class, baritone, "customGoalProcess", goals);
        manager = new PathingControlManager(baritone);
        TestBaritone.set(Baritone.class, baritone, "pathingControlManager", manager);
        loadedTo = 16;
    }

    @After
    public void restore() {
        hold.countDown();
        TestSettings.get().allowBreak.value = allowBreak;
    }

    private abstract class TestProcess implements IBaritoneProcess {

        @Override
        public boolean isTemporary() {
            return false;
        }

        @Override
        public String displayName0() {
            return "Test";
        }
    }

    /**
     * The real process, but it searches on our ground
     */
    private void walkToGoal() {
        manager.registerProcess(new TestProcess() {
            @Override
            public boolean isActive() {
                return goals.isActive();
            }

            @Override
            public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
                PathingCommand command = goals.onTick(calcFailed, isSafeToCancel);
                return new PathingCommandContext(command.goal, command.commandType, ground());
            }

            @Override
            public void onLostControl() {
                goals.onLostControl();
            }
        });
        goals.setGoalAndPath(GOAL);
    }

    private CalculationContext ground() {
        CountDownLatch hold = this.hold;
        BlockStateInterface bsi = new BlockStateInterface(new BetterWorldBorder(new WorldBorder()), -64, 384) {
            @Override
            protected BlockState getUncached(int x, int y, int z) {
                try {
                    hold.await();
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                boolean wall = walls && (x < 11 || x > 13 || z < 4 || z > 6);
                return (y + this.minY <= 60 || wall ? Blocks.STONE : Blocks.AIR).defaultBlockState();
            }

            @Override
            public boolean isLoaded(int x, int z) {
                return x < loadedTo;
            }

            @Override
            public boolean worldContainsLoadedChunk(int blockX, int blockZ) {
                return isLoaded(blockX, blockZ);
            }
        };
        return new CalculationContext(baritone, true, null, null, bsi, null, false, false, true, 0, 0) {};
    }

    /**
     * A search that starts in a tick ends before the next one, and not in the same
     */
    private void tick() {
        pathing.onTick(new TickEvent(EventState.PRE, TickEvent.Type.IN, 0));
        if (!pathing.getInProgress().isPresent()) {
            return;
        }
        searches++;
        hold.countDown();
        long giveUp = System.nanoTime() + 30_000_000_000L;
        while (pathing.getInProgress().isPresent()) {
            assertTrue("the search doesn't end", System.nanoTime() < giveUp);
            Thread.yield();
        }
        hold = new CountDownLatch(1);
    }

    @Test
    public void waitsForTheChunksAndGoesOn() {
        walkToGoal();
        for (int i = 0; i < 400; i++) {
            tick();
            assertTrue("gave up after " + i + " ticks", goals.isActive());
            assertNull(pathing.getCurrent());
        }
        assertTrue("searched " + searches + " times in 20 seconds", searches <= 21);
        loadedTo = 48;
        for (int i = 0; i < 25 && pathing.getCurrent() == null; i++) {
            tick();
        }
        assertNotNull("doesn't go on", pathing.getCurrent());
        assertTrue(pathing.getCurrent().getPath().getDest().x > 20);
    }

    @Test
    public void givesUpWhenTheyNeverCome() {
        walkToGoal();
        int ticks = 0;
        while (goals.isActive() && ticks < 1000) {
            tick();
            ticks++;
        }
        assertTrue("after " + ticks + " ticks", ticks >= 600 && ticks < 700);
    }

    @Test
    public void aDeadEndIsStillADeadEnd() {
        walls = true;
        loadedTo = 32; // the next chunk is there, and the way it always is, one further away isn't
        walkToGoal();
        for (int i = 0; i < 3; i++) {
            tick();
        }
        assertFalse(goals.isActive());
        assertEquals(1, searches);
    }

    /**
     * As #explore, which has another goal with each chunk it sees. That mustn't start the waiting all over
     */
    @Test
    public void aProcessWithAnotherGoalInEveryTickHearsOfItToo() {
        int[] ticks = {0, 0};
        manager.registerProcess(new TestProcess() {
            @Override
            public boolean isActive() {
                return true;
            }

            @Override
            public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
                ticks[0]++;
                if (calcFailed && ticks[1] == 0) {
                    ticks[1] = ticks[0];
                }
                return new PathingCommandContext(new GoalXZ(300 + ticks[0], 5), PathingCommandType.SET_GOAL_AND_PATH, ground());
            }

            @Override
            public void onLostControl() {}
        });
        for (int i = 0; i < 1000 && ticks[1] == 0; i++) {
            tick();
        }
        assertTrue("told after " + ticks[1] + " ticks", ticks[1] >= 600 && ticks[1] < 700);
    }

    /**
     * As #elytra, which stands still while it looks for a place to jump off
     */
    private int[] lookWhileStanding() {
        int[] ticks = {0, 0};
        TestBaritone.set(PathingBehavior.class, pathing, "safeToCancel", true); // as after any path that was walked
        manager.registerProcess(new TestProcess() {
            private final Goal goal = new GoalXZ(300, 5);

            @Override
            public boolean isActive() {
                return true;
            }

            @Override
            public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
                ticks[0]++;
                if (calcFailed && ticks[1] == 0) {
                    ticks[1] = ticks[0];
                }
                return new PathingCommandContext(goal, PathingCommandType.SET_GOAL_AND_PAUSE, ground());
            }

            @Override
            public void onLostControl() {}
        });
        return ticks;
    }

    @Test
    public void aProcessThatWaitsForThePathHearsOfItToo() {
        int[] ticks = lookWhileStanding();
        for (int i = 0; i < 1000 && ticks[1] == 0; i++) {
            tick();
        }
        assertTrue("told after " + ticks[1] + " ticks, searched " + searches + " times", ticks[1] >= 600 && ticks[1] < 700);
    }

    @Test
    public void aProcessThatWaitsForThePathGetsItOnceTheChunksAreThere() {
        lookWhileStanding();
        for (int i = 0; i < 100; i++) {
            tick();
        }
        loadedTo = 48;
        for (int i = 0; i < 25 && pathing.getCurrent() == null; i++) {
            tick();
        }
        assertNotNull("still looking", pathing.getCurrent());
    }
}
