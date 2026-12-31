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
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * One step down to the east at magma, with allowWalkOnMagmaBlocks. Sneaking keeps us from burning, but it also holds us at
 * the edge.
 */
public class MagmaStepTest {

    @Before
    public void setUp() {
        TestSettings.get().allowWalkOnMagmaBlocks.value = true;
    }

    @After
    public void putBack() {
        TestSettings.get().allowWalkOnMagmaBlocks.value = false;
    }

    private static boolean sneaks(Block from, Block onto, Block behind, double x, double y, boolean onGround) {
        TestWorld world = new TestWorld();
        world.set(5, 61, 5, from.defaultBlockState());
        world.set(6, 60, 5, onto.defaultBlockState());
        world.set(7, 60, 5, Blocks.STONE.defaultBlockState());
        world.set(7, 61, 5, behind.defaultBlockState());
        stand(world, x, y, onGround);
        MovementState state = new MovementDescend(TestBaritone.with(world), new BetterBlockPos(5, 62, 5), new BetterBlockPos(6, 61, 5))
                .updateState(new MovementState().setStatus(MovementStatus.WAITING));
        assertEquals(MovementStatus.RUNNING, state.getStatus());
        return state.getInputStates().getOrDefault(Input.SNEAK, false);
    }

    @Test
    public void getsDownFromSoulSandOntoMagma() {
        // soul sand is a bit lower, so once our middle is off it, the block below the one we're in is the magma that we've
        // yet to come down on. it's 0.875 down, sneaking holds us there for ever
        assertFalse("over the edge", sneaks(Blocks.SOUL_SAND, Blocks.MAGMA_BLOCK, Blocks.LAVA, 6.25, 61.875, true));
    }

    @Test
    public void noCreepingToTheEdgeWithLavaBehind() {
        // released only over the edge, we speed up right there, and land in the lava one time in three
        assertFalse("on the magma", sneaks(Blocks.MAGMA_BLOCK, Blocks.STONE, Blocks.LAVA, 5.7, 62, true));
    }

    @Test
    public void sneaksOnMagmaAsLongAsNothingIsBehind() {
        assertTrue("on the magma", sneaks(Blocks.MAGMA_BLOCK, Blocks.STONE, Blocks.AIR, 5.7, 62, true));
        assertFalse("on stone", sneaks(Blocks.STONE, Blocks.STONE, Blocks.AIR, 5.7, 62, true));
        assertFalse("in the air", sneaks(Blocks.MAGMA_BLOCK, Blocks.MAGMA_BLOCK, Blocks.AIR, 6.5, 61.7, false));
    }

    @Test
    public void sneaksOnMagmaBeforeItJumpsOff() {
        assertTrue("on magma", sneaksUp(Blocks.MAGMA_BLOCK, Blocks.STONE, 5.5, 62, true, 0));
        assertFalse("on stone", sneaksUp(Blocks.STONE, Blocks.STONE, 5.5, 62, true, 0));
        assertFalse("on the way up", sneaksUp(Blocks.MAGMA_BLOCK, Blocks.STONE, 5.6, 62.4, false, 0.3));
        assertTrue("falls back", sneaksUp(Blocks.MAGMA_BLOCK, Blocks.STONE, 5.6, 62.4, false, -0.3));
        assertTrue("onto magma", sneaksUp(Blocks.STONE, Blocks.MAGMA_BLOCK, 5.6, 62.4, false, 0.3));
    }

    private static boolean sneaksUp(Block from, Block onto, double x, double y, boolean onGround, double speedUp) {
        TestWorld world = new TestWorld();
        world.set(5, 61, 5, from.defaultBlockState());
        world.set(6, 62, 5, onto.defaultBlockState());
        stand(world, x, y, onGround);
        world.player().setDeltaMovement(0, speedUp, 0);
        MovementState state = new MovementAscend(TestBaritone.with(world), new BetterBlockPos(5, 62, 5), new BetterBlockPos(6, 63, 5))
                .updateState(new MovementState().setStatus(MovementStatus.WAITING));
        assertEquals(MovementStatus.RUNNING, state.getStatus());
        return state.getInputStates().getOrDefault(Input.SNEAK, false);
    }

    private static void stand(TestWorld world, double x, double y, boolean onGround) {
        world.standAt(x, y, 5.5);
        TestBaritone.set(Entity.class, world.player(), "onGround", onGround);
        TestBaritone.set(Entity.class, world.player(), "blockPosition", BlockPos.containing(x, y, 5.5));
        world.player().setBoundingBox(new AABB(x - 0.3, y, 5.2, x + 0.3, y + 1.8, 5.8));
    }

    /**
     * We dug out a pocket of lava, and step down into the hollow beside what ran out of it
     */
    @Test
    public void tapsItsWayDownInFrontOfLava() {
        assertTrue("sets out", walks(Blocks.LAVA, 5.5, 62, true, 0));
        assertFalse("at a walk", walks(Blocks.LAVA, 5.7, 62, true, 0.054));
        assertTrue("brakes, turned around", walks(Blocks.LAVA, 6.5, 61.7, false, 0.06));
        assertTrue("at a walk, where nothing is behind", walks(Blocks.AIR, 5.7, 62, true, 0.054));
    }

    @Test
    public void isNotDownYetInTheAirInFrontOfLava() {
        assertEquals(MovementStatus.RUNNING, step(Blocks.LAVA, 6.6, 61.2, false, 0.06).getStatus());
        assertEquals(MovementStatus.SUCCESS, step(Blocks.LAVA, 6.6, 61, true, 0).getStatus());
        assertEquals(MovementStatus.SUCCESS, step(Blocks.AIR, 6.6, 61.2, false, 0.06).getStatus());
    }

    private static boolean walks(Block behind, double x, double y, boolean onGround, double speed) {
        return step(behind, x, y, onGround, speed).getInputStates().getOrDefault(Input.MOVE_FORWARD, false);
    }

    private static MovementState step(Block behind, double x, double y, boolean onGround, double speed) {
        TestWorld world = new TestWorld();
        world.set(5, 61, 5, Blocks.STONE.defaultBlockState());
        world.set(6, 60, 5, Blocks.STONE.defaultBlockState());
        world.set(7, 60, 5, Blocks.STONE.defaultBlockState());
        world.set(7, 61, 5, behind.defaultBlockState());
        stand(world, x, y, onGround);
        world.player().setDeltaMovement(speed, 0, 0);
        return new MovementDescend(TestBaritone.with(world), new BetterBlockPos(5, 62, 5), new BetterBlockPos(6, 61, 5))
                .updateState(new MovementState().setStatus(MovementStatus.WAITING));
    }

    /**
     * In water sneaking pulls us down as much as jumping lifts us, so we'd never get out of there
     */
    @Test
    public void doesNotSneakOutOfWaterOverMagma() {
        TestWorld world = new TestWorld();
        world.set(5, 61, 5, Blocks.MAGMA_BLOCK.defaultBlockState());
        world.set(5, 62, 5, Blocks.BUBBLE_COLUMN.defaultBlockState());
        world.set(6, 62, 5, Blocks.STONE.defaultBlockState());
        stand(world, 5.7, 62, true);
        TestBaritone.set(Entity.class, world.player(), "wasTouchingWater", true);
        MovementState state = new MovementAscend(TestBaritone.with(world), new BetterBlockPos(5, 62, 5), new BetterBlockPos(6, 63, 5))
                .updateState(new MovementState().setStatus(MovementStatus.WAITING));
        assertTrue(state.getInputStates().getOrDefault(Input.JUMP, false));
        assertFalse(state.getInputStates().getOrDefault(Input.SNEAK, false));
    }
}
