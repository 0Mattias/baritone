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
import baritone.api.Settings;
import baritone.api.pathing.movement.MovementStatus;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.MovementState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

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

    private static boolean presses(MovementState state, Input input) {
        return state.getInputStates().getOrDefault(input, false);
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
        assertFalse(presses(tick(5.2, 68, 0.03, -0.5), Input.MOVE_FORWARD));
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
