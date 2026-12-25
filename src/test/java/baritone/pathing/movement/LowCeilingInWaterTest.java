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
import baritone.pathing.movement.movements.MovementTraverse;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * From a flooded room that is 3 high into a passage that is 2 high. We're 1.8 tall, so we can't be bobbing at half a block
 * above its floor when we get there
 */
public class LowCeilingInWaterTest {

    private static final BetterBlockPos SRC = new BetterBlockPos(5, 61, 5);

    private TestWorld world;

    @Before
    public void setUp() {
        world = new TestWorld();
        for (int x = 4; x < 8; x++) {
            world.set(x, 60, 5, Blocks.STONE.defaultBlockState());
            world.set(x, 61, 5, Blocks.WATER.defaultBlockState());
        }
        world.set(6, 63, 5, Blocks.STONE.defaultBlockState());
        world.set(7, 63, 5, Blocks.STONE.defaultBlockState());
    }

    private Movement walk(BetterBlockPos src, double y) {
        world.standAt(src.x + 0.5, y, 5.5);
        return new MovementTraverse(TestBaritone.with(world), src, src.east());
    }

    private void bobs(BetterBlockPos src) {
        Movement movement = walk(src, 61.4);
        assertTrue(movement.shouldHopInWater(MovementStatus.RUNNING));
        assertFalse(movement.tooHighToGoIn(MovementStatus.RUNNING));
        assertFalse(walk(src, 61.7).shouldHopInWater(MovementStatus.RUNNING));
    }

    @Test
    public void sinksBeforeItGoesIn() {
        for (double y : new double[]{61.2, 61.4, 61.8, 62.2}) {
            Movement movement = walk(SRC, y);
            assertFalse("stays up at " + y, movement.shouldHopInWater(MovementStatus.RUNNING));
            assertTrue("pushes against the edge at " + y, movement.tooHighToGoIn(MovementStatus.RUNNING));
        }
        assertFalse(walk(SRC, 61.1).tooHighToGoIn(MovementStatus.RUNNING));
        assertTrue("the bottom can be further down", walk(SRC, 60.7).shouldHopInWater(MovementStatus.RUNNING));
    }

    @Test
    public void breathesWhileItDigs() {
        world.set(5, 62, 5, Blocks.WATER.defaultBlockState());
        Movement movement = walk(SRC, 61.4);
        assertTrue(movement.shouldHopInWater(MovementStatus.PREPPING));
        assertFalse(movement.tooHighToGoIn(MovementStatus.PREPPING));
    }

    @Test
    public void walksAlongTheBottom() {
        Movement movement = walk(SRC, 61);
        TestBaritone.set(Entity.class, world.player(), "onGround", true);
        assertFalse("jumps in shallow water", movement.shouldHopInWater(MovementStatus.RUNNING));
        assertFalse(movement.tooHighToGoIn(MovementStatus.RUNNING));
    }

    @Test
    public void bobsWhereThereIsRoom() {
        bobs(SRC.west());
        bobs(SRC.east()); // already in there, the ceiling keeps us down
    }
}
