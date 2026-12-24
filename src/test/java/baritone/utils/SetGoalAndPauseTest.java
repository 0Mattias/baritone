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

package baritone.utils;

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalXZ;
import baritone.api.pathing.goals.GoalYLevel;
import baritone.api.pathing.movement.IMovement;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.BetterBlockPos;
import baritone.behavior.Behavior;
import baritone.behavior.PathingBehavior;
import baritone.pathing.calc.AStarPathFinder;
import baritone.pathing.path.PathExecutor;
import org.junit.Before;
import org.junit.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

/**
 * A process that wants a path to look at, and pauses until there is one, as the elytra process does to find a spot to
 * jump off. While there is a path to somewhere else, that one is never looked for.
 */
public class SetGoalAndPauseTest {

    private PathingBehavior pathing;
    private PathingControlManager manager;
    private Process walking;
    private Process elytra;

    private static final class Process implements IBaritoneProcess {

        private PathingCommand command;
        private boolean temporary;
        private boolean active;

        @Override
        public boolean isActive() {
            return active;
        }

        @Override
        public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
            return command;
        }

        @Override
        public boolean isTemporary() {
            return temporary;
        }

        @Override
        public double priority() {
            return temporary ? 5 : 0;
        }

        @Override
        public void onLostControl() {
            active = false;
        }

        @Override
        public String displayName0() {
            return "Test";
        }
    }

    @Before
    public void setUp() {
        Baritone baritone = TestBaritone.with(TestBaritone.context((proxy, method, args) -> {
            if (method.getName().equals("playerFeet")) {
                return new BetterBlockPos(0, 64, 0);
            }
            throw new UnsupportedOperationException(method.getName());
        }));
        pathing = baritone.getPathingBehavior();
        manager = new PathingControlManager(baritone);
        TestBaritone.set(Behavior.class, pathing, "ctx", baritone.getPlayerContext());
        // as long as there is one, no other search is started
        TestBaritone.set(PathingBehavior.class, pathing, "inProgress", new AStarPathFinder(new BetterBlockPos(50, 64, 0), 50, 64, 0, new GoalYLevel(31), null, null));
        walking = new Process();
        elytra = new Process();
        manager.registerProcess(walking);
        manager.registerProcess(elytra);
    }

    private PathExecutor pathTo(Goal goal) {
        PathExecutor path = new PathExecutor(pathing, new IPath() {
            @Override
            public List<IMovement> movements() {
                return Collections.emptyList();
            }

            @Override
            public List<BetterBlockPos> positions() {
                return Collections.singletonList(new BetterBlockPos(50, 64, 0));
            }

            @Override
            public Goal getGoal() {
                return goal;
            }

            @Override
            public int getNumNodesConsidered() {
                return 0;
            }
        });
        TestBaritone.set(PathingBehavior.class, pathing, "current", path);
        return path;
    }

    private static void asks(Process process, Goal goal, PathingCommandType type) {
        // nothing here gets as far as using the context
        process.command = new PathingCommandContext(goal, type, null);
        process.active = true;
    }

    private void tick(boolean isSafeToCancel) {
        TestBaritone.set(PathingBehavior.class, pathing, "safeToCancel", isSafeToCancel);
        manager.preTick();
    }

    private PathExecutor walk() {
        Goal goal = new GoalXZ(1000, 0);
        PathExecutor path = pathTo(goal);
        asks(walking, goal, PathingCommandType.SET_GOAL_AND_PATH);
        tick(true);
        return path;
    }

    @Test
    public void thePathOfTheLastProcessGoesAsSoonAsItIsSafe() {
        PathExecutor path = walk();
        asks(elytra, new GoalYLevel(31), PathingCommandType.SET_GOAL_AND_PAUSE);
        for (int i = 0; i < 5; i++) {
            tick(false);
            assertSame("on the way down", path, pathing.getCurrent());
        }
        tick(true);
        assertNull("paused on a path that isn't its own", pathing.getCurrent());
        assertSame(elytra, manager.mostRecentInControl().orElse(null));
    }

    @Test
    public void thePathFromBeforeAPauseGoes() {
        walk();
        Process pause = new Process();
        pause.temporary = true;
        manager.registerProcess(pause);
        asks(pause, null, PathingCommandType.REQUEST_PAUSE);
        tick(true);
        asks(elytra, new GoalYLevel(31), PathingCommandType.SET_GOAL_AND_PAUSE);
        tick(true);
        pause.active = false;
        tick(true);
        tick(true);
        assertNull("paused on a path that isn't its own", pathing.getCurrent());
        assertSame(elytra, manager.mostRecentInControl().orElse(null));
    }

    @Test
    public void thePathFromBeforeStartingOverGoes() {
        Goal first = new GoalYLevel(31);
        asks(elytra, first, PathingCommandType.SET_GOAL_AND_PAUSE);
        tick(true);
        pathTo(first);
        tick(true);
        // #elytra once more. an equal goal, but the process only knows the path to exactly this one
        asks(elytra, new GoalYLevel(31), PathingCommandType.SET_GOAL_AND_PAUSE);
        tick(true);
        tick(true);
        assertNull("paused on a path that isn't its own", pathing.getCurrent());
    }

    @Test
    public void thePathThatWasAskedForStays() {
        Goal goal = new GoalYLevel(31);
        asks(elytra, goal, PathingCommandType.SET_GOAL_AND_PAUSE);
        tick(true);
        PathExecutor path = pathTo(goal);
        for (int i = 0; i < 5; i++) {
            tick(true);
            assertSame(path, pathing.getCurrent());
        }
    }

    @Test
    public void thePathToASimplifiedGoalStays() {
        asks(elytra, new GoalBlock(1000, 64, 0), PathingCommandType.SET_GOAL_AND_PAUSE);
        tick(true);
        PathExecutor path = pathTo(new GoalXZ(1000, 0));
        for (int i = 0; i < 5; i++) {
            tick(true);
            assertSame("would look for the same path over and over", path, pathing.getCurrent());
        }
    }

    @Test
    public void aNewGoalInEveryTickKeepsItsPath() {
        PathExecutor path = pathTo(new GoalYLevel(31));
        for (int i = 0; i < 5; i++) {
            asks(elytra, new GoalYLevel(31), PathingCommandType.SET_GOAL_AND_PAUSE);
            tick(true);
            assertSame("would look for the same path over and over", path, pathing.getCurrent());
        }
    }
}
