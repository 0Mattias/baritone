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

package baritone.process.elytra;

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.event.events.PacketEvent;
import baritone.api.event.events.type.EventState;
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.IPlayerController;
import baritone.api.utils.Rotation;
import baritone.behavior.Behavior;
import baritone.behavior.LookBehavior;
import baritone.process.ElytraProcess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ClientboundBlockChangedAckPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * When a firework has to wait: for the server to answer to the last one, and for the player to finish a meal.
 */
public class FireworkWaitTest {

    /**
     * Never made with this constructor
     */
    private static final class TestPlayer extends LocalPlayer {

        private int eating = -1; // for how many ticks, -1 for not at all
        private InteractionHand hand;

        private TestPlayer() {
            super(null, null, null, null, null, false, false);
        }

        @Override
        public boolean isUsingItem() {
            return eating >= 0;
        }

        @Override
        public InteractionHand getUsedItemHand() {
            return hand;
        }

        @Override
        public int getTicksUsingItem() {
            return Math.max(eating, 0);
        }
    }

    private TestPlayer player;
    private ElytraBehavior elytra;
    private int used;

    @Before
    public void setUp() {
        TestSettings.get();
        player = TestBaritone.allocate(TestPlayer.class);
        TestBaritone.set(Entity.class, player, "position", new Vec3(0, 100, 0));
        TestBaritone.set(Entity.class, player, "deltaMovement", Vec3.ZERO);
        TestBaritone.set(Player.class, player, "inventory", new Inventory(player));
        player.getInventory().items.set(0, new ItemStack(Items.FIREWORK_ROCKET, 64));
        OptionInstance<?> sensitivity = TestBaritone.allocate(OptionInstance.class);
        TestBaritone.set(OptionInstance.class, sensitivity, "value", 0.5);
        Options options = TestBaritone.allocate(Options.class);
        TestBaritone.set(Options.class, options, "sensitivity", sensitivity);
        Minecraft mc = TestBaritone.allocate(Minecraft.class);
        TestBaritone.set(Minecraft.class, mc, "options", options);
        TestBaritone.set(Minecraft.class, mc, "gameThread", Thread.currentThread());
        IPlayerController controller = (IPlayerController) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IPlayerController.class}, (proxy, method, args) -> {
            if (!method.getName().equals("processRightClick")) {
                throw new UnsupportedOperationException(method.getName());
            }
            used++;
            return InteractionResult.SUCCESS;
        });
        IPlayerContext ctx = TestBaritone.context((proxy, method, args) -> {
            switch (method.getName()) {
                case "minecraft":
                    return mc;
                case "player":
                    return player;
                case "playerController":
                    return controller;
                case "world":
                    return null;
                case "playerRotations":
                    return new Rotation(player.getYRot(), player.getXRot());
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        Baritone baritone = TestBaritone.with(ctx);
        TestBaritone.set(Baritone.class, baritone, "lookBehavior", new LookBehavior(baritone)); // with this player
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", ctx);
        elytra = TestBaritone.allocate(ElytraBehavior.class);
        TestBaritone.set(ElytraBehavior.class, elytra, "baritone", baritone);
        TestBaritone.set(ElytraBehavior.class, elytra, "ctx", ctx);
        TestBaritone.set(ElytraBehavior.class, elytra, "process", TestBaritone.allocate(ElytraProcess.class));
    }

    /**
     * Asks for a firework that can't wait for a better moment, half a second after the last one
     */
    private int useAnother() throws Exception {
        TestBaritone.set(ElytraBehavior.class, elytra, "remainingFireworkTicks", 0);
        for (Method method : ElytraBehavior.class.getDeclaredMethods()) {
            if (method.getName().equals("tickUseFireworks")) {
                method.setAccessible(true);
                method.invoke(elytra, null, new Vec3(0, 100, 50), new Rotation(0, 0), true, true);
            }
        }
        return used;
    }

    @Test
    public void waitsForTheServerToAnswer() throws Exception {
        assertEquals(1, useAnother());
        assertEquals("the server hangs, and gets both at once", 1, useAnother());
        elytra.onReceivePacket(new PacketEvent(null, EventState.PRE, new ClientboundBlockChangedAckPacket(1)));
        assertEquals("the server said no to the first", 2, useAnother());
        assertEquals(2, useAnother());
    }

    /**
     * @param silence The ticks between two packets of the server
     * @return The ticks until the next firework goes without an answer to the last one, 1000 for never
     */
    private static int waits(int silence, double pace) {
        int left = 60;
        for (int tick = 1; tick < 1000; tick++) {
            left = ElytraBehavior.ticksToAnswer(left, tick % silence, pace);
            if (left == 0) {
                return tick;
            }
        }
        return 1000;
    }

    @Test
    public void waitsForAsLongAsTheServerHangs() {
        assertEquals("the time comes every second, but no answer", 60, waits(20, 1));
        assertEquals("the server hangs", 1000, waits(1001, 1));
        assertEquals("with a game that runs twice as fast", 60, waits(80, 2));
        assertEquals(0, ElytraBehavior.ticksToAnswer(0, 500, 1));
    }

    private boolean isEating() throws Exception {
        Method method = ElytraBehavior.class.getDeclaredMethod("isEating");
        method.setAccessible(true);
        return (Boolean) method.invoke(elytra);
    }

    @Test
    public void waitsForAMeal() throws Exception {
        assertFalse(isEating());
        player.hand = InteractionHand.MAIN_HAND;
        player.eating = 0;
        assertTrue(isEating());
        player.eating = 40; // honey, when the server is a moment late
        assertTrue(isEating());
        player.eating = 200; // that's no meal
        assertFalse(isEating());
        player.eating = 5;
        player.hand = InteractionHand.OFF_HAND; // the firework doesn't get in its way
        assertFalse(isEating());
    }
}
