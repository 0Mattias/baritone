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

package baritone.command.defaults;

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.Settings;
import baritone.api.command.ICommand;
import baritone.api.command.exception.CommandException;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalXZ;
import baritone.api.pathing.goals.GoalYLevel;
import baritone.api.utils.BetterBlockPos;
import baritone.command.argument.ArgConsumer;
import baritone.command.argument.CommandArguments;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Field;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

/**
 * #goto and #goal have to refuse coordinates they can't read, and not go by the ones they can.
 */
public class CoordinateTypoTest {

    private Settings settings;
    private Consumer<Component> logger;
    private Field gameThread;
    private Baritone baritone;

    @Before
    public void setUp() throws Exception {
        settings = TestSettings.get();
        // chat goes through Minecraft.execute, which does it right away on the thread of the game
        gameThread = Minecraft.class.getDeclaredField("gameThread");
        gameThread.setAccessible(true);
        gameThread.set(Minecraft.getInstance(), Thread.currentThread());
        logger = settings.logger.value;
        settings.logger.value = message -> {};
        baritone = TestBaritone.with(TestBaritone.context((proxy, method, args) -> {
            if (method.getName().equals("playerFeet")) {
                return new BetterBlockPos(10, 70, -20);
            }
            throw new UnsupportedOperationException(method.getName());
        }));
    }

    @After
    public void restore() throws Exception {
        settings.logger.value = logger;
        gameThread.set(Minecraft.getInstance(), null);
    }

    private Goal run(ICommand command, String args) throws CommandException {
        baritone.getCustomGoalProcess().onLostControl();
        command.execute(command.getNames().get(0), new ArgConsumer(null, CommandArguments.from(args)));
        return baritone.getCustomGoalProcess().getGoal();
    }

    private void refused(String args) {
        for (ICommand command : new ICommand[]{new GotoCommand(baritone), new GoalCommand(baritone)}) {
            try {
                Goal goal = run(command, args);
                fail(command.getNames().get(0) + " " + args + " is " + goal);
            } catch (CommandException expected) {
                assertNull(baritone.getCustomGoalProcess().getGoal());
            }
        }
    }

    private void goesTo(Goal goal, String args) throws CommandException {
        assertEquals("goto " + args, goal, run(new GotoCommand(baritone), args));
        assertEquals("goal " + args, goal, run(new GoalCommand(baritone), args));
    }

    @Test
    public void aTypoIsRefused() {
        refused("1000 64, 2000");
        refused("1000 64 2000,");
        refused("1000, 64 2000");
        refused("-500 7o 300");
        refused("1000 2000,");
        refused("~ ~10 ~-");
        refused("1000 64 2000 5");
    }

    @Test
    public void whatCanBeReadStillWorks() throws CommandException {
        goesTo(new GoalBlock(1000, 64, 2000), "1000 64 2000");
        goesTo(new GoalBlock(10, 80, -25), "~ ~10 ~-5");
        goesTo(new GoalBlock(-2, 64, 1500), "-1.5 64. +1.5k");
        goesTo(new GoalXZ(1000, -2000), "1000 -2k");
        goesTo(new GoalXZ(10, -20), "~ ~");
        goesTo(new GoalYLevel(12), "12");
        goesTo(new GoalYLevel(65), "~-5");
    }

    @Test
    public void goalAloneIsWhereYouStand() throws CommandException {
        assertEquals(new GoalBlock(10, 70, -20), run(new GoalCommand(baritone), ""));
    }
}
