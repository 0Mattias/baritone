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
import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalRunAway;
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
import net.minecraft.core.BlockPos;
import org.junit.After;
import org.junit.Test;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

/**
 * #goto and #mine walk off to somewhere if they know no such block. When they find one, that is over.
 */
public class ExploringPathTest {

    private static final BetterBlockPos END = new BetterBlockPos(50, 64, 0);

    private PathingBehavior pathing;
    private PathingControlManager manager;
    private PathExecutor path;
    private Goal goal; // what the process wants

    @After
    public void restore() {
        TestSettings.get().cancelOnGoalInvalidation.reset();
    }

    private static Goal exploring(int x) {
        return new GoalRunAway(1, new BlockPos(x, 64, 0)) {
            @Override
            public boolean isInGoal(int x, int y, int z) {
                return false;
            }
        };
    }

    private void walkTowards(Goal goal) {
        this.goal = goal;
        Baritone baritone = TestBaritone.with(TestBaritone.context((proxy, method, args) -> {
            if (method.getName().equals("playerFeet")) {
                return new BetterBlockPos(0, 64, 0);
            }
            throw new UnsupportedOperationException(method.getName());
        }));
        pathing = baritone.getPathingBehavior();
        manager = new PathingControlManager(baritone);
        TestBaritone.set(Behavior.class, pathing, "ctx", baritone.getPlayerContext());
        path = new PathExecutor(pathing, new IPath() {
            @Override
            public List<IMovement> movements() {
                return Collections.emptyList();
            }

            @Override
            public List<BetterBlockPos> positions() {
                return Collections.singletonList(END);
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
        TestBaritone.set(PathingBehavior.class, pathing, "inProgress", new AStarPathFinder(END, END.x, END.y, END.z, goal, null, null));
        manager.registerProcess(new IBaritoneProcess() {
            @Override
            public boolean isActive() {
                return true;
            }

            @Override
            public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
                // nothing here gets as far as using the context
                return new PathingCommandContext(ExploringPathTest.this.goal, PathingCommandType.REVALIDATE_GOAL_AND_PATH, null);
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

    private void tick(boolean safe) throws Exception {
        TestBaritone.set(PathingBehavior.class, pathing, "safeToCancel", safe);
        manager.preTick();
        Method postTick = PathingControlManager.class.getDeclaredMethod("postTick");
        postTick.setAccessible(true);
        postTick.invoke(manager);
    }

    @Test
    public void turnsAroundForTheBlockItFound() throws Exception {
        walkTowards(exploring(0));
        tick(true);
        assertSame("nothing found yet", path, pathing.getCurrent());
        goal = new GoalBlock(-5, 64, 0);
        tick(false);
        tick(false);
        assertSame("in the middle of a jump", path, pathing.getCurrent());
        tick(true);
        assertNull("explores on, 50 blocks the other way", pathing.getCurrent());
    }

    @Test
    public void walksOnIfThatIsWhereItEnds() throws Exception {
        walkTowards(exploring(0));
        goal = new GoalBlock(END);
        tick(true);
        assertSame(path, pathing.getCurrent());
    }

    @Test
    public void exploringFromSomewhereElseIsStillExploring() throws Exception {
        walkTowards(exploring(0));
        goal = exploring(10);
        tick(true);
        assertSame(path, pathing.getCurrent());
    }

    @Test
    public void partOfTheWayToAGoalIsNotExploring() throws Exception {
        // one more or less of the blocks we know changes the goal as well, and that must not stop us every time
        walkTowards(new GoalXZ(1000, 0));
        goal = new GoalXZ(1000, 10);
        tick(true);
        assertSame(path, pathing.getCurrent());
    }

    @Test
    public void notWithTheSettingOff() throws Exception {
        TestSettings.get().cancelOnGoalInvalidation.value = false;
        walkTowards(exploring(0));
        goal = new GoalBlock(-5, 64, 0);
        tick(true);
        assertSame(path, pathing.getCurrent());
    }
}
