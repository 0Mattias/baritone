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

import baritone.Baritone;
import baritone.api.utils.Helper;
import net.minecraft.core.BlockPos;

/**
 * For a job that goes on for hours with nobody there: "no way" can also mean that something stands in the only way that
 * no search sees, a boat or somebody else's cow. Walking into it stops after three quarters of a minute, but it can be
 * gone a little later. So the job waits and tries again, and only ends when that doesn't help for a long time
 */
final class InTheWay {

    static final int TICKS_BETWEEN = 600;
    static final int MAX_WAITS = 20;

    private final Baritone baritone;
    private BlockPos where;
    private int waits; // around there
    private int ticksLeft;

    InTheWay(Baritone baritone) {
        this.baritone = baritone;
    }

    void forget() {
        where = null;
        waits = 0;
        ticksLeft = 0;
    }

    /**
     * To be called once in every tick
     *
     * @param calcFailed What the process has been told
     * @return Whether to stand still now, and take no notice of that
     */
    boolean waits(boolean calcFailed) {
        if (calcFailed && baritone.getPathingBehavior().calcFailedAtAStep()) {
            BlockPos feet = baritone.getPlayerContext().playerFeet();
            if (where == null || where.distSqr(feet) > 64) {
                where = feet;
                waits = 0;
            }
            if (waits >= MAX_WAITS) {
                return false;
            }
            if (waits++ == 0) {
                Helper.HELPER.logDirect("Something is in the way. I'll go on trying every half a minute, for a quarter of an hour or so");
            }
            ticksLeft = TICKS_BETWEEN;
        }
        return ticksLeft > 0 && ticksLeft-- > 0;
    }
}
