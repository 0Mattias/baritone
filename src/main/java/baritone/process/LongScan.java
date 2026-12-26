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

package baritone.process;

import java.util.concurrent.TimeUnit;

/**
 * When to look at every chunk around, for blocks of which the nearest may not be mined. With a rare ore that is a quarter
 * to half a second of work every time, so it isn't done on the game's thread, and not in one go after the other. One for
 * each thing that is looked for
 */
final class LongScan {

    private static final long REST = TimeUnit.SECONDS.toNanos(5); // what has been found stays known meanwhile

    private volatile boolean due;
    private volatile boolean putOff;
    private volatile long restsUntil = System.nanoTime();

    /**
     * @param onGameThread Whether the game stands still meanwhile. Then it is left to the next look around, see {@link #isDue}
     */
    boolean mayStart(boolean onGameThread) {
        if (onGameThread) {
            due = true;
            return false;
        }
        if (due || System.nanoTime() - restsUntil >= 0) {
            return true;
        }
        putOff = true;
        return false;
    }

    void ended() {
        putOff = false;
        restsUntil = System.nanoTime() + REST;
    }

    /**
     * Whether there has only been a look at what's nearest so far. That there's nothing doesn't say much then
     */
    boolean isDue() {
        return due;
    }

    /**
     * Whether there would have been one since the last, but for the rest in between. Then there can be more than is known
     */
    boolean isPutOff() {
        return putOff;
    }

    /**
     * To be called when a look at what's nearest was enough
     */
    void notNeeded() {
        putOff = false;
    }

    /**
     * For when there's nothing left to do meanwhile
     */
    void hurry() {
        due = true;
    }

    /**
     * To be called once there's been a look around on another thread, also when it went wrong
     */
    void lookedAround() {
        due = false;
    }
}
