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

package baritone.process;

import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.pathing.goals.GoalRunAway;
import baritone.api.process.PathingCommand;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.BlockOptionalMeta;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import org.junit.Test;

import java.util.ArrayList;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * #goto a block that isn't known yet explores, and has to notice when there is one.
 */
public class GetToBlockProcessTest {

    // looking for the block starts with asking for the world, and there is none
    private static final class Looking extends RuntimeException {}

    @Test
    public void exploringKeepsLookingForTheBlock() {
        int interval = TestSettings.get().mineGoalUpdateInterval.value;
        assertTrue(interval > 1);
        GetToBlockProcess process = new GetToBlockProcess(TestBaritone.with(TestBaritone.context((proxy, method, args) -> {
            if (method.getName().equals("world")) {
                throw new Looking();
            }
            throw new UnsupportedOperationException(method.getName());
        })));
        TestBaritone.set(GetToBlockProcess.class, process, "gettingTo", new BlockOptionalMeta(Blocks.CRAFTING_TABLE));
        TestBaritone.set(GetToBlockProcess.class, process, "knownLocations", new ArrayList<BlockPos>());
        TestBaritone.set(GetToBlockProcess.class, process, "blacklist", new ArrayList<BlockPos>());
        TestBaritone.set(GetToBlockProcess.class, process, "start", new BetterBlockPos(0, 64, 0));

        int looked = 0;
        for (int tick = 0; tick < 3 * interval; tick++) {
            try {
                PathingCommand command = process.onTick(false, true);
                assertTrue("explores in between", command.goal instanceof GoalRunAway);
            } catch (Looking e) {
                looked++;
            }
        }
        if (looked != 3) {
            fail("looked for the block " + looked + " times in " + 3 * interval + " ticks, not once every " + interval);
        }
    }
}
