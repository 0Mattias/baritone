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

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * A build of one block with water in the way, and whether there is anywhere to go for it.
 */
public class BuilderFallingWaterTest {

    private static final BetterBlockPos POS = new BetterBlockPos(0, 64, 0);
    private static final int FALLING = 8;

    private BuilderProcess builder;

    @Before
    public void setUp() {
        TestSettings.get();
        builder = new BuilderProcess(TestBaritone.with(TestBaritone.context((proxy, method, args) -> {
            throw new UnsupportedOperationException(method.getName());
        })));
    }

    private Goal goal(int level, Block desired, Block carried) throws Exception {
        BlockState water = Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, level);
        BlockStateInterface bsi = new BlockStateInterface(new BetterWorldBorder(new WorldBorder()), -64, 384) {
            @Override
            protected BlockState getUncached(int x, int y, int z) {
                return water;
            }

            @Override
            public boolean worldContainsLoadedChunk(int blockX, int blockZ) {
                return true;
            }
        };
        BuilderCalculationContext bcc = TestBaritone.allocate(BuilderCalculationContext.class);
        TestBaritone.set(CalculationContext.class, bcc, "bsi", bsi);
        TestBaritone.set(BuilderCalculationContext.class, bcc, "this$0", builder);
        TestBaritone.set(BuilderCalculationContext.class, bcc, "schematic", new AbstractSchematic(1, 1, 1) {
            @Override
            public BlockState desiredState(int x, int y, int z, BlockState current, List<BlockState> approxPlaceable) {
                return desired.defaultBlockState();
            }
        });
        TestBaritone.set(BuilderCalculationContext.class, bcc, "originX", POS.x);
        TestBaritone.set(BuilderCalculationContext.class, bcc, "originY", POS.y);
        TestBaritone.set(BuilderCalculationContext.class, bcc, "originZ", POS.z);
        TestBaritone.set(BuilderProcess.class, builder, "carried", Collections.singleton(carried));
        TestBaritone.set(BuilderProcess.class, builder, "incorrectPositions", new HashSet<>(Collections.singleton(POS)));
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
}
