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
import baritone.utils.pathing.MutableMoveResult;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.material.Fluids;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * A fall that a water bucket has to break can only end on a block that the water goes on top of.
 */
public class BucketFallTest {

    private static final int GROUND = 60;

    @BeforeClass
    public static void setUp() {
        TestSettings.get();
    }

    private static CalculationContext context(BlockState ground) {
        return context(ground, new HashMap<>());
    }

    // the player comes down at 1, 0
    private static CalculationContext context(BlockState ground, Map<BlockPos, BlockState> more) {
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockStateInterface bsi = new BlockStateInterface(new BetterWorldBorder(new WorldBorder()), -64, 384) {
            @Override
            protected BlockState getUncached(int x, int y, int z) {
                return more.getOrDefault(new BlockPos(x, y + minY, z), y + minY == GROUND ? ground : air);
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
        return new CalculationContext(null, true, null, null, bsi, null, false, true, true, 0, 0) {};
    }

    /**
     * Whether it would jump down this far onto a block of this, with a water bucket
     */
    private static boolean fallsOnto(BlockState ground, int height) {
        return falls(context(ground), height);
    }

    private static boolean falls(CalculationContext context, int height) {
        BlockState air = Blocks.AIR.defaultBlockState();
        MutableMoveResult result = new MutableMoveResult();
        result.reset();
        boolean bucket = MovementDescend.dynamicFallCost(context, 0, GROUND + 1 + height, 0, 1, 0, 0, air, result);
        if (bucket) {
            assertEquals(GROUND + 1, result.y);
        }
        return bucket;
    }

    private static boolean fallsOnto(Block ground) {
        return fallsOnto(ground.defaultBlockState(), 15);
    }

    @Test
    public void shortFallsNeedNoBucket() {
        BlockState air = Blocks.AIR.defaultBlockState();
        // three blocks down onto leaves is a fall without a bucket, as ever
        MutableMoveResult result = new MutableMoveResult();
        result.reset();
        assertFalse(MovementDescend.dynamicFallCost(context(Blocks.OAK_LEAVES.defaultBlockState()), 0, GROUND + 4, 0, 1, 0, 0, air, result));
        assertEquals(GROUND + 1, result.y);
        assertTrue(result.cost < ActionCosts.COST_INF);
    }

    @Test
    public void theWaterHasToGoOnTop() {
        assertTrue(fallsOnto(Blocks.STONE));
        assertTrue(fallsOnto(Blocks.GRASS_BLOCK));
        assertTrue(fallsOnto(Blocks.OAK_LOG));
        // into the block
        assertFalse(fallsOnto(Blocks.OAK_LEAVES));
        assertFalse(fallsOnto(Blocks.MANGROVE_ROOTS));
        assertFalse(fallsOnto(Blocks.CHEST));
        // the block gets used, not the bucket
        assertFalse(fallsOnto(Blocks.CRAFTING_TABLE));
        assertFalse(fallsOnto(Blocks.FURNACE));
        assertFalse(fallsOnto(Blocks.BARREL));
        assertFalse(fallsOnto(Blocks.REDSTONE_ORE));
        assertFalse(fallsOnto(Blocks.DEEPSLATE_REDSTONE_ORE));
        // a slab too, also when it is full of water already
        BlockState slab = Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP);
        assertFalse(fallsOnto(slab, 15));
        assertFalse(fallsOnto(slab.setValue(BlockStateProperties.WATERLOGGED, true), 15));
    }

    // with these blocks above the stone that it lands on, from the bottom up
    private static boolean fallsThrough(int height, Block... column) {
        Map<BlockPos, BlockState> more = new HashMap<>();
        for (int i = 0; i < column.length; i++) {
            more.put(new BlockPos(1, GROUND + 1 + i, 0), column[i].defaultBlockState());
        }
        return falls(context(Blocks.STONE.defaultBlockState(), more), height);
    }

    // with a dry sponge there, counted from where the player lands
    private static boolean fallsNextToASponge(int x, int y, int z) {
        Map<BlockPos, BlockState> more = new HashMap<>();
        more.put(new BlockPos(1 + x, GROUND + 1 + y, z), Blocks.SPONGE.defaultBlockState());
        return falls(context(Blocks.STONE.defaultBlockState(), more), 15);
    }

    @Test
    public void aDrySpongeSoaksUpTheWater() {
        assertFalse(fallsOnto(Blocks.SPONGE));
        assertFalse(fallsNextToASponge(1, 0, 0));
        assertFalse(fallsNextToASponge(-1, 0, 0));
        assertFalse(fallsNextToASponge(0, 0, 1));
        assertFalse(fallsNextToASponge(0, 0, -1));
        // not if it doesn't touch the water, or can't take any more
        assertTrue(fallsNextToASponge(1, 0, 1));
        assertTrue(fallsNextToASponge(1, -1, 0));
        assertTrue(fallsOnto(Blocks.WET_SPONGE));
    }

    @Test
    public void aDoubleSlabIsAsGoodAsStone() {
        BlockState slab = Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.DOUBLE);
        assertFalse("no water goes into that", ((LiquidBlockContainer) slab.getBlock()).canPlaceLiquid(null, EmptyBlockGetter.INSTANCE, BlockPos.ZERO, slab, Fluids.WATER));
        assertTrue(fallsOnto(slab, 15));
    }

    @Test
    public void theBucketHasToGetTheClick() {
        for (Block block : new Block[]{Blocks.STONE_BUTTON, Blocks.LEVER, Blocks.REPEATER, Blocks.REDSTONE_WIRE, Blocks.OAK_SIGN, Blocks.OAK_FENCE_GATE}) {
            assertFalse(block.toString(), fallsThrough(15, block));
        }
        // the water goes on top of these, or into them
        for (Block block : new Block[]{Blocks.SHORT_GRASS, Blocks.DANDELION, Blocks.TORCH, Blocks.SUGAR_CANE, Blocks.RAIL}) {
            assertTrue(block.toString(), fallsThrough(15, block));
        }
    }

    @Test
    public void nothingMayHideTheGroundUntilItIsTooLate() {
        assertFalse(fallsThrough(15, Blocks.SUGAR_CANE, Blocks.SUGAR_CANE));
        assertFalse(fallsThrough(15, Blocks.SUGAR_CANE, Blocks.SUGAR_CANE, Blocks.SUGAR_CANE));
        assertFalse(fallsThrough(15, Blocks.TALL_GRASS, Blocks.TALL_GRASS));
        assertTrue("a ladder is as good as water", fallsThrough(15, Blocks.AIR, Blocks.LADDER));
        // four blocks down, and the lowest of the blocks we have to dig through first is the third above the ground
        assertTrue(fallsThrough(4, Blocks.AIR, Blocks.AIR, Blocks.AIR, Blocks.STONE));
    }

    // from the edge of a quay into still water, with the surface this far below our feet
    private static MutableMoveResult intoWater(int below, int depth) {
        Map<BlockPos, BlockState> more = new HashMap<>();
        for (int i = 1; i <= depth; i++) {
            more.put(new BlockPos(1, GROUND + i, 0), Blocks.WATER.defaultBlockState());
        }
        MutableMoveResult result = new MutableMoveResult();
        result.reset();
        MovementDescend.cost(context(Blocks.STONE.defaultBlockState(), more), 0, GROUND + depth + below, 0, 1, 0, result);
        return result;
    }

    @Test
    public void deepWaterCanBeEnteredFromAnyHeight() {
        for (int below = 1; below <= 6; below++) {
            for (int depth : new int[]{1, 2, 3, 8}) {
                MutableMoveResult result = intoWater(below, depth);
                String what = "surface " + below + " below, " + depth + " deep";
                assertTrue(what, result.cost < ActionCosts.COST_INF);
                assertEquals(what, GROUND + depth, result.y);
            }
        }
        assertTrue("it costs more from higher up", intoWater(1, 8).cost < intoWater(2, 8).cost && intoWater(2, 8).cost < intoWater(3, 8).cost);
    }

    @Test
    public void theLidOfAPoolIsNotDugOpenToGetIn() {
        for (int depth : new int[]{2, 3, 8}) {
            Map<BlockPos, BlockState> pool = new HashMap<>();
            for (int i = 1; i <= depth; i++) {
                pool.put(new BlockPos(1, GROUND + i, 0), Blocks.WATER.defaultBlockState());
            }
            int feet = GROUND + depth + 2;
            for (double frontBreak : new double[]{0, 20}) { // nothing over the water, or a block that we'd have to break
                MutableMoveResult result = new MutableMoveResult();
                result.reset();
                MovementDescend.dynamicFallCost(context(Blocks.STONE.defaultBlockState(), pool), 0, feet, 0, 1, 0, frontBreak, Blocks.WATER.defaultBlockState(), result);
                assertEquals(depth + " deep, " + frontBreak, frontBreak == 0, result.cost < ActionCosts.COST_INF);
            }
        }
    }
}
