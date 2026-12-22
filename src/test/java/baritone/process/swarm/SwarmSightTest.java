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
 * How often the server sends another player's place isn't known for sure: every second tick by the look of the game's code,
 * every tick by the look of the first recorded flights. So neither may be taken for granted. A version that did take it for
 * every second tick saw a player at half its speed, and touched the runner in 5 of 10 flights instead of 20 of 20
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
}
