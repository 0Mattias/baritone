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

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.TestWorld;
import baritone.api.utils.RayTraceUtils;
import baritone.api.utils.Rotation;
import baritone.behavior.Behavior;
import baritone.pathing.movement.MovementHelper;
import baritone.pathing.movement.MovementState;
import baritone.utils.BlockStateInterface;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * A jump that ends on a block that it places on the way. We fly towards what that goes against, and turn in one tick and
 * click in the next one
 */
public class ParkourPlaceTest {

    private static final int FLOOR = 60;
    private static final BlockPos FAR = new BlockPos(5, FLOOR, 10);
    private static final double SPEED = 0.257;

    private TestWorld world;

    @Before
    public void setUp() {
        world = new TestWorld();
        world.joinGame();
        world.player().getInventory().setItem(0, new ItemStack(Items.COBBLESTONE, 64));
        world.set(FAR.getX(), FAR.getY(), FAR.getZ(), Blocks.STONE.defaultBlockState());
    }

    @After
    public void leave() {
        TestWorld.leaveGame();
    }

    @Test
    public void stillLooksAtTheSideOfItInTheNextTick() {
        Baritone baritone = TestBaritone.with(world);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", world);
        baritone.bsi = new BlockStateInterface(world);
        for (double z = 7.5; z < 8.3; z += 0.1) {
            world.standAt(5.5, FLOOR + 2.25, z); // the top of the jump
            world.player().setDeltaMovement(0, 0, SPEED);
            MovementState state = new MovementState();
            MovementHelper.attemptToPlaceABlock(state, baritone, FAR.north(), true, false);
            Rotation look = state.getTarget().getRotation().get();
            world.standAt(5.5, FLOOR + 2.25, z + SPEED);
            BlockHitResult hit = (BlockHitResult) RayTraceUtils.rayTraceTowards(world.player(), look, 4.5);
            assertEquals("from " + z, FAR, hit.getBlockPos());
            assertEquals("from " + z, Direction.NORTH, hit.getDirection());
        }
    }
}
