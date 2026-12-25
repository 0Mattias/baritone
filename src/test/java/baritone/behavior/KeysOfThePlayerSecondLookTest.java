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
import baritone.TestWorld;
import baritone.api.event.events.TickEvent;
import baritone.api.event.events.type.EventState;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.utils.input.Input;
import baritone.process.CustomGoalProcess;
import baritone.utils.PathingControlManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * #goal only sets a goal, to see where it is. The player walks there by hand
 */
public class KeysOfThePlayerSecondLookTest {

    private TestWorld world;
    private Baritone baritone;
    private PathingBehavior pathing;
    private CustomGoalProcess goals;

    @Before
    public void setUp() {
        world = new TestWorld();
        world.set(5, 60, 5, Blocks.STONE.defaultBlockState());
        TestBaritone.set(Player.class, world.player(), "abilities", new Abilities());
        baritone = TestBaritone.with(world);
        pathing = baritone.getPathingBehavior();
        TestBaritone.set(Behavior.class, pathing, "ctx", world);
        TestBaritone.set(Behavior.class, baritone.getLookBehavior(), "ctx", world);
        goals = new CustomGoalProcess(baritone);
        TestBaritone.set(Baritone.class, baritone, "customGoalProcess", goals);
        PathingControlManager manager = new PathingControlManager(baritone);
        TestBaritone.set(Baritone.class, baritone, "pathingControlManager", manager);
        manager.registerProcess(goals);
    }

    private void tickAt(double x, double y, boolean onGround) {
        world.standAt(x, y, 5.5);
        TestBaritone.set(Entity.class, world.player(), "onGround", onGround);
        pathing.onTick(new TickEvent(EventState.PRE, TickEvent.Type.IN, 0));
    }

    private void isLeftAlone() {
        for (Input input : Input.values()) {
            assertFalse(input.toString(), baritone.getInputOverrideHandler().isInputForcedDown(input));
        }
    }

    @Test
    public void aGoalAloneDoesNotSteerALevitatingPlayer() {
        goals.setGoal(new GoalBlock(10, 61, 5)); // what #goal does, there's no #path after it
        tickAt(5.5, 61, true);
        isLeftAlone();
        world.levitate(true);
        tickAt(7.5, 63, false); // the player has walked off to fight the shulker
        assertTrue("still only a goal", goals.isActive() && pathing.getCurrent() == null && !pathing.getInProgress().isPresent());
        isLeftAlone();
    }

    @Test
    public void withoutAGoalNeither() { // passes, for comparison
        tickAt(5.5, 61, true);
        world.levitate(true);
        tickAt(7.5, 63, false);
        isLeftAlone();
    }
}
