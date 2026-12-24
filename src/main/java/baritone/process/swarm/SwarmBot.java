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

        /**
         * Whether that ground hurts whoever stands on it, like magma, or what grows, burns or lies there
         *
         * @param feet as high as {@link #dryGround} says
         */
        boolean hurts(Vec3 feet);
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
    // the game corrects its clock by a tick or two now and then, which is nothing to act on
    private static final long CLOCK_CORRECTED_TICKS = 2;
    // a server that can't keep up sets it back by a second or more, again and again. further back than this it's another
    // clock. the planner draws the line at the same place
    private static final long CLOCK_BACK_TICKS = 200;
    // when it was only a packet that came late, the next one puts the clock right again by then
    private static final int CLOCK_RIGHT_TICKS = 60;
    // landing: down in a circle around a dry spot to here, and then nearly level until it touches, still in that circle.
    // straight on from here it would take up to 180 blocks
    private static final double FLARE_HEIGHT = 10;
    private static final double GROUND_SEARCH = 48;
    // a glide takes about this many ticks to turn to where it looks
    private static final double TURN_TICKS = 8;
    // it goes round the spot once it's this near to the circle. before that it's on its way, and must be getting nearer
    private static final double CIRCLE_NEAR = 10;
    private static final double MISSED_BY = 32;
    // a glide that ends on a hillside slows down from here on
    private static final double TOUCH_NEAR = 16;
    // with nothing to land on in sight it stays this near to the height it had, or it would sink into the void
    private static final double VOID_BLOCKS = 24;
    // land that's too small to circle down on may still do for a glide from the right place. it's flown over this often, from
    // this far away
    private static final int PATCH_PASSES = 6;
    private static final double PATCH_FAR = 90;
    // up a cliff or over a ridge. the steeper, the higher a firework gets
    private static final double STEEP_CLIMB = 2.5;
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
    // over lava, water or nothing it doesn't wait for as long
    private static final double FALL_WET = 2;
    // a firework takes a moment to reach the server and come back, and then a few ticks to turn a fast fall around
    private static final double CATCH_TICKS = 14;
    // the game pulls on somebody who stands, too, and always this much
    private static final double STANDING_MOTION = -0.0784;

    private final String name;
    private int sightDelay;
    private final Map<String, SwarmSight> sights = new HashMap<>();
    private final List<String> out = new ArrayList<>();
    private SwarmOrder order;
    private long newest;
    private long clock = Long.MIN_VALUE;
    /**
     * How far the server has set its clock back so far. What this keeps from one tick to the next is counted with that added,
     * so that time goes on when the clock doesn't. All that goes to the planner and comes from it is by the server's clock
     */
    private long setBack;
    private int sinceSetBack;
    private Vec3 landingHeading;
    private double landingFrom;
    private SwarmLanding landingSearch;
    private SwarmLanding.Place landingPlace;
    private double landingNearest;
    private boolean circling;
    private Vec3 patch;
    private int patchPasses;
    private double fallen;
    private int level;
    private boolean jumped;
    private long nextFirework = Long.MIN_VALUE;
    private long nextHit = Long.MIN_VALUE;

    /**
     * @param sightDelay how many ticks old another player's place is when it shows up on this client
     */
    public SwarmBot(final String name, final int sightDelay) {
        this.name = name;
        this.sightDelay = sightDelay;
    }

    /**
     * For when the setting changes. What was seen until then has the wrong times
     */
    public void sightDelay(final int ticks) {
        if (ticks != this.sightDelay) {
            this.sightDelay = ticks;
            this.sights.clear();
        }
    }

    /**
     * To be called when a connection opens. A planner that was restarted counts its orders from the start again.
     */
    public void connected() {
        this.newest = 0;
        this.out.clear();
        final JsonObject hello = this.line("hello");
        hello.addProperty("v", VERSION);
        hello.addProperty("name", this.name);
        final JsonArray can = new JsonArray();
        can.add("fly");
        can.add("meet");
        can.add("glide");
        can.add("land");
        hello.add("can", can);
        this.out.add(hello.toString());
    }

    /**
     * Whether there is an order, or a landing to finish
     */
    public boolean busy() {
        return this.order != null;
    }

    /**
     * What it is doing, in a few words
     */
    public String doing() {
        if (this.order == null) {
            return "waiting for the planner";
        }
        switch (this.order.kind) {
            case FLY:
                return "getting into place";
            case MEET:
                return "going for " + this.order.other;
            case GLIDE:
                return "gliding";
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
            if (!"order".equals(line.get("k").getAsString()) || !this.name.equals(line.get("bot").getAsString())) {
                return true;
            }
            final SwarmOrder read = SwarmOrder.read(line);
            if (read.n <= this.newest) {
                return true;
            }
            this.newest = read.n;
            if (read.kind == SwarmOrder.Kind.UNKNOWN) {
                this.cannot(read.n, "don't know how", now);
                return true;
            }
            if (read.kind == SwarmOrder.Kind.LAND && this.order == null) {
                return true; // nothing to come down from
            }
            this.order = read.later(this.setBack);
            return true;
        } catch (RuntimeException e) { // gson throws a different one for everything that can be wrong
            return false;
        }
    }

    /**
     * Our hit reached another player
     */
    public void touched(final String other, final long now) {
        this.nextHit = now + this.setBack + HIT_COOLDOWN_TICKS;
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
        this.landingHeading = null;
        final JsonObject bye = this.line("bye");
        bye.addProperty("t", now);
        bye.addProperty("why", why);
        this.out.add(bye.toString());
    }

    /**
     * To be called once a tick, with or without an order: the planner needs to know about a bot before it can give it one
     */
    public Move tick(final Body body, final long now) {
        if (now + CLOCK_BACK_TICKS < this.clock) {
            // a proxy can move a player to another server without a disconnect. what was to happen at some tick never would
            this.nextFirework = Long.MIN_VALUE;
            this.nextHit = Long.MIN_VALUE;
            this.sights.clear();
            if (this.order != null) {
                this.order = SwarmOrder.land(this.order.n); // until the planner has a new one
            }
        } else if (now + CLOCK_CORRECTED_TICKS < this.clock) {
            this.setBack += this.clock + 1 - now;
            this.sinceSetBack = 0;
        } else if (this.setBack > 0 && now > this.clock + 1 + CLOCK_CORRECTED_TICKS && this.sinceSetBack < CLOCK_RIGHT_TICKS) {
            this.setBack -= Math.min(this.setBack, now - this.clock - 1);
        }
        this.sinceSetBack++;
        this.clock = now;
        final long time = now + this.setBack;
        this.look(body, time);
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
        if (this.order.kind == SwarmOrder.Kind.LAND) {
            this.land(body, time, move);
        } else {
            this.landingHeading = null;
            this.fly(body, time, move);
        }
        this.jumped = move.jump;
        return move;
    }

    /**
     * The lines to send since the last call
     */
    public List<String> lines() {
        final List<String> lines = new ArrayList<>(this.out);
        this.out.clear();
        return lines;
    }

    private void fly(final Body body, final long now, final Move move) {
        if (!body.gliding()) {
            // one that is worn out keeps its last point of durability, and doesn't glide
            if (body.elytra() <= 1 || body.fireworks() == 0) {
                this.cannot(this.order.n, body.elytra() == 0 ? "no elytra on" : body.elytra() == 1 ? "elytra worn out" : "no fireworks", this.clock);
                this.order = null;
                move.done = true;
                return;
            }
            // the game starts a glide when jump is pressed in the air, not while it's held. one that is put into the air while it
            // jumps, by a teleport for instance, would hold on to it and fall all the way down. so let go after every tick.
            // one that was just put on the ground doesn't count as standing there yet. a glide would end at once, and so on for
            // ever when the server is quick to answer
            move.jump = !this.jumped && (body.onGround() || body.motion().y < 0 && Math.abs(body.motion().y - STANDING_MOTION) > 1e-3);
            return;
        }
        final SwarmSight sight = this.order.kind == SwarmOrder.Kind.MEET ? this.sights.get(this.order.other) : null;
        final Vec3 steered = SwarmPilot.steer(body.position(), this.order, sight == null ? null : sight.fix(), now);
        final boolean waiting = this.order.kind == SwarmOrder.Kind.FLY && this.order.told.vel.length() < 0.3;
        final Vec3 pos = body.position();
        final Vec3 motion = body.motion();
        final boolean canFire = !body.boosted() && now >= this.nextFirework && body.fireworks() > 0;
        move.firework = canFire && this.order.kind != SwarmOrder.Kind.GLIDE && (!waiting
                || Math.sqrt(motion.x * motion.x + motion.z * motion.z) < WAITING_SPEED
                || this.order.told.at.y > pos.y + CLIMB_BLOCKS);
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

        if (this.order.kind == SwarmOrder.Kind.MEET && now >= this.nextHit) {
            for (final Other other : body.others()) {
                if (other.inReach && other.name.equals(this.order.other)) {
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
            move.done = true;
            return;
        }
        final Vec3 pos = body.position();
        final Vec3 motion = body.motion();
        if (this.landingHeading == null) {
            this.landingHeading = SwarmPilot.unit(new Vec3(motion.x, 0, motion.z));
            this.landingFrom = pos.y;
            this.landingSearch = null;
            this.landingPlace = null;
            this.patch = null;
            this.patchPasses = 0;
        }
        final double off = this.landingPlace == null ? 0 : flat(pos.subtract(this.landingPlace.at));
        if (this.landingPlace != null && off > this.landingNearest + MISSED_BY) {
            this.landingPlace = null; // something has pushed it away, or it was put somewhere else
        }
        if (this.landingPlace == null) {
            if (this.landingSearch != null && this.landingSearch.isOver()) {
                this.turnToPatch(pos);
            }
            if (this.landingSearch == null || this.landingSearch.isOver()) {
                this.landingSearch = new SwarmLanding(pos, this.landingHeading);
            }
            this.landingPlace = this.landingSearch.search(body);
            this.landingNearest = Double.POSITIVE_INFINITY;
            this.circling = false;
        }
        double height = 0;
        while (height < GROUND_SEARCH && !body.touches(pos.subtract(0, height + 1, 0))) {
            height++;
        }
        this.landTo(body, now, move, height);
        this.catchFall(body, now, move);
    }

    /**
     * One tick on the way down, to the place that was found, or on over the land until there is one
     */
    private void landTo(final Body body, final long now, final Move move, final double height) {
        final Vec3 pos = body.position();
        final Vec3 motion = body.motion();
        final SwarmLanding.Place place = this.landingPlace;
        if (place == null) {
            final boolean low = height < CROSSING_HEIGHT || height >= GROUND_SEARCH && pos.y < this.landingFrom - VOID_BLOCKS;
            this.cross(body, now, move, this.landingHeading, low ? 0.5 : 0, !this.landingSearch.isBusyWithGlides());
            return;
        }
        final Vec3 to = new Vec3(place.at.x - pos.x, 0, place.at.z - pos.z);
        this.landingNearest = Math.min(this.landingNearest, to.length());
        this.circling |= place.radius > 0 && to.length() < place.radius + CIRCLE_NEAR;
        if (this.circling) {
            this.circle(body, move, to, place.radius, height);
        } else if (place.way == null) {
            final double climb = place.up && pos.y < place.at.y ? STEEP_CLIMB : height < CROSSING_HEIGHT ? 0.5 : 0;
            this.cross(body, now, move, SwarmPilot.unit(to), climb, true);
        } else if (place.radius > 0) {
            move.look = SwarmAir.avoid(pos, motion, place.way, body.boosted(), body);
        } else if (!place.up) {
            move.look = place.way; // any other look, and it ends somewhere else
        } else {
            final double climb = to.length() < TOUCH_NEAR && motion.length() > 0.7 ? 0.1 : 0;
            move.look = SwarmAir.avoid(pos, motion, SwarmPilot.unit(place.way.add(0, climb, 0)), body.boosted(), walls(body));
        }
    }

    /**
     * Between walls a glide can lose all its speed. Then it drops like a stone, and no look slows that down any more before the
     * ground comes. A firework does
     */
    private void catchFall(final Body body, final long now, final Move move) {
        final Vec3 motion = body.motion();
        final double most = Double.isNaN(body.dryGround(body.position())) ? FALL_WET : FALL_BLOCKS;
        if (move.firework || body.boosted() || now < this.nextFirework || body.fireworks() == 0 || this.fallen <= most
                || !body.touches(body.position(), new Vec3(0, Math.min(-FALL_SEARCH, motion.y * CATCH_TICKS), 0))
                || SwarmAir.glide(motion, SwarmAir.level(motion, move.look, false, SINK), false).y >= -SINK) {
            return;
        }
        final Vec3 up = SwarmPilot.unit(SwarmPilot.unit(new Vec3(move.look.x, 0, move.look.z)).add(0, 1, 0));
        move.look = SwarmAir.avoid(body.position(), motion, up, true, body);
        move.firework = true;
        this.nextFirework = now + FIREWORK_COOLDOWN_TICKS;
        // not into the same hole again
        this.landingPlace = null;
        this.landingSearch = null;
    }

    /**
     * Nothing was found. Rather than away from the little land there is, over it once more
     */
    private void turnToPatch(final Vec3 pos) {
        if (this.landingSearch.patch() != null && (this.patch == null || flat(pos.subtract(this.landingSearch.patch())) < flat(pos.subtract(this.patch)))) {
            this.patch = this.landingSearch.patch();
        }
        if (this.patch == null || this.patchPasses >= PATCH_PASSES) {
            return;
        }
        final Vec3 to = new Vec3(this.patch.x - pos.x, 0, this.patch.z - pos.z);
        final boolean away = this.landingHeading.dot(to) < 0;
        if (away && to.length() < PATCH_FAR) {
            return;
        }
        if (away) {
            this.patchPasses++;
        }
        this.landingHeading = SwarmPilot.unit(to);
    }

    /**
     * Down in a circle around a place that is this way
     */
    private void circle(final Body body, final Move move, final Vec3 to, final double radius, final double height) {
        final Vec3 motion = body.motion();
        // round the way it is flying already, and a little ahead on the circle, because a glide turns late
        final Vec3 out = SwarmPilot.unit(to.scale(-1));
        final Vec3 left = new Vec3(-out.z, 0, out.x);
        final double side = motion.dot(left) < 0 ? -1 : 1;
        final double ahead = Math.min(1.2, flat(motion) / radius * TURN_TICKS);
        final double in = Math.max(-1, Math.min(1, (to.length() - radius) / radius)) + ahead;
        final Vec3 round = SwarmPilot.unit(left.scale(side).add(out.scale(-in)));
        // pulling up a little while there's speed to lose, and level to sink the rest
        final double climb = height > FLARE_HEIGHT ? -0.35 : motion.length() > 0.7 ? 0.1 : 0;
        final Vec3 wanted = SwarmPilot.unit(round.add(0, climb, 0));
        // on the way down it may brush the edge of a higher place
        final boolean save = this.fallen > FALL_BLOCKS && this.nearGround(body);
        move.look = SwarmAir.avoid(body.position(), motion, save ? SwarmAir.level(motion, wanted, body.boosted(), SINK) : wanted, body.boosted(), walls(body));
    }

    /**
     * Only what is in the way of a level flight from here. Not the ground, which is where a landing is going
     */
    private static SwarmAir.Blocks walls(final Body body) {
        final double y = body.position().y + 0.5;
        return (feet, way) -> body.touches(new Vec3(feet.x, Math.max(feet.y, y), feet.z), new Vec3(way.x, 0, way.z));
    }

    private static double flat(final Vec3 v) {
        return Math.sqrt(v.x * v.x + v.z * v.z);
    }

    /**
     * On over what can't be landed on, with fireworks for as long as there are any
     */
    private void cross(final Body body, final long now, final Move move, final Vec3 way, final double climb, final boolean mayFire) {
        final Vec3 motion = body.motion();
        final boolean canFire = mayFire && !body.boosted() && now >= this.nextFirework && body.fireworks() > 0;
        move.firework = canFire && (climb > 0 || flat(motion) < WAITING_SPEED);
        final boolean boosted = body.boosted() || move.firework;
        move.look = SwarmAir.avoid(body.position(), motion, SwarmPilot.unit(way.add(0, boosted ? climb : 0, 0)), boosted, body);
        if (move.firework) {
            this.nextFirework = now + FIREWORK_COOLDOWN_TICKS;
        }
    }

    private void look(final Body body, final long now) {
        for (final Other other : body.others()) {
            if (this.sights.computeIfAbsent(other.name, x -> new SwarmSight(this.sightDelay)).see(other.at, now)) {
                final SwarmFix fix = this.sights.get(other.name).fix();
                final JsonObject saw = this.line("saw");
                saw.addProperty("t", fix.time - this.setBack);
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
        this.out.add(state.toString());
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
