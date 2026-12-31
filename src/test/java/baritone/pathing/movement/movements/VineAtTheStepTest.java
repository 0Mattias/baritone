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

import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.TestWorld;
import baritone.api.pathing.movement.MovementStatus;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.MovementState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * One step down to the east, out of a vine and in under a roof that is three above the lower floor.
 */
public class VineAtTheStepTest {

    static {
        TestSettings.get(); // before anything of the game is touched
    }

    private static boolean walks(Block at, double x, double y, boolean onGround) {
        TestWorld world = new TestWorld();
        world.set(5, 61, 5, Blocks.STONE.defaultBlockState());
        world.set(5, 62, 5, at.defaultBlockState());
        world.set(5, 63, 5, at.defaultBlockState());
        world.set(6, 60, 5, Blocks.STONE.defaultBlockState());
        world.set(6, 64, 5, Blocks.STONE.defaultBlockState());
        world.standAt(x, y, 5.5);
        TestBaritone.set(Entity.class, world.player(), "onGround", onGround);
        TestBaritone.set(Entity.class, world.player(), "blockPosition", BlockPos.containing(x, y, 5.5));
        world.player().setBoundingBox(new AABB(x - 0.3, y, 5.2, x + 0.3, y + 1.8, 5.8));
        MovementState state = new MovementDescend(TestBaritone.with(world), new BetterBlockPos(5, 62, 5), new BetterBlockPos(6, 61, 5))
                .updateState(new MovementState().setStatus(MovementStatus.WAITING));
        assertEquals(MovementStatus.RUNNING, state.getStatus());
        return state.getInputStates().getOrDefault(Input.MOVE_FORWARD, false);
    }

    @Test
    public void slidesDownTheVineBeforeItSetsOut() {
        assertFalse("head against the roof", walks(Blocks.VINE, 5.7, 62.3, false));
        assertTrue("down again", walks(Blocks.VINE, 5.7, 62, true));
        assertTrue("over the step", walks(Blocks.VINE, 6.1, 62.3, false));
        assertTrue("no vine", walks(Blocks.AIR, 5.7, 62.3, false));
    }
}
