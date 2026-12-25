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
import baritone.api.command.ICommand;
import baritone.api.command.exception.CommandException;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalGetToBlock;
import baritone.api.utils.BetterBlockPos;
import baritone.command.argument.ArgConsumer;
import baritone.command.argument.CommandArguments;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static baritone.api.command.IBaritoneChatControl.FORCE_COMMAND_PREFIX;
import static org.junit.Assert.assertEquals;

/**
 * What #find finds is there to be used, so clicking on it must not end in digging it up.
 */
public class FindCommandTest {

    private static final BetterBlockPos FOUND = new BetterBlockPos(-120, 12, 340);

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

    private Goal click(Block block) throws CommandException {
        String command = ((ClickEvent.RunCommand) FindCommand.positionToComponent(block, FOUND).getStyle().getClickEvent()).command();
        assertEquals(FORCE_COMMAND_PREFIX, command.substring(0, FORCE_COMMAND_PREFIX.length()));
        String[] words = command.substring(FORCE_COMMAND_PREFIX.length()).split(" ", 2);
        baritone.getCustomGoalProcess().onLostControl();
        for (ICommand candidate : new ICommand[]{new FindCommand(baritone), new GoalCommand(baritone)}) {
            if (candidate.getNames().contains(words[0])) {
                candidate.execute(words[0], new ArgConsumer(null, CommandArguments.from(words[1])));
            }
        }
        return baritone.getCustomGoalProcess().getGoal();
    }

    @Test
    public void whatHasToBeDugIsLeftStanding() throws CommandException {
        for (Block block : new Block[]{Blocks.CHEST, Blocks.ENDER_CHEST, Blocks.SPAWNER, Blocks.BED.red(), Blocks.DYED_SHULKER_BOX.purple(), Blocks.ENCHANTING_TABLE}) {
            assertEquals(block.toString(), new GoalGetToBlock(FOUND), click(block));
        }
    }

    @Test
    public void whatCanBeWalkedIntoIsTheGoalItself() throws CommandException {
        for (Block block : new Block[]{Blocks.NETHER_PORTAL, Blocks.LADDER}) {
            assertEquals(block.toString(), new GoalBlock(FOUND), click(block));
        }
    }

    @Test
    public void theLastWordIsTheOneThatIsCompleted() throws CommandException {
        List<String> suggested = new FindCommand(baritone).tabComplete("find", new ArgConsumer(null, CommandArguments.from("chest ender_ch"))).collect(Collectors.toList());
        assertEquals(Collections.singletonList("ender_chest"), suggested.stream().map(name -> name.replace("minecraft:", "")).collect(Collectors.toList()));
    }
}
