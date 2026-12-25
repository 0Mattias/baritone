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
import baritone.api.event.events.TickEvent;
import baritone.api.event.events.type.EventState;
import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalXZ;
import baritone.api.pathing.movement.IMovement;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.input.Input;
import baritone.behavior.Behavior;
import baritone.behavior.PathingBehavior;
import baritone.pathing.path.PathExecutor;
import org.junit.Before;
import org.junit.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The builder and others hold keys without a path. When they end in the middle of that, the keys have to come up, or the
 * player goes on sneaking and clicking for good.
 */
public class ReleasedKeysTest {

    private static final BetterBlockPos FEET = new BetterBlockPos(0, 64, 0);

    private PathingBehavior pathing;
    private PathingControlManager manager;
    private InputOverrideHandler input;
    private Process builder;

    private class Process implements IBaritoneProcess {

        private final PathingCommand command;
        private final boolean presses;
        private boolean active;

        // nothing here gets as far as using the context
        Process(Goal goal, PathingCommandType type, boolean presses) {
            this.command = new PathingCommandContext(goal, type, null);
            this.presses = presses;
            manager.registerProcess(this);
        }

        @Override
        public boolean isActive() {
            return active;
        }

        @Override
        public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
            if (presses) {
                input.clearAllKeys();
                input.setInputForceState(Input.SNEAK, true);
                input.setInputForceState(Input.CLICK_RIGHT, true);
            }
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
                return FEET;
            }
            throw new UnsupportedOperationException(method.getName());
        }));
        pathing = baritone.getPathingBehavior();
        input = baritone.getInputOverrideHandler();
        manager = new PathingControlManager(baritone);
        TestBaritone.set(Baritone.class, baritone, "pathingControlManager", manager);
        TestBaritone.set(Behavior.class, pathing, "ctx", baritone.getPlayerContext());
        builder = new Process(null, PathingCommandType.CANCEL_AND_SET_GOAL, true);
    }

    private void build() {
        builder.active = true;
        manager.preTick();
        manager.preTick();
        assertHeld(true);
    }

    private void assertHeld(boolean held) {
        assertEquals("sneaking", held, input.isInputForcedDown(Input.SNEAK));
        assertEquals("right clicking", held, input.isInputForcedDown(Input.CLICK_RIGHT));
    }

    @Test
    public void whenItIsDone() {
        build();
        builder.active = false;
        manager.preTick();
        assertHeld(false);
    }

    @Test
    public void whenItIsStopped() {
        build();
        pathing.cancelEverything();
        assertFalse(builder.active);
        assertHeld(false);
    }

    @Test
    public void whenItHasAGoalAsWell() {
        // as while it opens the chest that it was sent to
        builder = new Process(new GoalBlock(FEET), PathingCommandType.SET_GOAL_AND_PATH, true);
        build();
        pathing.cancelEverything();
        assertHeld(false);
    }

    @Test
    public void whenThePlayerLeavesTheServer() {
        build();
        pathing.onTick(new TickEvent(EventState.PRE, TickEvent.Type.OUT, 0));
        assertHeld(false);
    }

    @Test
    public void whenSomethingElseTakesOver() {
        build();
        // is there already, so there will never be a path that lets go of them
        Process next = new Process(new GoalBlock(FEET), PathingCommandType.SET_GOAL_AND_PATH, false);
        next.active = true;
        builder.active = false;
        manager.preTick();
        assertHeld(false);
    }

    @Test
    public void notWhenTheNextOneHoldsThemItself() {
        build();
        Process next = new Process(null, PathingCommandType.CANCEL_AND_SET_GOAL, true);
        next.active = true;
        builder.active = false;
        manager.preTick();
        assertHeld(true);
    }

    @Test
    public void notWhatIsPressedWhileNothingIsGoingOn() {
        build();
        builder.active = false;
        manager.preTick();
        // someone who uses the api without a process
        input.setInputForceState(Input.MOVE_FORWARD, true);
        manager.preTick();
        pathing.cancelEverything();
        assertTrue(input.isInputForcedDown(Input.MOVE_FORWARD));
    }

    @Test
    public void notInTheMiddleOfAJump() {
        build();
        TestBaritone.set(PathingBehavior.class, pathing, "safeToCancel", false);
        TestBaritone.set(PathingBehavior.class, pathing, "current", new PathExecutor(pathing, new IPath() {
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
                return new GoalXZ(50, 0);
            }

            @Override
            public int getNumNodesConsidered() {
                return 0;
            }
        }));
        input.clearAllKeys();
        input.setInputForceState(Input.MOVE_FORWARD, true);
        pathing.cancelEverything();
        manager.preTick();
        assertTrue("falls short", input.isInputForcedDown(Input.MOVE_FORWARD));
        TestBaritone.set(PathingBehavior.class, pathing, "safeToCancel", true);
        manager.preTick();
        assertFalse(input.isInputForcedDown(Input.MOVE_FORWARD));
    }
}
