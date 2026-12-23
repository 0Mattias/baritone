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
import static org.junit.Assert.assertTrue;

/**
 * The server sends another player's place every tick or every second tick, in no fixed order: about six in ten came one tick
 * after the last in the flights recorded on December 22. So neither may be taken for granted. A version that took it for every
 * second tick saw a player at half its speed, and touched the runner in 5 of 10 flights instead of 20 of 20
 */
public class SwarmSightTest {

    private static final double SPEED = 1.7;

    private static void sees(final int... ticks) {
        final SwarmSight sight = new SwarmSight(0);
        for (final int tick : ticks) {
            assertTrue(sight.see(new Vec3(SPEED * tick, 100, 0), tick));
        }
        assertEquals(SPEED, sight.fix().vel.x, 1e-9);
        assertEquals(ticks[ticks.length - 1], sight.fix().time);
    }

    @Test
    public void theSpeedIsRightHoweverOftenPlacesCome() {
        sees(0, 1, 2, 3, 4, 5, 6);
        sees(0, 2, 4, 6);
        sees(0, 1, 2, 4, 5, 7, 8);
        sees(0, 3, 4, 6, 9);
    }

    /**
     * Over a network a place can show up later or sooner than its turn. Going by the last two alone, that looked like anything
     * from half the speed to twice as much
     */
    @Test
    public void theSpeedStaysAboutRightWhenPlacesComeUnevenly() {
        final int[] sent = {0, 1, 2, 4, 5, 6, 8, 9, 10, 12, 13, 14, 16, 17, 18, 20, 21, 22, 24};
        final int[] late = {0, 1, 1, 0, 1, 1, 0, 0, 1, 0, 1, 1, 0, 1, 1, 0, 0, 1, 0};
        final SwarmSight sight = new SwarmSight(0);
        for (int i = 0; i < sent.length; i++) {
            assertTrue(sight.see(new Vec3(SPEED * sent[i], 100, 0), sent[i] + late[i]));
            if (sent[i] >= 8) {
                assertEquals(SPEED, sight.fix().vel.x, SPEED * 0.15);
            }
        }
    }

    @Test
    public void aTurnShowsAtOnce() {
        final SwarmSight sight = new SwarmSight(0);
        for (int tick = 0; tick <= 8; tick++) {
            sight.see(new Vec3(SPEED * tick, 100, 0), tick);
        }
        for (int tick = 1; tick <= 2; tick++) {
            sight.see(new Vec3(SPEED * 8, 100, SPEED * tick), 8 + tick);
        }
        assertEquals(0, sight.fix().vel.x, 1e-9);
        assertEquals(SPEED, sight.fix().vel.z, 1e-9);
    }
}
