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

import java.lang.reflect.Method;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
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

    private void tick() {
        try {
            manager.preTick();
            Method postTick = PathingControlManager.class.getDeclaredMethod("postTick");
            postTick.setAccessible(true);
            postTick.invoke(manager);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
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

    /**
     * Walk somewhere, and as soon as that is done click there
     */
    @Test
    public void aKeyPressedRightAfterArrivingIsHeld() {
        CustomGoalProcess walk = new CustomGoalProcess(baritone);
        manager.registerProcess(walk);
        walk.setGoalAndPath(new GoalBlock(FEET.x, FEET.y, FEET.z));
        manager.preTick();
        // when the path ends, which is a tick before the process does
        input.setInputForceState(Input.CLICK_RIGHT, true);
        walk.onLostControl(); // it would look at the world to see that it's there
        tick();
        tick();
        assertTrue("the click was taken away", input.isInputForcedDown(Input.CLICK_RIGHT));
    }

    /**
     * The same after a job that has pressed something itself, and ends in its own tick
     */
    @Test
    public void aKeyPressedAfterTheLastTickIsHeld() {
        Addon job = new Addon();
        job.active = true;
        job.inTick = () -> input.setInputForceState(Input.SNEAK, true);
        tick();
        assertTrue(input.isInputForcedDown(Input.SNEAK));
        job.inTick = job::onLostControl;
        tick();
        assertFalse("not released", input.isInputForcedDown(Input.SNEAK));
        input.setInputForceState(Input.CLICK_RIGHT, true);
        tick();
        assertTrue("the click was taken away", input.isInputForcedDown(Input.CLICK_RIGHT));
    }

    /**
     * A mod that sends its goal on every tick, and a command that the player gives meanwhile
     */
    @Test
    public void aGoalSentOnEveryTickDoesNotEndThePlayersCommand() {
        CustomGoalProcess walk = new CustomGoalProcess(baritone);
        manager.registerProcess(walk);
        Addon mine = new Addon();
        for (int i = 0; i < 5; i++) {
            walk.setGoalAndPath(new GoalXZ(1000, 0));
            manager.preTick();
        }
        mine.active = true;
        for (int i = 0; i < 5; i++) {
            walk.setGoalAndPath(new GoalXZ(1000, 0));
            manager.preTick();
            assertSame("the command is over", mine, manager.mostRecentInControl().orElse(null));
        }
        // it goes on with that afterwards
        mine.active = false;
        walk.setGoalAndPath(new GoalXZ(1000, 0));
        manager.preTick();
        assertSame(walk, manager.mostRecentInControl().orElse(null));
        // and another goal is a new order
        mine.active = true;
        walk.setGoalAndPath(new GoalXZ(1000, 0));
        manager.preTick();
        walk.setGoalAndPath(new GoalXZ(2000, 0));
        manager.preTick();
        assertSame(walk, manager.mostRecentInControl().orElse(null));
        assertFalse(mine.active);
    }

    @Test
    public void theSameGoalOnceMoreIsAnOrder() {
        CustomGoalProcess walk = new CustomGoalProcess(baritone);
        manager.registerProcess(walk);
        Addon mine = new Addon();
        walk.setGoalAndPath(new GoalXZ(1000, 0));
        manager.preTick();
        mine.active = true;
        manager.preTick();
        assertSame(mine, manager.mostRecentInControl().orElse(null));
        walk.setGoalAndPath(new GoalXZ(1000, 0));
        manager.preTick();
        assertSame(walk, manager.mostRecentInControl().orElse(null));
    }

    /**
     * A mod whose process is started again by its own tick handler whenever it isn't active
     */
    @Test
    public void aProcessThatStartsItselfAgainDoesNotEndThePlayersCommand() {
        Addon stubborn = new Addon();
        Addon mine = new Addon();
        stubborn.active = true;
        manager.preTick();
        assertSame(stubborn, manager.mostRecentInControl().orElse(null));
        mine.active = true;
        for (int i = 0; i < 50; i++) {
            manager.preTick();
            assertSame("the command is over", mine, manager.mostRecentInControl().orElse(null));
            stubborn.active = i % 3 == 0; // and not always in the next tick
        }
        // it goes on afterwards
        mine.active = false;
        stubborn.active = true;
        manager.preTick();
        assertSame(stubborn, manager.mostRecentInControl().orElse(null));
        // and what is started long after it was pushed aside is something new
        mine.active = true;
        for (int i = 0; i < 30; i++) {
            manager.preTick();
        }
        stubborn.active = true;
        manager.preTick();
        assertSame(stubborn, manager.mostRecentInControl().orElse(null));
        assertFalse(mine.active);
    }

    @Test
    public void aPauseThatComesAndGoesStillPausesTheNextCommand() {
        Addon pause = new Addon();
        pause.temporary = true;
        Addon mine = new Addon();
        pause.active = true;
        manager.preTick();
        assertSame(pause, manager.mostRecentInControl().orElse(null));
        mine.active = true;
        manager.preTick(); // what was told last goes first
        assertSame(mine, manager.mostRecentInControl().orElse(null));
        pause.active = false;
        manager.preTick();
        pause.active = true;
        manager.preTick();
        assertSame("there's something to fight", pause, manager.mostRecentInControl().orElse(null));
        assertTrue(mine.active);
    }

    /**
     * A pause that is always active and defers as long as it has nothing to do, like our InventoryPauserProcess
     */
    @Test
    public void aPauseThatOnlyDefersLeavesBackfillAlone() {
        Addon pause = new Addon();
        pause.temporary = true;
        pause.active = true;
        pause.command = new PathingCommand(null, PathingCommandType.DEFER);
        BackfillProcess backfill = new BackfillProcess(baritone);
        tick();
        assertSame(PathingCommandType.REQUEST_PAUSE, backfill.onTick(false, false).commandType);
        pause.command = new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        tick();
        assertSame("works in a pause", PathingCommandType.DEFER, backfill.onTick(false, false).commandType);
        // one like #pause is only active while it pauses
        pause.command = new PathingCommand(null, PathingCommandType.DEFER);
        tick();
        pause.active = false;
        tick();
        pause.active = true;
        pause.command = new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        manager.registerProcess(new Addon() {
            {
                active = true;
                temporary = true;
            }

            @Override
            public double priority() {
                return 5;
            }

            @Override
            public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
                return new PathingCommand(null, manager.isPausedBehind(this) ? PathingCommandType.DEFER : PathingCommandType.REQUEST_PAUSE);
            }
        });
        tick();
        assertSame("doesn't let the pause have its turn", pause, manager.mostRecentInControl().orElse(null));
    }

    /**
     * #goal alone, which is there until somebody clears it
     */
    @Test
    public void aGoalThatIsOnlyMarkedDoesNotEndTheJobOfAMod() {
        CustomGoalProcess mark = new CustomGoalProcess(baritone);
        manager.registerProcess(mark);
        Addon job = new Addon();
        job.active = true;
        manager.preTick();
        mark.setGoal(new GoalXZ(1000, 0));
        int worked = 0;
        for (int i = 0; i < 200; i++) {
            manager.preTick();
            if (manager.mostRecentInControl().orElse(null) == job) {
                worked++;
            }
            job.active = true; // it starts itself again
        }
        assertTrue("" + worked, worked > 190);
    }
}
