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
    // under open sky the pathfinder gets a bot that is this far above whatever is below it, with nothing in the way for this
    // far ahead. it glides on from where it takes over, about level and with no firework while it's fast enough, and what
    // rises in front of it then is what it hits
    private static final double CLEAR_BELOW = 48;
    private static final double CLEAR_AHEAD = 160;
    private static final double CLEAR_UNDER_WAY = 20;
    private static final double CLEAR_STEP = 16;
    private static final int CLEAR_EVERY = 5;
    // it doesn't get any clearer than that. and the pathfinder takes nobody from above the world
    private static final int CLIMB_TICKS = 600;
    private static final double HIGHEST = 256;
    // nor in a cave or under a wide ledge, where it has got no higher for this long and there is something this close above it
    private static final int HELD_TICKS = 60;
    private static final double HELD_BELOW = 8;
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
    // a minute on the same few blocks of ground
    private static final int STUCK_TICKS = 1200;
    private static final double STUCK_NEAR = 4;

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
    private long climbingSince = Long.MIN_VALUE;
    private double highest;
    private long highestAt;
    private boolean highEnough;
    private Vec3 stuckAt;
    private long stuckSince;
    private long asked = Long.MIN_VALUE;
    private int tries;
    private int knocks;
    private boolean handedOver;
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
        // circling while it waits for a route gets it nearer now and then, but nowhere
        final boolean onTheWay = route == SwarmBot.Route.READY || route == SwarmBot.Route.LANDING;
        if (left < this.nearest - PROGRESS && (onTheWay || this.nearest == Double.POSITIVE_INFINITY)) {
            this.nearest = left;
            this.nearestAt = now;
            this.tries = 0;
        }
        if (!body.gliding()) {
            return this.notGliding(body, now, route, left, roof);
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
                if (!roof && this.climbs(body, now)) {
                    return this.fly(Do.FLY, "up", new Vec3(this.start.x, pos.y + CLIMB, this.start.z));
                }
                this.climbingSince = Long.MIN_VALUE;
                this.handedOver = false;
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
                // it went round and sank a little since it asked
                if (!roof && !this.handedOver && route == SwarmBot.Route.READY && this.climbs(body, now)) {
                    return this.fly(Do.FLY_MEANWHILE, "search", new Vec3(this.start.x, pos.y + CLIMB, this.start.z));
                }
                this.climbingSince = Long.MIN_VALUE;
                this.highEnough = false;
                this.handedOver = true;
                this.routed = true;
                this.stage = route == SwarmBot.Route.LANDING ? "down" : "way";
                return Do.ROUTE;
        }
    }

    /**
     * Whether it has to get higher before the pathfinder can have it
     */
    private boolean climbs(final SwarmBot.Body body, final long now) {
        final Vec3 pos = body.position();
        if (this.climbingSince == Long.MIN_VALUE) {
            this.climbingSince = now;
            this.start = pos; // up from here
            this.highest = Double.NEGATIVE_INFINITY;
        }
        if (pos.y > this.highest + 1) {
            this.highest = pos.y;
            this.highestAt = now;
        }
        final long climbing = now - this.climbingSince;
        this.highEnough |= climbing >= CLIMB_TICKS || now - this.highestAt >= HELD_TICKS && body.touches(pos, new Vec3(0, HELD_BELOW, 0));
        if (this.highEnough || pos.y >= HIGHEST) {
            return false; // and not once more when the route is there
        }
        return climbing % CLEAR_EVERY != 0 || !this.isClear(body, pos);
    }

    private boolean isClear(final SwarmBot.Body body, final Vec3 pos) {
        if (body.touches(pos, new Vec3(0, -CLEAR_BELOW, 0))) {
            return false;
        }
        final double far = Math.min(CLEAR_AHEAD, flat(pos, this.to));
        final Vec3 way = SwarmPilot.unit(new Vec3(this.to.x - pos.x, 0, this.to.z - pos.z));
        for (double gone = 0; gone < far; gone += CLEAR_STEP) {
            // all that is between the two corners, so in short pieces
            if (body.touches(pos.add(way.scale(gone)), way.scale(Math.min(CLEAR_STEP, far - gone)).add(0, -CLEAR_UNDER_WAY, 0))) {
                return false;
            }
        }
        return true;
    }

    private Do notGliding(final SwarmBot.Body body, final long now, final SwarmBot.Route route, final double left, final boolean roof) {
        this.glidingSince = Long.MIN_VALUE;
        this.climbingSince = Long.MIN_VALUE;
        this.highEnough = false;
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
        if (this.stuckAt == null || body.position().distanceTo(this.stuckAt) > STUCK_NEAR) {
            this.stuckAt = body.position();
            this.stuckSince = now;
        }
        if (now - this.stuckSince > STUCK_TICKS) {
            return this.fail("can't take off here");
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
