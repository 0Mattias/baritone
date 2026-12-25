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
 * We turn in one tick and click in the next one. Just over the edge, or in the middle of a jump, what we aimed at from where
 * we were then isn't there any more.
 */
public class BridgeAimTest {

    private static final int FLOOR = 60;

    private TestWorld world;

    @Before
    public void setUp() {
        world = new TestWorld();
        world.joinGame();
        world.player().getInventory().setItem(0, new ItemStack(Items.COBBLESTONE, 64));
    }

    @After
    public void leave() {
        TestWorld.leaveGame();
    }

    private void aim(BlockPos against, Direction side, double x, double y, Vec3 motion, boolean sneak) {
        world.set(against.getX(), against.getY(), against.getZ(), Blocks.STONE.defaultBlockState());
        world.standAt(x, y, 5.5);
        TestBaritone.set(Entity.class, world.player(), "onGround", sneak);
        TestBaritone.set(Entity.class, world.player(), "deltaMovement", motion);
        Baritone baritone = TestBaritone.with(world);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", world);
        baritone.bsi = new BlockStateInterface(world);
        MovementState state = new MovementState().setStatus(MovementStatus.RUNNING);
        MovementHelper.attemptToPlaceABlock(state, baritone, against.relative(side), !sneak, sneak);
        Rotation rotation = state.getTarget().getRotation().get();
        world.standAt(x + motion.x, y + (sneak ? 0 : motion.y), 5.5);
        BlockHitResult hit = (BlockHitResult) RayTraceUtils.rayTraceTowards(world.player(), rotation, 4.5, sneak);
        assertEquals(against, hit.getBlockPos());
        assertEquals(side, hit.getDirection());
    }

    @Test
    public void slidingOutOverTheEdge() {
        aim(new BlockPos(5, FLOOR, 5), Direction.EAST, 6.16, FLOOR + 1, new Vec3(0.115, -0.0784, 0), true);
    }

    @Test
    public void inTheMiddleOfAJump() {
        aim(new BlockPos(8, FLOOR, 5), Direction.WEST, 6.27, FLOOR + 2.18, new Vec3(0.28, -0.15, 0), false);
    }
}
