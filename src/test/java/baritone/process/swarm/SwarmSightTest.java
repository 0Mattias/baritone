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

import net.minecraft.world.phys.Vec3;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SwarmSightTest {

    private static final double SPEED = 1.7;

    /**
     * Shows a player that flies straight, on these ticks, one place further each time
     */
    private static SwarmSight shown(final int... ticks) {
        final SwarmSight sight = new SwarmSight(0);
        for (int i = 0; i < ticks.length; i++) {
            assertTrue(sight.see(new Vec3(2 * SPEED * i, 100, 0), ticks[i]));
        }
        return sight;
    }

    @Test
    public void evenPlacesGiveTheSpeed() {
        assertEquals(SPEED, shown(0, 2, 4).fix().vel.x, 1e-9);
        assertEquals(4, shown(0, 2, 4).fix().time);
    }

    @Test
    public void aLatePlaceIsNotASlowPlayer() {
        assertEquals(SPEED, shown(0, 2, 5).fix().vel.x, 1e-9);
        assertEquals(4, shown(0, 2, 5).fix().time);
        assertEquals(SPEED, shown(0, 2, 5, 6).fix().vel.x, 1e-9);
        // the first one was late already
        assertEquals(SPEED, shown(1, 2).fix().vel.x, 1e-9);
        assertEquals(SPEED, shown(1, 2, 4).fix().vel.x, 1e-9);
    }

    @Test
    public void aClockThatWasSetIsFollowed() {
        assertEquals(17, shown(0, 2, 5, 7, 9, 11, 13, 15, 17).fix().time);
        assertEquals(SPEED, shown(0, 2, 5, 7, 9, 11, 13, 15, 17).fix().vel.x, 1e-9);
    }

    @Test
    public void theSamePlaceIsNoNews() {
        final SwarmSight sight = shown(0, 2);
        assertFalse(sight.see(new Vec3(2 * SPEED, 100, 0), 3));
        assertFalse(sight.see(new Vec3(2 * SPEED, 100, 0), 4));
        assertTrue(sight.see(new Vec3(2 * SPEED, 100, 0), 12));
        assertEquals(0, sight.fix().vel.length(), 1e-9);
    }
}
