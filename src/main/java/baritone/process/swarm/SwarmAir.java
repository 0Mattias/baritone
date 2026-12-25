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
        final boolean stuck = blocks.touches(from);
        return nearest(wanted, LOOKAHEAD_TICKS, (look, longest) -> clearTicks(from, motion, look, boosted, blocks, stuck, longest)).look;
    }

    // a firework pushes the player about so many ticks after it's lit, until the bot knows better. the server has it at once
    static final int LATE_TICKS = 3;
    static final int NO_FIREWORK = -1;

    /**
     * A look, and how good it is
     */
    static final class Way {
        final Vec3 look;
        private final int score;

        private Way(final Vec3 look, final int score) {
            this.look = look;
            this.score = score;
        }

        boolean isClear() {
            return this.score == CLEAR;
        }

        boolean isBetterThan(final Way other) {
            return this.score > other.score;
        }
    }

    // what a look is worth that stays clear all the way, for the player and for the server's copy of it
    private static final int CLEAR = LOOKAHEAD_TICKS * 2 * LOOKAHEAD_TICKS + LOOKAHEAD_TICKS;

    /**
     * Like {@link #avoid}, and the server's copy of the player stays clear as well. The damage of a wall comes from that copy: on
     * each tick it starts where the player has just told that it is, and flies on once more. So a turn just in front of a wall is
     * clear for the player and a hit for the copy. And a firework speeds up the copy a few ticks before the player feels it.
     *
     * @param late in how many ticks a firework that is lit pushes the player, 0 when it does already, or {@link #NO_FIREWORK}
     */
    static Way fly(final Vec3 from, final Vec3 motion, final Vec3 wanted, final int late, final Blocks blocks) {
        final boolean stuck = blocks.touches(from);
        return nearest(wanted, CLEAR, (look, best) -> score(from, motion, look, late, blocks, stuck, best));
    }

    private static int score(final Vec3 from, final Vec3 motion, final Vec3 look, final int late, final Blocks blocks, final boolean stuck, final int best) {
        Vec3 pos = from;
        Vec3 move = motion;
        Vec3 copy = motion;
        int clear = 0;
        int copyClear = 0;
        boolean copyFlies = true;
        for (int tick = 0; tick < LOOKAHEAD_TICKS; tick++) {
            final int left = LOOKAHEAD_TICKS - tick;
            if ((copyFlies ? Math.min(clear, copyClear) + left : copyClear) * 2 * LOOKAHEAD_TICKS + clear + left <= best) {
                break; // it can't be the best any more
            }
            final boolean pushed = late != NO_FIREWORK && tick >= late;
            move = glide(move, look, pushed);
            copy = pushed && tick == 0 ? move : glide(copy, look, late != NO_FIREWORK);
            if (!blocks.touchesMoving(pos, move)) {
                clear++;
            } else if (!stuck) {
                break;
            }
            pos = pos.add(move);
            if (copyFlies && !blocks.touchesMoving(pos, new Vec3(copy.x, 0, copy.z))) { // a floor does it no harm
                copyClear++;
            } else if (!stuck) {
                copyFlies = false;
            }
            if (late == NO_FIREWORK || pushed) {
                copy = move;
            }
        }
        return Math.min(clear, copyClear) * 2 * LOOKAHEAD_TICKS + clear;
    }

    @FunctionalInterface
    private interface Score {
        /**
         * @param best looks no further once it can't be more than this
         */
        int of(Vec3 look, int best);
    }

    /**
     * The look nearest to the wanted one that is worth as much as one can be, else the best of all
     */
    private static Way nearest(final Vec3 wanted, final int full, final Score score) {
        Vec3 best = wanted;
        int most = score.of(wanted, -1);
        if (most == full) {
            return new Way(wanted, most);
        }
        // two directions square to the wanted one, the first of them level
        final Vec3 side = SwarmPilot.unit(Math.abs(wanted.y) > 0.999 ? new Vec3(1, 0, 0) : new Vec3(-wanted.z, 0, wanted.x));
        final Vec3 up = side.cross(wanted);
        for (int ring = 1; ring <= RINGS && most < full; ring++) {
            final double off = ring * RING_STEP;
            for (int i = 0; i < RING_DIRECTIONS; i++) {
                final double around = i * 2 * Math.PI / RING_DIRECTIONS;
                final Vec3 look = wanted.scale(Math.cos(off))
                        .add(side.scale(Math.sin(off) * Math.cos(around)))
                        .add(up.scale(Math.sin(off) * Math.sin(around)));
                final int worth = score.of(look, most);
                if (worth > most) {
                    most = worth;
                    best = look;
                }
            }
        }
        return new Way(best, most);
    }
}
