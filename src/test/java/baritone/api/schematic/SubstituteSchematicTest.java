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

package baritone.api.schematic;

import net.minecraft.SharedConstants;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;

/**
 * buildSubstitutes with blocks that have properties which the original doesn't have, or the other way round.
 */
public class SubstituteSchematicTest {

    @BeforeClass
    public static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    /**
     * What is wanted for a block with a substitute, where something stands already or we have something to place
     */
    private static BlockState wanted(BlockState original, Block substitute, BlockState current, BlockState... placeable) {
        Map<Block, List<Block>> substitutes = new HashMap<>();
        substitutes.put(original.getBlock(), Collections.singletonList(substitute));
        SubstituteSchematic schematic = new SubstituteSchematic(new AbstractSchematic(1, 1, 1) {
            @Override
            public BlockState desiredState(int x, int y, int z, BlockState current, List<BlockState> approxPlaceable) {
                return original;
            }
        }, substitutes);
        BlockState state = schematic.desiredState(0, 0, 0, current, Arrays.asList(placeable));
        assertEquals("the same the second time", state, schematic.desiredState(0, 0, 0, current, Arrays.asList(placeable)));
        return state;
    }

    /**
     * It gets placed against whatever is there. This wanted it upright, so it was torn down and placed again for ever
     */
    @Test
    public void whichWayItLiesDoesNotMatterWhenTheOriginalHasNoWay() {
        for (Direction.Axis axis : Direction.Axis.values()) {
            BlockState deepslate = Blocks.DEEPSLATE.defaultBlockState().setValue(RotatedPillarBlock.AXIS, axis);
            assertEquals(deepslate, wanted(Blocks.STONE.defaultBlockState(), Blocks.DEEPSLATE, deepslate));
            assertEquals(deepslate, wanted(Blocks.STONE.defaultBlockState(), Blocks.DEEPSLATE, Blocks.AIR.defaultBlockState(), deepslate));
        }
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            BlockState pumpkin = Blocks.CARVED_PUMPKIN.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, direction);
            assertEquals(pumpkin, wanted(Blocks.PUMPKIN.defaultBlockState(), Blocks.CARVED_PUMPKIN, pumpkin));
        }
    }

    @Test
    public void whichWayTheOriginalLiesStillCounts() {
        BlockState lying = Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);
        BlockState upright = Blocks.BIRCH_LOG.defaultBlockState();
        BlockState right = upright.setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);
        assertEquals(right, wanted(lying, Blocks.BIRCH_LOG, upright));
        assertEquals(right, wanted(lying, Blocks.BIRCH_LOG, Blocks.AIR.defaultBlockState(), upright));
        assertEquals(Blocks.COBBLESTONE.defaultBlockState(), wanted(lying, Blocks.COBBLESTONE, Blocks.COBBLESTONE.defaultBlockState()));
    }
}
