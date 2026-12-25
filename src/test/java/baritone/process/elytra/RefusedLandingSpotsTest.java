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

import baritone.api.utils.BetterBlockPos;
import org.junit.Test;

import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * A landing spot that couldn't be reached is passed over, but not for ever.
 */
public class RefusedLandingSpotsTest {

    private static final BetterBlockPos SPOT = new BetterBlockPos(100, 60, -200);
    private static final BetterBlockPos OTHER = new BetterBlockPos(101, 60, -200);
    private static final long START = Long.MAX_VALUE - 5; // nanoTime may wrap around

    private final RefusedLandingSpots refused = new RefusedLandingSpots();

    private static long after(int seconds) {
        return START + TimeUnit.SECONDS.toNanos(seconds);
    }

    @Test
    public void passedOver() {
        assertFalse(refused.contains(SPOT));
        refused.refuse(SPOT, START);
        assertTrue(refused.contains(SPOT));
        assertFalse(refused.contains(OTHER));
    }

    @Test
    public void triedAgainWhenThereIsNothingElse() {
        refused.refuse(SPOT, START);
        assertTrue(refused.foundNothingElse(after(11)));
        assertFalse("still refused, with nowhere else to go", refused.contains(SPOT));
        assertFalse("none left", refused.foundNothingElse(after(30)));
    }

    @Test
    public void notAllTheTime() {
        refused.refuse(SPOT, START);
        refused.refuse(OTHER, after(8));
        assertFalse(refused.foundNothingElse(after(11)));
        assertTrue(refused.contains(SPOT));
        assertTrue(refused.contains(OTHER));
        assertTrue(refused.foundNothingElse(after(19)));
        assertFalse(refused.contains(SPOT));
        assertFalse(refused.contains(OTHER));
    }

    @Test
    public void anotherFlightKnowsNothingOfThem() {
        refused.refuse(SPOT, START);
        refused.clear();
        assertFalse(refused.contains(SPOT));
    }
}
