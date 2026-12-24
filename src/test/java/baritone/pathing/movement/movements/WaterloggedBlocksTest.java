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
import baritone.pathing.movement.MovementHelper;
import baritone.pathing.precompute.Ternary;
import baritone.utils.BlockStateInterface;
import baritone.utils.pathing.BetterWorldBorder;
import baritone.utils.pathing.MutableMoveResult;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.border.WorldBorder;
import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * A waterlogged fence is still a fence. We can't swim through it, and there's no soft landing on it.
 */
public class WaterloggedBlocksTest {

    private static final int Y = 60;

    private static BlockState water;

    @BeforeClass
    public static void setUp() {
        TestSettings.get();
        water = Blocks.WATER.defaultBlockState();
    }

    /**
     * This block, with a lot of water below it, and as much of another block above it
     */
    private static CalculationContext context(BlockState state, BlockState above) {
        BlockStateInterface bsi = new BlockStateInterface(new BetterWorldBorder(new WorldBorder()), -64, 384) {
            @Override
            protected BlockState getUncached(int x, int y, int z) {
                return y + minY == Y ? state : y + minY > Y ? above : water;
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
        return new CalculationContext(null, true, null, null, bsi, null, false, false, true, 0, 0) {};
    }

    private static BlockState waterlogged(Block block) {
        return block.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true);
    }

    private static BlockState[] inTheWay() {
        return new BlockState[]{waterlogged(Blocks.OAK_FENCE), waterlogged(Blocks.COBBLESTONE_WALL), waterlogged(Blocks.IRON_BARS),
                waterlogged(Blocks.OAK_LEAVES), waterlogged(Blocks.OAK_STAIRS), waterlogged(Blocks.CHEST), waterlogged(Blocks.MANGROVE_ROOTS)};
    }

    private static BlockState[] notInTheWay() {
        return new BlockState[]{water, Blocks.KELP.defaultBlockState(), Blocks.SEAGRASS.defaultBlockState(),
                waterlogged(Blocks.RAIL), waterlogged(Blocks.OAK_SIGN), waterlogged(Blocks.LADDER),
                waterlogged(Blocks.SEA_PICKLE), waterlogged(Blocks.CAMPFIRE)};
    }

    /**
     * What it costs to jump down this far to the block, without a bucket
     */
    private static double fall(BlockState state, int height) {
        BlockState air = Blocks.AIR.defaultBlockState();
        MutableMoveResult result = new MutableMoveResult();
        result.reset();
        assertFalse(MovementDescend.dynamicFallCost(context(state, air), 0, Y + 1 + height, 0, 1, 0, 0, air, result));
        return result.cost;
    }

    @Test
    public void swimming() {
        BlockState air = Blocks.AIR.defaultBlockState();
        for (BlockState state : inTheWay()) {
            assertFalse(state.toString(), MovementHelper.canWalkThrough(context(state, air), 0, Y, 0));
        }
        for (BlockState state : notInTheWay()) {
            assertTrue(state.toString(), MovementHelper.canWalkThrough(context(state, air), 0, Y, 0));
        }
    }

    @Test
    public void falling() {
        for (BlockState state : inTheWay()) {
            assertEquals(state.toString(), ActionCosts.COST_INF, fall(state, 40), 0);
        }
        for (BlockState state : notInTheWay()) {
            assertTrue(state.toString(), fall(state, 40) < ActionCosts.COST_INF);
        }
        // a short way down it's a floor, as when it's dry
        assertTrue(fall(waterlogged(Blocks.OAK_LEAVES), 3) < ActionCosts.COST_INF);
        assertTrue(fall(waterlogged(Blocks.OAK_STAIRS), 3) < ActionCosts.COST_INF);
        assertEquals(ActionCosts.COST_INF, fall(waterlogged(Blocks.OAK_FENCE), 3), 0);
    }

    @Test
    public void swimmingUp() {
        for (BlockState state : inTheWay()) {
            assertEquals(state.toString(), ActionCosts.COST_INF, MovementPillar.cost(context(state, water), 0, Y - 2, 0), 0);
            assertEquals(state.toString(), ActionCosts.COST_INF, MovementPillar.cost(context(state, water), 0, Y - 1, 0), 0);
        }
        for (BlockState state : notInTheWay()) {
            assertTrue(state.toString(), MovementPillar.cost(context(state, water), 0, Y - 2, 0) < ActionCosts.COST_INF);
            assertTrue(state.toString(), MovementPillar.cost(context(state, water), 0, Y - 1, 0) < ActionCosts.COST_INF);
        }
    }

    @Test
    public void whatIsInTheWayDryIsInTheWayWaterlogged() {
        int count = 0;
        for (BlockState state : Block.BLOCK_STATE_REGISTRY) {
            if (state.hasProperty(BlockStateProperties.WATERLOGGED) && state.getValue(BlockStateProperties.WATERLOGGED)) {
                boolean dry = MovementHelper.canWalkThroughBlockState(state.setValue(BlockStateProperties.WATERLOGGED, false)) == Ternary.NO;
                boolean wet = MovementHelper.canWalkThroughBlockState(state) == Ternary.NO;
                // dry ones we could step over get mined, which doesn't work under water. there we do step over them
                boolean low = state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).max(Direction.Axis.Y) <= 0.6;
                assertTrue(state.toString(), wet == dry || low && !wet);
                count++;
            }
        }
        assertTrue(count > 0);
    }
}
