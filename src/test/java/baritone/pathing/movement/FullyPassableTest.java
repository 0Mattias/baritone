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

package baritone.pathing.movement;

import baritone.TestSettings;
import baritone.pathing.precompute.Ternary;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * A parkour jump asks for nothing but fully passable blocks on the way, so what we can't even walk through can't be one.
 */
public class FullyPassableTest {

    @BeforeClass
    public static void setUp() {
        TestSettings.get();
    }

    @Test
    public void noJumpThroughWhatWeCannotWalkThrough() {
        for (Block block : new Block[]{Blocks.HONEY_BLOCK, Blocks.SWEET_BERRY_BUSH, Blocks.BIG_DRIPLEAF, Blocks.AMETHYST_CLUSTER, Blocks.POWDER_SNOW}) {
            assertEquals(block.toString(), Ternary.NO, MovementHelper.canWalkThroughBlockState(block.defaultBlockState()));
            assertEquals(block.toString(), Ternary.NO, MovementHelper.fullyPassableBlockState(block.defaultBlockState()));
        }
    }

    @Test
    public void grassIsNotInTheWay() {
        assertEquals(Ternary.YES, MovementHelper.fullyPassableBlockState(Blocks.SHORT_GRASS.defaultBlockState()));
    }
}
