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

import org.junit.Test;

import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * With nowhere to land, the flight looks again now and then, not all the time.
 */
public class LandingSearchRestTest {

    private final LandingSearchRest rest = new LandingSearchRest();

    private void foundNothingIn(int milliseconds) {
        rest.foundNothing(true, false, TimeUnit.MILLISECONDS.toNanos(milliseconds));
    }

    private int ticksUntilTheNextSearch() {
        int ticks = 0;
        while (rest.isResting(true, false)) {
            ticks++;
        }
        return ticks;
    }

    @Test
    public void searchesAtFirst() {
        assertFalse(rest.isResting(true, false));
    }

    @Test
    public void aLongSearchIsNotDoneAgainAtOnce() {
        foundNothingIn(250); // the open sea at a view distance of 8
        assertEquals("five seconds", 100, ticksUntilTheNextSearch());
        assertFalse(rest.isResting(true, false));
    }

    @Test
    public void neverMoreThanTenSeconds() {
        foundNothingIn(60_000);
        assertEquals(200, ticksUntilTheNextSearch());
    }

    @Test
    public void aSearchThatWasOverAtOnceIsDoneAgainAtOnce() {
        foundNothingIn(1);
        assertEquals(0, ticksUntilTheNextSearch());
    }

    @Test
    public void anEmergencyDoesNotWait() {
        foundNothingIn(1000);
        assertTrue(rest.isResting(true, false));
        assertFalse("near the player, with the rockets running out", rest.isResting(true, true));
        assertFalse("under a roof", rest.isResting(false, false));
    }

    @Test
    public void newTerrainEndsTheWait() {
        foundNothingIn(1000);
        assertTrue(rest.isResting(true, false));
        rest.end();
        assertFalse(rest.isResting(true, false));
    }
}
