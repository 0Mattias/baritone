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

package baritone.behavior;

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.movement.IMovement;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.input.Input;
import baritone.pathing.path.PathExecutor;
import baritone.utils.PlayerMovementInput;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Whoever walks away from a landing still has the elytra on, and space going down in mid-air opens it.
 */
public class WalkingWithElytraTest {

    /**
     * Never made with this constructor
     */
    private static final class TestPlayer extends LocalPlayer {

        private ItemStack chest;
        private boolean onGround;
        private boolean inWater;
        private boolean inLava;
        private boolean climbing;

        private TestPlayer() {
            super(null, null, null, null, null, net.minecraft.world.entity.player.Input.EMPTY, false, null);
        }

        @Override
        public ItemStack getItemBySlot(EquipmentSlot slot) {
            return slot == EquipmentSlot.CHEST ? chest : ItemStack.EMPTY;
        }

        @Override
        public boolean onGround() {
            return onGround;
        }

        @Override
        public boolean isInWater() {
            return inWater;
        }

        @Override
        public boolean isInLava() {
            return inLava;
        }

        @Override
        public boolean onClimbable() {
            return climbing;
        }
    }

    private Baritone baritone;
    private TestPlayer player;
    private PathingBehavior pathing;

    @Before
    public void setUp() {
        IPlayerContext ctx = TestBaritone.context((proxy, method, args) -> {
            if (method.getName().equals("player")) {
                return player;
            }
            throw new UnsupportedOperationException(method.getName());
        });
        baritone = TestBaritone.with(ctx);
        pathing = baritone.getPathingBehavior();
        TestBaritone.set(Behavior.class, pathing, "ctx", ctx);
        player = TestBaritone.allocate(TestPlayer.class);
        player.chest = new ItemStack(Items.ELYTRA);
        jumpedLastTick(false);
        setPath(true);
    }

    private void setPath(boolean path) {
        TestBaritone.set(PathingBehavior.class, pathing, "current", !path ? null : new PathExecutor(pathing, new IPath() {
            @Override
            public List<IMovement> movements() {
                return Collections.emptyList();
            }

            @Override
            public List<BetterBlockPos> positions() {
                return Collections.singletonList(new BetterBlockPos(0, 64, 0));
            }

            @Override
            public Goal getGoal() {
                return null;
            }

            @Override
            public int getNumNodesConsidered() {
                return 0;
            }
        }));
    }

    private void jumpedLastTick(boolean jumped) {
        jumpedLastTick(PlayerMovementInput.class, jumped);
    }

    private void jumpedLastTick(Class<? extends ClientInput> type, boolean jumped) {
        player.input = TestBaritone.allocate(type);
        player.input.keyPresses = new net.minecraft.world.entity.player.Input(false, false, false, false, jumped, false, false);
    }

    /**
     * Whether space still goes down when a movement asks for a jump
     */
    private boolean jumps() throws Exception {
        baritone.getInputOverrideHandler().setInputForceState(Input.JUMP, true);
        Method method = PathingBehavior.class.getDeclaredMethod("keepElytraShut");
        method.setAccessible(true);
        method.invoke(pathing);
        return baritone.getInputOverrideHandler().isInputForcedDown(Input.JUMP);
    }

    @Test
    public void aJumpWaitsForTheGround() throws Exception {
        assertFalse("opens it", jumps());
        player.onGround = true;
        assertTrue(jumps());
        player.onGround = false;
        jumpedLastTick(true); // and is still held
        assertTrue(jumps());
    }

    @Test
    public void whatThePlayerHeldIsNotHeldByUs() throws Exception {
        jumpedLastTick(ClientInput.class, true); // ours takes its place in this tick, and starts with nothing held
        assertFalse(jumps());
    }

    @Test
    public void swimsAndClimbs() throws Exception {
        player.inWater = true;
        assertTrue(jumps());
        player.inWater = false;
        player.inLava = true;
        assertTrue("sinks", jumps());
        player.inLava = false;
        player.climbing = true;
        assertTrue(jumps());
    }

    @Test
    public void onlyWithAnElytra() throws Exception {
        player.chest = new ItemStack(Items.DIAMOND_CHESTPLATE);
        assertTrue(jumps());
    }

    @Test
    public void theFlightItselfMayOpenIt() throws Exception {
        setPath(false);
        assertTrue(jumps());
    }
}
