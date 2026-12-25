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
import baritone.api.Settings;
import baritone.api.pathing.movement.ActionCosts;
import baritone.pathing.movement.MadeUpWorld;
import baritone.utils.pathing.MutableMoveResult;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;

import static baritone.pathing.movement.MadeUpWorld.FLOOR;
import static org.junit.Assert.assertEquals;

/**
 * What we don't walk through, we don't jump through either.
 */
public class ParkourObstacleTest {

    private Settings settings;

    @Before
    public void setUp() {
        settings = TestSettings.get();
        settings.allowParkour.value = true;
        settings.blocksToAvoid.value = Arrays.asList(Blocks.TRIPWIRE, Blocks.STONE_PRESSURE_PLATE);
    }

    @After
    public void tearDown() {
        settings.allowParkour.reset();
        settings.blocksToAvoid.reset();
    }

    /**
     * Whether we jump over a gap of one to where this is
     */
    private static boolean jumpsOnto(Block block) {
        MadeUpWorld world = new MadeUpWorld().with(1, FLOOR, 0, Blocks.AIR).with(2, FLOOR + 1, 0, block);
        MutableMoveResult result = new MutableMoveResult();
        MovementParkour.cost(world.context(), 0, FLOOR + 1, 0, Direction.EAST, result);
        return result.cost < ActionCosts.COST_INF;
    }

    @Test
    public void nothingToAvoidWhereWeLand() {
        for (Block block : new Block[]{Blocks.AIR, Blocks.SHORT_GRASS, Blocks.CARPET.white(), Blocks.OAK_PRESSURE_PLATE}) {
            assertEquals(block.toString(), true, jumpsOnto(block));
        }
        for (Block block : new Block[]{Blocks.STONE_PRESSURE_PLATE, Blocks.POWDER_SNOW, Blocks.CANDLE, Blocks.TRIPWIRE}) {
            assertEquals(block.toString(), false, jumpsOnto(block));
        }
    }
}
