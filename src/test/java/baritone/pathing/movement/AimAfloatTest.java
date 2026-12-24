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
import baritone.api.utils.RayTraceUtils;
import baritone.api.utils.Rotation;
import baritone.api.utils.RotationUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Digging into a wall while bobbing at the surface of deep water. One tick on another block and all of it starts over
 */
public class AimAfloatTest {

    // the feet, tick by tick, as the game has them with jump held in the water
    private static final double[] BOB = {64.170, 64.173, 64.213, 64.280, 64.369, 64.474, 64.594, 64.725, 64.864, 65.011, 65.124, 65.155, 65.108, 64.983, 64.782, 64.547, 64.394, 64.307};

    private final BlockPos target = new BlockPos(6, 65, 5);
    private TestWorld world;

    @Before
    public void setUp() {
        world = new TestWorld();
        for (int y = 61; y <= 67; y++) {
            world.set(6, y, 5, Blocks.STONE.defaultBlockState());
            if (y <= 64) {
                world.set(5, y, 5, Blocks.WATER.defaultBlockState());
            }
        }
        world.standAt(5.462, BOB[0], 5.5);
        world.joinGame();
    }

    @After
    public void leaveGame() {
        TestWorld.leaveGame();
    }

    private void bob(int tick) {
        world.standAt(5.462, BOB[tick], 5.5);
        TestBaritone.set(Entity.class, world.player(), "deltaMovement", new Vec3(0, tick + 1 < BOB.length ? BOB[tick + 1] - BOB[tick] : 0, 0));
    }

    private BlockPos hit(Rotation rotation) {
        return ((BlockHitResult) RayTraceUtils.rayTraceTowards(world.player(), rotation, 4.5)).getBlockPos();
    }

    @Test
    public void staysOnTheBlock() {
        int missed = 0;
        for (int i = 0; i < BOB.length - 1; i++) {
            bob(i);
            Rotation aim = MovementHelper.aimAfloat(world, target).get();
            Rotation before = RotationUtils.reachable(world, target, 4.5).get();
            assertEquals("at once, tick " + i, target, hit(aim));
            bob(i + 1);
            assertEquals("a tick later, tick " + i, target, hit(aim));
            if (!target.equals(hit(before))) {
                missed++;
            }
        }
        assertTrue("that is what this is about", missed > 0);
    }

    /**
     * The height of the middle of the block is the very edge of a slab
     */
    @Test
    public void aSlabIsLookedAtInItsOwnMiddle() {
        world.set(6, 65, 5, Blocks.STONE_SLAB.defaultBlockState());
        for (int i = 0; i < BOB.length - 1; i++) {
            bob(i);
            Rotation aim = MovementHelper.aimAfloat(world, target).get();
            // a bit off, from the jump that we don't know of
            world.standAt(5.462, BOB[i + 1] + 0.1, 5.5);
            assertEquals("tick " + i, target, hit(aim));
        }
    }

    @Test
    public void whatIsAboveIsLookedAtAsBefore() {
        world.set(5, 67, 5, Blocks.STONE.defaultBlockState());
        assertFalse(MovementHelper.aimAfloat(world, new BlockPos(5, 67, 5)).isPresent());
    }

    @Test
    public void onlyAfloat() {
        assertTrue(MovementHelper.aimAfloat(world, target).isPresent());
        TestBaritone.set(Entity.class, world.player(), "onGround", true);
        assertFalse("nothing moves there", MovementHelper.aimAfloat(world, target).isPresent());
        TestBaritone.set(Entity.class, world.player(), "onGround", false);
        world.standAt(5.5, 66.5, 5.5);
        assertFalse("nor falling", MovementHelper.aimAfloat(world, target).isPresent());
    }
}
