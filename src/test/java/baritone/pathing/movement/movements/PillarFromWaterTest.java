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

package baritone.pathing.movement.movements;

import baritone.TestSettings;
import baritone.api.pathing.movement.ActionCosts;
import baritone.pathing.movement.CalculationContext;
import baritone.utils.BlockStateInterface;
import baritone.utils.pathing.BetterWorldBorder;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * We can jump off the ground in water that comes up to the ankles. Any deeper and we'd swim, which doesn't get us high
 * enough to put a block where we were.
 */
public class PillarFromWaterTest {

    private static final int FLOOR = 60;

    @BeforeClass
    public static void setUp() {
        TestSettings.get();
    }

    /**
     * What it costs to pillar up from this, on a stone floor, with blocks to place
     */
    private static double pillar(BlockState in) {
        return pillar(in, Blocks.AIR.defaultBlockState(), Blocks.AIR.defaultBlockState());
    }

    private static double pillar(BlockState... column) {
        return pillar(false, column);
    }

    private static double pillar(boolean isUp, BlockState... column) {
        BlockStateInterface bsi = new BlockStateInterface(new BetterWorldBorder(new WorldBorder()), -64, 384) {
            @Override
            protected BlockState getUncached(int x, int y, int z) {
                return y + minY <= FLOOR ? Blocks.STONE.defaultBlockState() : y + minY - FLOOR <= column.length ? column[y + minY - FLOOR - 1] : Blocks.AIR.defaultBlockState();
            }

            @Override
            public boolean isLoaded(int x, int z) {
                return true;
            }

            @Override
            public boolean worldContainsLoadedChunk(int blockX, int blockZ) {
                return true;
            }
        };
        return MovementPillar.cost(new CalculationContext(null, true, null, null, bsi, null, true, false, true, 0, 0) {
            @Override
            public double costOfPlacingAt(int x, int y, int z, BlockState current) { // as while taking down what he climbed on, see BuilderProcess
                return current.is(Blocks.COBBLESTONE) ? ActionCosts.COST_INF : super.costOfPlacingAt(x, y, z, current);
            }
        }, 0, FLOOR + 1, 0, isUp);
    }

    private static BlockState water(int level) {
        return Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, level);
    }

    @Test
    public void onDryGround() {
        assertTrue(pillar(Blocks.AIR.defaultBlockState()) < ActionCosts.COST_INF);
    }

    @Test
    public void inShallowWater() {
        for (int level = 5; level <= 7; level++) { // the higher the shallower
            assertTrue("level " + level, pillar(water(level)) < ActionCosts.COST_INF);
        }
    }

    @Test
    public void notWhereWeWouldSwim() {
        for (int level = 0; level <= 4; level++) {
            assertEquals("level " + level, ActionCosts.COST_INF, pillar(water(level)), 0);
        }
    }

    @Test
    public void swimsUpUnderWhatWeCanPassThrough() {
        for (Block above : new Block[]{Blocks.WATER, Blocks.AIR, Blocks.LADDER, Blocks.VINE, Blocks.TORCH}) {
            assertEquals(above.toString(), ActionCosts.LADDER_UP_ONE_COST, pillar(water(0), water(0), above.defaultBlockState()), 0);
        }
        assertEquals("our head doesn't fit", ActionCosts.COST_INF, pillar(water(0), water(0), Blocks.STONE.defaultBlockState()), 0);
    }

    /**
     * He stopped after each block and looked for a way again, all the way up a tower
     */
    @Test
    public void goesOnOnceTheBlockIsThere() {
        assertTrue(pillar(true, Blocks.COBBLESTONE.defaultBlockState()) < ActionCosts.COST_INF);
    }
}
