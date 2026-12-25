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
import baritone.api.pathing.goals.GoalXZ;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.BetterBlockPos;
import baritone.behavior.Behavior;
import baritone.behavior.PathingBehavior;
import baritone.pathing.calc.AStarPathFinder;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.fail;

/**
 * What other mods do with Baritone: processes of their own, keys that they press when ours are done, and orders that they
 * repeat. Baritone itself does none of that
 */
public class OtherModsTest {

    private static final BetterBlockPos FEET = new BetterBlockPos(0, 64, 0);

    private Baritone baritone;
    private PathingBehavior pathing;
    private PathingControlManager manager;
    private InputOverrideHandler input;

    private class Addon implements IBaritoneProcess {

        boolean active;
        boolean temporary;
        Runnable inTick = () -> {};
        PathingCommand command = new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);

        Addon() {
            manager.registerProcess(this);
        }

        @Override
        public boolean isActive() {
            return active;
        }

        @Override
        public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
            inTick.run();
            return command;
        }

        @Override
        public boolean isTemporary() {
            return temporary;
        }

        @Override
        public void onLostControl() {
            active = false;
        }

        @Override
        public String displayName0() {
            return "Addon";
        }
    }

    @Before
    public void setUp() {
        baritone = TestBaritone.with(TestBaritone.context((proxy, method, args) -> {
            if (method.getName().equals("playerFeet")) {
                return FEET;
            }
            throw new UnsupportedOperationException(method.getName());
        }));
        pathing = baritone.getPathingBehavior();
        input = baritone.getInputOverrideHandler();
        manager = new PathingControlManager(baritone);
        TestBaritone.set(Baritone.class, baritone, "pathingControlManager", manager);
        TestBaritone.set(Behavior.class, pathing, "ctx", baritone.getPlayerContext());
        // as long as there is one, no other search is started
        TestBaritone.set(PathingBehavior.class, pathing, "inProgress", new AStarPathFinder(new BetterBlockPos(50, 64, 0), 50, 64, 0, new GoalXZ(1000, 0), null, null));
    }

    @Test
    public void aProcessMayCancelEverythingInItsTick() {
        for (PathingCommandType type : new PathingCommandType[]{PathingCommandType.CANCEL_AND_SET_GOAL, PathingCommandType.DEFER}) {
            Addon job = new Addon();
            Addon behind = new Addon();
            behind.active = true;
            manager.preTick();
            job.active = true;
            job.command = new PathingCommand(null, type);
            job.inTick = pathing::cancelEverything;
            behind.inTick = () -> fail("it was cancelled");
            manager.preTick();
            assertFalse(job.isActive());
            assertFalse(behind.isActive());
        }
    }
}
