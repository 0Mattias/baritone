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

import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.utils.Rotation;
import baritone.api.utils.RotationUtils;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.junit.Test;

import java.lang.reflect.Method;
import java.util.Random;

import static org.junit.Assert.assertEquals;

/**
 * The flight is planned with our own copy of what the game does to a gliding player in a tick. Here the game does it itself
 */
public class ElytraFlightTest {

    /**
     * Never made with this constructor
     */
    private static final class Glider extends LocalPlayer {

        private Glider() {
            super(null, null, null, null, null, net.minecraft.world.entity.player.Input.EMPTY, false, null);
        }

        @Override
        protected double getEffectiveGravity() {
            return 0.08; // what the attribute says for everybody
        }
    }

    @Test
    public void aGlideIsTheGamesOwn() throws Exception {
        TestSettings.get();
        Method game = LivingEntity.class.getDeclaredMethod("updateFallFlyingMovement", Vec3.class);
        game.setAccessible(true);
        Method ours = ElytraBehavior.class.getDeclaredMethod("step", Vec3.class, Vec3.class, float.class);
        ours.setAccessible(true);
        Glider player = TestBaritone.allocate(Glider.class);
        Random random = new Random(4);
        for (int flight = 0; flight < 2000; flight++) {
            Vec3 theirs = new Vec3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian());
            Vec3 mine = theirs;
            float yaw = random.nextFloat() * 360 - 180;
            float pitch = random.nextFloat() * 178 - 89; // straight up or down has no direction
            for (int tick = 0; tick < 20; tick++) {
                yaw += random.nextFloat() * 40 - 20;
                pitch = Math.max(-89, Math.min(89, pitch + random.nextFloat() * 40 - 20));
                player.setYRot(yaw);
                player.setXRot(pitch);
                theirs = (Vec3) game.invoke(player, theirs);
                mine = (Vec3) ours.invoke(null, mine, RotationUtils.calcLookDirectionFromRotation(new Rotation(yaw, pitch)), pitch);
                assertEquals("flight " + flight + ", tick " + tick, 0, theirs.distanceTo(mine), 1e-3);
            }
        }
    }
}
