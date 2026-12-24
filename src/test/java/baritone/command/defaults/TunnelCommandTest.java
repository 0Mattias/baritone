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
import baritone.TestWorld;
import baritone.api.Settings;
import baritone.api.command.exception.CommandException;
import baritone.api.pathing.goals.GoalStrictDirection;
import baritone.command.argument.ArgConsumer;
import baritone.command.argument.CommandArguments;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.function.Consumer;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * #tunnel takes three numbers or none. With one or two it used to dig a tunnel without end.
 */
public class TunnelCommandTest {

    private Settings settings;
    private Consumer<Component> logger;
    private Baritone baritone;

    @Before
    public void setUp() {
        settings = TestSettings.get();
        // chat goes through Minecraft.execute, which does it right away on the thread of the game
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", Thread.currentThread());
        logger = settings.logger.value;
        settings.logger.value = message -> {};
        TestWorld world = new TestWorld();
        world.standAt(1.5, 64, 1.5);
        baritone = TestBaritone.with(world);
    }

    @After
    public void restore() {
        settings.logger.value = logger;
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", null);
    }

    private void run(String args) throws CommandException {
        new TunnelCommand(baritone).execute("tunnel", new ArgConsumer(null, CommandArguments.from(args)));
    }

    @Test
    public void oneOrTwoNumbersAreRefused() {
        for (String args : new String[]{"5", "3 3", "3 3 10 1"}) {
            try {
                run(args);
                fail("tunnel " + args + " digs towards " + baritone.getCustomGoalProcess().getGoal());
            } catch (CommandException expected) {
                assertNull(baritone.getCustomGoalProcess().getGoal());
            }
        }
    }

    @Test
    public void withoutNumbersItGoesStraightOn() throws CommandException {
        run("");
        assertTrue(baritone.getCustomGoalProcess().getGoal() instanceof GoalStrictDirection);
    }
}
