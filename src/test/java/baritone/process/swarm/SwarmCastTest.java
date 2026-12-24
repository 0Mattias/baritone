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

package baritone.process.swarm;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SwarmCastTest {

    // from the shore, eyes above the water
    private static final double DOWN = 1.73;

    /**
     * Straight ahead a line goes about this far. Worked out by hand: it falls for 12 ticks and starts with 1.1 blocks a tick
     */
    @Test
    public void straightAhead() {
        assertEquals(1.1 * (1 - Math.pow(0.92, 12)) / 0.08 - 0.3, SwarmCast.reach(0, DOWN), 0.01);
    }

    @Test
    public void landsAboutWhereItShould() {
        for (int far = 3; far <= 8; far++) {
            final double pitch = SwarmCast.pitch(far, DOWN);
            assertTrue(far + ": " + pitch, pitch >= 0 && pitch < 80);
            assertEquals(far, SwarmCast.reach(pitch, DOWN), 0.5);
        }
    }

    @Test
    public void tooFarIsAsFarAsItGoes() {
        assertEquals(0, SwarmCast.pitch(30, DOWN), 0);
    }
}
