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
import baritone.api.cache.IWaypoint;
import baritone.api.cache.IWaypointCollection;
import baritone.api.cache.Waypoint;
import baritone.api.command.exception.CommandException;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalGetToBlock;
import baritone.api.utils.BetterBlockPos;
import baritone.cache.TestWaypoints;
import baritone.command.argument.ArgConsumer;
import baritone.command.argument.CommandArguments;
import baritone.command.manager.CommandManager;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;

public class WaypointsCommandTest {

    private Settings settings;
    private Consumer<Component> logger;
    private TestWorld world;
    private Baritone baritone;
    private IWaypointCollection waypoints;
    private WaypointsCommand command;

    @Before
    public void setUp() throws IOException {
        settings = TestSettings.get();
        // chat goes through Minecraft.execute, which does it right away on the thread of the game
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", Thread.currentThread());
        logger = settings.logger.value;
        settings.logger.value = message -> {};
        world = new TestWorld();
        world.standAt(1.5, 64, 1.5);
        baritone = TestBaritone.with(world);
        waypoints = TestWaypoints.give(baritone);
        command = new WaypointsCommand(baritone);
    }

    @After
    public void restore() {
        settings.logger.value = logger;
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", null);
    }

    private void run(String args) throws CommandException {
        command.execute("wp", new ArgConsumer(baritone.getCommandManager(), CommandArguments.from(args)));
    }

    // the only way into a bed is to dig it up
    @Test
    public void aBedIsLeftStanding() throws CommandException {
        BetterBlockPos farAway = new BetterBlockPos(5000, 70, 5000); // nobody knows what is there
        waypoints.addWaypoint(new Waypoint("bed", IWaypoint.Tag.BED, farAway, 1));
        for (String args : new String[]{"goal bed", "goto bed"}) {
            baritone.getCustomGoalProcess().onLostControl();
            run(args);
            assertEquals(args, new GoalGetToBlock(farAway), baritone.getCustomGoalProcess().getGoal());
        }
    }

    @Test
    public void homeSavedOnABedLeavesItStanding() throws CommandException {
        BetterBlockPos home = new BetterBlockPos(8, 64, 8);
        waypoints.addWaypoint(new Waypoint("", IWaypoint.Tag.HOME, home, 1));
        run("goto home");
        Goal exactlyThere = baritone.getCustomGoalProcess().getGoal();
        assertEquals(new GoalBlock(home), exactlyThere);

        world.set(8, 64, 8, Blocks.BED.white().defaultBlockState());
        run("goto home");
        assertEquals(new GoalGetToBlock(home), baritone.getCustomGoalProcess().getGoal());
    }

    @Test
    public void restoresAsManyAsThereAre() throws CommandException {
        waypoints.addWaypoint(new Waypoint("camp", IWaypoint.Tag.USER, new BetterBlockPos(8, 64, 8), 1));
        run("delete camp");
        for (String args : new String[]{"restore -1", "restore 0"}) {
            run(args);
            assertEquals(args, 0, waypoints.getAllWaypoints().size());
        }
        run("restore 5");
        assertEquals(1, waypoints.getAllWaypoints().size());
    }

    @Test
    public void homeIsTheOneSavedLast() throws CommandException {
        // the commands have to be made anew, these are for a player who isn't in a game
        TestBaritone.set(Baritone.class, baritone, "commandManager", new CommandManager(baritone));
        for (int i = 1; i <= 3; i++) {
            waypoints.addWaypoint(new Waypoint("", IWaypoint.Tag.HOME, new BetterBlockPos(i, 64, 8), 1000 * (i % 3 + 1)));
        }
        baritone.getCommandManager().execute("home");
        assertEquals(new GoalBlock(2, 64, 8), baritone.getCustomGoalProcess().getGoal());
    }
}
