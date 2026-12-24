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

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * One bot of a swarm: takes the planner's lines, says what to do on this tick, and has lines to send back. It sees the game
 * only through {@link Body}, so it can be flown without one.
 */
public final class SwarmBot {

    public static final int VERSION = 1;

    /**
     * The player, as far as this needs to know
     */
    public interface Body extends SwarmAir.Blocks {

        Vec3 position();

        /**
         * The movement made in the last tick
         */
        Vec3 motion();

        /**
         * Yaw and pitch
         */
        float[] rotation();

        float health();

        boolean gliding();

        boolean onGround();

        /**
         * Whether a firework is pushing right now
         */
        boolean boosted();

        /**
         * Fireworks left that can boost
         */
        int fireworks();

        /**
         * Durability left on the elytra that is worn, 0 without one and 1 on one that is worn out
         */
        int elytra();

        List<Other> others();

        /**
         * How high the ground is that somebody falling from here would land on, or {@code NaN} if that would be lava, water,
         * the void or land that isn't loaded. From inside of a block that's more than the height asked from: nobody falls
         * from there
         */
        double dryGround(Vec3 from);

        SwarmPlace place();

        /**
         * How far Baritone's own elytra pathfinder is with what {@link #findRoute} asked for
         */
        Route route();

        /**
         * Asks the pathfinder for a route to a place however far off. It has one once {@link #route} says so, and loses it on
         * the first tick on which the bot has {@link Hands#OWN}
         *
         * @return why it can't be asked, or {@code null}
         */
        String findRoute(Vec3 to);

        /**
         * Tells the pathfinder, which has a route, to land at the nearest place that it finds safe
         */
        void landByRoute();

        /**
         * The points of the route that are still ahead, from the nearest on
         */
        List<Vec3> routeAhead();
    }

    public enum Route {
        NONE,
        SEARCHING,
        READY,
        /**
         * The pathfinder is coming down, or on the ground and not done yet
         */
        LANDING
    }

    /**
     * Who flies on a tick
     */
    public enum Hands {
        /**
         * This bot, and a route that there was is of no use any more
         */
        OWN,
        /**
         * This bot, while the pathfinder looks for a route
         */
        MEANWHILE,
        /**
         * The pathfinder. The rest of the {@link Move} means nothing
         */
        ROUTE
    }

    /**
     * Another player that the client knows of
     */
    public static final class Other {

        public final String name;
        /**
         * The last place the server sent
         */
        public final Vec3 at;
        public final boolean gliding;
        public final boolean inReach;

        public Other(final String name, final Vec3 at, final boolean gliding, final boolean inReach) {
            this.name = name;
            this.at = at;
            this.gliding = gliding;
            this.inReach = inReach;
        }
    }

    /**
     * What to do on this tick
     */
    public static final class Move {
        public Hands hands = Hands.OWN;
        /**
         * Where to look, one block long, or {@code null} to leave that alone
         */
        public Vec3 look;
        public boolean jump;
        public boolean firework;
        /**
         * The name of a player to hit
         */
        public String hit;
        /**
         * Nothing left to do: landed, and no order
         */
        public boolean done;
    }

    // the planner reads a position every other tick, which is how often the server sends the other players' places as well
    private static final int REPORT_TICKS = 2;
    private static final int FIREWORK_COOLDOWN_TICKS = 10;
    // a player can't be hurt again for half a second
    private static final int HIT_COOLDOWN_TICKS = 13;
    // the server judges reach by where the player is by then, so a hit can miss. a fist is ready again after this
    private static final int MISS_COOLDOWN_TICKS = 5;
    // waiting for the next thing to do needs no speed, only enough to stay up
    private static final double WAITING_SPEED = 0.9;
    private static final double CLIMB_BLOCKS = 8;
    // the game corrects its clock by a tick or two now and then. further back than this it's another clock
    private static final long CLOCK_BACK_TICKS = 20;
    // landing: down in a circle around a dry spot to here, and then nearly level until it touches, still in that circle.
    // straight on from here it would take up to 180 blocks
    private static final double FLARE_HEIGHT = 10;
    private static final double GROUND_SEARCH = 48;
    private static final double LANDING_RADIUS = 14;
    // a glide takes about this many ticks to turn to where it looks
    private static final double TURN_TICKS = 8;
    // all the ground this far around the spot has to be dry, looked at every few blocks. not wider, or an island won't do
    private static final int SPOT_RADIUS = 24;
    private static final int SPOT_STEP = 4;
    // spots are looked for in rings, one ring a tick, out to about as far as a client has land
    private static final int SEARCH_STEP = 12;
    private static final int SEARCH_RINGS = 14;
    private static final int SEARCH_WAYS = 16;
    // each ring at its own height first, for what a glide gets to, and then higher and higher, as far as the fireworks go
    private static final int SEARCH_CLIMB = 15;
    private static final int SEARCH_CLIMBS = 6;
    private static final int CLIMB_PER_FIREWORK = 25;
    // on the way to a spot, not lower than this over what isn't dry
    private static final double CROSSING_HEIGHT = 16;

    // the game counts how far a glide has fallen while it sinks faster than half a block a tick, and the first touch with the
    // ground hurts for all of it, however lightly. one tick slower than that and the count starts over. the server has its own
    // idea of how fast this is, so be clearly slower, and for two ticks
    private static final double SINK = 0.4;
    private static final int LEVEL_TICKS = 2;
    // from this much on it levels off for a moment, when there is ground this far below or below where it will be soon. until
    // then a fall costs five points of health, of twenty
    private static final double FALL_BLOCKS = 8;
    private static final double FALL_SEARCH = 16;

    // under a roof the pathfinder has this long to land, and then the bot does it without
    private static final int ROUTE_LANDING_TICKS = 1200;
    private static final double ROUTE_LANDING_AHEAD = 40;
    // orders for a journey that failed are on their way for a moment after the planner was told
    private static final int FAILED_TICKS = 40;
    private static final int ROUTE_REPORT_TICKS = 20;
    private static final int ROUTE_POINTS = 48;

    private final String name;
    private final int sightDelay;
    private final SwarmWork work;
    private final Map<String, SwarmSight> sights = new HashMap<>();
    private final List<String> out = new ArrayList<>();
    private SwarmOrder order;
    private long newest;
    private long clock = Long.MIN_VALUE;
    private Vec3 landingHeading;
    private Vec3 landingSpot;
    private int landingRing;
    private boolean landingClimb;
    private double fallen;
    private int level;
    private boolean jumped;
    private long nextFirework = Long.MIN_VALUE;
    private long nextHit = Long.MIN_VALUE;
    private SwarmPlace place;
    private boolean placeSaid;
    private SwarmTrip trip;
    private long tripFailed = Long.MIN_VALUE;
    private SwarmTrip routeLanding;
    private long routeLandingSince = Long.MIN_VALUE;
    private boolean routeShown;

    /**
     * @param sightDelay how many ticks old another player's place is when it shows up on this client
     */
    public SwarmBot(final String name, final int sightDelay) {
        this(name, sightDelay, null);
    }

    /**
     * @param ground for work on foot, or {@code null} for a bot that only flies
     */
    public SwarmBot(final String name, final int sightDelay, final SwarmWork.Ground ground) {
        this.name = name;
        this.sightDelay = sightDelay;
        this.work = ground == null ? null : new SwarmWork(ground, line -> {
            line.addProperty("bot", this.name);
            line.addProperty("t", this.clock);
            this.out.add(line.toString());
        });
    }

    /**
     * To be called when a connection opens. A planner that was restarted counts its orders from the start again.
     */
    public void connected() {
        this.newest = 0;
        this.out.clear();
        this.placeSaid = false;
        final JsonObject hello = this.line("hello");
        hello.addProperty("v", VERSION);
        hello.addProperty("name", this.name);
        final JsonArray can = new JsonArray();
        can.add("fly");
        can.add("meet");
        can.add("glide");
        can.add("land");
        can.add("travel");
        if (this.work != null) {
            this.work.connected();
            can.add("halt");
            can.add("go");
            can.add("build");
            can.add("farm");
            can.add("fish");
            can.add("take");
            can.add("put");
            can.add("look");
        }
        hello.add("can", can);
        this.out.add(hello.toString());
    }

    /**
     * Whether there is an order to fly, or a landing to finish
     */
    public boolean busy() {
        return this.order != null;
    }

    /**
     * Whether it works on something on foot, or isn't rid of that yet
     */
    public boolean working() {
        return this.work != null && this.work.busy();
    }

    /**
     * What it is doing, in a few words
     */
    public String doing() {
        if (this.order == null) {
            final String working = this.work == null ? null : this.work.doing();
            return working == null ? "waiting for the planner" : working;
        }
        switch (this.order.kind) {
            case FLY:
                return "getting into place";
            case MEET:
                return "going for " + this.order.other;
            case GLIDE:
                return "gliding";
            case TRAVEL:
                return "travelling";
            default:
                return "landing";
        }
    }

    /**
     * Takes a line from the planner. One that can't be read is skipped, and so is one of a kind that this doesn't know.
     *
     * @return whether it could be read
     */
    public boolean hear(final String text, final long now) {
        try {
            final JsonObject line = JsonParser.parseString(text).getAsJsonObject();
            final String kind = line.get("k").getAsString();
            if (!"order".equals(kind) && !"look".equals(kind) || !this.name.equals(line.get("bot").getAsString())) {
                return true;
            }
            if ("look".equals(kind)) {
                if (this.work != null) {
                    line.get("id").getAsLong();
                    line.getAsJsonObject("what").get("at").getAsString();
                    this.work.ask(line);
                }
                return true;
            }
            final SwarmTask task = this.work == null ? null : SwarmTask.read(line);
            final SwarmOrder read = SwarmOrder.read(line);
            if (read.n <= this.newest) {
                return true;
            }
            this.newest = read.n;
            if (task != null) {
                if (this.order != null && this.order.kind != SwarmOrder.Kind.LAND) {
                    this.order = SwarmOrder.land(read.n); // the work waits until it's down
                }
                this.work.hear(task, read.until);
                return true;
            }
            if (this.work != null) {
                this.work.drop(); // whatever this order is, it ends the one before
            }
            if (read.kind == SwarmOrder.Kind.UNKNOWN) {
                this.cannot(read.n, "don't know how", now);
                return true;
            }
            if (read.kind == SwarmOrder.Kind.LAND && this.order == null) {
                return true; // nothing to come down from
            }
            this.order = read;
            return true;
        } catch (RuntimeException e) { // gson throws a different one for everything that can be wrong
            return false;
        }
    }

    /**
     * Our hit reached another player
     */
    public void touched(final String other, final long now) {
        this.nextHit = now + HIT_COOLDOWN_TICKS;
        final JsonObject touch = this.line("touch");
        touch.addProperty("t", now);
        touch.addProperty("other", other);
        this.out.add(touch.toString());
    }

    /**
     * Drops the order without landing, because the player or another process wants the controls
     */
    public void stop(final String why, final long now) {
        this.order = null;
        this.trip = null;
        this.landingHeading = null;
        if (this.work != null) {
            this.work.drop();
        }
        final JsonObject bye = this.line("bye");
        bye.addProperty("t", now);
        bye.addProperty("why", why);
        this.out.add(bye.toString());
    }

    /**
     * To be called once a tick, with or without an order: the planner needs to know about a bot before it can give it one
     */
    public Move tick(final Body body, final long now) {
        final Move move = this.flyTick(body, now);
        if (this.work != null) {
            final String problem = this.work.tick(this.order == null, this.newest, now);
            if (problem != null) {
                this.cannot(this.newest, problem, now);
            }
        }
        return move;
    }

    private Move flyTick(final Body body, final long now) {
        if (now + CLOCK_BACK_TICKS < this.clock) {
            // a proxy can move a player to another server without a disconnect. what was to happen at some tick never would
            this.nextFirework = Long.MIN_VALUE;
            this.nextHit = Long.MIN_VALUE;
            this.sights.clear();
            this.trip = null;
            this.tripFailed = Long.MIN_VALUE;
            this.routeLandingSince = Long.MIN_VALUE;
            if (this.order != null) {
                this.order = SwarmOrder.land(this.order.n); // until the planner has a new one
            }
            if (this.work != null) {
                this.work.drop();
            }
        }
        this.clock = now;
        this.where(body, now);
        this.look(body, now);
        this.fall(body);
        if (Math.floorMod(now, REPORT_TICKS) == 0) {
            this.report(body, now);
        }
        final Move move = new Move();
        if (this.order == null) {
            this.jumped = false;
            move.done = true;
            return move;
        }
        if (now > this.order.until) {
            // the planner is gone. nobody keeps flying because of that
            this.order = SwarmOrder.land(this.order.n);
        }
        if (this.order.kind == SwarmOrder.Kind.TRAVEL) {
            this.travel(body, now, move);
        } else if (this.tripFailed == Long.MIN_VALUE || now - this.tripFailed >= FAILED_TICKS) {
            this.trip = null;
            this.tripFailed = Long.MIN_VALUE;
        }
        if (this.order == null || this.order.kind == SwarmOrder.Kind.TRAVEL) {
            this.landingHeading = null; // travel has said what to do
        } else if (this.order.kind == SwarmOrder.Kind.LAND) {
            if (!this.landUnderRoof(body, now, move)) {
                this.land(body, now, move);
            }
        } else {
            this.landingHeading = null;
            this.fly(body, now, move, this.order);
        }
        if (this.order == null || this.order.kind != SwarmOrder.Kind.LAND) {
            this.routeLandingSince = Long.MIN_VALUE;
        }
        this.jumped = move.jump;
        if (move.hands == Hands.ROUTE ? Math.floorMod(now, ROUTE_REPORT_TICKS) == 0 : this.routeShown) {
            this.showRoute(body, now, move.hands == Hands.ROUTE);
        }
        return move;
    }

    /**
     * Another server or dimension. The numbers in the order mean another place there, and nobody seen before is around
     */
    private void where(final Body body, final long now) {
        final SwarmPlace place = body.place();
        if (!place.isSame(this.place)) {
            if (this.place != null) {
                this.sights.clear();
                this.trip = null;
                this.placeSaid = false;
                if (this.order != null) {
                    this.order = SwarmOrder.land(this.order.n);
                }
                if (this.work != null) {
                    this.work.drop();
                }
            }
            this.place = place;
        }
        if (!this.placeSaid) {
            this.placeSaid = true;
            final JsonObject where = this.line("where");
            where.addProperty("t", now);
            where.addProperty("server", place.server);
            where.addProperty("dim", place.dimension);
            where.addProperty("roof", place.roof);
            this.out.add(where.toString());
        }
    }

    /**
     * One tick of a journey. Afterwards there is no order when it's over, and one to land when it can't go on
     */
    private void travel(final Body body, final long now, final Move move) {
        final SwarmOrder order = this.order;
        final boolean land = order.land || body.place().roof; // there is no circling in a cave
        final boolean same = this.trip != null && this.trip.goesTo(order.told.at, land);
        if (same && this.tripFailed != Long.MIN_VALUE && now - this.tripFailed < FAILED_TICKS) {
            this.giveUp(body, move);
            return;
        }
        if (!same || this.tripFailed != Long.MIN_VALUE) {
            this.trip = new SwarmTrip(order.told.at, land);
            this.tripFailed = Long.MIN_VALUE;
        }
        if (order.dimension != null && !order.dimension.equals(body.place().dimension)) {
            this.trip.problem = "is in another dimension";
        }
        final SwarmTrip.Do what = this.trip.problem != null ? SwarmTrip.Do.FAILED : this.trip.tick(body, now);
        switch (what) {
            case ARRIVED:
                this.order = null;
                move.done = true;
                return;
            case FAILED:
                this.tripFailed = now;
                this.trip.stage = "failed";
                this.cannot(order.n, this.trip.problem, now);
                this.giveUp(body, move);
                return;
            case ROUTE:
                move.hands = Hands.ROUTE;
                return;
            default:
                this.fly(body, now, move, order.waitingAt(this.trip.at, now));
                move.hands = what == SwarmTrip.Do.FLY_MEANWHILE ? Hands.MEANWHILE : Hands.OWN;
        }
    }

    private void giveUp(final Body body, final Move move) {
        this.order = body.gliding() ? SwarmOrder.land(this.order.n) : null;
        move.done = this.order == null;
    }

    /**
     * In a cave a dry spot is not enough, there has to be a way down to it. Baritone's own flights find both, so they land
     * there.
     *
     * @return false when this bot has to do it by itself
     */
    private boolean landUnderRoof(final Body body, final long now, final Move move) {
        if (!body.place().roof || now - ROUTE_LANDING_TICKS > this.routeLandingSince && this.routeLandingSince != Long.MIN_VALUE) {
            return false;
        }
        if (!body.gliding()) {
            if (body.route() == Route.LANDING) {
                move.hands = Hands.ROUTE; // sitting down
                return true;
            }
            return false;
        }
        if (this.routeLandingSince == Long.MIN_VALUE) {
            this.routeLandingSince = now;
            final Vec3 ahead = SwarmPilot.unit(new Vec3(body.motion().x, 0, body.motion().z)).scale(ROUTE_LANDING_AHEAD);
            this.routeLanding = new SwarmTrip(body.position().add(ahead), true, true);
        }
        switch (this.routeLanding.tick(body, now)) {
            case ROUTE:
                body.landByRoute();
                move.hands = Hands.ROUTE;
                return true;
            case FLY:
                this.fly(body, now, move, this.order.waitingAt(this.routeLanding.at, now));
                return true;
            case FLY_MEANWHILE:
                this.fly(body, now, move, this.order.waitingAt(this.routeLanding.at, now));
                move.hands = Hands.MEANWHILE;
                return true;
            default:
                this.routeLandingSince = now - ROUTE_LANDING_TICKS - 1; // not again
                return false;
        }
    }

    /**
     * The lines to send since the last call
     */
    public List<String> lines() {
        final List<String> lines = new ArrayList<>(this.out);
        this.out.clear();
        return lines;
    }

    private void fly(final Body body, final long now, final Move move, final SwarmOrder order) {
        if (!body.gliding()) {
            // one that is worn out keeps its last point of durability, and doesn't glide
            if (body.elytra() <= 1 || body.fireworks() == 0) {
                this.cannot(order.n, body.elytra() == 0 ? "no elytra on" : body.elytra() == 1 ? "elytra worn out" : "no fireworks", now);
                this.order = null;
                move.done = true;
                return;
            }
            // the game starts a glide when jump is pressed in the air, not while it's held. one that is put into the air while it
            // jumps, by a teleport for instance, would hold on to it and fall all the way down. so let go after every tick
            move.jump = !this.jumped && (body.onGround() || body.motion().y < 0);
            return;
        }
        final SwarmSight sight = order.kind == SwarmOrder.Kind.MEET ? this.sights.get(order.other) : null;
        final Vec3 steered = SwarmPilot.steer(body.position(), order, sight == null ? null : sight.fix(), now);
        final boolean waiting = order.kind == SwarmOrder.Kind.FLY && order.told.vel.length() < 0.3;
        final Vec3 pos = body.position();
        final Vec3 motion = body.motion();
        final boolean canFire = !body.boosted() && now >= this.nextFirework && body.fireworks() > 0;
        move.firework = canFire && order.kind != SwarmOrder.Kind.GLIDE && (!waiting
                || Math.sqrt(motion.x * motion.x + motion.z * motion.z) < WAITING_SPEED
                || order.told.at.y > pos.y + CLIMB_BLOCKS);
        final Vec3 wanted = this.fallen > FALL_BLOCKS && this.nearGround(body) ? SwarmAir.level(motion, steered, body.boosted() || move.firework, SINK) : steered;
        move.look = SwarmAir.avoid(pos, motion, wanted, body.boosted() || move.firework, body);
        if (canFire && !move.firework) {
            // too slow or too low to glide clear of everything, a firework may still do it
            final int gliding = SwarmAir.clearTicks(pos, motion, move.look, false, body);
            if (gliding < SwarmAir.LOOKAHEAD_TICKS) {
                final Vec3 look = SwarmAir.avoid(pos, motion, wanted, true, body);
                if (SwarmAir.clearTicks(pos, motion, look, true, body) > gliding) {
                    move.firework = true;
                    move.look = look;
                }
            }
        }
        if (move.firework) {
            this.nextFirework = now + FIREWORK_COOLDOWN_TICKS;
        }

        if (order.kind == SwarmOrder.Kind.MEET && now >= this.nextHit) {
            for (final Other other : body.others()) {
                if (other.inReach && other.name.equals(order.other)) {
                    move.hit = other.name;
                    this.nextHit = now + MISS_COOLDOWN_TICKS;
                }
            }
        }
    }

    /**
     * Counts the fall the way the game does, a little more strictly
     */
    private void fall(final Body body) {
        final double sink = -body.motion().y;
        this.level = sink < SINK ? this.level + 1 : 0;
        if (this.level >= LEVEL_TICKS || body.onGround()) {
            this.fallen = 0;
        } else if (sink > 0) {
            this.fallen += sink;
        }
    }

    private boolean nearGround(final Body body) {
        final Vec3 down = new Vec3(0, -FALL_SEARCH, 0);
        final Vec3 ahead = new Vec3(body.motion().x, 0, body.motion().z).scale(SwarmAir.LOOKAHEAD_TICKS);
        return body.touches(body.position(), down) || body.touches(body.position().add(ahead), down);
    }

    private void land(final Body body, final long now, final Move move) {
        if (body.onGround() || !body.gliding()) {
            // falling without a glide is out of our hands from here on
            this.order = null;
            this.landingHeading = null;
            this.landingSpot = null;
            move.done = true;
            return;
        }
        final Vec3 pos = body.position();
        final Vec3 motion = body.motion();
        if (this.landingHeading == null) {
            this.landingHeading = SwarmPilot.unit(new Vec3(motion.x, 0, motion.z));
            this.landingSpot = null;
            this.landingRing = 0;
            this.landingClimb = false;
        }
        if (this.landingSpot == null) {
            this.landingSpot = this.findSpot(body, pos);
        }
        double height = 0;
        while (height < GROUND_SEARCH && !body.touches(pos.subtract(0, height + 1, 0))) {
            height++;
        }
        if (this.landingSpot == null) {
            this.cross(body, now, move, this.landingHeading, height < CROSSING_HEIGHT ? 0.5 : 0);
            return;
        }
        final Vec3 off = new Vec3(pos.x - this.landingSpot.x, 0, pos.z - this.landingSpot.z);
        if (off.length() > SPOT_RADIUS) {
            final double climb = this.landingClimb && pos.y < this.landingSpot.y ? 1 : height < CROSSING_HEIGHT ? 0.5 : 0;
            this.cross(body, now, move, SwarmPilot.unit(off.scale(-1)), climb);
            return;
        }
        // round the spot the way it is flying already, and a little ahead on the circle, because a glide turns late
        final Vec3 out = SwarmPilot.unit(off);
        final Vec3 left = new Vec3(-out.z, 0, out.x);
        final double side = motion.dot(left) < 0 ? -1 : 1;
        final double flat = Math.sqrt(motion.x * motion.x + motion.z * motion.z);
        final double ahead = Math.min(1.2, flat / LANDING_RADIUS * TURN_TICKS);
        final double in = Math.max(-1, Math.min(1, (off.length() - LANDING_RADIUS) / LANDING_RADIUS)) + ahead;
        final Vec3 round = SwarmPilot.unit(left.scale(side).add(out.scale(-in)));
        // pulling up a little while there's speed to lose, and level to sink the rest
        final double climb = height > FLARE_HEIGHT ? -0.35 : motion.length() > 0.7 ? 0.1 : 0;
        // walls count, the ground doesn't: that is where this is going
        final SwarmAir.Blocks walls = (feet, way) -> body.touches(new Vec3(feet.x, Math.max(feet.y, pos.y + 0.5), feet.z), new Vec3(way.x, 0, way.z));
        move.look = SwarmAir.avoid(pos, motion, SwarmPilot.unit(round.add(0, climb, 0)), body.boosted(), walls);
    }

    /**
     * On over what can't be landed on, with fireworks for as long as there are any
     */
    private void cross(final Body body, final long now, final Move move, final Vec3 way, final double climb) {
        final Vec3 pos = body.position();
        final Vec3 motion = body.motion();
        final boolean canFire = !body.boosted() && now >= this.nextFirework && body.fireworks() > 0;
        move.firework = canFire && (climb > 0 || Math.sqrt(motion.x * motion.x + motion.z * motion.z) < WAITING_SPEED);
        final boolean boosted = body.boosted() || move.firework;
        move.look = SwarmAir.avoid(pos, motion, SwarmPilot.unit(way.add(0, boosted ? climb : 0, 0)), boosted, body);
        if (move.firework) {
            this.nextFirework = now + FIREWORK_COOLDOWN_TICKS;
        }
    }

    /**
     * One ring of the search for the nearest dry spot, or {@code null}. Its height is the one to go there at
     */
    private Vec3 findSpot(final Body body, final Vec3 pos) {
        final double r = this.landingRing * SEARCH_STEP;
        final int ways = this.landingRing == 0 ? 1 : SEARCH_WAYS;
        this.landingRing = (this.landingRing + 1) % SEARCH_RINGS;
        final double heading = Math.atan2(this.landingHeading.z, this.landingHeading.x);
        for (int climb = 0; climb <= SEARCH_CLIMBS && climb * SEARCH_CLIMB <= body.fireworks() * CLIMB_PER_FIREWORK; climb++) {
            if (climb > 0 && body.touches(pos, new Vec3(0, climb * SEARCH_CLIMB, 0))) {
                break;
            }
            final Vec3 from = pos.add(0, climb * SEARCH_CLIMB, 0);
            for (int i = 0; i < ways; i++) {
                // straight ahead first, then further and further to either side
                final double angle = heading + (i % 2 == 0 ? -1 : 1) * ((i + 1) / 2) * 2 * Math.PI / SEARCH_WAYS;
                final Vec3 spot = from.add(r * Math.cos(angle), 0, r * Math.sin(angle));
                // the cheap ones first: this can be a hundred spots a tick, and all the ground around one is thousands of blocks
                if (body.dryGround(spot) <= spot.y && this.isOpen(body, from, spot) && this.isDry(body, spot)) {
                    this.landingClimb = climb > 0;
                    return spot;
                }
            }
        }
        return null;
    }

    /**
     * Whether nobody who comes down around here from the height of this spot gets into something that isn't dry. Rock that
     * reaches up to that height is in the way, but it's no ground: a glide only slides off it
     */
    private boolean isDry(final Body body, final Vec3 spot) {
        for (int x = -SPOT_RADIUS; x <= SPOT_RADIUS; x += SPOT_STEP) {
            for (int z = -SPOT_RADIUS; z <= SPOT_RADIUS; z += SPOT_STEP) {
                if (x * x + z * z <= SPOT_RADIUS * SPOT_RADIUS && Double.isNaN(body.dryGround(spot.add(x, 0, z)))) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Whether nothing stands between here and a spot at the same height
     */
    private boolean isOpen(final Body body, final Vec3 from, final Vec3 spot) {
        final Vec3 way = spot.subtract(from);
        final int steps = (int) Math.ceil(way.length());
        for (int i = 1; i <= steps; i++) {
            if (body.touches(from.add(way.scale((double) i / steps)))) {
                return false;
            }
        }
        return true;
    }

    private void look(final Body body, final long now) {
        for (final Other other : body.others()) {
            if (this.sights.computeIfAbsent(other.name, x -> new SwarmSight(this.sightDelay)).see(other.at, now)) {
                final SwarmFix fix = this.sights.get(other.name).fix();
                final JsonObject saw = this.line("saw");
                saw.addProperty("t", fix.time);
                saw.addProperty("other", other.name);
                saw.add("p", vec(fix.at));
                saw.addProperty("gliding", other.gliding);
                this.out.add(saw.toString());
            }
        }
    }

    private void report(final Body body, final long now) {
        final JsonObject state = this.line("state");
        state.addProperty("t", now);
        state.add("p", vec(body.position()));
        state.add("v", vec(body.motion()));
        final JsonArray look = new JsonArray();
        for (final float angle : body.rotation()) {
            look.add(Math.round(angle * 100) / 100.0);
        }
        state.add("look", look);
        state.addProperty("hp", body.health());
        state.addProperty("gliding", body.gliding());
        state.addProperty("rockets", body.fireworks());
        state.addProperty("wing", body.elytra());
        state.addProperty("order", this.newest);
        if (this.trip != null) {
            state.addProperty("trip", this.trip.stage);
        }
        this.out.add(state.toString());
    }

    /**
     * For whoever watches the planner. Nobody steers by it
     */
    private void showRoute(final Body body, final long now, final boolean there) {
        this.routeShown = there;
        final JsonObject route = this.line("route");
        route.addProperty("t", now);
        final JsonArray at = new JsonArray();
        final List<Vec3> ahead = there ? body.routeAhead() : new ArrayList<>();
        final int points = Math.min(ahead.size(), ROUTE_POINTS);
        for (int i = 0; i < points; i++) {
            at.add(vec(ahead.get(points == 1 ? 0 : i * (ahead.size() - 1) / (points - 1))));
        }
        route.add("at", at);
        this.out.add(route.toString());
    }

    private void cannot(final long n, final String why, final long now) {
        final JsonObject cannot = this.line("cannot");
        cannot.addProperty("t", now);
        cannot.addProperty("n", n);
        cannot.addProperty("why", why);
        this.out.add(cannot.toString());
    }

    private JsonObject line(final String kind) {
        final JsonObject line = new JsonObject();
        line.addProperty("k", kind);
        line.addProperty("bot", this.name);
        return line;
    }

    private static JsonArray vec(final Vec3 v) {
        final JsonArray a = new JsonArray();
        for (final double d : new double[]{v.x, v.y, v.z}) {
            a.add(Math.round(d * 1000) / 1000.0);
        }
        return a;
    }
}
