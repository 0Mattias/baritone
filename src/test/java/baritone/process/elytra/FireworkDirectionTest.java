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
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.IPlayerController;
import baritone.api.utils.Rotation;
import baritone.behavior.LookBehavior;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

/**
 * A firework goes off in the direction we fly in, not where the camera points, and the camera stays where it is.
 */
public class FireworkDirectionTest {

    private static final Rotation CAMERA = new Rotation(90, 35);

    private LocalPlayer player;
    private ElytraBehavior elytra;
    private Rotation used; // where the player looked when the firework went off
    private RuntimeException failure;

    @Before
    public void setUp() {
        TestSettings.get();
        player = TestBaritone.allocate(LocalPlayer.class);
        player.setYRot(CAMERA.getYaw());
        player.setXRot(CAMERA.getPitch());
        OptionInstance<?> sensitivity = TestBaritone.allocate(OptionInstance.class);
        TestBaritone.set(OptionInstance.class, sensitivity, "value", 0.5);
        Options options = TestBaritone.allocate(Options.class);
        TestBaritone.set(Options.class, options, "sensitivity", sensitivity);
        Minecraft mc = TestBaritone.allocate(Minecraft.class);
        TestBaritone.set(Minecraft.class, mc, "options", options);
        IPlayerController controller = (IPlayerController) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IPlayerController.class}, (proxy, method, args) -> {
            if (!method.getName().equals("processRightClick")) {
                throw new UnsupportedOperationException(method.getName());
            }
            assertSame(player, args[0]);
            assertEquals(InteractionHand.MAIN_HAND, args[2]);
            used = new Rotation(player.getYRot(), player.getXRot());
            if (failure != null) {
                throw failure;
            }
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
        elytra = TestBaritone.allocate(ElytraBehavior.class);
        TestBaritone.set(ElytraBehavior.class, elytra, "baritone", baritone);
        TestBaritone.set(ElytraBehavior.class, elytra, "ctx", ctx);
    }

    private void useFirework(Rotation flight) throws Throwable {
        Method method = ElytraBehavior.class.getDeclaredMethod("useFirework", Rotation.class, InteractionHand.class);
        method.setAccessible(true);
        try {
            method.invoke(elytra, flight, InteractionHand.MAIN_HAND);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private void assertCameraStays() {
        assertEquals(CAMERA.getYaw(), player.getYRot(), 0);
        assertEquals(CAMERA.getPitch(), player.getXRot(), 0);
    }

    @Test
    public void goesOffTheWayWeFly() throws Throwable {
        for (Rotation flight : new Rotation[]{new Rotation(-30, -12), new Rotation(120, 40), new Rotation(90, -45)}) {
            used = null;
            useFirework(flight);
            assertNotNull("not used", used);
            // as close as a mouse gets to it, a step is 0.15 degrees
            assertEquals(flight.getYaw(), used.getYaw(), 0.1);
            assertEquals(flight.getPitch(), used.getPitch(), 0.1);
            assertCameraStays();
        }
    }

    @Test
    public void theCameraStaysWhenItFails() throws Throwable {
        failure = new IllegalStateException("no connection");
        try {
            useFirework(new Rotation(-30, -12));
            fail("nothing thrown");
        } catch (IllegalStateException e) {
            assertSame(failure, e);
        }
        assertNotNull(used);
        assertCameraStays();
    }
}
