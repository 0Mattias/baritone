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

/**
 * Windows that a click has asked for and that aren't there yet. A server that is behind sends them long after nobody wants
 * them any more, one for each click, and one that stays open keeps everything else from the inventory
 */
final class LateWindows {

    // in ticks. a server can be some seconds behind
    private static final int WAIT = 100;

    private int asked;
    private int ticks;

    void click() {
        this.asked++;
        this.ticks = WAIT;
    }

    void came() {
        this.asked--;
        this.ticks = WAIT;
        if (this.asked <= 0) {
            this.none();
        }
    }

    void none() {
        this.asked = 0;
        this.ticks = 0;
    }

    /**
     * Once a tick while nobody wants them
     *
     * @return whether one may still come, or did in this tick
     */
    boolean mayCome() {
        if (this.ticks == 0) {
            return false;
        }
        if (--this.ticks == 0) {
            this.none();
        }
        return true;
    }

    boolean isOver() {
        return this.ticks == 0;
    }
}
