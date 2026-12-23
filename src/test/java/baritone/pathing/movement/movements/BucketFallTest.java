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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.border.WorldBorder;
import org.junit.BeforeClass;
import org.junit.Test;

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
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockStateInterface bsi = new BlockStateInterface(new BetterWorldBorder(new WorldBorder()), -64, 384) {
            @Override
            protected BlockState getUncached(int x, int y, int z) {
                return y + minY == GROUND ? ground : air;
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
        BlockState air = Blocks.AIR.defaultBlockState();
        MutableMoveResult result = new MutableMoveResult();
        result.reset();
        boolean bucket = MovementDescend.dynamicFallCost(context(ground), 0, GROUND + 1 + height, 0, 1, 0, 0, air, result);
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
}
