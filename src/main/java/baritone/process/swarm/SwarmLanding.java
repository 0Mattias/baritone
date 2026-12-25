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

import java.util.HashMap;
import java.util.Map;

/**
 * Looks for a place to land, a part of the search on each tick. First where a glide ends that lights no fireworks, in every
 * direction. A glide goes just where {@link SwarmAir#glide} says, so what it runs into on the way is known beforehand: the
 * side of a cliff, a hillside, the shore. Only when none of them ends well, what fireworks can get to.
 */
final class SwarmLanding {

    /**
     * Where to land, and how to get there
     */
    static final class Place {

        /**
         * What to circle down around, at the height to go there at, or where a glide comes to the ground
         */
        final Vec3 at;
        /**
         * How wide to circle, or 0 for a glide that ends there
         */
        final double radius;
        /**
         * The level direction to look in all the way there. {@code null} for straight to the place, with fireworks
         */
        final Vec3 way;
        /**
         * Whether the ground rises where it is going. With a way that's a hillside that it runs into, and otherwise it has to
         * climb first
         */
        final boolean up;

        private Place(final Vec3 at, final double radius, final Vec3 way, final boolean up) {
            this.at = at;
            this.radius = radius;
            this.way = way;
            this.up = up;
        }
    }

    // a circle, and all the ground this far around its middle, which has to be dry. the small one for when there's no more
    static final double WIDE_CIRCLE = 14;
    static final double SMALL_CIRCLE = 8;
    private static final int WIDE_GROUND = 24;
    private static final int SMALL_GROUND = 15;
    // it's looked at every few blocks. lava runs in streams of this width and more
    private static final int GROUND_STEP = 3;
    // about as far as a client has land
    private static final double FAR = 168;

    private static final int GLIDES = 24;
    private static final int GLIDES_A_TICK = 6;
    private static final int GLIDE_TICKS = GLIDES / GLIDES_A_TICK;
    private static final double GLIDE_STEP = 8;
    // where a glide comes to the ground all of it is looked at this far around, and it may fall this deep there. from much
    // further up it would still live, but not without harm
    private static final int TOUCH_GROUND = 4;
    private static final double TOUCH_FALL = 4;
    private static final double TOUCH_DEEPEST = 12;
    // how much further off another place may be before one of these is the better one
    private static final double SMALL_COST = 40;
    private static final double TOUCH_COST = 40;
    private static final double SLOPE_COST = 80;
    // magma or powder snow is better than lava, and than nothing. further than anything that doesn't hurt
    private static final double HURTS_COST = 1000;
    private static final int TOUCH_HURTS = 2;
    // with less room than that it takes its chance only when it has no height left to look for something better
    private static final double NARROW_COST = 40;
    private static final double NARROW_HEIGHT = 16;

    // with fireworks, spots are looked for in rings. each ring at its own height first and then higher and higher, as far as
    // the fireworks go
    private static final int RING_STEP = 12;
    private static final int RINGS = 14;
    private static final int RING_WAYS = 16;
    private static final int CLIMB = 15;
    private static final int CLIMBS = 6;
    private static final int CLIMB_PER_FIREWORK = 30;
    // a tick reads at most about this many columns of blocks for the rings
    private static final int COLUMNS_A_TICK = 400;
    // and at most about this many boxes, of a player's size
    private static final int BOXES_A_TICK = 4000;

    private final Vec3 from;
    private final Vec3 heading;
    private int tick;
    private Place best;
    private double cost = Double.POSITIVE_INFINITY;
    private int ring;
    private int highest = -1;
    private int read;
    private int boxes;
    private Vec3 patch;
    // by place and climb, from the height at which this started. the ground there is asked for many times
    private final Map<Long, Double> columns = new HashMap<>();
    // of those that were looked at for it, by place and height
    private final Map<Vec3, Boolean> hot = new HashMap<>();

    /**
     * @param heading where it looks, level, until this has found something
     */
    SwarmLanding(final Vec3 from, final Vec3 heading) {
        this.from = from;
        this.heading = heading;
    }

    /**
     * To be called once a tick
     *
     * @return {@code null} as long as nothing is found
     */
    Place search(final SwarmBot.Body body) {
        this.read = 0;
        this.boxes = 0;
        final Vec3 pos = body.position();
        if (this.tick == 0 && this.isDry(body, pos, 0, WIDE_GROUND)) {
            final Place here = new Place(pos, WIDE_CIRCLE, this.heading, false);
            if (!this.hurts(body, pos, WIDE_GROUND)) {
                return here;
            }
            this.keep(here, HURTS_COST);
        }
        if (this.tick == 0 && body.boosted()) {
            return null; // where a glide goes from here depends on when the firework is over
        }
        if (this.tick < GLIDE_TICKS) {
            // this look ends together with the last tick of the glides
            final int wait = GLIDE_TICKS - this.tick;
            for (int i = this.tick * GLIDES_A_TICK; i < (this.tick + 1) * GLIDES_A_TICK; i++) {
                this.glide(body, pos, body.motion(), wait, this.way(i, GLIDES));
            }
            this.tick++;
            return this.tick == GLIDE_TICKS ? this.best : null;
        }
        while (!this.isOver() && this.read < COLUMNS_A_TICK && this.boxes < BOXES_A_TICK) {
            final Place place = this.ring(body);
            if (place != null) {
                return place;
            }
        }
        return null;
    }

    /**
     * Whether it is looking at glides, which a firework would send somewhere else
     */
    boolean isBusyWithGlides() {
        return this.tick > 0 && this.tick < GLIDE_TICKS;
    }

    /**
     * The nearest dry ground that it has come across so far, too small to land on from where this started. Or {@code null}
     */
    Vec3 patch() {
        return this.patch;
    }

    private void seen(final Vec3 at) {
        if (this.patch == null || flat(at) < flat(this.patch)) {
            this.patch = at;
        }
    }

    private double flat(final Vec3 at) {
        final Vec3 way = at.subtract(this.from);
        return Math.sqrt(way.x * way.x + way.z * way.z);
    }

    /**
     * Whether all of it has been looked at. Then it takes a new one, from where the bot is by then
     */
    boolean isOver() {
        return this.tick == GLIDE_TICKS && this.ring >= (this.highest < 0 && this.ring > 0 ? 0 : 2 * RINGS * RING_WAYS);
    }

    /**
     * Straight ahead first, then further and further to either side
     */
    private Vec3 way(final int i, final int ways) {
        final double angle = Math.atan2(this.heading.z, this.heading.x) + (i % 2 == 0 ? -1 : 1) * ((i + 1) / 2) * 2 * Math.PI / ways;
        return new Vec3(Math.cos(angle), 0, Math.sin(angle));
    }

    /**
     * Follows one glide until it touches something, and keeps the best place on its way
     */
    private void glide(final SwarmBot.Body body, final Vec3 start, final Vec3 motion, final int wait, final Vec3 way) {
        Vec3 pos = start;
        Vec3 move = motion;
        double gone = 0;
        double next = 0;
        for (int t = 0; gone < Math.min(FAR, this.cost); t++) {
            if (t >= wait && gone >= next) {
                next = gone + GLIDE_STEP;
                if (this.ground(body, pos, 0) <= pos.y) {
                    this.seen(pos);
                }
                if (this.isDry(body, pos, 0, WIDE_GROUND)) {
                    final boolean hurts = this.hurts(body, pos, WIDE_GROUND);
                    this.keep(new Place(pos, WIDE_CIRCLE, way, false), hurts ? gone + HURTS_COST : gone);
                    if (!hurts) {
                        return;
                    }
                }
                if (gone + SMALL_COST < this.cost && this.isDry(body, pos, 0, SMALL_GROUND)) {
                    this.keep(new Place(pos, SMALL_CIRCLE, way, false), gone + SMALL_COST + (this.hurts(body, pos, SMALL_GROUND) ? HURTS_COST : 0));
                }
            }
            move = SwarmAir.glide(move, t < wait ? this.heading : way, false);
            if (body.touchesMoving(pos, move)) {
                this.touch(body, pos, move, way, gone);
                return;
            }
            pos = pos.add(move);
            gone += Math.sqrt(move.x * move.x + move.z * move.z);
            if (pos.y < this.from.y - 400) {
                return; // over the void
            }
        }
    }

    /**
     * What becomes of a glide that touches something here: it slides on a little and falls a little
     */
    private void touch(final SwarmBot.Body body, final Vec3 pos, final Vec3 move, final Vec3 way, final double gone) {
        final Vec3 ahead = SwarmPilot.unit(new Vec3(move.x, 0, move.z));
        final double here = body.dryGround(pos);
        if (!(here > pos.y - TOUCH_FALL)) {
            return;
        }
        boolean slope = false;
        boolean hurts = false;
        int room = TOUCH_GROUND;
        for (int x = -TOUCH_GROUND; x <= TOUCH_GROUND; x++) {
            for (int z = -TOUCH_GROUND; z <= TOUCH_GROUND; z++) {
                final Vec3 column = pos.add(ahead.x * 2 + x, 0.5, ahead.z * 2 + z);
                final double ground = body.dryGround(column);
                if (!(ground > pos.y - TOUCH_DEEPEST)) {
                    room = Math.min(room, Math.max(Math.abs(x), Math.abs(z)) - 1);
                }
                slope |= ground > pos.y + 0.5;
                hurts |= Math.max(Math.abs(x), Math.abs(z)) <= TOUCH_HURTS && ground <= column.y && body.hurts(new Vec3(column.x, ground, column.z));
            }
        }
        if (room == TOUCH_GROUND || room > 0 && this.from.y - pos.y < NARROW_HEIGHT) {
            this.keep(new Place(pos, 0, way, slope), gone + (slope ? SLOPE_COST : TOUCH_COST) + (TOUCH_GROUND - room) * NARROW_COST + (hurts ? HURTS_COST : 0));
        }
    }

    private void keep(final Place place, final double cost) {
        if (cost < this.cost) {
            this.cost = cost;
            this.best = place;
        }
    }

    /**
     * One place of one ring. All rings for the wide circle, and then again for the small one
     */
    private Place ring(final SwarmBot.Body body) {
        final int i = this.ring++;
        final boolean small = i >= RINGS * RING_WAYS;
        final double r = (i / RING_WAYS % RINGS + 1) * RING_STEP;
        final Vec3 way = this.way(i % RING_WAYS, RING_WAYS);
        if (this.highest < 0 && body.fireworks() > 0) {
            do {
                this.highest++;
            } while (this.highest < CLIMBS && (this.highest + 1) * CLIMB <= body.fireworks() * CLIMB_PER_FIREWORK
                    && !body.touches(this.from.add(0, this.highest * CLIMB, 0), new Vec3(0, CLIMB, 0)));
        }
        for (int climb = 0; climb <= this.highest; climb++) {
            final Vec3 up = this.from.add(0, climb * CLIMB, 0);
            final Vec3 spot = up.add(way.scale(r));
            // the cheap ones first, all the ground around one is thousands of blocks
            if (!(this.ground(body, spot, climb) <= spot.y)) {
                continue;
            }
            this.seen(spot);
            if (this.isOpen(body, up, spot) && this.isDry(body, spot, climb, small ? SMALL_GROUND : WIDE_GROUND)) {
                return new Place(spot, small ? SMALL_CIRCLE : WIDE_CIRCLE, null, climb > 0);
            }
        }
        return null;
    }

    /**
     * Whether nobody who comes down around here from this height gets into something that isn't dry. Rock that reaches up to
     * that height is in the way, but it's no ground: a glide only slides off it
     */
    private boolean isDry(final SwarmBot.Body body, final Vec3 spot, final int climb, final int radius) {
        if (!(this.ground(body, spot, climb) <= spot.y)) {
            return false;
        }
        for (int x = -radius; x <= radius; x += GROUND_STEP) {
            for (int z = -radius; z <= radius; z += GROUND_STEP) {
                if (x * x + z * z <= radius * radius && Double.isNaN(this.ground(body, spot.add(x, 0, z), climb))) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Whether some of the ground around here hurts whoever stands on it. Not all of it is looked at, so a single block may be
     * missed. Only glides choose by that: whoever needs fireworks to get to dry ground takes any
     */
    private boolean hurts(final SwarmBot.Body body, final Vec3 spot, final int radius) {
        for (int x = -radius; x <= radius; x += GROUND_STEP) {
            for (int z = -radius; z <= radius; z += GROUND_STEP) {
                final double ground = x * x + z * z <= radius * radius ? this.ground(body, spot.add(x, 0, z), 0) : Double.NaN;
                if (ground <= spot.y && this.hot.computeIfAbsent(middle(spot.add(x, 0, z), ground), body::hurts)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Vec3 middle(final Vec3 at, final double y) {
        return new Vec3((Math.floor(at.x / GROUND_STEP) + 0.5) * GROUND_STEP, y, (Math.floor(at.z / GROUND_STEP) + 0.5) * GROUND_STEP);
    }

    /**
     * {@link SwarmBot.Body#dryGround} of about this place
     */
    private double ground(final SwarmBot.Body body, final Vec3 at, final int climb) {
        final long x = Math.floorDiv((long) Math.floor(at.x), GROUND_STEP);
        final long z = Math.floorDiv((long) Math.floor(at.z), GROUND_STEP);
        final double top = this.from.y + climb * CLIMB;
        final Vec3 column = middle(at, top);
        final Double known = this.columns.computeIfAbsent((x & 0xfffffff) << 32 | (z & 0xfffffff) << 4 | climb, k -> {
            this.read++;
            return body.dryGround(column);
        });
        if (Double.isNaN(known) || known <= at.y) {
            return known;
        }
        // something is there above this height. what is below it?
        this.read++;
        return body.dryGround(new Vec3(column.x, at.y, column.z));
    }

    /**
     * Whether nothing stands between here and a spot at the same height
     */
    private boolean isOpen(final SwarmBot.Body body, final Vec3 from, final Vec3 spot) {
        final Vec3 way = spot.subtract(from);
        final int steps = (int) Math.ceil(way.length());
        for (int i = 1; i <= steps; i++) {
            this.boxes++;
            if (body.touches(from.add(way.scale((double) i / steps)))) {
                return false;
            }
        }
        return true;
    }
}
