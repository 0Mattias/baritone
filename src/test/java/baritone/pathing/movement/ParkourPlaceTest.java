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

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.TestWorld;
import baritone.api.pathing.movement.MovementStatus;
import baritone.api.utils.RayTraceUtils;
import baritone.api.utils.Rotation;
import baritone.behavior.Behavior;
import baritone.utils.BlockStateInterface;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * A block that is placed in the middle of a jump. We turn in one tick and click in the next one, and have moved on by then.
 */
public class ParkourPlaceTest {

    private static final BlockPos AGAINST = new BlockPos(8, 60, 5); // the far side of the gap

    private TestWorld world;

    @Before
    public void setUp() {
        world = new TestWorld();
        world.joinGame();
        world.player().getInventory().setItem(0, new ItemStack(Items.COBBLESTONE, 64));
        world.set(AGAINST.getX(), AGAINST.getY(), AGAINST.getZ(), Blocks.STONE.defaultBlockState());
    }

    @After
    public void leave() {
        TestWorld.leaveGame();
    }

    private void aim(double x, double y, double motionX, double motionY) {
        world.standAt(x, y, 5.5);
        TestBaritone.set(Entity.class, world.player(), "onGround", false);
        TestBaritone.set(Entity.class, world.player(), "deltaMovement", new Vec3(motionX, motionY, 0));
        Baritone baritone = TestBaritone.with(world);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", world);
        baritone.bsi = new BlockStateInterface(world);
        MovementState state = new MovementState().setStatus(MovementStatus.RUNNING);
        MovementHelper.attemptToPlaceABlock(state, baritone, AGAINST.west(), true, false);
        Rotation rotation = state.getTarget().getRotation().get();
        world.standAt(x + motionX, y + motionY, 5.5);
        BlockHitResult hit = (BlockHitResult) RayTraceUtils.rayTraceTowards(world.player(), rotation, 4.5, false);
        assertEquals(AGAINST, hit.getBlockPos());
        assertEquals(Direction.WEST, hit.getDirection());
    }

    @Test
    public void onTheWayUp() {
        aim(5.0, 61.42, 0.28, 0.33);
    }

    @Test
    public void onTheWayDown() {
        aim(6.27, 62.18, 0.28, -0.15);
    }
}
