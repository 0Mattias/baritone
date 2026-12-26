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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.PotentSulfurState;
import org.junit.BeforeClass;
import org.junit.Test;

import static baritone.pathing.movement.MadeUpWorld.FLOOR;
import static org.junit.Assert.assertEquals;

/**
 * Potent sulfur with magma below it and water on top throws out whoever swims there. The state of the sulfur says so
 */
public class GeyserTest {

    @BeforeClass
    public static void setUp() {
        TestSettings.get();
    }

    // a pool as deep as that, with this below it
    private static boolean swimsAcross(int depth, Block below, PotentSulfurState state) {
        MadeUpWorld world = new MadeUpWorld();
        for (int x = -2; x <= 2; x++) {
            for (int z = -2; z <= 2; z++) {
                for (int y = 0; y < depth; y++) {
                    world.with(x, FLOOR - y, z, Blocks.WATER);
                }
            }
        }
        world.with(0, FLOOR - depth, 0, state == null ? below.defaultBlockState() : below.defaultBlockState().setValue(BlockStateProperties.POTENT_SULFUR_STATE, state));
        return MovementHelper.canWalkThrough(world.context(), 0, FLOOR, 0);
    }

    @Test
    public void aGeyserIsNoPlaceToSwim() {
        for (int depth = 1; depth <= 4; depth++) {
            assertEquals(true, swimsAcross(depth, Blocks.STONE, null));
            for (PotentSulfurState state : PotentSulfurState.values()) {
                assertEquals(state + " below " + depth, state == PotentSulfurState.DRY || state == PotentSulfurState.WET, swimsAcross(depth, Blocks.POTENT_SULFUR, state));
            }
        }
        assertEquals("too deep for that", true, swimsAcross(5, Blocks.POTENT_SULFUR, PotentSulfurState.ERUPTING));
    }
}
