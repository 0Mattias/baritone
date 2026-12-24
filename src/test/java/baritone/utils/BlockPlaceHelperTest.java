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

package baritone.utils;

import baritone.TestSettings;
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.IPlayerController;
import baritone.api.utils.Rotation;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.junit.Before;
import org.junit.Test;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;

/**
 * Once using the main hand did something, or the block in it can't go there now, the off hand isn't used as well.
 */
public class BlockPlaceHelperTest {

    private LocalPlayer player;
    private Rotation aim = new Rotation(0, 0);
    private Rotation usedAt;
    private Rotation placedAt;

    /**
     * Never made with this constructor
     */
    private static final class Hands extends LocalPlayer {

        private Hands() {
            super(null, null, null, null, null, false, false);
        }

        @Override
        public void swing(InteractionHand hand) {} // there is no server to tell
    }

    @Before
    public void setUp() throws Exception {
        TestSettings.get();
        // there is no world for a player to be in. this one only needs hands
        Field theUnsafe = Unsafe.class.getDeclaredField("theUnsafe");
        theUnsafe.setAccessible(true);
        player = (LocalPlayer) ((Unsafe) theUnsafe.get(null)).allocateInstance(Hands.class);
        Field inventory = Player.class.getDeclaredField("inventory");
        inventory.setAccessible(true);
        inventory.set(player, new Inventory(player));
        player.getInventory().setItem(0, new ItemStack(Items.WATER_BUCKET));
    }

    // using an item on a block does nothing, and using it otherwise gives this
    private List<InteractionHand> handsUsed(InteractionResult result) {
        return handsUsed(InteractionResult.PASS, result);
    }

    private List<InteractionHand> handsUsed(InteractionResult onTheBlock, InteractionResult result) {
        List<InteractionHand> used = new ArrayList<>();
        IPlayerController controller = (IPlayerController) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IPlayerController.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "processRightClickBlock":
                    used.add((InteractionHand) args[2]);
                    placedAt = new Rotation(player.getYRot(), player.getXRot());
                    return onTheBlock;
                case "processRightClick":
                    usedAt = new Rotation(player.getYRot(), player.getXRot());
                    return result;
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        BlockHitResult ground = new BlockHitResult(new Vec3(0.5, 1, 0.5), Direction.UP, new BlockPos(0, 0, 0), false);
        IPlayerContext ctx = (IPlayerContext) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IPlayerContext.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "player":
                    return player;
                case "playerController":
                    return controller;
                case "objectMouseOver":
                    return ground;
                case "playerRotations":
                    return aim;
                case "world":
                    return null;
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        new BlockPlaceHelper(ctx).tick(true);
        return used;
    }

    @Test
    public void anEmptiedBucketIsEnough() {
        assertEquals(Arrays.asList(InteractionHand.MAIN_HAND), handsUsed(InteractionResult.SUCCESS.heldItemTransformedTo(new ItemStack(Items.BUCKET))));
        assertEquals(Arrays.asList(InteractionHand.MAIN_HAND), handsUsed(InteractionResult.SUCCESS));
    }

    @Test
    public void aBlockThatDoesNotFitNowIsNotReplacedByTheOffHand() {
        assertEquals(Arrays.asList(InteractionHand.MAIN_HAND), handsUsed(InteractionResult.FAIL, InteractionResult.PASS));
    }

    @Test
    public void theOffHandIsUsedWhenTheMainHandDoesNothing() {
        assertEquals(Arrays.asList(InteractionHand.MAIN_HAND, InteractionHand.OFF_HAND), handsUsed(InteractionResult.PASS));
    }

    @Test
    public void aBucketIsUsedWhereWeAimNotWhereTheCameraPoints() {
        // blockFreeLook: we look straight down for the server, and the user looks around
        player.setYRot(40);
        player.setXRot(10);
        aim = new Rotation(-90, 90);
        handsUsed(InteractionResult.SUCCESS);
        assertEquals(-90, usedAt.getYaw(), 0);
        assertEquals(90, usedAt.getPitch(), 0);
        // and nobody moves their camera
        assertEquals(40, player.getYRot(), 0);
        assertEquals(10, player.getXRot(), 0);
    }

    @Test
    public void aBlockIsTurnedTheWayWeAimNotTheWayTheCameraPoints() {
        player.setYRot(40);
        player.setXRot(10);
        aim = new Rotation(-90, 60);
        assertEquals(Arrays.asList(InteractionHand.MAIN_HAND), handsUsed(InteractionResult.SUCCESS, InteractionResult.PASS));
        assertEquals(-90, placedAt.getYaw(), 0);
        assertEquals(60, placedAt.getPitch(), 0);
        assertEquals(40, player.getYRot(), 0);
        assertEquals(10, player.getXRot(), 0);
    }
}
