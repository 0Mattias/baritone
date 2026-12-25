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

import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.Settings;
import baritone.api.event.events.TickEvent;
import baritone.api.event.events.type.EventState;
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.IPlayerController;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;

/**
 * A move that was asked for while a chest was open is made when it's closed, whatever is in that slot by then, and also
 * when nobody wants it any more.
 */
public class ClosedChestSecondLookTest {

    private boolean allowInventory;
    private boolean onlyIfStationary;

    @Before
    public void setUp() {
        Settings settings = TestSettings.get();
        allowInventory = settings.allowInventory.value;
        onlyIfStationary = settings.inventoryMoveOnlyIfStationary.value;
        settings.allowInventory.value = true;
        settings.inventoryMoveOnlyIfStationary.value = false;
    }

    @After
    public void restore() {
        TestSettings.get().allowInventory.value = allowInventory;
        TestSettings.get().inventoryMoveOnlyIfStationary.value = onlyIfStationary;
    }

    @Test
    public void nothingMovesAfterTheJobIsOver() {
        List<Integer> moved = new ArrayList<>();
        LocalPlayer player = TestBaritone.allocate(LocalPlayer.class);
        TestBaritone.set(Player.class, player, "inventory", new Inventory(player));
        TestBaritone.set(Player.class, player, "inventoryMenu", TestBaritone.allocate(InventoryMenu.class));
        player.containerMenu = TestBaritone.allocate(InventoryMenu.class); // a chest
        player.getInventory().setItem(20, new ItemStack(Items.COBBLESTONE, 64));
        IPlayerController controller = (IPlayerController) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IPlayerController.class}, (proxy, method, args) -> {
            if (method.getName().equals("windowClick")) {
                if (player.containerMenu == player.inventoryMenu) { // the game ignores the others
                    moved.add((Integer) args[1]);
                }
                return null;
            }
            throw new UnsupportedOperationException(method.getName());
        });
        IPlayerContext ctx = TestBaritone.context((proxy, method, args) -> {
            switch (method.getName()) {
                case "player":
                    return player;
                case "playerController":
                    return controller;
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        InventoryBehavior inventory = new InventoryBehavior(TestBaritone.with(ctx));
        TestBaritone.set(Behavior.class, inventory, "ctx", ctx);
        inventory.ticksSinceLastInventoryMove = 100;
        TickEvent tick = new TickEvent(EventState.PRE, TickEvent.Type.IN, 0);
        // the builder wants it in the hand
        inventory.throwaway(true, stack -> stack.getItem() == Items.COBBLESTONE, true);
        inventory.onTick(tick);
        // #stop, and the player puts something else there
        player.getInventory().setItem(20, new ItemStack(Items.DIAMOND, 5));
        for (int i = 0; i < 1000; i++) {
            inventory.onTick(tick);
        }
        assertEquals(Collections.emptyList(), moved);
        player.containerMenu = player.inventoryMenu; // the chest is closed
        inventory.onTick(tick);
        assertEquals("the diamonds went to the hotbar", Collections.emptyList(), moved);
    }
}
