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

import java.util.Arrays;
import java.util.concurrent.TimeUnit;

/**
 * How long to wait after a search for a landing spot that found none, before the next one. The same terrain gives the
 * same answer, and over an ocean a search is a quarter of a second of work for the game thread or more. That was done
 * over and over for as long as the flight circled there.
 * <p>
 * The longer the search took the longer the wait, so that looking costs no more than about a twentieth of the time. One
 * that was over at once, because it began in a place too tight to spread out from, is tried again at once, from
 * wherever the flight is by then.
 */
public final class LandingSearchRest {

    private static final int MAX_TICKS = 200;
    private static final long NANOS_PER_TICK_OF_REST = TimeUnit.MILLISECONDS.toNanos(50) / 20;

    // ticks left, for each kind of search. they start in different places and look at different ground, so that one of
    // them found nothing says nothing about the others
    private final int[] ticks = new int[4];

    private static int kind(boolean useHeightmap, boolean nearPlayer) {
        return (useHeightmap ? 1 : 0) + (nearPlayer ? 2 : 0);
    }

    /**
     * @param nanos How long the search took, all its ticks together
     */
    public void foundNothing(boolean useHeightmap, boolean nearPlayer, long nanos) {
        this.ticks[kind(useHeightmap, nearPlayer)] = (int) Math.min(MAX_TICKS, nanos / NANOS_PER_TICK_OF_REST);
    }

    /**
     * To be asked once a tick
     */
    public boolean isResting(boolean useHeightmap, boolean nearPlayer) {
        final int kind = kind(useHeightmap, nearPlayer);
        if (this.ticks[kind] == 0) {
            return false;
        }
        this.ticks[kind]--;
        return true;
    }

    /**
     * There may be something to find now
     */
    public void end() {
        Arrays.fill(this.ticks, 0);
    }
}
