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

package baritone.process;

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalXZ;
import baritone.api.pathing.movement.IMovement;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.BetterBlockPos;
import baritone.behavior.PathingBehavior;
import baritone.pathing.calc.AStarPathFinder;
import baritone.pathing.path.PathExecutor;
import baritone.utils.PathingControlManager;
import org.junit.Before;
import org.junit.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * What the process asks for when it gets a goal while there is still something going on for the last one. The searches
 * and paths here are only put where the process looks for them, nothing runs
 */
public class CustomGoalProcessTest {

    private static final Goal OLD = new GoalXZ(100, 0);
    private static final Goal NEW = new GoalXZ(-100, 0);
    private static final PathingCommandType REVALIDATE = PathingCommandType.FORCE_REVALIDATE_GOAL_AND_PATH;
    private static final PathingCommandType CARRY_ON = PathingCommandType.SET_GOAL_AND_PATH;

    private Baritone baritone;
    private CustomGoalProcess process;

    @Before
    public void setUp() {
        baritone = TestBaritone.with(TestBaritone.context((proxy, method, args) -> {
            if (method.getName().equals("playerFeet")) {
                return new BetterBlockPos(0, 64, 0);
            }
            throw new UnsupportedOperationException(method.getName());
        }));
        process = new CustomGoalProcess(baritone);
    }

    private PathingCommandType tick(boolean calcFailed, boolean isSafeToCancel) {
        PathingCommand command = process.onTick(calcFailed, isSafeToCancel);
        TestBaritone.set(PathingControlManager.class, baritone.getPathingControlManager(), "command", command);
        return command.commandType;
    }

    private PathingCommandType tick() {
        return tick(false, true);
    }

    private void searching(Goal goal) {
        TestBaritone.set(PathingBehavior.class, baritone.getPathingBehavior(), "inProgress",
                goal == null ? null : new AStarPathFinder(new BetterBlockPos(0, 64, 0), 0, 64, 0, goal, null, null));
    }

    private void onPathTo(Goal goal) {
        TestBaritone.set(PathingBehavior.class, baritone.getPathingBehavior(), "current",
                goal == null ? null : new PathExecutor(baritone.getPathingBehavior(), new Segment(goal)));
    }

    private static final class Segment implements IPath {

        private final Goal goal;

        Segment(Goal goal) {
            this.goal = goal;
        }

        @Override
        public List<IMovement> movements() {
            return Collections.emptyList();
        }

        @Override
        public List<BetterBlockPos> positions() {
            return Collections.singletonList(new BetterBlockPos(0, 64, 0));
        }

        @Override
        public Goal getGoal() {
            return goal;
        }

        @Override
        public int getNumNodesConsidered() {
            return 0;
        }
    }

    @Test
    public void oneGoalIsRevalidatedOnce() {
        process.setGoalAndPath(OLD);
        assertEquals(REVALIDATE, tick());
        searching(OLD);
        assertEquals(CARRY_ON, tick());
        searching(null);
        onPathTo(OLD);
        for (int i = 0; i < 100; i++) {
            assertEquals(CARRY_ON, tick());
        }
    }

    @Test
    public void theNewGoalCountsOnceTheOldSearchIsDone() {
        process.setGoalAndPath(OLD);
        tick();
        searching(OLD);
        tick();
        process.setGoalAndPath(NEW);
        tick();
        for (int i = 0; i < 50; i++) {
            assertEquals("nothing to cancel yet", CARRY_ON, tick());
        }
        searching(null);
        onPathTo(OLD);
        assertEquals("walks to the old goal", REVALIDATE, tick());
        // cancelled, so the search for the new goal has started
        onPathTo(null);
        searching(NEW);
        assertEquals(CARRY_ON, tick());
        searching(null);
        onPathTo(NEW);
        assertEquals(CARRY_ON, tick());
    }

    @Test
    public void theNewGoalCountsOnceItIsSafeToStop() {
        process.setGoalAndPath(OLD);
        tick();
        onPathTo(OLD);
        tick();
        process.setGoalAndPath(NEW);
        // in the middle of a fall
        for (int i = 0; i < 10; i++) {
            assertEquals("falls on, and then walks to the old goal", REVALIDATE, tick(false, false));
        }
        assertEquals("it was safe after the last tick, so that was cancelled", CARRY_ON, tick());
    }

    @Test
    public void theOldSearchFailingIsNotTheNewGoalFailing() {
        process.setGoalAndPath(OLD);
        tick();
        searching(OLD);
        tick();
        process.setGoalAndPath(NEW);
        tick();
        searching(null);
        tick(true, true);
        assertTrue("gave up on a goal it never searched for", process.isActive());
        assertSame(NEW, process.getGoal());
        searching(NEW);
        tick();
        searching(null);
        tick(true, true);
        assertTrue("there's no way to this one", !process.isActive());
    }

    /**
     * Other mods send a goal all the time. If each of them cancelled the path that the search for the one before found,
     * we would only ever search
     */
    @Test
    public void manyGoalsInARowLetItWalk() {
        for (int sent = 0; sent < 10; sent++) {
            process.setGoalAndPath(new GoalXZ(100 + sent, 0));
            searching(new GoalXZ(99 + sent, 0));
            onPathTo(null);
            assertEquals(REVALIDATE, tick());
            searching(null);
            onPathTo(new GoalXZ(99 + sent, 0));
            for (int i = 0; i < 19; i++) {
                assertNotEquals("tick " + i + " after goal " + sent, REVALIDATE, tick());
            }
        }
    }

    /**
     * Searches of two seconds and a goal every 39 ticks: the path that a search finds has to be walked for a while
     */
    @Test
    public void goalsThatComeFasterThanSearchesLetItWalk() {
        process.setGoalAndPath(new GoalXZ(100, 0));
        tick();
        for (int sent = 1; sent < 10; sent++) {
            Goal last = new GoalXZ(99 + sent, 0);
            searching(last);
            onPathTo(null);
            for (int i = 0; i < 15; i++) {
                tick();
            }
            process.setGoalAndPath(new GoalXZ(100 + sent, 0));
            for (int i = 0; i < 25; i++) {
                tick();
            }
            searching(null);
            onPathTo(last);
            for (int i = 0; i < 14; i++) {
                assertNotEquals("tick " + i + " after search " + sent, REVALIDATE, tick());
            }
        }
    }
}
