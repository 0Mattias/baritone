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
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalXZ;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.input.Input;
import baritone.behavior.Behavior;
import baritone.behavior.PathingBehavior;
import baritone.pathing.calc.AStarPathFinder;
import baritone.process.BackfillProcess;
import baritone.process.CustomGoalProcess;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * What other mods do with the api, and what still worked before.
 */
public class AddonsSecondLookTest {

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

    /**
     * Walk somewhere, and as soon as that is done click there
     */
    @Test
    public void aKeyPressedRightAfterArrivingIsHeld() {
        CustomGoalProcess walk = new CustomGoalProcess(baritone);
        manager.registerProcess(walk);
        walk.setGoalAndPath(new GoalBlock(FEET.x, FEET.y, FEET.z));
        manager.preTick();
        assertTrue(walk.isActive());
        // pathStart() wants a world, so the end of the walk is told instead of seen
        walk.onLostControl();
        assertFalse(walk.isActive()); // what the addon waits for
        input.setInputForceState(Input.CLICK_RIGHT, true);
        manager.preTick(); // the clicks happen after this
        assertTrue("the addon's click was taken away", input.isInputForcedDown(Input.CLICK_RIGHT));
    }

    /**
     * The same with a process that ends in its own tick, as #goto and all the others do
     */
    @Test
    public void aKeyPressedAfterTheLastTickIsHeld() {
        Addon job = new Addon();
        job.active = true;
        manager.preTick();
        job.inTick = job::onLostControl; // "we're there xd"
        manager.preTick();
        assertFalse(job.isActive());
        input.setInputForceState(Input.CLICK_RIGHT, true);
        manager.preTick();
        assertTrue("the click was taken away", input.isInputForcedDown(Input.CLICK_RIGHT));
    }

    /**
     * An addon's process that is done, says so to everybody and hands back a last command
     */
    @Test
    public void aProcessMayCancelEverythingInItsTick() {
        Addon job = new Addon();
        job.active = true;
        manager.preTick();
        job.inTick = () -> pathing.cancelEverything();
        manager.preTick();
        assertFalse(job.isActive());
    }

    /**
     * A module that starts its process again whenever it finds it stopped. A command of the player had been first until it
     * was done
     */
    @Test
    public void whoeverStartsItselfAgainWaitsForThePlayersCommand() {
        Addon module = new Addon();
        module.active = true;
        manager.preTick();
        Addon walk = new Addon(); // what the player types, any job at all
        walk.active = true;
        module.active = true;
        manager.preTick();
        assertSame(walk, manager.mostRecentInControl().orElse(null));
        module.active = true; // as on every tick
        manager.preTick();
        assertSame("the command is over after a tick", walk, manager.mostRecentInControl().orElse(null));
        assertTrue(walk.isActive());
    }

    /**
     * A mod that sends its goal on every tick, and a command that the player gives meanwhile
     */
    @Test
    public void aGoalSentOnEveryTickDoesntEndThePlayersCommand() {
        CustomGoalProcess walk = new CustomGoalProcess(baritone);
        manager.registerProcess(walk);
        Addon mine = new Addon();
        for (int tick = 0; tick < 5; tick++) {
            walk.setGoalAndPath(new GoalXZ(1000, 0));
            manager.preTick();
        }
        mine.active = true; // #mine
        for (int tick = 0; tick < 5; tick++) {
            walk.setGoalAndPath(new GoalXZ(1000, 0));
            manager.preTick();
        }
        assertTrue("the command is over", mine.isActive());
    }

    /**
     * An addon's pause that is always active and defers as long as it has nothing to do, like InventoryPauserProcess
     */
    @Test
    public void aPauseThatOnlyDefersLeavesBackfillAlone() {
        Addon pause = new Addon();
        pause.temporary = true;
        pause.active = true;
        pause.command = new PathingCommand(null, PathingCommandType.DEFER);
        BackfillProcess backfill = new BackfillProcess(baritone);
        manager.preTick();
        assertSame("deferred to something that defers", PathingCommandType.REQUEST_PAUSE, backfill.onTick(false, false).commandType);
    }
}
