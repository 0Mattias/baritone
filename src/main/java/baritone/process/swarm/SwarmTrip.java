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
 * A journey to a place further off than a bot can see. Baritone's own elytra pathfinder does the flying in between. This
 * takes off, asks it for a route, lets it fly, and takes over again near the end.
 */
final class SwarmTrip {

    enum Do {
        /**
         * Fly at {@link #at}, or circle there
         */
        FLY,
        /**
         * The same, while the pathfinder looks for a route
         */
        FLY_MEANWHILE,
        /**
         * The pathfinder flies
         */
        ROUTE,
        /**
         * On the ground where this was going
         */
        ARRIVED,
        /**
         * It won't get there, see {@link #problem}
         */
        FAILED
    }

    // from here on in under open sky it flies by itself. the pathfinder starts to look for a place to land at 96
    private static final double NEAR = 100;
    // having been near, a bot that circles or got pushed away needs no new route until it's this far off
    private static final double STILL_NEAR = 250;
    // the pathfinder lands within this of where it was going, or it had another reason to land
    private static final double LANDED_NEAR = 150;
    private static final double CLIMB = 30;
    private static final double CLIMB_UNDER_ROOF = 12;
    // in the air for this long before it asks for a route, so that the route starts clear of the ground
    private static final int TAKE_OFF_TICKS = 20;
    // the pathfinder gives up on a search by itself after 10 seconds, and doesn't say so
    private static final int SEARCH_TICKS = 300;
    private static final int RETRY_TICKS = 40;
    private static final int TRIES = 3;
    // two minutes without getting any nearer. a way round a mountain can lead away from the goal for a while
    private static final int PATIENCE_TICKS = 2400;
    private static final double PROGRESS = 32;

    final Vec3 to;
    private final boolean land;
    private final boolean anyRoute;
    /**
     * For {@link Do#FLY}
     */
    Vec3 at;
    String problem;
    /**
     * For the planner, in one word
     */
    String stage = "up";
    private Vec3 start;
    private long glidingSince = Long.MIN_VALUE;
    private long asked = Long.MIN_VALUE;
    private int tries;
    private int knocks;
    private boolean routed;
    private boolean near;
    private boolean arrived;
    private double nearest = Double.POSITIVE_INFINITY;
    private long nearestAt;

    /**
     * @param land whether to come down at the end, instead of circling there
     */
    SwarmTrip(final Vec3 to, final boolean land) {
        this(to, land, false);
    }

    /**
     * @param anyRoute whether a route that is there already will do, wherever it leads
     */
    SwarmTrip(final Vec3 to, final boolean land, final boolean anyRoute) {
        this.to = to;
        this.land = land;
        this.anyRoute = anyRoute;
    }

    boolean goesTo(final Vec3 to, final boolean land) {
        return this.land == land && flat(this.to, to) < 1 && Math.abs(this.to.y - to.y) < 1;
    }

    Do tick(final SwarmBot.Body body, final long now) {
        final Vec3 pos = body.position();
        final boolean roof = body.place().roof;
        final double left = flat(pos, this.to);
        final SwarmBot.Route route = body.route();
        if (this.arrived) {
            if (!body.gliding() && left < LANDED_NEAR) {
                return Do.ARRIVED;
            }
            this.arrived = false; // somebody took it away from there
            this.routed = false;
        }
        if (left < this.nearest - PROGRESS) {
            this.nearest = left;
            this.nearestAt = now;
            this.tries = 0;
        }
        if (!body.gliding()) {
            return this.notGliding(body, route, left, roof);
        }
        if (this.glidingSince == Long.MIN_VALUE) {
            this.glidingSince = now;
        }
        if (!roof && !this.land && left < (this.near ? STILL_NEAR : NEAR)) {
            this.near = true;
            this.routed = false;
            return this.fly(Do.FLY, "there", this.to);
        }
        this.near = false;
        if (this.asked == Long.MIN_VALUE && route != SwarmBot.Route.NONE) {
            if (!this.anyRoute) {
                return this.fly(Do.FLY, "search", pos); // it leads to where the bot was going before. that drops it
            }
            this.asked = now;
        }
        switch (route) {
            case NONE:
                if (this.start == null) {
                    this.start = pos; // was in the air already
                    this.glidingSince = now - TAKE_OFF_TICKS;
                }
                if (now - this.glidingSince < TAKE_OFF_TICKS) {
                    return this.fly(Do.FLY, "up", this.start.add(0, roof ? CLIMB_UNDER_ROOF : CLIMB, 0));
                }
                if (this.asked != Long.MIN_VALUE && now - this.asked < RETRY_TICKS) {
                    return this.fly(Do.FLY, "search", this.at);
                }
                if (this.tries == TRIES) {
                    return this.fail("finds no way there");
                }
                this.tries++;
                this.asked = now;
                this.nearestAt = Math.max(this.nearestAt, now);
                this.at = pos;
                final String refused = body.findRoute(this.to);
                return refused != null ? this.fail(refused) : this.fly(Do.FLY_MEANWHILE, "search", pos);
            case SEARCHING:
                if (now - this.asked > SEARCH_TICKS) {
                    this.asked = now;
                    return this.fly(Do.FLY, "search", this.at == null ? pos : this.at); // that drops the search
                }
                return this.fly(Do.FLY_MEANWHILE, "search", this.at == null ? pos : this.at);
            default:
                if (now - this.nearestAt > PATIENCE_TICKS) {
                    return this.fail("gets no nearer");
                }
                this.routed = true;
                this.stage = route == SwarmBot.Route.LANDING ? "down" : "way";
                return Do.ROUTE;
        }
    }

    private Do notGliding(final SwarmBot.Body body, final SwarmBot.Route route, final double left, final boolean roof) {
        this.glidingSince = Long.MIN_VALUE;
        if (route == SwarmBot.Route.LANDING) {
            return Do.ROUTE; // it sits down, and says when it's done
        }
        if (this.routed && body.onGround()) {
            this.routed = false;
            if (this.land && left < LANDED_NEAR) {
                this.arrived = true;
                this.stage = "down";
                return Do.ARRIVED;
            }
            if (route == SwarmBot.Route.NONE) {
                return this.fail("had to land on the way");
            }
            if (++this.knocks == TRIES) {
                return this.fail("keeps coming down on the way");
            }
            this.start = null;
        }
        if (this.start == null || body.onGround()) {
            this.start = body.position();
        }
        return this.fly(Do.FLY, "up", this.start.add(0, roof ? CLIMB_UNDER_ROOF : CLIMB, 0));
    }

    private Do fly(final Do how, final String stage, final Vec3 at) {
        this.stage = stage;
        this.at = at;
        return how;
    }

    private Do fail(final String why) {
        this.problem = why;
        return Do.FAILED;
    }

    private static double flat(final Vec3 a, final Vec3 b) {
        return Math.sqrt((a.x - b.x) * (a.x - b.x) + (a.z - b.z) * (a.z - b.z));
    }
}
