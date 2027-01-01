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
import baritone.TestSettings;
import baritone.TestWorld;
import baritone.api.Settings;
import baritone.api.pathing.movement.MovementStatus;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.input.Input;
import baritone.behavior.Behavior;
import baritone.behavior.PathingBehavior;
import baritone.pathing.movement.MovementState;
import baritone.utils.BlockStateInterface;
import baritone.utils.PlacedBlocks;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.phys.Vec3;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Ten blocks down, one block to the east.
 */
public class MovementFallTest {

    private static final BetterBlockPos SRC = new BetterBlockPos(4, 71, 5);
    private static final BetterBlockPos DEST = new BetterBlockPos(5, 61, 5);

    private boolean allowPlace;
    private boolean allowSprint;
    private boolean considerPotionEffects;
    private TestWorld world;
    private MovementFall fall;

    @Before
    public void setUp() {
        // each of these asks for more of the player than there is here
        Settings settings = TestSettings.get();
        allowPlace = settings.allowPlace.value;
        allowSprint = settings.allowSprint.value;
        considerPotionEffects = settings.considerPotionEffects.value;
        settings.allowPlace.value = false;
        settings.allowSprint.value = false;
        settings.considerPotionEffects.value = false;

        world = new TestWorld();
        world.set(4, 70, 5, Blocks.STONE.defaultBlockState());
        world.set(5, 60, 5, Blocks.STONE.defaultBlockState());
        fall = new MovementFall(TestBaritone.with(world), SRC, DEST);
    }

    @After
    public void restore() {
        TestWorld.leaveGame();
        Settings settings = TestSettings.get();
        settings.allowPlace.value = allowPlace;
        settings.allowSprint.value = allowSprint;
        settings.considerPotionEffects.value = considerPotionEffects;
    }

    private MovementState tick(double x, double y, double motionX, double motionY) {
        world.standAt(x, y, 5.5);
        TestBaritone.set(Entity.class, world.player(), "deltaMovement", new Vec3(motionX, motionY, 0));
        return fall.updateState(new MovementState().setStatus(MovementStatus.WAITING));
    }

    @Test
    public void waitsUntilItsOwnWaterHasDriedUp() {
        TestBaritone.set(MovementFall.class, fall, "poured", true);
        // what the server has to say about it isn't here yet
        for (int i = 0; i < 4; i++) {
            assertEquals(MovementStatus.RUNNING, tick(5.5, 61, 0, 0).getStatus());
        }
        assertEquals("nothing there", MovementStatus.SUCCESS, tick(5.5, 61, 0, 0).getStatus());
        world.set(6, 61, 5, Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 2));
        for (int i = 0; i < 20; i++) {
            assertEquals(MovementStatus.RUNNING, tick(5.5, 61, 0, 0).getStatus());
        }
        world.set(6, 61, 5, Blocks.AIR.defaultBlockState());
        assertEquals(MovementStatus.SUCCESS, tick(5.5, 61, 0, 0).getStatus());
        // that was somebody else's
        world.set(6, 61, 5, Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 2));
        int ticks = 0;
        while (tick(5.5, 61, 0, 0).getStatus() == MovementStatus.RUNNING) {
            assertTrue("not for ever", ++ticks < 100);
        }
        TestBaritone.set(MovementFall.class, fall, "poured", false);
        assertEquals("without a bucket it never waits", MovementStatus.SUCCESS, tick(5.5, 61, 0, 0).getStatus());
    }

    @Test
    public void takesItsWaterOffAPlantToo() {
        TestBaritone.set(MovementFall.class, fall, "poured", true);
        world.player().getInventory().getNonEquipmentItems().set(0, new ItemStack(Items.BUCKET));
        world.set(5, 61, 5, Blocks.PINK_PETALS.defaultBlockState());
        world.set(5, 62, 5, Blocks.WATER.defaultBlockState());
        for (int i = 0; i < 20; i++) {
            MovementState state = tick(5.5, 61, 0, 0.02);
            assertEquals(MovementStatus.RUNNING, state.getStatus());
            assertTrue(presses(state, Input.CLICK_RIGHT));
        }
        // and nobody else's
        TestBaritone.set(MovementFall.class, fall, "poured", false);
        MovementState state = tick(5.5, 61, 0, 0.02);
        assertEquals(MovementStatus.SUCCESS, state.getStatus());
        assertFalse(presses(state, Input.CLICK_RIGHT));
    }

    /**
     * Over the edge in the middle of a jump it's one block more than it was planned
     */
    @Test
    public void comesDownFromItsJumpFirst() {
        world.set(5, 67, 5, Blocks.STONE.defaultBlockState());
        fall = new MovementFall(TestBaritone.with(world), SRC, new BetterBlockPos(5, 68, 5));
        TestBaritone.set(Entity.class, world.player(), "onGround", false);
        MovementState state = tick(4.9, 71.42, 0.1, 0.33);
        assertEquals(MovementStatus.RUNNING, state.getStatus());
        assertEquals("goes on over the edge", 90, state.getTarget().getRotation().get().getYaw(), 1);
        TestBaritone.set(Entity.class, world.player(), "onGround", true);
        state = tick(4.5, 71, 0, 0);
        assertEquals("stays up there", -90, state.getTarget().getRotation().get().getYaw(), 1);
    }

    private static boolean presses(MovementState state, Input input) {
        return state.getInputStates().getOrDefault(input, false);
    }

    private Baritone aboutToPutAStepThere() {
        TestSettings.get().allowPlace.value = true;
        world.joinGame();
        world.set(4, 69, 5, Blocks.STONE.defaultBlockState());
        world.set(4, 68, 5, Blocks.STONE.defaultBlockState());
        TestBaritone.set(Entity.class, world.player(), "onGround", true);
        world.player().getInventory().getNonEquipmentItems().set(0, new ItemStack(Items.DIRT, 64));
        Baritone baritone = TestBaritone.with(world);
        baritone.bsi = new BlockStateInterface(world);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", world);
        fall = new MovementFall(baritone, SRC, new BetterBlockPos(5, 69, 5));
        return baritone;
    }

    /**
     * Where it's too far down, he puts a step at the wall below him, and doesn't go over the edge before it's there
     */
    @Test
    public void putsAStepThereFromTheEdge() {
        aboutToPutAStepThere();
        MovementState state = tick(4.5, 71, 0, 0);
        assertTrue(presses(state, Input.SNEAK) && presses(state, Input.MOVE_FORWARD));
        assertTrue(fall.safeToCancel(state));
        state = tick(4.95, 71, 0.05, 0);
        assertFalse("a tick later he hangs over the edge", fall.safeToCancel(state));
        state = tick(5.27, 71, 0, 0);
        assertEquals(MovementStatus.RUNNING, state.getStatus());
        assertTrue(presses(state, Input.SNEAK));
        assertFalse(presses(state, Input.MOVE_FORWARD));
        assertTrue("looks down at the wall", state.getTarget().getRotation().get().getPitch() > 80);
        world.set(5, 68, 5, Blocks.DIRT.defaultBlockState());
        state = tick(5.27, 71, 0, 0);
        assertTrue("and down on it", presses(state, Input.MOVE_FORWARD));
        assertFalse(presses(state, Input.SNEAK));
    }

    /**
     * The ground went away in front of somebody who only walks there. Nothing goes into what others have built then
     */
    @Test
    public void putsNothingThereWherePlacingIsOff() {
        aboutToPutAStepThere();
        TestSettings.get().allowPlace.value = false;
        MovementState state = tick(5.27, 71, 0, 0);
        assertFalse(presses(state, Input.CLICK_RIGHT));
        assertTrue(presses(state, Input.SNEAK));
        assertEquals(MovementStatus.UNREACHABLE, state.getStatus());
    }

    /**
     * Two further down there is ground. That's a drop of five from up here, once the server has taken the step back
     */
    @Test
    public void waitsForTheServerWithGroundNearTheStep() {
        world.set(5, 65, 5, Blocks.STONE.defaultBlockState());
        PlacedBlocks placed = ((PathingBehavior) aboutToPutAStepThere().getPathingBehavior()).getPlacedBlocks();
        TestBaritone.set(PlacedBlocks.class, placed, "ctx", world);
        tick(5.27, 71, 0, 0);
        world.set(5, 68, 5, Blocks.DIRT.defaultBlockState());
        placed.onClick(1);
        MovementState state = tick(5.27, 71, 0, 0);
        assertTrue("holds on", presses(state, Input.SNEAK) && !presses(state, Input.MOVE_FORWARD));
        placed.onAnswer(1);
        assertTrue(presses(tick(5.27, 71, 0, 0), Input.MOVE_FORWARD));
    }

    @Test
    public void slowsDownBeforeItIsPastTheMiddle() {
        world.set(5, 61, 5, Blocks.WATER.defaultBlockState());
        // off ice. in the air this speed is good for another block and a half, and there are 0.2 left
        MovementState state = tick(5.3, 68, 0.15, -0.5);
        assertTrue(presses(state, Input.MOVE_FORWARD));
        assertEquals("back west", 90, state.getTarget().getRotation().get().normalize().getYaw(), 5);
        // hardly moving, and still on the near side
        state = tick(5.1, 68, 0.01, -0.5);
        assertTrue(presses(state, Input.MOVE_FORWARD));
        assertEquals("on east", -90, state.getTarget().getRotation().get().normalize().getYaw(), 5);
        // this ends up in the middle by itself
        assertFalse(presses(tick(5.4, 68, 0.01, -0.5), Input.MOVE_FORWARD));
    }

    /**
     * How far off the middle we are eight blocks further down, where rock sticks up beside the column. We come onto the
     * last block of ice like this
     */
    private double offTheMiddle(double x, double z, double motionX, double motionZ) {
        world.set(4, 70, 5, Blocks.PACKED_ICE.defaultBlockState());
        world.set(5, 61, 5, Blocks.WATER.defaultBlockState());
        double y = 71;
        double motionY = -0.0784;
        boolean onGround = true;
        for (int tick = 0; tick < 200; tick++) {
            world.standAt(x, y, z);
            TestBaritone.set(Entity.class, world.player(), "deltaMovement", new Vec3(motionX, motionY, motionZ));
            TestBaritone.set(Entity.class, world.player(), "onGround", onGround);
            MovementState state = fall.updateState(new MovementState().setStatus(MovementStatus.WAITING));
            // as the game does it
            double friction = onGround ? 0.98 : 1;
            if (presses(state, Input.MOVE_FORWARD)) {
                double push = 0.98 * (onGround ? 0.1 * 0.216 / (friction * friction * friction) : 0.02) * (presses(state, Input.SNEAK) ? 0.3 : 1);
                double yaw = Math.toRadians(state.getTarget().getRotation().get().getYaw());
                motionX -= Math.sin(yaw) * push;
                motionZ += Math.cos(yaw) * push;
            }
            boolean onIce = onGround && x - 0.3 < 5;
            x += motionX;
            z += motionZ;
            motionX *= friction * 0.91;
            motionZ *= friction * 0.91;
            if (onIce) {
                assertTrue("off the side at " + z, z > 4.7 && z < 6.3);
                continue;
            }
            onGround = false;
            y += motionY;
            motionY = (motionY - 0.08) * 0.98;
            if (y < 63) {
                return Math.max(Math.abs(x - 5.5), Math.abs(z - 5.5));
            }
        }
        throw new AssertionError("still up there at " + x + " " + z);
    }

    /**
     * Where the real game had us hit the rock. Two of these run straight at the edge, two come across the corner
     */
    @Test
    public void getsIntoTheColumnComingOffIce() {
        for (double[] start : new double[][]{{4.10, 5.5, 0.238, 0}, {4.18, 5.5, 0.207, 0}, {4.76, 5.07, 0.091, 0.191}, {4.76, 5.92, 0.090, -0.191}, {4.5, 5.15, 0, 0.219}}) {
            double off = offTheMiddle(start[0], start[1], start[2], start[3]);
            assertTrue("off by " + off + " after " + Arrays.toString(start), off < 0.2);
        }
    }

    @Test
    public void onlyTakesTheWaterThatItPoured() {
        world.player().getInventory().setItem(3, new ItemStack(Items.BUCKET));
        world.set(5, 61, 5, Blocks.WATER.defaultBlockState());
        world.lookAt(DEST.below());
        MovementState state = tick(5.5, 61.2, 0, 0.01);
        assertFalse("that was here before us", presses(state, Input.CLICK_RIGHT));
        assertEquals(MovementStatus.SUCCESS, state.getStatus());

        world.set(5, 61, 5, Blocks.AIR.defaultBlockState());
        world.player().getInventory().setItem(3, new ItemStack(Items.WATER_BUCKET));
        assertTrue("pours", presses(tick(5.5, 63.5, 0, -1), Input.CLICK_RIGHT));
        world.player().getInventory().setItem(3, new ItemStack(Items.BUCKET));
        world.set(5, 61, 5, Blocks.WATER.defaultBlockState());
        state = tick(5.5, 61.2, 0, 0.01);
        assertTrue("takes it back", presses(state, Input.CLICK_RIGHT));
        assertEquals(MovementStatus.RUNNING, state.getStatus());
    }

    @Test
    public void standingOnSomethingLowIsAlsoLanded() {
        // two pixels high. a lily pad is one and a half
        world.set(5, 61, 5, Blocks.REPEATER.defaultBlockState());
        assertEquals("still falling", MovementStatus.RUNNING, tick(5.5, 61.125, 0, -0.5).getStatus());
        TestBaritone.set(Entity.class, world.player(), "onGround", true);
        assertEquals(MovementStatus.SUCCESS, tick(5.5, 61.125, 0, -0.08).getStatus());
    }
}
