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

/**
 * How far a fishing line goes, as the game has it in {@code FishingHook}.
 */
public final class SwarmCast {

    private static final double GRAVITY = 0.03;
    private static final double DRAG = 0.92;
    // the line starts this much in front of the eyes. behind them, to be exact, whichever way one looks
    private static final double BEHIND = -0.3;
    private static final int MAX_TICKS = 100;
    private static final double STEP = 0.5;

    private SwarmCast() {}

    /**
     * How far out it comes down
     *
     * @param pitch which way to look, in degrees, positive for down as the game has it
     * @param down  how much lower the water is than the eyes
     */
    public static double reach(final double pitch, final double down) {
        final double slope = Math.max(-5, Math.min(5, Math.tan(Math.toRadians(-pitch))));
        final double speed = 0.6 / Math.sqrt(1 + slope * slope) + 0.5;
        double flat = speed;
        double up = slope * speed;
        double x = BEHIND;
        double y = 0;
        for (int i = 0; i < MAX_TICKS && y > -down; i++) {
            up -= GRAVITY;
            x += flat;
            y += up;
            flat *= DRAG;
            up *= DRAG;
        }
        return x;
    }

    /**
     * How to look for it to come down that far out, as near as that goes without looking up
     */
    public static double pitch(final double far, final double down) {
        double best = 0;
        for (double pitch = 0; pitch < 80; pitch += STEP) {
            if (Math.abs(reach(pitch, down) - far) < Math.abs(reach(best, down) - far)) {
                best = pitch;
            }
        }
        return best;
    }
}
