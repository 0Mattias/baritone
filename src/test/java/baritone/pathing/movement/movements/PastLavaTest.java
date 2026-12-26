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
import baritone.TestWorld;
import baritone.api.pathing.movement.MovementStatus;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.MovementState;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.TripWireBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * One step to the east, with something to the south of where it ends. We're wider than half a block, so from the southern
 * edge of our own block we'd touch that on the way in
 */
public class PastLavaTest {

    @BeforeClass
    public static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    // the way that he looks to walk, 0 is south, -90 east and 180 north
    private static float yaw(Block beside, int up, double x, double z) {
        return yaw(beside.defaultBlockState(), up, x, z);
    }

    private static float yaw(BlockState beside, int up, double x, double z) {
        TestWorld world = new TestWorld();
        world.set(5, 60, 5, Blocks.STONE.defaultBlockState());
        world.set(6, 60, 5, Blocks.STONE.defaultBlockState());
        world.set(6, 61 + up, 6, beside);
        world.standAt(x, 61, z);
        MovementState state = new MovementTraverse(TestBaritone.with(world), new BetterBlockPos(5, 61, 5), new BetterBlockPos(6, 61, 5))
                .updateState(new MovementState().setStatus(MovementStatus.WAITING));
        assertEquals(MovementStatus.RUNNING, state.getStatus());
        return state.getTarget().getRotation().get().getYaw();
    }

    @Test
    public void walksToTheMiddleFirst() {
        assertEquals("lava", 180, Math.abs(yaw(Blocks.LAVA, 0, 5.5, 5.94)), 1);
        assertEquals("lava at the head", 180, Math.abs(yaw(Blocks.LAVA, 1, 5.5, 5.94)), 1);
        assertEquals("a cactus", 180, Math.abs(yaw(Blocks.CACTUS, 0, 5.5, 5.94)), 1);
    }

    /**
     * The way round it that he digs goes right past it, and whoever touches the wire gets shot at
     */
    @Test
    public void walksToTheMiddleBeforeTheWireOfATrap() {
        BlockState wire = Blocks.TRIPWIRE.defaultBlockState();
        assertEquals(180, Math.abs(yaw(wire.setValue(TripWireBlock.ATTACHED, true), 0, 5.5, 5.94)), 1);
        assertEquals("string that belongs to no trap", -114, yaw(wire, 0, 5.5, 5.94), 1);
    }

    @Test
    public void walksStraightOnOtherwise() {
        assertEquals("nothing there", -114, yaw(Blocks.AIR, 0, 5.5, 5.94), 1);
        assertEquals("water", -114, yaw(Blocks.WATER, 0, 5.5, 5.94), 1);
        assertEquals("in the middle", -90, yaw(Blocks.LAVA, 0, 5.5, 5.5), 1);
        assertEquals("on the far side", -66, yaw(Blocks.LAVA, 0, 5.5, 5.06), 1);
    }

    /**
     * Up a step to the east with that much speed to the south, from around the corner
     *
     * @return whether he jumps, or null if he only waits until he stands
     */
    private static Boolean jumpsUp(Block beside, int up, double z, double speed) {
        TestWorld world = new TestWorld();
        world.set(5, 60, 5, Blocks.STONE.defaultBlockState());
        world.set(6, 61, 5, Blocks.STONE.defaultBlockState());
        world.set(6, 62 + up, 6, beside.defaultBlockState());
        world.standAt(5.5, 61, z);
        TestBaritone.set(Entity.class, world.player(), "onGround", true);
        world.player().setDeltaMovement(0, -0.0784, speed);
        MovementState state = new MovementAscend(TestBaritone.with(world), new BetterBlockPos(5, 61, 5), new BetterBlockPos(6, 62, 5))
                .updateState(new MovementState().setStatus(MovementStatus.WAITING));
        assertEquals(MovementStatus.RUNNING, state.getStatus());
        return state.getInputStates().isEmpty() ? null : state.getInputStates().getOrDefault(Input.JUMP, false);
    }

    @Test
    public void doesNotJumpWithTheSpeedFromAroundACorner() {
        assertEquals("comes to a stop first", null, jumpsUp(Blocks.LAVA, 0, 5.3, 0.09));
        assertEquals("lava at the head", null, jumpsUp(Blocks.LAVA, 1, 5.3, 0.09));
        assertEquals("walks back to the middle", false, jumpsUp(Blocks.LAVA, 0, 5.7, 0));
        assertEquals("stands in the middle", true, jumpsUp(Blocks.LAVA, 0, 5.5, 0));
        assertEquals("on the way to the other side", true, jumpsUp(Blocks.LAVA, 0, 5.5, -0.09));
        assertEquals("nothing there", true, jumpsUp(Blocks.AIR, 0, 5.3, 0.09));
    }

    /**
     * The way that he looks to walk, down a step to the east
     */
    private static float yawDown(Block beside, int up, double z) {
        return yawDown(beside, up, z, 0);
    }

    private static float yawDown(Block beside, int up, double z, double speed) {
        TestWorld world = new TestWorld();
        world.set(5, 60, 5, Blocks.STONE.defaultBlockState());
        world.set(6, 59, 5, Blocks.STONE.defaultBlockState());
        world.set(6, 60 + up, 6, beside.defaultBlockState());
        world.standAt(5.5, 61, z);
        TestBaritone.set(Entity.class, world.player(), "onGround", true);
        world.player().setDeltaMovement(0, -0.0784, speed);
        MovementState state = new MovementDescend(TestBaritone.with(world), new BetterBlockPos(5, 61, 5), new BetterBlockPos(6, 60, 5))
                .updateState(new MovementState().setStatus(MovementStatus.WAITING));
        assertEquals(MovementStatus.RUNNING, state.getStatus());
        return state.getTarget().getRotation().get().getYaw();
    }

    @Test
    public void stepsDownFromTheMiddle() {
        for (int up = 0; up < 3; up++) {
            assertEquals("lava " + up + " up", 180, Math.abs(yawDown(Blocks.LAVA, up, 5.85)), 1);
            assertEquals("in the middle", -90, yawDown(Blocks.LAVA, up, 5.5), 1);
        }
        assertTrue("from around a corner, on the way back from there he turns at once", Math.abs(yawDown(Blocks.LAVA, 0, 5.75, -0.2)) < 125);
        assertEquals("on the way there", 180, Math.abs(yawDown(Blocks.LAVA, 0, 5.6, 0.1)), 1);
        assertEquals("nothing there", -100, yawDown(Blocks.AIR, 0, 5.85), 3);
    }
}
