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

package baritone.process;

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.Settings;
import baritone.api.utils.IPlayerContext;
import baritone.behavior.Behavior;
import baritone.process.elytra.ElytraBehavior;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Method;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * What the player has on them for an elytra flight, and what that lets the flight do.
 */
public class ElytraGearTest {

    /**
     * Never made with this constructor
     */
    private static final class TestPlayer extends LocalPlayer {

        private ItemStack chest;

        private TestPlayer() {
            super(null, null, null, null, null, false, false);
        }

        @Override
        public ItemStack getItemBySlot(EquipmentSlot slot) {
            return slot == EquipmentSlot.CHEST ? chest : super.getItemBySlot(slot);
        }
    }

    private Settings settings;
    private Consumer<Component> logger;
    private boolean allowInventory;
    private TestPlayer player;
    private ElytraProcess process;
    private ElytraBehavior behavior;

    @Before
    public void setUp() {
        settings = TestSettings.get();
        logger = settings.logger.value;
        settings.logger.value = message -> {};
        allowInventory = settings.allowInventory.value;
        settings.allowInventory.value = false;
        // chat goes through Minecraft.execute, which does it right away on the thread of the game
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", Thread.currentThread());

        player = TestBaritone.allocate(TestPlayer.class);
        TestBaritone.set(Player.class, player, "inventory", new Inventory(player));
        player.chest = new ItemStack(Items.ELYTRA);
        IPlayerContext ctx = TestBaritone.context((proxy, method, args) -> {
            if (method.getName().equals("player")) {
                return player;
            }
            throw new UnsupportedOperationException(method.getName());
        });
        Baritone baritone = TestBaritone.with(ctx);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", ctx);
        process = (ElytraProcess) ElytraProcess.create(baritone);
        behavior = TestBaritone.allocate(ElytraBehavior.class);
        TestBaritone.set(ElytraBehavior.class, behavior, "baritone", baritone);
        TestBaritone.set(ElytraBehavior.class, behavior, "ctx", ctx);
    }

    @After
    public void restore() {
        settings.logger.value = logger;
        settings.allowInventory.value = allowInventory;
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", null);
    }

    private static Object call(Class<?> declaring, Object object, String name) throws Exception {
        Method method = declaring.getDeclaredMethod(name);
        method.setAccessible(true);
        return method.invoke(object);
    }

    private boolean landsForSafety() throws Exception {
        return (Boolean) call(ElytraProcess.class, process, "shouldLandForSafety");
    }

    private InteractionHand fireworkIn() throws Exception {
        return (InteractionHand) call(ElytraBehavior.class, behavior, "selectFirework");
    }

    private static ItemStack fireworks(int count) {
        return new ItemStack(Items.FIREWORK_ROCKET, count);
    }

    @Test
    public void fireworksThatCannotBeTakenOutDoNotCount() throws Exception {
        player.getInventory().items.set(0, fireworks(6));
        player.getInventory().items.set(20, fireworks(64));
        assertFalse(landsForSafety());
        player.getInventory().items.set(0, fireworks(5));
        assertTrue("flies on until there are none on the hotbar", landsForSafety());
        settings.allowInventory.value = true;
        assertFalse("the ones in the inventory get to the hotbar", landsForSafety());
    }

    @Test
    public void fireworksInTheOffHandAreUsed() throws Exception {
        player.getInventory().items.set(1, new ItemStack(Items.DIAMOND_PICKAXE));
        player.getInventory().offhand.set(0, fireworks(64));
        assertFalse(landsForSafety());
        assertEquals(InteractionHand.OFF_HAND, fireworkIn());
        player.getInventory().items.set(3, fireworks(4));
        assertEquals("the hotbar goes first", InteractionHand.MAIN_HAND, fireworkIn());
        assertEquals(3, player.getInventory().selected);
    }

    @Test
    public void whatIsInTheWayOfTheFireworksIsNotUsed() throws Exception {
        settings.allowInventory.value = true;
        player.getInventory().items.set(7, new ItemStack(Items.ENDER_PEARL, 16));
        player.getInventory().items.set(20, fireworks(64));
        // the inventory was only just touched, so the swap has to wait
        assertNull(fireworkIn());
        // used until then, if there are any
        player.getInventory().offhand.set(0, fireworks(1));
        player.getInventory().items.set(0, new ItemStack(Items.BREAD));
        for (int i = 1; i < 7; i++) {
            player.getInventory().items.set(i, new ItemStack(Items.BREAD));
        }
        player.getInventory().items.set(8, new ItemStack(Items.BREAD));
        assertEquals(InteractionHand.OFF_HAND, fireworkIn());
    }
}
