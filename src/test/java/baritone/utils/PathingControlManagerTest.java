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
import baritone.api.pathing.goals.GoalNear;
import baritone.api.pathing.goals.GoalXZ;
import baritone.api.pathing.movement.IMovement;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.BetterBlockPos;
import baritone.behavior.Behavior;
import baritone.behavior.PathingBehavior;
import baritone.pathing.calc.AStarPathFinder;
import baritone.pathing.path.PathExecutor;
import baritone.pathing.path.SplicedPath;
import baritone.pathing.path.SplicedPathTest;
import net.minecraft.core.BlockPos;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * One process takes over from another in the middle of a fall, when the path that is being walked can't be cancelled.
 */
public class PathingControlManagerTest {

    private PathingBehavior pathing;
    private PathingControlManager manager;
    private Process last;
    private Process next;
    private PathExecutor path;

    private static class Process implements IBaritoneProcess {

        private final PathingCommand command;
        private boolean active;

        // nothing here gets as far as using the context
        Process(Goal goal, PathingCommandType type) {
            this.command = new PathingCommandContext(goal, type, null);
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
            return false;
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
        // the first segment of a long way, so it doesn't end in the goal
        Goal goal = new GoalXZ(1000, 0);
        path = new PathExecutor(pathing, new IPath() {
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
        // as long as there is one, no other search is started
        TestBaritone.set(PathingBehavior.class, pathing, "inProgress", new AStarPathFinder(new BetterBlockPos(50, 64, 0), 50, 64, 0, goal, null, null));
        last = new Process(goal, PathingCommandType.REVALIDATE_GOAL_AND_PATH);
        manager.registerProcess(last);
    }

    private void tick(boolean safeBefore, boolean safeAfter) throws Exception {
        TestBaritone.set(PathingBehavior.class, pathing, "safeToCancel", safeBefore);
        manager.preTick();
        TestBaritone.set(PathingBehavior.class, pathing, "safeToCancel", safeAfter);
        Method postTick = PathingControlManager.class.getDeclaredMethod("postTick");
        postTick.setAccessible(true);
        postTick.invoke(manager);
    }

    private void takeOverInAFall(Goal goal, PathingCommandType type) throws Exception {
        next = new Process(goal, type);
        manager.registerProcess(next);
        last.active = true;
        tick(true, false);
        assertSame(path, pathing.getCurrent());
        last.active = false;
        next.active = true;
        tick(false, false);
        tick(false, false);
        assertSame("still falling", path, pathing.getCurrent());
        tick(false, true);
        assertSame(next, manager.mostRecentInControl().orElse(null));
    }

    @Test
    public void theLastPathGoesWhenItIsSafe() throws Exception {
        takeOverInAFall(new GoalXZ(-1000, 0), PathingCommandType.REVALIDATE_GOAL_AND_PATH);
        assertNull("walks on where the last process wanted to go", pathing.getCurrent());
    }

    @Test
    public void lookingForAPlaceToJumpOffIsLeftAlone() throws Exception {
        // only the elytra process sends this
        takeOverInAFall(new GoalXZ(-1000, 0), PathingCommandType.SET_GOAL_AND_PAUSE);
        assertSame(path, pathing.getCurrent());
    }

    @Test
    public void jumpingOffIsLeftAlone() throws Exception {
        // so is this without a goal, which walks on along the path there is
        takeOverInAFall(null, PathingCommandType.SET_GOAL_AND_PATH);
        assertSame(path, pathing.getCurrent());
    }

    /**
     * Following someone who was at 50, 0 when the second half was found. We're at 0, 0
     */
    @Test
    public void theWayToSomeoneFarAwayIsStillGoodWhenTheyWalkOn() {
        Goal there = new GoalNear(new BlockPos(50, 64, 0), 3);
        IPath joined = SplicedPath.trySplice(SplicedPathTest.path(0, 20, new GoalXZ(45, 0)), SplicedPathTest.path(20, 50, there), false).get();
        TestBaritone.set(PathingBehavior.class, pathing, "current", new PathExecutor(pathing, joined));
        assertFalse("stands still until there's another path", manager.revalidateGoal(new GoalNear(new BlockPos(54, 64, 0), 3)));
        assertTrue("walks to where they were first", manager.revalidateGoal(new GoalNear(new BlockPos(25, 64, 0), 3)));
        assertTrue("walks to where they were first", manager.revalidateGoal(new GoalNear(new BlockPos(20, 64, 50), 3)));
        TestBaritone.set(PathingBehavior.class, pathing, "current", new PathExecutor(pathing, SplicedPathTest.path(0, 50, there)));
        assertTrue("found in one go, so the next one is as well", manager.revalidateGoal(new GoalNear(new BlockPos(54, 64, 0), 3)));
    }

    @Test
    public void whatWorksDuringItsOwnPauseCanSeeAnotherOne() {
        IBaritoneProcess[] both = new IBaritoneProcess[2]; // like backfill and #pause
        for (int i = 0; i < 2; i++) {
            double priority = i == 0 ? 5 : 0;
            both[i] = new Process(null, PathingCommandType.REQUEST_PAUSE) {
                @Override
                public boolean isTemporary() {
                    return true;
                }

                @Override
                public double priority() {
                    return priority;
                }

                @Override
                public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
                    return manager.isPausedBehind(this) ? new PathingCommand(null, PathingCommandType.DEFER) : super.onTick(calcFailed, isSafeToCancel);
                }
            };
            manager.registerProcess(both[i]);
        }
        ((Process) both[0]).active = true;
        manager.executeProcesses();
        assertSame(both[0], manager.mostRecentInControl().get());
        ((Process) both[1]).active = true;
        manager.executeProcesses();
        assertSame(both[1], manager.mostRecentInControl().get());
    }
}
