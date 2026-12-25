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

import net.minecraft.world.phys.Vec3;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class GlideBrakeTest {

    private static final Vec3 DOWN = new Vec3(0.05, -0.9987, 0);
    private static final Vec3 LEVEL = new Vec3(1, 0, 0);

    // nose down until it's too fast for the height, level from there on. the speed it touches the ground at
    private static double touchdown(final double height, final double motionY, final int ticksBoosted) {
        double y = height;
        Vec3 motion = new Vec3(0, motionY, 0);
        for (int i = 0; i < 1000; i++) {
            final boolean brake = ElytraBehavior.isFallingTooFast(motion.y, y, i <= ticksBoosted);
            motion = ElytraBehavior.step(motion, brake ? LEVEL : DOWN, brake ? 0 : 87);
            if (y + motion.y <= 0) {
                return motion.y;
            }
            y += motion.y;
            if (i < ticksBoosted) {
                motion = ElytraBehavior.boost(motion, brake ? LEVEL : DOWN);
            }
        }
        return 0;
    }

    @Test
    public void testPullsUpInTime() {
        for (double height = 2; height <= 100; height += 0.7) {
            for (int boosted : new int[]{0, 10, 25, 50}) {
                final double speed = touchdown(height, 0, boosted);
                assertTrue("from " + height + " with " + boosted + " ticks of firework it touches down at " + speed, speed > -0.5);
            }
        }
    }

    @Test
    public void testLeavesASlowGlideAlone() {
        assertFalse(ElytraBehavior.isFallingTooFast(-0.35, 0, false));
        assertFalse(ElytraBehavior.isFallingTooFast(-0.8, 12, false));
        assertTrue(ElytraBehavior.isFallingTooFast(-0.8, 4, false));
    }
}
