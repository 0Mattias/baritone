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
import baritone.TestSettings;
import baritone.api.Settings;
import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalXZ;
import baritone.api.pathing.movement.IMovement;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.IPlayerContext;
import baritone.behavior.Behavior;
import baritone.behavior.PathingBehavior;
import baritone.pathing.calc.AStarPathFinder;
import baritone.pathing.path.PathExecutor;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

/**
 * Giving Baritone something else to do: it has to do that, at once, and not go on with what it was told before.
 */
public class TakingOverTest {

    private int intervalBefore;
    private Baritone baritone;
    private PathingBehavior pathing;
    private PathingControlManager manager;

    // looking for a block starts with asking for the world, and there is none
    private static final class Looking extends RuntimeException {}

    private static final class Process implements IBaritoneProcess {

        private final boolean temporary;
        private PathingCommand command;
        private boolean active;

        private Process(boolean temporary) {
            this.temporary = temporary;
        }

        private void asks(Goal goal, PathingCommandType type) {
            // nothing here gets as far as using the context
            command = new PathingCommandContext(goal, type, null);
            active = true;
        }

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
            return temporary ? 0 : -1;
        }

        @Override
        public void onLostControl() {
            if (!temporary) { // like #pause
                active = false;
            }
        }

        @Override
        public String displayName0() {
            return "Test";
        }
    }

    @Before
    public void setUp() {
        Settings settings = TestSettings.get();
        intervalBefore = settings.mineGoalUpdateInterval.value;
        settings.mineGoalUpdateInterval.value = 0;
        IPlayerContext ctx = TestBaritone.context((proxy, method, args) -> {
            switch (method.getName()) {
                case "playerFeet":
                    return new BetterBlockPos(0, 64, 0);
                case "getSelectedBlock":
                    return Optional.empty();
                default:
                    throw new Looking();
            }
        });
        baritone = TestBaritone.with(ctx);
        pathing = baritone.getPathingBehavior();
        manager = baritone.getPathingControlManager();
        TestBaritone.set(Behavior.class, pathing, "ctx", ctx);
        TestBaritone.set(PathingBehavior.class, pathing, "safeToCancel", true);
        // as long as there is one, no other search is started
        TestBaritone.set(PathingBehavior.class, pathing, "inProgress", new AStarPathFinder(new BetterBlockPos(50, 64, 0), 50, 64, 0, new GoalXZ(1000, 0), null, null));
        TestBaritone.set(BaritoneProcessHelper.class, baritone.getGetToBlockProcess(), "ctx", ctx);
        TestBaritone.set(BaritoneProcessHelper.class, baritone.getMineProcess(), "ctx", ctx);
    }

    @After
    public void restore() {
        TestSettings.get().mineGoalUpdateInterval.value = intervalBefore;
    }

    private Process process(boolean temporary) {
        Process process = new Process(temporary);
        manager.registerProcess(process);
        return process;
    }

    // the first segment of a long way, so it doesn't end in the goal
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

    private PathExecutor walk(Process process) {
        Goal goal = new GoalXZ(1000, 0);
        process.asks(goal, PathingCommandType.REVALIDATE_GOAL_AND_PATH);
        PathExecutor path = pathTo(goal);
        manager.preTick();
        assertSame(path, pathing.getCurrent());
        return path;
    }

    private void inControl(IBaritoneProcess process) {
        assertSame(process, manager.mostRecentInControl().orElse(null));
    }

    @Test
    public void thePathFromBeforeAPauseIsNotWalkedToItsEnd() {
        walk(process(false));
        Process pause = process(true);
        pause.asks(null, PathingCommandType.REQUEST_PAUSE);
        manager.preTick();
        inControl(pause);
        Process next = process(false);
        next.asks(new GoalXZ(-1000, 0), PathingCommandType.REVALIDATE_GOAL_AND_PATH);
        manager.preTick();
        pause.active = false;
        manager.preTick();
        inControl(next);
        assertNull("walks on where the last process wanted to go", pathing.getCurrent());
    }

    @Test
    public void aPauseAloneKeepsThePath() {
        Process walking = process(false);
        PathExecutor path = walk(walking);
        Process pause = process(true);
        pause.asks(null, PathingCommandType.REQUEST_PAUSE);
        manager.preTick();
        manager.preTick();
        pause.active = false;
        manager.preTick();
        inControl(walking);
        assertSame(path, pathing.getCurrent());
    }

    @Test
    public void aProcessThatStartsWithAPauseGetsItsOwnPath() {
        walk(process(false));
        // like #farm, until it knows what there is
        Process next = process(false);
        next.asks(null, PathingCommandType.REQUEST_PAUSE);
        manager.preTick();
        next.asks(new GoalXZ(-1000, 0), PathingCommandType.SET_GOAL_AND_PATH);
        manager.preTick();
        inControl(next);
        assertNull("walks on where the last process wanted to go", pathing.getCurrent());
    }
}
