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
import baritone.api.process.PathingCommandType;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.BlockOptionalMeta;
import baritone.pathing.movement.CalculationContext;
import baritone.utils.BlockStateInterface;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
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
        for (Block block : new Block[]{Blocks.CHEST, Blocks.FURNACE, Blocks.BLAST_FURNACE, Blocks.SMOKER, Blocks.BARREL, Blocks.SHULKER_BOX, Blocks.DYED_SHULKER_BOX.red()}) {
            assertTrue(block.toString(), GetToBlockProcess.rightClickOnArrival(block));
        }
        assertFalse(GetToBlockProcess.rightClickOnArrival(Blocks.STONE));
    }

    private static GetToBlockProcess knowsOf(List<BlockPos> known) {
        TestWorld world = new TestWorld();
        world.standAt(5.5, 64, 5.5);
        GetToBlockProcess process = new GetToBlockProcess(TestBaritone.with(world));
        TestBaritone.set(GetToBlockProcess.class, process, "gettingTo", new BlockOptionalMeta(Blocks.CRAFTING_TABLE));
        TestBaritone.set(GetToBlockProcess.class, process, "knownLocations", known);
        TestBaritone.set(GetToBlockProcess.class, process, "blacklist", new ArrayList<BlockPos>());
        TestBaritone.set(GetToBlockProcess.class, process, "start", new BetterBlockPos(0, 64, 0));
        return process;
    }

    /**
     * A tunnel through deepslate costs more than getting further away was worth to it
     */
    @Test
    public void digsItsWayOutWhenThereIsNoOther() {
        Settings settings = TestSettings.get();
        settings.mineGoalUpdateInterval.value = 0;
        settings.logger.value = message -> {};
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", Thread.currentThread());
        try {
            GetToBlockProcess process = knowsOf(new ArrayList<>());
            double before = process.onTick(false, true).goal.heuristic(30, 64, 0) - process.onTick(false, true).goal.heuristic(0, 64, 0);
            PathingCommand command = process.onTick(true, true);
            assertTrue("gives up at the first failure", command.goal instanceof GoalRunAway);
            double after = command.goal.heuristic(30, 64, 0) - command.goal.heuristic(0, 64, 0);
            assertTrue("30 blocks are worth " + after + " after " + before, Math.abs(after) > 4 * Math.abs(before));
            process.onTick(true, true);
            assertFalse("never ends", process.isActive());
        } finally {
            settings.mineGoalUpdateInterval.reset();
            settings.logger.reset();
            TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", null);
        }
    }

    @Test
    public void placesInAnotherDimensionAreForgotten() {
        TestSettings.get().mineGoalUpdateInterval.value = 0;
        try {
            GetToBlockProcess process = knowsOf(new ArrayList<>(Collections.singletonList(new BlockPos(100, 64, 0))));
            assertFalse(process.onTick(false, false).goal instanceof GoalRunAway);
            TestBaritone.set(GetToBlockProcess.class, process, "dimension", Level.NETHER);
            assertTrue("still goes there", process.onTick(false, false).goal instanceof GoalRunAway);
        } finally {
            TestSettings.get().mineGoalUpdateInterval.reset();
        }
    }

    /**
     * There can be one further away that may be gone to, with allowOnlyExposedOres
     */
    @Test
    public void doesNotExploreAfterALookAtWhatIsNearest() {
        TestSettings.get().mineGoalUpdateInterval.value = 0;
        try {
            GetToBlockProcess process = knowsOf(new ArrayList<>());
            LongScan longScan = new LongScan();
            longScan.mayStart(true);
            TestBaritone.set(GetToBlockProcess.class, process, "longScan", longScan);
            TestBaritone.set(GetToBlockProcess.class, process, "rescanning", true);
            assertEquals(PathingCommandType.REQUEST_PAUSE, process.onTick(false, true).commandType);
            longScan.lookedAround();
            assertTrue(process.onTick(false, true).goal instanceof GoalRunAway);
        } finally {
            TestSettings.get().mineGoalUpdateInterval.reset();
        }
    }
}
