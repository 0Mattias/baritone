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

package baritone.api.utils;

import baritone.TestWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Random looking turns us up to a degree to either side. A block that we break has to be hit on all of those ticks, one
 * that we only look for on any of them. No offset is in effect in here.
 */
public class RotationUtilsTest {

    private TestWorld world;

    @Before
    public void setUp() {
        world = new TestWorld();
        world.standAt(1.5, 61, 5.5);
        world.joinGame();
    }

    @After
    public void leaveGame() {
        TestWorld.leaveGame();
    }

    @Test
    public void whatRandomLookingCanMissIsOutOfReach() {
        // 2/16 wide
        BlockPos far = new BlockPos(5, 61, 5);
        world.set(5, 61, 5, Blocks.CANDLE.defaultBlockState());
        assertFalse(RotationUtils.reachable(world, far, 4.5).isPresent());
        BlockPos close = new BlockPos(3, 61, 5);
        world.set(3, 61, 5, Blocks.CANDLE.defaultBlockState());
        assertTrue(RotationUtils.reachable(world, close, 4.5).isPresent());
    }

    @Test
    public void oreFurtherAlongTheTunnelIsSeen() {
        for (int x = 0; x < 16; x++) {
            for (int y = 60; y <= 63; y++) {
                for (int z = 4; z <= 6; z++) {
                    if (z != 5 || y == 60 || y == 63) {
                        world.set(x, y, z, Blocks.STONE.defaultBlockState());
                    }
                }
            }
        }
        // in the wall. the next one is looked at so flat that a degree is enough to look at another block
        BlockPos ore = new BlockPos(7, 62, 4);
        world.set(7, 62, 4, Blocks.DIAMOND_ORE.defaultBlockState());
        assertTrue(RotationUtils.reachable(world, ore, 20).isPresent());
        // but nothing that is behind something
        assertFalse(RotationUtils.reachable(world, new BlockPos(7, 62, 3), 20).isPresent());
    }
}
