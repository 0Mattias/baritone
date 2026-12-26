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
import baritone.api.pathing.movement.ActionCosts;
import baritone.api.utils.BetterBlockPos;
import baritone.pathing.movement.movements.MovementAscend;
import baritone.pathing.movement.movements.MovementPillar;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.After;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.Collections;

import static baritone.pathing.movement.MadeUpWorld.FLOOR;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Two blocks of water with a carpet or a lily pad on them. We walk over that, but from below our head is up against it.
 */
public class LidOnWaterTest {

    @BeforeClass
    public static void setUp() {
        TestSettings.get(); // before anything of the game is touched
    }

    private static final BetterBlockPos FEET = new BetterBlockPos(0, FLOOR + 1, 0);

    @After
    public void putBack() {
        TestSettings.get().allowBreak.value = true;
    }

    private static MadeUpWorld pool(Block lid) {
        return new MadeUpWorld().with(0, FLOOR + 1, 0, Blocks.WATER).with(0, FLOOR + 2, 0, Blocks.WATER).with(0, FLOOR + 3, 0, lid)
                .with(1, FLOOR + 1, 0, Blocks.STONE);
    }

    private static double up(Block lid) {
        return MovementPillar.cost(pool(lid).context(), 0, FLOOR + 1, 0);
    }

    private static double ashore(Block lid) {
        return MovementAscend.cost(pool(lid).context(), 0, FLOOR + 1, 0, 1, 0);
    }

    @Test
    public void goesOffFirst() {
        for (Block lid : new Block[]{Blocks.LILY_PAD, Blocks.CARPET.red()}) {
            for (BetterBlockPos dest : new BetterBlockPos[]{FEET.above(), FEET.east().above()}) {
                assertEquals(lid + " " + dest, Collections.singletonList(FEET.above(2)), MovementHelper.lidAbove(pool(lid), FEET, dest));
            }
            assertTrue(lid.toString(), up(lid) > up(Blocks.AIR) + 1 && up(lid) < ActionCosts.COST_INF);
            assertTrue(lid.toString(), ashore(lid) > ashore(Blocks.AIR) + 1 && ashore(lid) < ActionCosts.COST_INF);
        }
    }

    @Test
    public void noWayUpWhereItHasToStay() {
        TestSettings.get().allowBreak.value = false;
        for (Block lid : new Block[]{Blocks.LILY_PAD, Blocks.CARPET.red()}) {
            assertTrue(lid.toString(), up(lid) >= ActionCosts.COST_INF);
            assertTrue(lid.toString(), ashore(lid) >= ActionCosts.COST_INF);
        }
        assertEquals(ActionCosts.LADDER_UP_ONE_COST, up(Blocks.AIR), 0);
    }

    @Test
    public void isInNobodysWayOtherwise() {
        MadeUpWorld pool = pool(Blocks.CARPET.red());
        assertEquals("on the level", Collections.emptyList(), MovementHelper.lidAbove(pool, FEET, FEET.west()));
        assertEquals("nothing on the water", Collections.emptyList(), MovementHelper.lidAbove(pool(Blocks.AIR), FEET, FEET.above()));
        MadeUpWorld room = new MadeUpWorld().with(0, FLOOR + 3, 0, Blocks.CARPET.red());
        assertEquals("in the dry", Collections.emptyList(), MovementHelper.lidAbove(room, FEET, FEET.above()));
    }
}
