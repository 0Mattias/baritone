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

/**
 * Keeps a direct flight out of walls. There is no path here: a player that is being chased is somewhere else before the
 * path to it is found. So this flies the next half second ahead, and when that hits something it takes the direction
 * nearest to the wanted one that doesn't.
 */
public final class SwarmAir {

    @FunctionalInterface
    public interface Blocks {
        /**
         * Whether a player gliding with its feet at this position touches a block, or nearly does, anywhere on this way.
         * The way is along one axis
         */
        boolean touches(Vec3 feet, Vec3 way);

        default boolean touches(final Vec3 feet) {
            return this.touches(feet, Vec3.ZERO);
        }

        /**
         * The same for the movement of one tick. The game doesn't move a player straight there, but up or down first, then
         * along the longer of x and z, then along the other. At firework speed that corner is up to a block off the straight
         * line, further than the clearance
         */
        default boolean touchesMoving(final Vec3 feet, final Vec3 move) {
            final Vec3 x = new Vec3(move.x, 0, 0);
            final Vec3 z = new Vec3(0, 0, move.z);
            final boolean zFirst = Math.abs(move.x) < Math.abs(move.z);
            final Vec3 level = feet.add(0, move.y, 0);
            return this.touches(feet, new Vec3(0, move.y, 0))
                    || this.touches(level, zFirst ? z : x)
                    || this.touches(level.add(zFirst ? z : x), zFirst ? x : z);
        }
    }

    static final int LOOKAHEAD_TICKS = 10;
    // how much further than the wanted direction the next ring of directions is, and how many there are on a ring
    private static final double RING_STEP = Math.toRadians(10);
    private static final int RINGS = 17;
    private static final int RING_DIRECTIONS = 12;

    private SwarmAir() {}

    /**
     * One tick of gliding with this look, from the player's movement in the last tick to the next one
     */
    public static Vec3 glide(final Vec3 motion, final Vec3 look, final boolean boosted) {
        double x = motion.x;
        double y = motion.y;
        double z = motion.z;
        final double lookFlat = Math.sqrt(look.x * look.x + look.z * look.z);
        final double flat = Math.sqrt(x * x + z * z);
        final double lift = 1 - look.y * look.y;
        y += -0.08 + lift * 0.06;
        if (lookFlat > 1e-6) {
            if (y < 0) {
                final double s = y * -0.1 * lift;
                y += s;
                x += look.x * s / lookFlat;
                z += look.z * s / lookFlat;
            }
            if (look.y > 0) {
                final double s = flat * look.y * 0.04;
                y += s * 3.2;
                x -= look.x * s / lookFlat;
                z -= look.z * s / lookFlat;
            }
            x += (look.x / lookFlat * flat - x) * 0.1;
            z += (look.z / lookFlat * flat - z) * 0.1;
        }
        final Vec3 glided = new Vec3(x * 0.99, y * 0.98, z * 0.99);
        return boosted ? glided.scale(0.5).add(look.scale(0.1 + 1.5 * 0.5)) : glided;
    }

    /**
     * The look nearest to the wanted one, and never below it, that sinks slower than this on the next tick. The steepest
     * climb that is tried comes back when none does
     */
    static Vec3 level(final Vec3 motion, final Vec3 wanted, final boolean boosted, final double sink) {
        final boolean down = Math.abs(wanted.y) > 0.99;
        final Vec3 way = SwarmPilot.unit(down ? new Vec3(motion.x, 0, motion.z) : new Vec3(wanted.x, 0, wanted.z));
        Vec3 look = wanted;
        for (double y = Math.max(wanted.y, -0.9); y < 0.7 && glide(motion, look, boosted).y < -sink; y += 0.05) {
            look = SwarmPilot.unit(new Vec3(way.x * Math.sqrt(1 - y * y), y, way.z * Math.sqrt(1 - y * y)));
        }
        return look;
    }

    /**
     * For how many of the next ticks a flight that holds this look touches nothing. When it's touching something already,
     * the ticks that it does count for nothing, so that the quickest way off is the best.
     */
    static int clearTicks(final Vec3 from, final Vec3 motion, final Vec3 look, final boolean boosted, final Blocks blocks) {
        return clearTicks(from, motion, look, boosted, blocks, blocks.touches(from), -1);
    }

    /**
     * @param longest stops looking when it can't be more than this any more. there are up to 204 directions to look in
     */
    private static int clearTicks(final Vec3 from, final Vec3 motion, final Vec3 look, final boolean boosted, final Blocks blocks, final boolean stuck, final int longest) {
        int clear = 0;
        Vec3 pos = from;
        Vec3 move = motion;
        for (int tick = 0; tick < LOOKAHEAD_TICKS && clear + LOOKAHEAD_TICKS - tick > longest; tick++) {
            move = glide(move, look, boosted);
            if (!blocks.touchesMoving(pos, move)) {
                clear++;
            } else if (!stuck) {
                return clear;
            }
            pos = pos.add(move);
        }
        return clear;
    }

    /**
     * The wanted look if it stays clear, else the nearest one that does, else the one that stays clear longest
     */
    public static Vec3 avoid(final Vec3 from, final Vec3 motion, final Vec3 wanted, final boolean boosted, final Blocks blocks) {
        Vec3 best = wanted;
        final boolean stuck = blocks.touches(from);
        int longest = clearTicks(from, motion, wanted, boosted, blocks, stuck, -1);
        if (longest == LOOKAHEAD_TICKS) {
            return wanted;
        }
        // two directions square to the wanted one, the first of them level
        final Vec3 side = SwarmPilot.unit(Math.abs(wanted.y) > 0.999 ? new Vec3(1, 0, 0) : new Vec3(-wanted.z, 0, wanted.x));
        final Vec3 up = side.cross(wanted);
        for (int ring = 1; ring <= RINGS; ring++) {
            final double off = ring * RING_STEP;
            for (int i = 0; i < RING_DIRECTIONS; i++) {
                final double around = i * 2 * Math.PI / RING_DIRECTIONS;
                final Vec3 look = wanted.scale(Math.cos(off))
                        .add(side.scale(Math.sin(off) * Math.cos(around)))
                        .add(up.scale(Math.sin(off) * Math.sin(around)));
                final int ticks = clearTicks(from, motion, look, boosted, blocks, stuck, longest);
                if (ticks > longest) {
                    longest = ticks;
                    best = look;
                }
            }
            if (longest == LOOKAHEAD_TICKS) {
                break;
            }
        }
        return best;
    }
}
