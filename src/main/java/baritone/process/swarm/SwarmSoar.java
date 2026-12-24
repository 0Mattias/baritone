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
 * How a bot flies to a player that it is to meet, with height. A firework never pushes a player past 1.68 blocks a tick, but a
 * dive without one gets to 3. Up on fireworks and down without them is a fifth to a third faster than fireworks alone, so a
 * bot that is behind can catch up. The planner's reference for this is {@code swarm/crates/pilot/src/soar.rs}, and so are
 * the numbers.
 */
public final class SwarmSoar {

    // pitch in degrees, up on fireworks and down without
    private static final double UP = 28;
    private static final double DOWN = 33;
    // the same under a roof, where there is little height to win, and how close to the roof and to the ground it goes there
    private static final double ROOFED_UP = 19;
    private static final double ROOFED_DOWN = 29;
    private static final double ROOF_MARGIN = 10;
    private static final double ROOFED_FLOOR = 10;
    // when no dive gets there: the least height over the ground to go down from, the most over the player to climb to, and how
    // much height is enough for each block that the player is off
    private static final double LEAST_HEIGHT = 45;
    private static final double MOST_HEIGHT = 330;
    // for a sweep. higher up it would be no faster, and coming down for good takes a minute for every 250 blocks
    private static final double SWEEP_MOST_HEIGHT = 100;
    private static final double HEIGHT_PER_BLOCK = 1.2;
    // what it reckons with as its own speed over a long way
    private static final double PACE = 2.2;
    // fireworks alone are good enough when they get there within this many ticks
    private static final double SOON = 100;
    // a dive has to come this close, and close by this many blocks a tick when it gets there. once it's on its way down,
    // coming this close is still worth going on for
    private static final double MISS = 5;
    private static final double BITE = 0.65;
    private static final double STAY = 13;
    private static final double FLOOR = 14;
    // from here on in it works out what would happen for each of many ways to fly
    private static final double NEAR = 35;
    // how many ticks ahead it aims there, for each tick that the place it sees is old
    private static final double LEAD = 1;
    private static final int HOLD_TICKS = 5;
    private static final double KEEP_SPEED = 0.35;
    // behind the player and closing by less than this, it climbs for another dive
    private static final double STUCK = -0.15;
    // with less air than this from the ground to the roof it flies on fireworks alone, and this much is as good as open sky
    private static final double TIGHT = 50;
    private static final double SKY = 200;
    // with less speed than this over the ground a glide only falls
    private static final double SLOW = 0.9;

    // this near to a point that moves, it goes along with it
    private static final double JOIN = 40;

    private static final int LOST_TICKS = 40;
    private static final double[] PITCHES = {-62, -50, -42, -35, -28, -20, -12, -4, 4};
    private static final int DIVE_TICKS = 300;
    private static final int[][] RINGS = {{0, 1}, {8, 6}, {20, 8}, {45, 8}, {80, 8}};

    private SwarmSoar() {}

    /**
     * This bot, as far as the rule needs to know
     */
    public static final class Me {

        public final Vec3 at;
        public final Vec3 vel;
        public final boolean burning;
        /**
         * How far it is down to the ground, here or a little ahead, and up to a roof. Large when there is none
         */
        public final double ground;
        public final double room;

        public Me(final Vec3 at, final Vec3 vel, final boolean burning, final double ground, final double room) {
            this.at = at;
            this.vel = vel;
            this.burning = burning;
            this.ground = ground;
            this.room = room;
        }
    }

    /**
     * Where to look, and whether to leave the fireworks alone
     */
    public static final class Step {

        public final Vec3 look;
        public final boolean coast;
        // how close the best way comes, close in
        final double miss;

        Step(final Vec3 look, final boolean coast) {
            this(look, coast, 0);
        }

        private Step(final Vec3 look, final boolean coast, final double miss) {
            this.look = look;
            this.coast = coast;
            this.miss = miss;
        }
    }

    private static final class Dive {

        private double miss = Double.POSITIVE_INFINITY;
        private int ticks;
        private double bite;
        private Vec3 look;
    }

    /**
     * @param order  a {@link SwarmOrder.Kind#MEET}
     * @param eye    what we see of the player to meet ourselves, or {@code null}
     * @param steady the same, with its movement judged over a second and a half. over a network one late place makes a player
     *               look twice as fast for a moment, and a dive that starts on that ends too early
     */
    public static Step steer(final Me me, final SwarmOrder order, final SwarmFix eye, final SwarmFix steady, final long now) {
        final Step step = me.ground + me.room < TIGHT ? null : soar(me, order, eye, steady, now);
        // where there's nothing to win, and at a wall, where it would only fall: on fireworks alone
        return step == null || step.coast && flat(me.vel).length() < SLOW ? new Step(SwarmPilot.steer(me.at, order, eye, now), false) : step;
    }

    /**
     * The same way of travelling to a point that may move, and then along with it
     */
    static Step sweep(final Me me, final SwarmOrder order, final long now) {
        final Vec3 d = order.told.on(now).subtract(me.at);
        if (me.ground + me.room < TIGHT || d.length() < JOIN || flat(me.vel).length() < SLOW) {
            return new Step(SwarmPilot.steer(me.at, order, null, now), false);
        }
        return travel(me, d, order.told.vel, SWEEP_MOST_HEIGHT);
    }

    private static Step soar(final Me me, final SwarmOrder order, final SwarmFix eye, final SwarmFix steady, final long now) {
        final SwarmFix fix = newer(eye, order.told, now);
        final SwarmFix slow = newer(steady, order.told, now);
        final Vec3 d = fix.on(now).subtract(me.at);
        final Vec3 far = slow.on(now).subtract(me.at);
        final double off = d.length();
        if (off >= NEAR) {
            return travel(me, far, slow.vel, MOST_HEIGHT);
        }
        final Step step = strike(me, fix, now);
        // behind the player, and no faster: that would stay so forever. up again, for another dive
        final Vec3 way = SwarmPilot.unit(d);
        final boolean stern = way.dot(SwarmPilot.unit(fix.vel)) > 0.5;
        final boolean again = step.miss > 3 && stern && off > 3.5 && me.vel.subtract(fix.vel).dot(way) < STUCK && me.room > 30;
        return again ? travel(me, far, slow.vel, MOST_HEIGHT) : step;
    }

    /**
     * After two seconds out of sight nobody knows whether a player still goes up or down. Following one down could end in the
     * void, so from then on only its way over the ground counts
     */
    static SwarmFix lost(final SwarmFix fix, final long now) {
        return fix == null || now - fix.time <= LOST_TICKS ? fix : new SwarmFix(fix.at, flat(fix.vel), fix.time);
    }

    private static SwarmFix newer(final SwarmFix own, final SwarmFix told, final long now) {
        return own != null && (own.time >= told.time || now - own.time <= 10) ? own : told;
    }

    private static Vec3 flat(final Vec3 v) {
        return new Vec3(v.x, 0, v.z);
    }

    /**
     * This way made level, and then tipped up
     */
    private static Vec3 tip(final Vec3 way, final double degrees) {
        final double length = Math.max(Math.sqrt(way.x * way.x + way.z * way.z), 1e-9);
        final double level = Math.cos(Math.toRadians(degrees));
        return new Vec3(way.x / length * level, Math.sin(Math.toRadians(degrees)), way.z / length * level);
    }

    /**
     * Of a few dives without fireworks, each at one pitch, the one that gets there with the most speed to spare
     */
    private static Dive dive(final Me me, final Vec3 d, final Vec3 vel) {
        Dive best = new Dive();
        best.look = SwarmPilot.unit(d);
        double least = Double.POSITIVE_INFINITY;
        final double low = 3 - me.ground;
        for (final double pitch : PITCHES) {
            // where the player will be when a dive like this gets there, worked out twice
            double t = d.length() / PACE;
            for (int i = 0; i < 2; i++) {
                t = Math.min(flat(d.add(vel.scale(t))).length() / 2.3, DIVE_TICKS);
            }
            final Dive dive = new Dive();
            dive.look = tip(d.add(vel.scale(t)), pitch);
            dive.miss = d.length();
            double under = 0;
            Vec3 pos = Vec3.ZERO;
            Vec3 move = me.vel;
            Vec3 player = d;
            for (int tick = 1; tick <= DIVE_TICKS; tick++) {
                // near the end it can still turn towards the player
                final Vec3 look = player.subtract(pos).length() < 25 ? SwarmPilot.unit(player.add(vel.scale(4)).subtract(pos)) : dive.look;
                move = SwarmAir.glide(move, look, me.burning && tick < 10);
                final Vec3 before = pos;
                pos = pos.add(move);
                player = player.add(vel);
                if (pos.y < low) {
                    break;
                }
                final double gap = player.subtract(pos).length();
                under = Math.max(under, player.y - pos.y);
                if (gap < dive.miss) {
                    dive.miss = gap;
                    dive.ticks = tick;
                    dive.bite = move.subtract(vel).dot(SwarmPilot.unit(player.subtract(before)));
                } else if (gap > dive.miss + 12 || tick > 60 && gap > dive.miss + 3) {
                    break;
                }
            }
            final double cost = Math.max(dive.miss, 2) * 6 + dive.ticks * 0.3 - Math.min(dive.bite, 1.5) * 25 + Math.max(under - 3, 0) * 4;
            if (cost < least) {
                least = cost;
                best = dive;
            }
        }
        return best;
    }

    /**
     * A long way, to something that moves: up on fireworks until a dive from here gets there, and then down
     */
    private static Step travel(final Me me, final Vec3 d, final Vec3 vel, final double most) {
        final double meeting = SwarmPilot.meeting(d, vel);
        if (meeting < SOON) { // false for NaN
            return new Step(SwarmPilot.unit(d.add(vel.scale(meeting))), false); // it comes this way, or across
        }
        final Dive dive = dive(me, d, vel);
        // on its way down it stays on it, as long as that leads anywhere near
        final boolean fast = flat(me.vel).length() > 1.75 || me.vel.y < -0.35;
        if (dive.miss < MISS && (dive.bite > BITE || fast) || fast && dive.miss < STAY) {
            return new Step(dive.look, true);
        }
        final double off = flat(d).length();
        final double t = SwarmPilot.meeting(flat(d), flat(vel), PACE);
        final Vec3 way = flat(d).add(vel.scale(Math.min(Double.isNaN(t) ? 200 : t, 400)));
        // no dive gets there yet. as high as is worth it, or as the roof lets it, and then down for speed all the same
        final double height = -d.y;
        final boolean open = me.ground + me.room > SKY;
        final boolean full = open ? height > Math.min(most, LEAST_HEIGHT + HEIGHT_PER_BLOCK * off) : me.room < ROOF_MARGIN;
        final boolean deep = open ? height < 0 || me.ground < FLOOR : me.ground < ROOFED_FLOOR;
        if (!deep && (full && (!open || me.ground > LEAST_HEIGHT) || fast)) {
            return new Step(height > 0.4 * off ? dive.look : tip(way, -(open ? DOWN : ROOFED_DOWN)), true);
        }
        // up as steeply as it takes to look at somebody who is far above
        final double above = Math.toDegrees(Math.atan2(d.y, flat(way).length()));
        return new Step(tip(way, me.room < ROOF_MARGIN ? 0 : Math.max(above, open ? UP : ROOFED_UP)), false);
    }

    /**
     * The last stretch. For each of many ways to look, with a firework and without, this flies the next moments in its head and
     * takes the one that comes closest soonest
     */
    static Step strike(final Me me, final SwarmFix fix, final long now) {
        final Vec3 start = fix.at.add(fix.vel.scale((now - fix.time) * LEAD));
        final Vec3 d = start.subtract(me.at);
        final double t = SwarmPilot.meeting(d, fix.vel, Math.max(me.vel.length(), SwarmPilot.CRUISE));
        final Vec3 base = SwarmPilot.unit(d.add(fix.vel.scale(t < 60 ? t : 4))); // false for NaN
        final Vec3 side = SwarmPilot.unit(Math.abs(base.y) > 0.98 ? new Vec3(1, 0, 0) : new Vec3(-base.z, 0, base.x));
        final Vec3 up = side.cross(base);
        final int ticks = Math.max(10, Math.min(40, (int) (d.length() / 1.2) + 6));
        double least = Double.POSITIVE_INFINITY;
        Step best = new Step(base, false, Double.POSITIVE_INFINITY);
        for (final int[] ring : RINGS) {
            final double off = Math.toRadians(ring[0]);
            for (int i = 0; i < ring[1]; i++) {
                final double around = i * 2 * Math.PI / ring[1];
                final Vec3 look = base.scale(Math.cos(off))
                        .add(side.scale(Math.sin(off) * Math.cos(around)))
                        .add(up.scale(Math.sin(off) * Math.sin(around)));
                for (int c = 0; c < 2; c++) {
                    final boolean coast = c == 1;
                    double cost = Double.POSITIVE_INFINITY;
                    double miss = Double.POSITIVE_INFINITY;
                    Vec3 pos = me.at;
                    Vec3 move = me.vel;
                    Vec3 player = start;
                    for (int tick = 0; tick < ticks; tick++) {
                        final Vec3 aim = tick < HOLD_TICKS ? look
                                : SwarmPilot.unit(player.add(fix.vel.scale(Math.min(player.subtract(pos).length() / 2.5, 12))).subtract(pos));
                        // one that burns goes on burning for a while
                        move = SwarmAir.glide(move, aim, !coast || me.burning && tick < 10);
                        pos = pos.add(move);
                        player = player.add(fix.vel);
                        final double gap = player.subtract(pos).length();
                        miss = Math.min(miss, gap);
                        cost = Math.min(cost, Math.max(gap - 2, 0) + 0.12 * tick);
                    }
                    cost -= KEEP_SPEED * move.length();
                    if (cost < least) {
                        least = cost;
                        best = new Step(look, coast, miss);
                    }
                }
            }
        }
        return best;
    }
}
