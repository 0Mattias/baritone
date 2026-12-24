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

import baritone.TestBaritone;
import baritone.TestWorld;
import baritone.api.pathing.movement.MovementStatus;
import baritone.api.utils.BetterBlockPos;
import baritone.pathing.movement.movements.MovementAscend;
import net.minecraft.world.level.block.Blocks;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Mining is 5 times slower off the ground. So in water one deep we stand still to dig, and hop when it's time to go.
 */
public class MiningInWaterTest {

    private static final BetterBlockPos SRC = new BetterBlockPos(5, 61, 5);

    private TestWorld world;

    @Before
    public void setUp() {
        world = new TestWorld();
        world.set(5, 60, 5, Blocks.STONE.defaultBlockState());
        world.set(5, 61, 5, Blocks.WATER.defaultBlockState());
        world.standAt(5.5, 61, 5.5);
    }

    private boolean hops(MovementStatus status) {
        Movement climb = new MovementAscend(TestBaritone.with(world), SRC, SRC.east().above());
        return climb.shouldHopInWater(status);
    }

    @Test
    public void standsStillToMine() {
        assertFalse("on the bottom", hops(MovementStatus.PREPPING));
        world.standAt(5.5, 61.4, 5.5);
        assertFalse("still up from a hop", hops(MovementStatus.PREPPING));
    }

    @Test
    public void hopsToGetOut() {
        assertTrue(hops(MovementStatus.RUNNING));
    }

    @Test
    public void staysUpInDeepWater() {
        world.set(5, 62, 5, Blocks.WATER.defaultBlockState());
        assertTrue("water over our head", hops(MovementStatus.PREPPING));
        world.set(5, 62, 5, Blocks.AIR.defaultBlockState());
        world.set(5, 60, 5, Blocks.WATER.defaultBlockState());
        assertTrue("nothing to stand on", hops(MovementStatus.PREPPING));
    }

    @Test
    public void hopsWhenNotThereYet() {
        world.set(5, 60, 5, Blocks.AIR.defaultBlockState());
        world.set(5, 60, 6, Blocks.WATER.defaultBlockState());
        world.standAt(5.5, 60, 6.5);
        assertTrue(hops(MovementStatus.PREPPING));
    }
}
