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

import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.TestWorld;
import baritone.api.pathing.movement.ActionCosts;
import baritone.api.pathing.movement.MovementStatus;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.CalculationContext;
import baritone.pathing.movement.MovementHelper;
import baritone.pathing.movement.MovementState;
import baritone.utils.BlockStateInterface;
import baritone.utils.pathing.BetterWorldBorder;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Farmland and dirt paths are a pixel lower than a full block. So a player at the edge of one is in the way of the block
 * that would go next to it, as on soul sand.
 */
public class FarmlandEdgeTest {

    private static final int FLOOR = 60;
    private static final Block[] LOW = {Blocks.FARMLAND, Blocks.DIRT_PATH};

    @BeforeClass
    public static void setUp() {
        TestSettings.get();
    }

    /**
     * A floor of this up to x = 0, and nothing after that but a wall along z = 1
     */
    private static CalculationContext context(Block floor, Block wall) {
        BlockStateInterface bsi = new BlockStateInterface(new BetterWorldBorder(new WorldBorder()), -64, 384) {
            @Override
            protected BlockState getUncached(int x, int y, int z) {
                Block block = y + minY != FLOOR ? Blocks.AIR : x <= 0 ? floor : z == 1 ? wall : Blocks.AIR;
                return block.defaultBlockState();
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
        return new CalculationContext(null, true, null, null, bsi, null, true, false, true, 0, 0) {};
    }

    private static double bridgeCost(Block floor, Block wall) {
        return MovementTraverse.cost(context(floor, wall), 0, FLOOR + 1, 0, 1, 0);
    }

    @Test
    public void aBridgeDoesNotStartAgainstIt() {
        assertTrue(bridgeCost(Blocks.STONE, Blocks.AIR) < ActionCosts.COST_INF);
        for (Block low : LOW) {
            assertEquals(low.toString(), ActionCosts.COST_INF, bridgeCost(low, Blocks.AIR), 0);
            // against something else it can
            assertTrue(low.toString(), bridgeCost(low, Blocks.STONE) < ActionCosts.COST_INF);
        }
    }

    private static MovementState bridge(Block floor, double x, double height) {
        TestWorld world = new TestWorld();
        world.set(5, FLOOR, 5, floor.defaultBlockState());
        world.set(6, FLOOR, 6, Blocks.STONE.defaultBlockState());
        world.standAt(x, FLOOR + height, 5.5);
        MovementTraverse bridge = new MovementTraverse(TestBaritone.with(world), new BetterBlockPos(5, FLOOR + 1, 5), new BetterBlockPos(6, FLOOR + 1, 5));
        return bridge.updateState(new MovementState().setStatus(MovementStatus.WAITING));
    }

    @Test
    public void itStepsBackToMakeRoomForTheBlock() {
        for (Block low : LOW) {
            // near the edge, and leaning over it
            for (double x : new double[]{5.9, 6.2}) {
                MovementState state = bridge(low, x, 0.9375);
                assertEquals(MovementStatus.RUNNING, state.getStatus());
                assertEquals(low + " at " + x, true, state.getInputStates().get(Input.MOVE_BACK));
            }
        }
    }
}
