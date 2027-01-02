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
import baritone.TestSettings;
import baritone.api.Settings;
import baritone.api.event.events.TickEvent;
import baritone.api.event.events.type.EventState;
import baritone.api.schematic.FillSchematic;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.IPlayerController;
import baritone.utils.BlockStateInterface;
import baritone.utils.pathing.BetterWorldBorder;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Vec3i;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * inventoryMoveOnlyIfStationary waits for the player to stand still, which never happens while gliding. And what we take
 * to stand on.
 */
public class InventoryBehaviorTest {

    private final List<Integer> moved = new ArrayList<>();
    private boolean onlyIfStationary;

    /**
     * Never made with this constructor
     */
    private static final class TestPlayer extends LocalPlayer {

        private boolean gliding;

        private TestPlayer() {
            super(null, null, null, null, null, false, false);
        }

        @Override
        public boolean isFallFlying() {
            return gliding;
        }
    }

    @Before
    public void setUp() {
        Settings settings = TestSettings.get();
        onlyIfStationary = settings.inventoryMoveOnlyIfStationary.value;
        settings.inventoryMoveOnlyIfStationary.value = true;
    }

    @After
    public void restore() {
        TestSettings.get().inventoryMoveOnlyIfStationary.value = onlyIfStationary;
    }

    // asks for the rockets in the inventory to be put on the hotbar
    private boolean rocketsMoved(boolean gliding) {
        return rocketsMoved(gliding, false);
    }

    private boolean rocketsMoved(boolean gliding, boolean chestOpen) {
        TestPlayer player = TestBaritone.allocate(TestPlayer.class);
        player.gliding = gliding;
        TestBaritone.set(Player.class, player, "inventory", new Inventory(player));
        TestBaritone.set(Player.class, player, "inventoryMenu", TestBaritone.allocate(InventoryMenu.class));
        player.containerMenu = chestOpen ? TestBaritone.allocate(InventoryMenu.class) : player.inventoryMenu;
        player.getInventory().setItem(20, new ItemStack(Items.FIREWORK_ROCKET, 64));
        IPlayerController controller = (IPlayerController) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IPlayerController.class}, (proxy, method, args) -> {
            if (method.getName().equals("windowClick")) {
                moved.add((Integer) args[1]);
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
        InventoryBehavior behavior = new InventoryBehavior(TestBaritone.with(ctx));
        behavior.ticksSinceLastInventoryMove = 100;
        return behavior.attemptToPutOnHotbar(20, slot -> false);
    }

    /**
     * What a movement places is there to stand on, also where a carpet is to be in the end
     */
    @Test
    public void aCarpetIsNothingToStandOn() {
        takesTheDirtFor(Blocks.WHITE_CARPET, Blocks.STONE);
    }

    /**
     * Otherwise it climbs on what the walls are made of, as long as that is on the hotbar
     */
    @Test
    public void bringsTheDirtOutOfTheBagWhileItBuilds() {
        TestPlayer player = TestBaritone.allocate(TestPlayer.class);
        TestBaritone.set(Player.class, player, "inventory", new Inventory(player));
        player.getInventory().setItem(3, new ItemStack(Items.COBBLESTONE, 64));
        player.getInventory().setItem(20, new ItemStack(Items.DIRT, 64));
        Baritone baritone = TestBaritone.with(TestBaritone.context((proxy, method, args) -> {
            if (method.getName().equals("player")) {
                return player;
            }
            throw new UnsupportedOperationException(method.getName());
        }));
        InventoryBehavior behavior = new InventoryBehavior(baritone);
        assertEquals(3, behavior.firstValidThrowaway());
        baritone.getBuilderProcess().build("wanted", new FillSchematic(1, 1, 1, Blocks.COBBLESTONE.defaultBlockState()), new Vec3i(0, 64, 0));
        assertEquals(20, behavior.firstValidThrowaway());
        player.getInventory().setItem(20, ItemStack.EMPTY);
        assertEquals(3, behavior.firstValidThrowaway());
        // and not on the dirt when that's what it builds with
        player.getInventory().setItem(20, new ItemStack(Items.DIRT, 64));
        baritone.getBuilderProcess().build("wanted", new FillSchematic(1, 1, 1, Blocks.DIRT.defaultBlockState()), new Vec3i(0, 64, 0));
        assertEquals(3, behavior.firstValidThrowaway());
        // what it needs of both stays in the order it had
        baritone.getBuilderProcess().build("wanted", new FillSchematic(1, 1, 1, Blocks.DIRT.defaultBlockState()) {
            @Override
            public int heightY() {
                return 2;
            }

            @Override
            public BlockState desiredState(int x, int y, int z, BlockState current, List<BlockState> approxPlaceable) {
                return y == 0 ? Blocks.DIRT.defaultBlockState() : Blocks.COBBLESTONE.defaultBlockState();
            }
        }, new Vec3i(0, 64, 0));
        assertEquals(20, behavior.firstValidThrowaway());
    }

    /**
     * It falls away before we're there
     */
    @Test
    public void sandOverLavaIsNothingToStandOn() {
        takesTheDirtFor(Blocks.SAND, Blocks.LAVA);
    }

    private void takesTheDirtFor(Block wanted, Block below) {
        TestPlayer player = TestBaritone.allocate(TestPlayer.class);
        TestBaritone.set(Player.class, player, "inventory", new Inventory(player));
        TestBaritone.set(Entity.class, player, "position", new Vec3(0.5, 64, 0.5));
        player.getInventory().setItem(0, new ItemStack(wanted, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        Baritone baritone = TestBaritone.with(TestBaritone.context((proxy, method, args) -> {
            switch (method.getName()) {
                case "player":
                    return player;
                case "world":
                    return null;
                case "playerFeet":
                    return new BetterBlockPos(0, 64, 0);
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        }));
        baritone.bsi = new BlockStateInterface(new BetterWorldBorder(new WorldBorder()), -64, 384) {
            @Override
            protected BlockState getUncached(int x, int y, int z) {
                return (y <= 63 - minY ? y < 60 - minY ? Blocks.STONE : below : Blocks.AIR).defaultBlockState();
            }

            @Override
            public boolean worldContainsLoadedChunk(int blockX, int blockZ) {
                return true;
            }
        };
        baritone.getBuilderProcess().build("wanted", new FillSchematic(1, 1, 1, wanted.defaultBlockState()), new Vec3i(0, 64, 0));
        InventoryBehavior behavior = new InventoryBehavior(baritone);
        assertTrue(behavior.selectThrowawayForLocation(true, 0, 64, 0));
        assertEquals("the dirt", 1, player.getInventory().selected);
        player.getInventory().setItem(1, ItemStack.EMPTY);
        assertFalse(behavior.selectThrowawayForLocation(true, 0, 64, 0));
    }

    @Test
    public void glidingDoesNotWaitToStandStill() {
        assertTrue("waiting to stand still in the air", rocketsMoved(true));
        assertEquals(Arrays.asList(20), moved);
    }

    @Test
    public void nothingIsMovedWhileAChestIsOpen() {
        // the game ignores that, and nobody may think that they are on the hotbar now
        assertFalse(rocketsMoved(true, true));
        assertEquals(Collections.emptyList(), moved);
    }

    private void isForgottenWhileAChestIsOpen(boolean askedBefore) {
        Settings settings = TestSettings.get();
        boolean allowInventory = settings.allowInventory.value;
        settings.allowInventory.value = true;
        settings.inventoryMoveOnlyIfStationary.value = false;
        try {
            TestPlayer player = TestBaritone.allocate(TestPlayer.class);
            TestBaritone.set(Player.class, player, "inventory", new Inventory(player));
            TestBaritone.set(Player.class, player, "inventoryMenu", TestBaritone.allocate(InventoryMenu.class));
            player.getInventory().setItem(20, new ItemStack(Items.COBBLESTONE, 64));
            IPlayerController controller = (IPlayerController) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IPlayerController.class}, (proxy, method, args) -> {
                if (method.getName().equals("windowClick")) {
                    moved.add((Integer) args[1]);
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
            TickEvent tick = new TickEvent(EventState.PRE, TickEvent.Type.IN, 0);
            InventoryMenu chest = TestBaritone.allocate(InventoryMenu.class);
            // too soon after the last move, or with the chest open already
            player.containerMenu = askedBefore ? player.inventoryMenu : chest;
            inventory.ticksSinceLastInventoryMove = askedBefore ? -5 : 100;
            assertFalse(inventory.attemptToPutOnHotbar(20, slot -> false));
            player.containerMenu = chest;
            inventory.onTick(tick);
            // #stop, and the player puts something else there
            player.getInventory().setItem(20, new ItemStack(Items.DIAMOND, 5));
            player.containerMenu = player.inventoryMenu;
            inventory.ticksSinceLastInventoryMove = 100;
            inventory.onTick(tick);
            assertEquals("the diamonds went to the hotbar", Collections.emptyList(), moved);
        } finally {
            settings.allowInventory.value = allowInventory;
        }
    }

    @Test
    public void whatWasAskedForIsForgottenWhileAChestIsOpen() {
        isForgottenWhileAChestIsOpen(false);
        isForgottenWhileAChestIsOpen(true);
    }

    @Test
    public void onTheGroundItDoes() {
        assertFalse(rocketsMoved(false));
        assertEquals(Collections.emptyList(), moved);
    }

    /**
     * A server with a menu item in the hotbar puts it back after each swap
     */
    @Test
    public void doesNotFightTheServerForASlot() {
        TestSettings.get().inventoryMoveOnlyIfStationary.value = false;
        int[] clicks = {0};
        TestPlayer player = TestBaritone.allocate(TestPlayer.class);
        TestBaritone.set(Player.class, player, "inventory", new Inventory(player));
        TestBaritone.set(Player.class, player, "inventoryMenu", TestBaritone.allocate(InventoryMenu.class));
        player.containerMenu = player.inventoryMenu;
        player.getInventory().setItem(20, new ItemStack(Items.COBBLESTONE, 64));
        IPlayerController controller = (IPlayerController) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IPlayerController.class}, (proxy, method, args) -> {
            if (method.getName().equals("windowClick")) {
                clicks[0]++;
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
        for (int tick = 0; tick < 1000; tick++) {
            inventory.ticksSinceLastInventoryMove++;
            inventory.throwaway(true, stack -> stack.getItem() == Items.COBBLESTONE, true);
        }
        assertTrue(clicks[0] + " clicks in 1000 ticks", clicks[0] >= 4 && clicks[0] < 12);
    }
}
