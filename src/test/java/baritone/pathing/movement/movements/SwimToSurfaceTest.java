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
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Swimming straight up ends at the surface, not a block below it. In a water column one wide there's no other way out.
 */
public class SwimToSurfaceTest {

    private static final int SURFACE = 60;

    @After
    public void putBack() {
        TestSettings.get().assumeWalkOnWater.value = false;
    }

    /**
     * What it costs to swim up a block from here, in deep water with this on top of it
     */
    private static double swimUp(int fromY, BlockState above) {
        TestSettings.get(); // before anything of the game is touched
        BlockStateInterface bsi = new BlockStateInterface(new BetterWorldBorder(new WorldBorder()), -64, 384) {
            @Override
            protected BlockState getUncached(int x, int y, int z) {
                return (y + minY <= SURFACE ? Blocks.WATER : y + minY == SURFACE + 1 ? above.getBlock() : Blocks.AIR).defaultBlockState();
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
        return MovementPillar.cost(new CalculationContext(null, true, null, null, bsi, null, false, false, true, 0, 0) {}, 0, fromY, 0);
    }

    @Test
    public void upToTheSurface() {
        BlockState air = Blocks.AIR.defaultBlockState();
        assertTrue("in the deep", swimUp(SURFACE - 2, air) < ActionCosts.COST_INF);
        assertTrue("the last block", swimUp(SURFACE - 1, air) < ActionCosts.COST_INF);
        assertEquals("out of it", ActionCosts.COST_INF, swimUp(SURFACE, air), 0);
    }

    @Test
    public void notWhereSomethingIsOnTheWater() {
        assertEquals(ActionCosts.COST_INF, swimUp(SURFACE - 1, Blocks.LILY_PAD.defaultBlockState()), 0);
        assertEquals(ActionCosts.COST_INF, swimUp(SURFACE - 1, Blocks.LAVA.defaultBlockState()), 0);
    }

    @Test
    public void notWhenWeWouldStandOnIt() {
        TestSettings.get().assumeWalkOnWater.value = true;
        assertEquals(ActionCosts.COST_INF, swimUp(SURFACE - 1, Blocks.AIR.defaultBlockState()), 0);
    }
}
