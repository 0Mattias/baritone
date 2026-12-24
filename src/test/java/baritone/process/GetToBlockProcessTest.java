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
import baritone.TestWorld;
import baritone.api.Settings;
import baritone.api.pathing.goals.GoalRunAway;
import baritone.api.process.PathingCommand;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.BlockOptionalMeta;
import baritone.pathing.movement.CalculationContext;
import baritone.utils.BlockStateInterface;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * #goto a block that isn't known yet explores, and has to notice when there is one. Any one will do, also if it
 * couldn't be mined.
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

    // the ones that #mine leaves alone, for the water or because it's told to
    @Test
    public void whatCannotBeMinedCanBeGoneTo() {
        Settings settings = TestSettings.get();
        TestWorld world = new TestWorld();
        world.set(4, 64, 4, Blocks.CHEST.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true));
        world.set(8, 64, 8, Blocks.CRAFTING_TABLE.defaultBlockState());
        world.set(9, 64, 8, Blocks.WATER.defaultBlockState());
        world.set(12, 64, 12, Blocks.CRAFTING_TABLE.defaultBlockState());
        BlockStateInterface bsi = new BlockStateInterface(world);
        CalculationContext going = TestBaritone.allocate(GetToBlockProcess.GetToBlockCalculationContext.class);
        TestBaritone.set(CalculationContext.class, going, "bsi", bsi);
        try {
            settings.blocksToDisallowBreaking.value = new ArrayList<>(Collections.singletonList(Blocks.CRAFTING_TABLE));
            CalculationContext mining = new CalculationContext(null, true, null, null, bsi, null, false, false, true, 0, 0) {};
            TestBaritone.set(CalculationContext.class, going, "precomputedData", mining.precomputedData);
            for (int at : new int[]{4, 8, 12}) {
                BlockPos pos = new BlockPos(at, 64, at);
                assertFalse("mines the one at " + at, MineProcess.plausibleToBreak(mining, pos));
                assertTrue("doesn't go to the one at " + at, MineProcess.plausibleToBreak(going, pos));
            }
        } finally {
            settings.blocksToDisallowBreaking.reset();
        }
    }

    @Test
    public void containersAreOpened() {
        assertTrue(TestSettings.get().rightClickContainerOnArrival.value);
        for (Block block : new Block[]{Blocks.CHEST, Blocks.FURNACE, Blocks.BLAST_FURNACE, Blocks.SMOKER, Blocks.BARREL, Blocks.SHULKER_BOX, Blocks.RED_SHULKER_BOX}) {
            assertTrue(block.toString(), GetToBlockProcess.rightClickOnArrival(block));
        }
        assertFalse(GetToBlockProcess.rightClickOnArrival(Blocks.STONE));
    }
}
