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

package baritone.pathing.movement;

import org.junit.Test;

import static org.junit.Assert.assertTrue;

/**
 * Out of a ditch of water with farmland beside it. The ground there is at 0.9375, the water at 8/9 and the bottom at 0
 */
public class ClimbOutOfDitchTest {

    private static final double SOIL = 0.9375;
    private static final double WATER = 8 / 9D;

    /**
     * How far he comes down onto the soil, by the game's own numbers, or -1 if he never gets out. As recorded in the game:
     * with jump held from the bottom he goes 0.035, 0.098, 0.183, 0.287, 0.404, 0.534, 0.874 up to 1.786
     */
    private static double comesDown(double y, double up, boolean softly) {
        double top = 0;
        for (int tick = 0; tick < 200; tick++) {
            boolean inWater = y < WATER;
            boolean jump = !softly || Movement.needsJumpToClimbOut(1 - y);
            boolean push = !softly || Movement.mayPushToClimbOut(1 - y, up);
            if (inWater) {
                up += jump ? 0.04 : 0;
                double before = y;
                y = Math.max(0, y + up);
                up = up * 0.8 - 0.005;
                if (push && y < SOIL && before + up + 0.6 >= 1) {
                    up = 0.3;
                }
            } else {
                if (up < 0 && y + up <= SOIL && y >= SOIL) {
                    return top - SOIL;
                }
                y += up;
                up = (up - 0.08) * 0.98;
            }
            top = Math.max(top, y);
        }
        return -1;
    }

    @Test
    public void asItWas() {
        assertTrue(comesDown(0, 0, false) > 0.6);
    }

    @Test
    public void doesNotHopHighEnoughToTrample() {
        for (double y = 0; y < WATER; y += 0.01) {
            for (double up = -0.4; up <= 0.1; up += 0.05) {
                double fall = comesDown(y, up, true);
                assertTrue("gets out from " + y + " at " + up, fall >= 0);
                assertTrue("comes down " + fall + " from " + y + " at " + up, fall < 0.5);
            }
        }
    }
}
