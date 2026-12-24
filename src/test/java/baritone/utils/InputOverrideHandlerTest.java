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

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.Settings;
import baritone.api.event.events.TickEvent;
import baritone.api.event.events.type.EventState;
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.IPlayerController;
import baritone.api.utils.Rotation;
import baritone.api.utils.input.Input;
import baritone.behavior.InventoryBehavior;
import baritone.utils.pathing.BetterWorldBorder;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Something that is still on its way from the inventory to the hotbar can't be used yet, and what is in the hand until
 * then isn't to be used at all.
 */
public class InputOverrideHandlerTest {

    private static final int WAIT = 3;

    private final List<Item> used = new ArrayList<>();
    private boolean allowInventory;
    private int ticksBetweenInventoryMoves;
    private List<Item> acceptableThrowawayItems;
    private LocalPlayer player;
    private InventoryBehavior inventory;
    private InputOverrideHandler input;

    @Before
    public void setUp() {
        Settings settings = TestSettings.get();
        allowInventory = settings.allowInventory.value;
        ticksBetweenInventoryMoves = settings.ticksBetweenInventoryMoves.value;
        acceptableThrowawayItems = settings.acceptableThrowawayItems.value;
        settings.allowInventory.value = true;
        settings.ticksBetweenInventoryMoves.value = WAIT;
        settings.acceptableThrowawayItems.value = Arrays.asList(Items.DIRT, Items.COBBLESTONE, Items.NETHERRACK);

        player = TestBaritone.allocate(LocalPlayer.class);
        TestBaritone.set(Player.class, player, "inventory", new Inventory(player));
        TestBaritone.set(Player.class, player, "inventoryMenu", TestBaritone.allocate(InventoryMenu.class));
        player.containerMenu = player.inventoryMenu;
        // nothing here is empty or a pickaxe, there is no other slot to hold in the meantime
        for (int i = 0; i < 9; i++) {
            player.getInventory().setItem(i, new ItemStack(Items.ENDER_PEARL, 16));
        }
        player.getInventory().setItem(20, new ItemStack(Items.WHEAT_SEEDS, 64));

        IPlayerController controller = (IPlayerController) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IPlayerController.class}, (proxy, method, args) -> {
            NonNullList<ItemStack> items = player.getInventory().items;
            switch (method.getName()) {
                case "windowClick": // the slot and the hotbar slot that it's swapped with
                    if (player.containerMenu == player.inventoryMenu) { // the game ignores it otherwise
                        Collections.swap(items, (Integer) args[1], (Integer) args[2]);
                    }
                    return null;
                case "processRightClickBlock":
                    if (args[2] == InteractionHand.MAIN_HAND) {
                        used.add(items.get(player.getInventory().selected).getItem());
                    }
                    return InteractionResult.PASS;
                case "processRightClick":
                    return InteractionResult.PASS;
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        BlockHitResult ground = new BlockHitResult(new Vec3(0.5, 1, 0.5), Direction.UP, new BlockPos(0, 0, 0), false);
        IPlayerContext ctx = TestBaritone.context((proxy, method, args) -> {
            switch (method.getName()) {
                case "player":
                    return player;
                case "playerController":
                    return controller;
                case "objectMouseOver":
                    return ground;
                case "playerRotations":
                    return new Rotation(0, 0);
                case "world":
                    return null;
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        Baritone baritone = TestBaritone.with(ctx);
        baritone.bsi = new BlockStateInterface(new BetterWorldBorder(new WorldBorder()), -64, 384) {
            @Override
            protected BlockState getUncached(int x, int y, int z) {
                return Blocks.AIR.defaultBlockState();
            }
        };
        inventory = new InventoryBehavior(baritone);
        TestBaritone.set(Baritone.class, baritone, "inventoryBehavior", inventory);
        input = new InputOverrideHandler(baritone);
        player.input = new PlayerMovementInput(input);
    }

    @After
    public void restore() {
        TestSettings.get().allowInventory.value = allowInventory;
        TestSettings.get().ticksBetweenInventoryMoves.value = ticksBetweenInventoryMoves;
        TestSettings.get().acceptableThrowawayItems.value = acceptableThrowawayItems;
    }

    // one tick of a process that right clicks, with or without selecting something to do it with
    private void rightClick(boolean withSeeds) {
        if (withSeeds) {
            assertTrue(inventory.throwaway(true, stack -> stack.getItem() == Items.WHEAT_SEEDS));
        }
        rightClick();
    }

    // one tick of a movement that places a block to stand on
    private void place() {
        assertTrue(inventory.selectThrowawayForLocation(true, 0, 0, 0));
        rightClick();
    }

    private void rightClick() {
        input.setInputForceState(Input.SNEAK, true); // so that Baritone is the one who controls the player
        input.setInputForceState(Input.CLICK_RIGHT, true);
        endOfTick();
    }

    // the behaviors after the one that runs the processes, in their order
    private void endOfTick() {
        TickEvent tick = new TickEvent(EventState.PRE, TickEvent.Type.IN, 0);
        inventory.onTick(tick);
        input.onTick(tick);
    }

    @Test
    public void nothingElseIsUsedWhileTheSeedsAreOnTheirWay() {
        for (int i = 0; i < WAIT; i++) {
            assertEquals(Collections.emptyList(), used);
            rightClick(true);
        }
        assertEquals("as soon as they are there", Arrays.asList(Items.WHEAT_SEEDS), used);
    }

    @Test
    public void norWhenNobodyClicksInTheMeantime() {
        rightClick(true);
        endOfTick(); // waiting to stand still, for example. nobody clears the keys then
        assertEquals(Collections.emptyList(), used);
    }

    @Test
    public void norWhileAChestIsOpen() {
        for (int i = 0; i < WAIT; i++) {
            endOfTick();
        }
        player.containerMenu = TestBaritone.allocate(InventoryMenu.class);
        for (int i = 0; i < 2 * WAIT; i++) {
            rightClick(true);
            assertEquals(Collections.emptyList(), used);
        }
        player.containerMenu = player.inventoryMenu;
        rightClick(true);
        assertEquals("as soon as it's closed", Arrays.asList(Items.WHEAT_SEEDS), used);
    }

    @Test
    public void otherRightClicksDoNotWait() {
        rightClick(true);
        rightClick(false); // a door
        assertEquals(Arrays.asList(Items.ENDER_PEARL), used);
    }

    @Test
    public void aBlockInTheHotbarIsPlacedRightAway() {
        player.getInventory().setItem(3, new ItemStack(Items.COBBLESTONE, 64));
        player.getInventory().setItem(21, new ItemStack(Items.DIRT, 64));
        place(); // in the air, maybe
        assertEquals("even if there's a better one in the inventory", Arrays.asList(Items.COBBLESTONE), used);
        for (int i = 0; i < 2 * WAIT; i++) {
            place();
        }
        assertEquals("which stays there", Items.DIRT, player.getInventory().getItem(21).getItem());
    }

    @Test
    public void theirOrderDecidesInTheHotbar() {
        player.getInventory().setItem(2, new ItemStack(Items.NETHERRACK, 64));
        player.getInventory().setItem(5, new ItemStack(Items.COBBLESTONE, 64));
        place();
        assertEquals(Arrays.asList(Items.COBBLESTONE), used);
    }

    @Test
    public void andInTheInventory() {
        player.getInventory().setItem(21, new ItemStack(Items.NETHERRACK, 64));
        player.getInventory().setItem(22, new ItemStack(Items.COBBLESTONE, 64));
        for (int i = 0; i < WAIT; i++) {
            assertEquals(Collections.emptyList(), used);
            place();
        }
        assertEquals(Arrays.asList(Items.COBBLESTONE), used);
    }
}
