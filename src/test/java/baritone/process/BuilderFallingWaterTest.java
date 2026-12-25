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
import baritone.api.pathing.goals.Goal;
import baritone.api.schematic.AbstractSchematic;
import baritone.api.utils.BetterBlockPos;
import baritone.pathing.movement.CalculationContext;
import baritone.process.BuilderProcess.BuilderCalculationContext;
import baritone.utils.BlockStateInterface;
import baritone.utils.pathing.BetterWorldBorder;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * A build of one block with water in the way, and whether there is anywhere to go for it.
 */
public class BuilderFallingWaterTest {

    private static final BetterBlockPos POS = new BetterBlockPos(0, 64, 0);
    private static final int FALLING = 8;

    private interface World {

        BlockState get(int x, int y, int z);
    }

    private BuilderProcess builder;

    @Before
    public void setUp() {
        TestSettings.get();
        builder = new BuilderProcess(TestBaritone.with(TestBaritone.context((proxy, method, args) -> {
            if (method.getName().equals("playerFeet")) {
                return new BetterBlockPos(0, 65, 0);
            }
            throw new UnsupportedOperationException(method.getName());
        })));
    }

    private Goal goal(int level, Block desired, Block carried) throws Exception {
        BlockState water = Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, level);
        return goal((x, y, z) -> water, POS, desired, carried);
    }

    private Goal goal(World blocks, BetterBlockPos wrong, Block desired, Block carried) throws Exception {
        BlockStateInterface bsi = new BlockStateInterface(new BetterWorldBorder(new WorldBorder()), -64, 384) {
            @Override
            protected BlockState getUncached(int x, int y, int z) {
                return blocks.get(x, y + minY, z);
            }

            @Override
            public boolean worldContainsLoadedChunk(int blockX, int blockZ) {
                return true;
            }
        };
        BuilderCalculationContext bcc = TestBaritone.allocate(BuilderCalculationContext.class);
        TestBaritone.set(CalculationContext.class, bcc, "bsi", bsi);
        TestBaritone.set(BuilderCalculationContext.class, bcc, "this$0", builder);
        TestBaritone.set(BuilderCalculationContext.class, bcc, "schematic", new AbstractSchematic(1, POS.y - wrong.y + 1, 1) {
            @Override
            public BlockState desiredState(int x, int y, int z, BlockState current, List<BlockState> approxPlaceable) {
                return desired.defaultBlockState();
            }
        });
        TestBaritone.set(BuilderCalculationContext.class, bcc, "originX", POS.x);
        TestBaritone.set(BuilderCalculationContext.class, bcc, "originY", wrong.y);
        TestBaritone.set(BuilderCalculationContext.class, bcc, "originZ", POS.z);
        TestBaritone.set(BuilderProcess.class, builder, "carried", Collections.singleton(carried));
        TestBaritone.set(BuilderProcess.class, builder, "incorrectPositions", new HashSet<>(Collections.singleton(wrong)));
        for (Method method : BuilderProcess.class.getDeclaredMethods()) {
            if (method.getName().equals("assemble") && method.getParameterCount() == 2) {
                method.setAccessible(true);
                return (Goal) method.invoke(builder, bcc, Collections.singletonList(carried.defaultBlockState()));
            }
        }
        throw new NoSuchMethodException("assemble");
    }

    @Test
    public void nothingToDoAboutAWaterfallWhereAirIsWanted() throws Exception {
        assertNull(goal(FALLING, Blocks.AIR, Blocks.STONE));
        assertNotNull("its source can be filled in", goal(0, Blocks.AIR, Blocks.STONE));
    }

    @Test
    public void aBlockGoesIntoAWaterfall() throws Exception {
        assertTrue(goal(FALLING, Blocks.STONE, Blocks.STONE).isInGoal(POS.x, POS.y + 1, POS.z));
        assertNull("not one we don't have", goal(FALLING, Blocks.STONE, Blocks.DIRT));
        assertNull("this goes away by itself", goal(3, Blocks.STONE, Blocks.STONE));
    }

    /**
     * What was filled in at the top holds back the water outside, and stays. Nobody gets to stand in there to fill in what is
     * below it, and that's where it was sent
     */
    @Test
    public void waterBelowWhatHoldsBackTheRestIsFilledInFromTheSide() throws Exception {
        TestBaritone.set(BuilderProcess.class, builder, "dams", new LongOpenHashSet(new long[]{BlockPos.asLong(POS.x, POS.y, POS.z)}));
        for (int deep = 1; deep <= 3; deep++) {
            int bottom = POS.y - deep;
            // the ground, the lake from here on to the east, and what is cleared already to the west
            Goal goal = goal((x, y, z) -> (y < bottom || x == POS.x && y == POS.y ? Blocks.DIRT : x < POS.x || y > POS.y ? Blocks.AIR : Blocks.WATER).defaultBlockState(),
                    new BetterBlockPos(POS.x, bottom, POS.z), Blocks.AIR, Blocks.DIRT);
            assertTrue(deep + " deep", goal.isInGoal(POS.x - 1, bottom, POS.z));
            assertFalse(deep + " deep, in the block that stays", goal.isInGoal(POS.x, POS.y, POS.z));
            assertFalse(deep + " deep, in the lake", goal.isInGoal(POS.x + 1, bottom, POS.z));
        }
    }
}
