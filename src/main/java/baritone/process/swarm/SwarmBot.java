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
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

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

        /**
         * Ticks for which it stays red after a hit, as the game counts them down
         */
        default int red() {
            return 0;
        }

        boolean gliding();

        boolean onGround();

        /**
         * Whether any of it is in water that is too deep to stand in
         */
        boolean inDeepWater();

        /**
         * Whether any of it is in water, however shallow. Nobody jumps out of that by pressing jump once
         */
        boolean inWater();

        /**
         * Whether it stands on magma, which does nothing to whoever sneaks
         */
        boolean onMagma();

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

        /**
         * The level of Unbreaking on the elytra that is worn
         */
        default int unbreaking() {
            return 0;
        }

        List<Other> others();

        /**
         * How high the ground is that somebody falling from here would land on, or {@code NaN} if that would be lava, water,
         * the void or land that isn't loaded. From inside of a block that's more than the height asked from: nobody falls
         * from there
         */
        double dryGround(Vec3 from);

        /**
         * Whether the land there is loaded. What isn't looks like air
         */
        boolean loaded(Vec3 at);

        /**
         * Durability left on all other elytra that it could put on in the air
         */
        default int spareElytra() {
            return 0;
        }

        /**
         * Puts on the best of those in place of the one that is worn
         */
        default void changeElytra() {}

        /**
         * How high the land reaches in that column, water and leaves included, or {@code NaN} where nothing is loaded
         */
        default double top(final Vec3 at) {
            return Double.NaN;
        }

        /**
         * Whether that ground hurts whoever stands on it, like magma, or what grows, burns or lies there
         *
         * @param feet as high as {@link #dryGround} says
         */
        boolean hurts(Vec3 feet);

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
        /**
         * Like {@link Body#red()}
         */
        public final int red;

        public Other(final String name, final Vec3 at, final boolean gliding, final boolean inReach) {
            this(name, at, gliding, inReach, 0);
        }

        public Other(final String name, final Vec3 at, final boolean gliding, final boolean inReach, final int red) {
            this.name = name;
            this.at = at;
            this.gliding = gliding;
            this.inReach = inReach;
            this.red = red;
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
         * Whoever sneaks doesn't slide over the edge of what is under its feet
         */
        public boolean sneak;
        /**
         * Goes on foot to where it looks
         */
        public boolean walk;
        /**
         * Ends a glide that goes on in the water, where it does nothing but wear out the elytra
         */
        public boolean fold;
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
    // of the server's. older than that, and it isn't there because it's slow but because nobody sees them
    private static final int STALE_TICKS = 4;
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
    // looking this far down it sinks this fast, on and on. each block a tick faster takes about this much more. out of that it
    // levels off within about this many ticks
    private static final double EASY_CLIMB = 0.35;
    private static final double EASY_SINK = 0.2;
    private static final double CLIMB_PER_SINK = 1.35;
    private static final double FLARE_TICKS = 16;
    // an elytra that lasts longer than this gets down from anywhere. and what it takes to touch down, at the end
    private static final int WORN_ELYTRA = 120;
    private static final int WORN_SPARE_TICKS = 90;
    // how many times the usual spread it stays below what an elytra with Unbreaking lasts on average. it looks again on every tick
    private static final double UNLUCKY = 2.5;
    // how far down it looks in that circle when there is no ground that near below. a game that gets through half its ticks was
    // still up there after two minutes. even so it sinks slower than SINK, so there is no fall to stop
    private static final double HIGH_CLIMB = 0.6;
    // a glide takes about this many ticks to turn to where it looks
    private static final double TURN_TICKS = 8;
    // it goes round the spot once it's this near to the circle. before that it's on its way, and must be getting nearer
    private static final double CIRCLE_NEAR = 10;
    private static final double MISSED_BY = 32;
    // a glide that ends on a hillside slows down from here on
    private static final double TOUCH_NEAR = 16;
    // with nothing to land on in sight it stays this near to the height it had, or it would sink into the void
    private static final double VOID_BLOCKS = 24;
    // once it's down it holds on until it slides no faster than this, or for this long at most. the game stops whatever is slower
    private static final double STANDING = 0.003;
    private static final int STAND_TICKS = 60;
    // whoever swims up comes out of the water for a few ticks, again and again
    private static final int BOB_TICKS = 10;
    // a player that has just joined hangs in the air until the land around it is there
    private static final int LOADING_TICKS = 600;
    // whoever is in the air and sinks no faster than this hangs on something, a ladder for instance
    private static final double HANGING_SINK = 0.5;
    // from a fall this deep it takes off again
    private static final double FALL_AGAIN = 5;
    // off ground that hurts it goes on foot to the nearest that doesn't, straight ahead over what is about level. that's no
    // further than this, because it sneaks, and for this long at most, all in all
    private static final int WALK_BLOCKS = 10;
    private static final int WALK_WAYS = 16;
    private static final double WALK_STEP = 0.5;
    private static final int WALK_TICKS = 400;
    private static final int WALK_SEARCH_TICKS = 20;
    private static final double WALK_NEAR = 0.15;
    private static final double SIDE = 0.3;
    private static final double TALL = 1.7;
    // land that's too small to circle down on may still do for a glide from the right place. it's flown over this often, from
    // this far away
    private static final int PATCH_PASSES = 6;
    private static final double PATCH_FAR = 90;
    // up a cliff or over a ridge. the steeper, the higher a firework gets
    private static final double STEEP_CLIMB = 2.5;
    // on the way to a spot, not lower than this over what isn't dry
    private static final double CROSSING_HEIGHT = 16;
    // about as far as a firework takes it
    private static final double FIREWORK_BLOCKS = 40;
    // with something in the way nearer than this it looks for another way on
    private static final double WALL_AHEAD = 24;
    private static final int WALL_WAYS = 16;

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
    // slower than this it doesn't get anywhere any more, only down
    private static final double STALLED = 0.2;
    private static final double SLOW = 0.5;
    private static final double STEEP = 0.05;
    // a firework takes a moment to reach the server and come back, and then a few ticks to turn a fast fall around
    private static final double CATCH_TICKS = 14;
    // touching lava or water this many ticks before dry ground, the ground is out of reach
    private static final int SHORE_TICKS = 4;
    // the game pulls on somebody who stands, too, and always this much
    private static final double STANDING_MOTION = -0.0784;

    // under a roof the pathfinder has this long to land, and then the bot does it without
    private static final int ROUTE_LANDING_TICKS = 1200;
    private static final double ROUTE_LANDING_AHEAD = 40;
    // orders for a journey that failed are on their way for a moment after the planner was told
    private static final int FAILED_TICKS = 40;
    private static final int ROUTE_REPORT_TICKS = 20;
    private static final int ROUTE_POINTS = 48;

    // what one needs to get anywhere from an empty bag. "me" and "near" are things to look at
    private static final String[] SKILLS = {"mine", "craft", "smelt", "wear", "drop", "eat", "throw", "use", "sleep", "hit", "respawn", "step", "shut", "out", "me", "near"};

    // this long on this few blocks, and not where it's going, it's stuck in front of something
    private static final int NOOK_TICKS = 60;
    private static final double NOOK_BLOCKS = 8;
    private static final double NOOK_THERE = 32;
    private static final int NOOK_CLIMB_TICKS = 200;

    // how far down and up it looks for ground and a roof before it climbs or dives, in steps of this many blocks
    private static final double SOAR_SEARCH = 256;
    private static final double SOAR_STEP = 4;
    private static final double SOAR_AHEAD_TICKS = 12;

    // how far ahead the land has to be loaded, or else it climbs, this steep, to a height that few mountains have
    private static final double UNKNOWN_NEAR = 24;
    // unless it's this close to whoever it is with, seen in the last few ticks, and the land is there for this long
    private static final double WITH_THEM = 40;
    private static final long WITH_THEM_TICKS = 10;
    private static final double UNKNOWN_SOON_TICKS = 12;
    private static final double UNKNOWN_FAR = 64;
    private static final double UNKNOWN_HEIGHT = 200;
    private static final double UNKNOWN_CLIMB = 0.75;
    private static final double UNKNOWN_SKY = 128;
    // a scout looks this far ahead and to the sides for land that it has to get over, and by this much
    private static final double SCOUT_AHEAD = 144;
    private static final double SCOUT_STEP = 12;
    private static final double SCOUT_SIDE = 12;
    private static final double SCOUT_ROOM = 25;
    // this near the land should be there. where it isn't, it may be as high as this
    private static final double SCOUT_NEAR_BY = 80;
    private static final double SCOUT_UNKNOWN = 120;
    // how far to the side it looks while it waits for land
    private static final double SCOUT_CIRCLE = 0.6;
    private static final double SCOUT_NEAR = 40;
    // a scout puts on a fresh elytra when there is this little left of the old one
    private static final int CHANGE_ELYTRA = 8;
    // it takes up to 80 points of an elytra to come down from where it climbs to
    private static final int SOAR_ELYTRA = 100;

    private final String name;
    private int sightDelay;
    private final boolean soar;
    private final boolean moves;
    private boolean refills = true;
    private boolean scans;
    private boolean scouts;
    private SwarmWave wave = new SwarmWave();
    private final SwarmWork work;
    private final Map<String, SwarmSight> sights = new HashMap<>();
    // how red each was on the last tick, and who took a hit that isn't said yet
    private final Map<String, Integer> reds = new HashMap<>();
    private final Set<String> hits = new HashSet<>();
    private final List<String> out = new ArrayList<>();
    private SwarmOrder order;
    /**
     * Fetching supplies, which is a flight and then work on foot. {@link #order} is only ever the flight
     */
    private SwarmSupplies supplies;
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
    private int down;
    private Vec3 coolGround;
    private int walked;
    private int dry = BOB_TICKS;
    private int hanging;
    private boolean wasOnFoot;
    private double fallen;
    private int level;
    private boolean jumped;
    // on this tick, on purpose, see hurry()
    private boolean dives;
    private boolean glided;
    private long nextFirework = Long.MIN_VALUE;
    // how many ticks after it was lit the last firework began to push. that's the way to the server and back
    private int pushLate = SwarmAir.LATE_TICKS;
    private boolean pushed;
    private long nextHit = Long.MIN_VALUE;
    private double pace = 1;
    private SwarmPlace place;
    private boolean placeSaid;
    private SwarmTrip trip;
    private long tripFailed = Long.MIN_VALUE;
    private SwarmTrip routeLanding;
    private long routeLandingSince = Long.MIN_VALUE;
    private boolean routeShown;
    // where it has been for a while, see outOfNook()
    private Vec3 nook;
    private long nookSince;
    private long nookUntil;
    private double nookFar;
    private int nookTries;

    /**
     * @param sightDelay how many ticks old another player's place is when it shows up on this client
     */
    public SwarmBot(final String name, final int sightDelay) {
        this(name, sightDelay, false);
    }

    /**
     * @param soar whether to climb and dive on the way, see {@link SwarmSoar}
     */
    public SwarmBot(final String name, final int sightDelay, final boolean soar) {
        this(name, sightDelay, soar, null);
    }

    /**
     * @param ground for work on foot, or {@code null} for a bot that only flies
     */
    public SwarmBot(final String name, final int sightDelay, final boolean soar, final SwarmWork.Ground ground) {
        this(name, sightDelay, soar, false, ground);
    }

    /**
     * @param moves whether it takes the orders to sweep, to guard and to fetch supplies, and says who hurts whom
     */
    public SwarmBot(final String name, final int sightDelay, final boolean soar, final boolean moves, final SwarmWork.Ground ground) {
        this.name = name;
        this.sightDelay = sightDelay;
        this.soar = soar;
        this.moves = moves;
        this.work = ground == null ? null : new SwarmWork(ground, line -> {
            line.addProperty("bot", this.name);
            line.addProperty("t", this.clock);
            this.out.add(line.toString());
        });
    }

    /**
     * How many ticks this game does while the server does one, 1 unless it's told otherwise
     */
    public void pace(final double pace) {
        this.pace = pace;
    }

    /**
     * For when the setting changes. What was seen until then has the wrong times
     */
    public void sightDelay(final int ticks) {
        if (ticks != this.sightDelay) {
            this.sightDelay = ticks;
            this.sights.clear();
            this.reds.clear();
            this.hits.clear();
        }
    }

    /**
     * Whether it could use what it takes out of a chest. For a bot that only reaches its hotbar most of that would be lost
     */
    public void refills(final boolean refills) {
        this.refills = refills;
    }

    private boolean fetches() {
        return (this.moves || this.scouts) && this.refills && this.work != null;
    }

    /**
     * Whether somebody answers when the planner asks for the land, see {@link SwarmLand}
     */
    public void scans(final boolean scans) {
        this.scans = scans;
    }

    /**
     * Whether it goes out to look at the land, see {@link SwarmSigns}
     */
    public void scouts(final boolean scouts) {
        this.scouts = scouts;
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
        if (this.soar) {
            can.add("soar"); // not an order. it tells the planner that this one can catch up
        }
        if (this.scans) {
            can.add("scan"); // a question, like "look"
        }
        if (this.scouts) {
            can.add("scout");
        }
        if (this.moves) {
            can.add("sweep");
            can.add("guard");
            can.add("hurt"); // not an order either. it says so when it hears of that
        }
        if (this.fetches()) {
            can.add("refill");
        }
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
            for (final String skill : SKILLS) {
                can.add(skill);
            }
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
     * The address of the server that it was on last, or {@code null}
     */
    public String server() {
        return this.place == null ? null : this.place.server;
    }

    /**
     * What it is doing, in a few words
     */
    public String doing() {
        if (this.supplies != null) {
            return this.order == null ? "taking supplies" : "on its way to the supplies";
        }
        if (this.order == null) {
            final String working = this.work == null ? null : this.work.doing();
            return working == null ? "waiting for the planner" : working;
        }
        switch (this.order.kind) {
            case FLY:
            case SWEEP:
                return "getting into place";
            case MEET:
                return "going for " + this.order.other;
            case GUARD:
                return "staying with " + this.order.other;
            case GLIDE:
                return "gliding";
            case SCOUT:
                return "scouting";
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
            if (task == null && read.kind == SwarmOrder.Kind.REFILL && this.fetches()) {
                if (this.supplies == null || !this.supplies.goesOnWith(read)) {
                    this.work.drop();
                    this.supplies = new SwarmSupplies(read);
                } else {
                    this.supplies.order = read;
                }
                return true;
            }
            this.supplies = null;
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
            if (read.kind == SwarmOrder.Kind.UNKNOWN || read.kind == SwarmOrder.Kind.REFILL || read.kind == SwarmOrder.Kind.SCOUT && !this.scouts || !this.moves && (read.kind == SwarmOrder.Kind.SWEEP || read.kind == SwarmOrder.Kind.GUARD)) {
                this.cannot(read.n, "don't know how", now);
                return true;
            }
            if (read.kind == SwarmOrder.Kind.LAND && this.order == null) {
                return true; // nothing to come down from
            }
            if (read.kind == SwarmOrder.Kind.SCOUT && (this.order == null || this.order.kind != SwarmOrder.Kind.SCOUT)) {
                this.wave = new SwarmWave();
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
     * This client heard that one player hurt another, itself included. Only the server's word tells who attacks whom
     */
    public void hurt(final String other, final String by, final long now) {
        if (!this.moves) {
            return;
        }
        final JsonObject hurt = this.line("hurt");
        hurt.addProperty("t", now);
        hurt.addProperty("other", other);
        hurt.addProperty("by", by);
        this.out.add(hurt.toString());
    }

    /**
     * Its player was cut off from the server in the middle of an order, and is back. It may still be in the air, and the planner
     * can have gone down with the server. So it lands, unless it hears of something better
     */
    public void cutOff() {
        this.order = SwarmOrder.land(this.newest);
    }

    /**
     * Drops the order without landing, because the player or another process wants the controls
     */
    public void stop(final String why, final long now) {
        this.wasOnFoot = false;
        this.order = null;
        this.supplies = null;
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
            final String problem = this.work.tick(this.order == null, this.newest, now, now + this.setBack);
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
            this.nook = null;
            this.trip = null;
            this.tripFailed = Long.MIN_VALUE;
            this.routeLandingSince = Long.MIN_VALUE;
            this.supplies = null;
            if (this.order != null) {
                this.order = SwarmOrder.land(this.order.n); // until the planner has a new one
            }
            if (this.work != null) {
                this.work.drop();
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
        this.where(body, now);
        this.look(body, time);
        this.fall(body);
        this.dry = body.inDeepWater() ? 0 : body.onGround() ? BOB_TICKS : Math.min(this.dry + 1, BOB_TICKS);
        if (Math.floorMod(now, REPORT_TICKS) == 0) {
            this.report(body, now);
        }
        final Move move = new Move();
        final boolean stopped = this.glided && !body.gliding();
        this.glided = body.gliding();
        if (this.scouts && body.gliding() && body.elytra() <= CHANGE_ELYTRA && body.spareElytra() > 0) {
            body.changeElytra();
        }
        if (this.supplies != null) {
            this.fetch(body, now, time);
        }
        final boolean onFoot = this.isWantedOnFoot();
        if (this.order == null && this.wasOnFoot && !onFoot && this.cannotStay(body)) {
            this.order = SwarmOrder.land(this.newest); // the work is over, and doing nothing would sink or burn it
        }
        this.wasOnFoot = onFoot;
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
            this.travel(body, time, move);
            // a player is only as tall as it glides until the tick after a glide ends. one that jumps right then where it can't
            // stand up gets put back by the server, every time
            move.jump &= !stopped;
        } else if (this.tripFailed == Long.MIN_VALUE || time - this.tripFailed >= FAILED_TICKS) {
            this.trip = null;
            this.tripFailed = Long.MIN_VALUE;
        }
        if (this.order == null || this.order.kind == SwarmOrder.Kind.TRAVEL) {
            this.landingHeading = null; // travel has said what to do
        } else if (this.order.kind == SwarmOrder.Kind.LAND) {
            if (!this.landUnderRoof(body, time, move)) {
                this.dives = false;
                this.land(body, time, move);
                if (move.look != null && body.gliding()) {
                    final boolean boosted = move.firework || body.boosted();
                    // held by a wall, a firework only pushes it against that, and each push hurts. straight up it slides along,
                    // but not through a roof
                    move.look = boosted && flat(body.motion()) < STALLED && body.touches(body.position()) && !SwarmTouchdown.isUnderRoof(body)
                            ? SwarmPilot.unit(new Vec3(move.look.x * STEEP, 1, move.look.z * STEEP))
                            : this.dives ? move.look // that would take any dive for a fall
                            : SwarmTouchdown.soften(body, move.look, boosted, this.fallen);
                }
            }
        } else if (this.order.kind == SwarmOrder.Kind.SCOUT && (body.place().roof || flat(this.order.told.at.subtract(body.position())) < SCOUT_NEAR)) {
            this.landingHeading = null;
            if (body.place().roof) {
                this.cannot(this.order.n, "can't scout under a roof", this.clock);
                this.giveUp(body, move);
            } else {
                // there, and nobody has said where to next
                this.fly(body, time, move, this.order.waitingAt(new Vec3(this.order.told.at.x, body.position().y, this.order.told.at.z), time));
            }
        } else {
            this.landingHeading = null;
            this.fly(body, time, move, this.order);
        }
        if (this.order == null || this.order.kind != SwarmOrder.Kind.LAND) {
            this.routeLandingSince = Long.MIN_VALUE;
        }
        if (this.order == null && this.isAfloat() && !this.isWantedOnFoot()) {
            this.order = SwarmOrder.land(this.newest); // it can't stay where it is by doing nothing
            move.done = false;
            move.jump = body.inDeepWater();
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
                this.supplies = null;
                this.landingHeading = null; // what it has found to land on is in the other place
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
     * One tick of fetching supplies: there through the air, and the rest on foot
     */
    private void fetch(final Body body, final long now, final long time) {
        if (now > this.supplies.order.until) {
            this.supplies = null; // the planner is gone. the flight and the work end by themselves
            return;
        }
        // there it holds a LAND for as long as nobody wants it on foot. that's no landing to wait for
        final boolean floats = this.cannotStay(body);
        final boolean landing = this.order != null && (this.order.kind == SwarmOrder.Kind.TRAVEL
                || this.order.kind == SwarmOrder.Kind.LAND && !(floats && this.supplies.isThere(body)));
        if (!landing && !floats && !body.gliding() && !body.onGround() && !this.work.busy() && this.supplies.isThere(body) && this.supplies.waits(time)) {
            this.order = null; // just joined, or stepping off something. it stands in a moment
        } else if (landing || body.gliding() || !body.onGround() && !floats && !this.work.busy() || !this.supplies.isThere(body)) {
            if (this.work.busy()) {
                this.work.drop();
            }
            if (!this.supplies.mayFly(time)) {
                // the way there failed. down first, and then it waits a while before it tries again
                this.order = body.gliding() || this.order != null && this.order.kind == SwarmOrder.Kind.LAND ? SwarmOrder.land(this.supplies.order.n) : null;
            } else if (!body.gliding() && !this.supplies.canFly(body)) {
                this.supplies.fail("can't fly to the supplies", time);
                this.order = this.order != null && this.order.kind == SwarmOrder.Kind.LAND ? this.order : null;
            } else {
                this.supplies.begin();
                this.order = this.supplies.order.toSupplies(); // until that says that it's down, and stands
            }
        } else {
            this.order = null;
            final SwarmTask task = this.supplies.next(body, this.work.job(), this.work.end(), time);
            if (task != null) {
                this.work.hear(task, this.supplies.order.until);
            }
        }
        if (this.order == null && !this.isWantedOnFoot() && floats) {
            this.order = SwarmOrder.land(this.supplies.order.n);
        }
        final String problem = this.supplies.news();
        if (problem != null) {
            this.cannot(this.supplies.order.n, problem, now);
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
                this.giveUp(body, move); // the server may still take it for gliding, and put it back into the air
                return;
            case FAILED:
                this.tripFailed = now;
                this.trip.stage = "failed";
                if (this.supplies != null) {
                    this.supplies.noWay(now, !body.gliding() && body.onGround());
                }
                this.cannot(order.n, this.trip.problem, this.clock);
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
        if (body.inDeepWater()) {
            move.jump = true; // swims up. a glide can start above the water, and a firework gets one that is on out of there
            if (body.elytra() <= 1 || body.fireworks() == 0) {
                this.cannot(order.n, body.elytra() == 0 ? "no elytra on" : body.elytra() == 1 ? "elytra worn out" : "no fireworks", this.clock);
                this.order = SwarmOrder.land(order.n); // which is to stay afloat
                return;
            }
        }
        if (!body.gliding()) {
            if (move.jump) {
                return;
            }
            // one that is worn out keeps its last point of durability, and doesn't glide
            if (body.elytra() <= 1 || body.fireworks() == 0) {
                this.cannot(order.n, body.elytra() == 0 ? "no elytra on" : body.elytra() == 1 ? "elytra worn out" : "no fireworks", this.clock);
                this.order = null;
                move.done = true;
                return;
            }
            if (body.inWater()) {
                // jump only pushes it up a little there, on the bottom as well. held, it comes out of there like whoever swims
                move.jump = true;
                return;
            }
            // the game starts a glide when jump is pressed in the air, not while it's held. one that is put into the air while it
            // jumps, by a teleport for instance, would hold on to it and fall all the way down. so let go after every tick.
            // one that was just put on the ground doesn't count as standing there yet. a glide would end at once, and so on for
            // ever when the server is quick to answer
            move.jump = !this.jumped && (body.onGround() || body.motion().y < 0 && Math.abs(body.motion().y - STANDING_MOTION) > 1e-3);
            return;
        }
        final SwarmSight sight = order.kind == SwarmOrder.Kind.MEET ? this.sights.get(order.other) : null;
        final boolean waiting = order.kind == SwarmOrder.Kind.FLY && order.told.vel.length() < 0.3;
        final Vec3 pos = body.position();
        final Vec3 motion = body.motion();
        final SwarmFix last = sight == null ? null : this.soar ? SwarmSoar.lost(sight.fix(), now) : sight.fix();
        // word of where the others are comes with every other tick of the server. with several of ours in between they are long gone
        // from there, so aim at where they must be by now
        final boolean stale = this.pace > 1 && last != null && now - last.time <= STALE_TICKS * this.pace;
        final SwarmFix eye = stale ? new SwarmFix(last.on(now), last.vel, now) : last;
        final SwarmSoar.Step soaring = order.kind == SwarmOrder.Kind.SCOUT ? this.scout(body, order) : order.kind == SwarmOrder.Kind.GUARD ? SwarmGuard.steer(this.me(body, now), order, this.seen(order.other), order.foes.stream().map(this::seen).collect(Collectors.toList()), now)
                : !this.soars(body, order) ? null
                : order.kind == SwarmOrder.Kind.SWEEP ? SwarmSoar.sweep(this.me(body, now), order, now)
                : SwarmSoar.steer(this.me(body, now), order, eye, sight == null ? null : SwarmSoar.lost(sight.steady(), now), now);
        final Vec3 towards = soaring == null ? SwarmPilot.steer(pos, order, eye, now) : soaring.look;
        // without a firework it would only stall up there
        final Vec3 climb = body.fireworks() == 0 || order.kind == SwarmOrder.Kind.GLIDE || order.kind == SwarmOrder.Kind.SCOUT || this.isWithThem(body, now, order) ? null : this.overUnknown(body, towards);
        this.nook = waiting ? this.nook : null;
        final Vec3 out = waiting && body.fireworks() > 0 ? this.outOfNook(body, now, order.told.at) : null;
        final Vec3 steered = out != null ? out : climb == null ? towards : climb;
        final int late = this.late(body, now);
        final boolean canFire = !body.boosted() && now >= this.nextFirework && body.fireworks() > 0;
        final boolean wantsFirework = canFire && order.kind != SwarmOrder.Kind.GLIDE && (soaring == null || !soaring.coast || climb != null) && (!waiting
                || Math.sqrt(motion.x * motion.x + motion.z * motion.z) < WAITING_SPEED
                || order.told.at.y > pos.y + CLIMB_BLOCKS || out != null);
        final boolean falls = this.fallen > FALL_BLOCKS && this.nearGround(body);
        SwarmAir.Way way = null;
        if (wantsFirework) {
            way = SwarmAir.fly(pos, motion, falls ? SwarmAir.level(motion, steered, true, SINK) : steered, this.pushLate, body);
            move.firework = true;
        }
        // one that hardly moves lights it all the same. a slow glide stays clear for long, and gets nowhere
        if (way == null || !way.isClear() && flat(motion) > SLOW) {
            final SwarmAir.Way without = SwarmAir.fly(pos, motion, falls ? SwarmAir.level(motion, steered, body.boosted(), SINK) : steered, late, body);
            if (way == null && canFire && !without.isClear()) {
                // too slow or too low to glide clear of everything, a firework may still do it
                way = SwarmAir.fly(pos, motion, falls ? SwarmAir.level(motion, steered, true, SINK) : steered, this.pushLate, body);
            }
            move.firework = way != null && (wantsFirework ? !without.isBetterThan(way) : way.isBetterThan(without));
            way = move.firework ? way : without;
        }
        move.look = way.look;
        if (move.firework) {
            this.nextFirework = now + FIREWORK_COOLDOWN_TICKS;
        }

        if ((order.kind == SwarmOrder.Kind.MEET || order.kind == SwarmOrder.Kind.GUARD) && now >= this.nextHit) {
            for (final Other other : body.others()) {
                if (move.hit == null && other.inReach && (order.kind == SwarmOrder.Kind.MEET ? other.name.equals(order.other) : order.foes.contains(other.name))) {
                    move.hit = other.name;
                    this.nextHit = now + MISS_COOLDOWN_TICKS;
                }
            }
        }
    }

    /**
     * In front of a steep ridge the nearest way that is clear can be up on one tick and down on the next, and so on until the
     * fireworks are gone. So one that has been on the same few blocks for a while climbs until it sees over that, and where it can't
     * climb it goes back or to a side first
     *
     * @return where to look, or {@code null} when it gets on, or is there
     */
    private Vec3 outOfNook(final Body body, final long now, final Vec3 to) {
        final Vec3 pos = body.position();
        final Vec3 way = new Vec3(to.x - pos.x, 0, to.z - pos.z);
        if (way.length() < NOOK_THERE) {
            this.nook = null;
            return null;
        }
        final Vec3 ahead = SwarmPilot.unit(way);
        if (this.nook != null && now < this.nookUntil) {
            final boolean held = pos.y < this.nook.y + NOOK_BLOCKS;
            if (this.nookTries % 2 == 0) {
                final double side = this.nookTries % 4 == 0 ? 1 : -1;
                return SwarmPilot.unit(new Vec3(-ahead.x - side * ahead.z, 0.3, -ahead.z + side * ahead.x));
            }
            if (held ? now - this.nookSince < NOOK_TICKS : body.touches(pos, ahead.scale(NOOK_THERE))) {
                return SwarmPilot.unit(ahead.scale(0.2).add(0, 1, 0));
            }
            this.nookUntil = now;
        }
        if (this.nook == null || pos.distanceTo(this.nook) > NOOK_BLOCKS) {
            this.nook = pos;
            this.nookSince = now;
            this.nookUntil = now;
        } else if (now - this.nookSince >= NOOK_TICKS) {
            // anew when it has got a good way since the last time
            this.nookTries = way.length() < this.nookFar - NOOK_THERE ? 1 : this.nookTries + 1;
            this.nookFar = way.length();
            this.nookSince = now;
            this.nookUntil = now + (this.nookTries % 2 == 0 ? NOOK_TICKS : NOOK_CLIMB_TICKS);
        }
        return null;
    }

    /**
     * High over whatever is ahead, as far as it's loaded, and otherwise over most mountains
     */
    private SwarmSoar.Step scout(final Body body, final SwarmOrder order) {
        final Vec3 pos = body.position();
        Vec3 way = SwarmPilot.unit(new Vec3(order.told.at.x - pos.x, 0, order.told.at.z - pos.z));
        if (!body.loaded(pos.add(way.scale(SCOUT_NEAR_BY)))) {
            // the server is behind with the land. there is nothing to see on there yet, so round in a circle until there is
            final Vec3 going = flat(body.motion()) < STALLED ? way : SwarmPilot.unit(new Vec3(body.motion().x, 0, body.motion().z));
            way = SwarmPilot.unit(going.add(new Vec3(-going.z, 0, going.x).scale(SCOUT_CIRCLE)));
        }
        final Vec3 side = new Vec3(-way.z, 0, way.x).scale(SCOUT_SIDE);
        double highest = Double.NEGATIVE_INFINITY;
        for (double far = 0; far <= SCOUT_AHEAD; far += SCOUT_STEP) {
            for (int i = -1; i <= 1; i++) {
                final double top = body.top(pos.add(way.scale(far)).add(side.scale(i)));
                highest = Math.max(highest, !Double.isNaN(top) ? top : far < SCOUT_NEAR_BY ? SCOUT_UNKNOWN : highest);
            }
        }
        return this.wave.steer(pos, body.motion(), way, highest + SCOUT_ROOM, order.out);
    }

    private SwarmSoar.Me me(final Body body, final long now) {
        return new SwarmSoar.Me(body.position(), body.motion(), body.boosted() || now < this.nextFirework, this.ground(body), room(body));
    }

    private SwarmFix seen(final String other) {
        final SwarmSight sight = this.sights.get(other);
        return sight == null ? null : sight.fix();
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

    /**
     * Beside whoever it is to touch or to guard it stays, over land that both of us see. What's further on can wait
     */
    private boolean isWithThem(final Body body, final long now, final SwarmOrder order) {
        final SwarmFix them = order.kind == SwarmOrder.Kind.MEET || order.kind == SwarmOrder.Kind.GUARD ? this.seen(order.other) : null;
        return them != null && now - them.time <= WITH_THEM_TICKS && them.on(now).distanceTo(body.position()) < WITH_THEM
                && body.loaded(them.at) && body.loaded(body.position().add(body.motion().scale(UNKNOWN_SOON_TICKS)));
    }

    /**
     * What isn't loaded looks like air, and the hills there are only for the server to hit. On a slow server a flight gets to the end
     * of what is loaded. So it climbs in time to pass over nearly everything, or stays up there, as long as there is open sky
     *
     * @return where to look, or {@code null} when the land ahead is known, there is a roof, or the elytra may not last for the way down
     */
    private Vec3 overUnknown(final Body body, final Vec3 wanted) {
        final Vec3 pos = body.position();
        final Vec3 ahead = flat(new Vec3(wanted.x, 0, wanted.z)) < 0.1 ? body.motion() : wanted;
        final Vec3 way = SwarmPilot.unit(new Vec3(ahead.x, 0, ahead.z));
        if (body.loaded(pos.add(way.scale(UNKNOWN_NEAR))) && body.loaded(pos.add(way.scale(UNKNOWN_FAR)))
                || body.elytra() < SOAR_ELYTRA || free(body, pos, 1) < UNKNOWN_SKY) {
            return null;
        }
        final double least = pos.y < UNKNOWN_HEIGHT ? UNKNOWN_CLIMB : 0;
        return wanted.y >= least ? wanted : new Vec3(way.x * Math.sqrt(1 - least * least), least, way.z * Math.sqrt(1 - least * least));
    }

    /**
     * In how many ticks a firework that is lit pushes, see {@link SwarmAir#fly}. One that should have begun by now may never do it,
     * and then only the server's copy is taken to have it
     */
    private int late(final Body body, final long now) {
        final boolean lit = now < this.nextFirework;
        final int since = lit ? (int) (now - this.nextFirework) + FIREWORK_COOLDOWN_TICKS : 0;
        // the firework is there before the player moves on this tick, and pushes after that. so it shows in the next move
        final boolean begins = body.boosted() && !this.pushed;
        if (begins && lit) {
            this.pushLate = since + 1;
        }
        this.pushed = body.boosted();
        if (this.pushed || !lit) {
            return begins ? 1 : this.pushed ? 0 : SwarmAir.NO_FIREWORK;
        }
        return since <= this.pushLate + 1 ? Math.max(0, this.pushLate - since) : SwarmAir.LOOKAHEAD_TICKS;
    }

    private boolean nearGround(final Body body) {
        final Vec3 down = new Vec3(0, this.soar ? -2 * FALL_SEARCH : -FALL_SEARCH, 0); // out of a dive it takes longer
        final Vec3 ahead = new Vec3(body.motion().x, 0, body.motion().z).scale(SwarmAir.LOOKAHEAD_TICKS);
        return body.touches(body.position(), down) || body.touches(body.position().add(ahead), down);
    }

    private boolean soars(final Body body, final SwarmOrder order) {
        return this.soar && (order.kind == SwarmOrder.Kind.MEET || order.kind == SwarmOrder.Kind.SWEEP) && body.elytra() >= SOAR_ELYTRA
                && body.loaded(body.position()) && body.loaded(body.position().add(body.motion().scale(SOAR_AHEAD_TICKS)));
    }

    /**
     * How far it is down to what is below or a little ahead, lava and water included. No further than {@link #SOAR_SEARCH}
     */
    private double ground(final Body body) {
        final Vec3 ahead = new Vec3(body.motion().x, 0, body.motion().z).scale(SOAR_AHEAD_TICKS);
        return Math.min(free(body, body.position(), -1), free(body, body.position().add(ahead), -1));
    }

    private static double room(final Body body) {
        return free(body, body.position(), 1);
    }

    private static double free(final Body body, final Vec3 from, final int way) {
        double clear = 0;
        while (clear < SOAR_SEARCH && !body.touches(from.add(0, way * clear, 0), new Vec3(0, way * SOAR_STEP, 0))) {
            clear += SOAR_STEP;
        }
        return clear;
    }

    private void land(final Body body, final long now, final Move move) {
        if (this.isAfloat()) {
            // it would sink, and hold its breath for 15 seconds. so it stays afloat, for as long as nobody wants it elsewhere
            this.landingPlace = null;
            this.landingSearch = null;
            move.jump = body.inDeepWater();
            move.fold = move.jump && body.gliding();
            this.down = this.isWantedOnFoot() ? this.down + 1 : 0;
            if (this.down > 0 && !body.gliding() || this.down > STAND_TICKS) {
                this.order = null; // whoever goes on foot from here can swim as well
                this.landingHeading = null;
                this.down = 0;
            }
            return;
        }
        if (body.onGround() || !body.gliding()) {
            this.stand(body, move);
            return;
        }
        this.down = 0;
        this.coolGround = null;
        this.walked = 0;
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
                this.turnFromWall(body);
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
        move.sneak = height < 1; // the first touch can be right at an edge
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
            final double climb = height >= GROUND_SEARCH && pos.y < this.landingFrom - VOID_BLOCKS ? 0.5 : climbOver(body, height);
            this.cross(body, now, move, this.landingHeading, climb, !this.landingSearch.isBusyWithGlides());
            return;
        }
        final Vec3 to = new Vec3(place.at.x - pos.x, 0, place.at.z - pos.z);
        this.landingNearest = Math.min(this.landingNearest, to.length());
        this.circling |= place.radius > 0 && to.length() < place.radius + CIRCLE_NEAR;
        if (this.circling) {
            this.circle(body, move, to, place.radius, height);
        } else if (place.way == null) {
            final double climb = place.up && pos.y < place.at.y ? STEEP_CLIMB : climbOver(body, height);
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
     * How steeply it has to climb to be high enough over what isn't dry. Under a roof that's halfway up to it
     */
    private static double climbOver(final Body body, final double height) {
        if (height >= CROSSING_HEIGHT) {
            return 0;
        }
        double room = 0;
        while (room < CROSSING_HEIGHT && !body.touches(body.position().add(0, room + 1, 0))) {
            room++;
        }
        return room >= CROSSING_HEIGHT ? 0.5 : Math.max(0, Math.min(0.5, (room - height) / FIREWORK_BLOCKS));
    }

    private boolean isAfloat() {
        return this.dry < BOB_TICKS;
    }

    /**
     * Whether it is down where it has to do something all the time, or it sinks or burns
     */
    private boolean cannotStay(final Body body) {
        return !body.gliding() && (this.isAfloat() || body.onGround() && body.onMagma());
    }

    private boolean isWantedOnFoot() {
        return this.work != null && this.work.wanted();
    }

    /**
     * It touches the ground at up to a block a tick, and slides on. Let go of there, and it goes over the edge of a ledge and
     * falls all the way down
     */
    private void stand(final Body body, final Move move) {
        this.landingPlace = null;
        this.landingSearch = null;
        final boolean ground = body.onGround();
        if (!ground && body.motion().equals(Vec3.ZERO) && ++this.hanging < LOADING_TICKS) {
            return; // it isn't falling yet, and there's nothing to see below
        }
        this.hanging = 0;
        if (body.gliding()) {
            // the server ends a glide, and one that stalls does that seconds later. until then the smallest step over an edge is a
            // flight, and it may be put back to where it was in the air
            move.sneak = true;
            return;
        }
        if (!ground) {
            this.coolGround = null; // something has pushed it off, and the way there may be another one from below
        }
        final boolean stands = ground && flat(body.motion()) < STANDING;
        if (ground && !this.isWantedOnFoot() && (stands || this.coolGround != null) && this.leaveHotGround(body, move)) {
            return;
        }
        if (stands || (ground || body.motion().y > -HANGING_SINK) && ++this.down > STAND_TICKS) {
            this.order = null;
            this.landingHeading = null;
            this.coolGround = null;
            this.walked = 0;
            this.down = 0;
            move.done = true;
            return;
        }
        move.sneak = true;
        // it got over an edge after all. there's time to glide on
        move.jump = !ground && !this.jumped && body.elytra() > 1 && body.motion().y < -0.1 && !(body.dryGround(body.position()) > body.position().y - FALL_AGAIN);
    }

    /**
     * Nobody moves the player any more once it's let go, so where the ground hurts it would stand there until it's dead
     *
     * @return false when it doesn't hurt here, or nothing can be done about that
     */
    private boolean leaveHotGround(final Body body, final Move move) {
        final Vec3 pos = body.position();
        final Vec3 way = this.coolGround == null ? Vec3.ZERO : new Vec3(this.coolGround.x - pos.x, 0, this.coolGround.z - pos.z);
        if (this.coolGround != null && (way.length() < WALK_NEAR || this.walked >= WALK_TICKS)) {
            this.coolGround = null;
        }
        if (this.coolGround == null) {
            if (!body.onMagma() && !body.hurts(pos)) {
                return false;
            }
            if (this.walked >= WALK_TICKS) {
                move.sneak = body.onMagma(); // which does nothing to whoever sneaks
                return move.sneak;
            }
            if (this.walked % WALK_SEARCH_TICKS == 0) {
                this.coolGround = coolGround(body);
            }
        }
        this.walked++;
        move.sneak = true; // not over an edge
        if (this.coolGround != null) {
            move.look = SwarmPilot.unit(new Vec3(this.coolGround.x - pos.x, 0, this.coolGround.z - pos.z));
            move.walk = true;
        }
        return true;
    }

    /**
     * The nearest place to stand that doesn't hurt, with nothing in the way there but ground that does. Or {@code null}
     */
    private static Vec3 coolGround(final Body body) {
        final Vec3 pos = body.position();
        final double[] heights = new double[WALK_WAYS];
        Arrays.fill(heights, pos.y);
        for (double far = WALK_STEP; far <= WALK_BLOCKS; far += WALK_STEP) {
            for (int i = 0; i < WALK_WAYS; i++) {
                final double angle = 2 * Math.PI * i / WALK_WAYS;
                final Vec3 at = new Vec3(pos.x + Math.cos(angle) * far, heights[i], pos.z + Math.sin(angle) * far);
                boolean cool = true;
                double height = Double.NaN;
                for (int corner = 0; corner < 5 && !Double.isNaN(heights[i]); corner++) {
                    // the middle first, and then all four corners of a player
                    final double x = corner == 0 ? at.x : at.x + (corner % 2 == 0 ? SIDE : -SIDE);
                    final double z = corner == 0 ? at.z : at.z + (corner > 2 ? SIDE : -SIDE);
                    final double ground = body.dryGround(new Vec3(x, at.y + TALL, z));
                    if (!(Math.abs(ground - at.y) <= WALK_STEP)) {
                        heights[i] = Double.NaN;
                        break;
                    }
                    height = corner == 0 ? ground : height;
                    cool &= !body.hurts(new Vec3(x, ground, z));
                }
                if (Double.isNaN(heights[i])) {
                    continue;
                }
                heights[i] = height;
                if (cool) {
                    return new Vec3(at.x, height, at.z);
                }
            }
        }
        return null;
    }

    /**
     * Between walls a glide can lose all its speed. Then it drops like a stone, and no look slows that down any more before the
     * ground comes. A firework does. With its nose level it floats down instead, which is fine over land, and over lava or water
     * only takes longer
     */
    private void catchFall(final Body body, final long now, final Move move) {
        final Vec3 motion = body.motion();
        final boolean wet = Double.isNaN(body.dryGround(body.position()));
        final boolean floats = wet && motion.y < 0 && (flat(motion) < STALLED || endsWet(body, move.look));
        if (this.dives || move.firework || body.boosted() || now < this.nextFirework || body.fireworks() == 0 || !floats && this.fallen <= (wet ? FALL_WET : FALL_BLOCKS)
                || !body.touches(body.position(), new Vec3(0, Math.min(-FALL_SEARCH, motion.y * CATCH_TICKS), 0))
                || !floats && SwarmAir.glide(motion, SwarmAir.level(motion, move.look, false, SINK), false).y >= -SINK) {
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
     * Whether a glide is just about to end in lava or water, short of the ground that it was meant for. That can be much too slow
     * and gentle for a fall
     */
    private static boolean endsWet(final Body body, final Vec3 look) {
        Vec3 pos = body.position();
        Vec3 motion = body.motion();
        int touched = 0;
        for (int tick = 0; tick < CATCH_TICKS && touched < SHORE_TICKS; tick++) {
            motion = SwarmAir.glide(motion, look, false);
            pos = pos.add(motion);
            if (!Double.isNaN(body.dryGround(pos))) {
                return false;
            }
            touched += touched > 0 || body.touches(pos) ? 1 : 0;
        }
        return touched == SHORE_TICKS;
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
     * In a cave the way straight on ends at a wall, and pressing on there finds nothing new
     */
    private void turnFromWall(final Body body) {
        final Vec3 pos = body.position();
        final double free = freeAhead(body, pos, this.landingHeading);
        if (free >= WALL_AHEAD || this.patch != null && this.patchPasses < PATCH_PASSES && flat(pos.subtract(this.patch)) < free) {
            return;
        }
        double most = free;
        final double ahead = Math.atan2(this.landingHeading.z, this.landingHeading.x);
        for (int i = 1; i < WALL_WAYS && most < 2 * WALL_AHEAD; i++) {
            final double angle = ahead + (i % 2 == 0 ? -1 : 1) * ((i + 1) / 2) * 2 * Math.PI / WALL_WAYS;
            final Vec3 way = new Vec3(Math.cos(angle), 0, Math.sin(angle));
            final double there = freeAhead(body, pos, way);
            if (there > most) {
                most = there;
                this.landingHeading = way;
            }
        }
    }

    private static double freeAhead(final Body body, final Vec3 pos, final Vec3 way) {
        double free = 0;
        while (free < 2 * WALL_AHEAD && !body.touches(pos.add(way.scale(free + 1)))) {
            free++;
        }
        return free;
    }

    /**
     * How fast it has to sink to be down before its elytra is worn out, or it falls the rest of the way. One like that loses a
     * point of durability a second, and glides on all but the last. With Unbreaking it only may lose one, so a point lasts longer,
     * and the fewer are left the less that is to be counted on
     */
    private double hurry(final Body body) {
        if (body.elytra() >= WORN_ELYTRA) {
            return 0;
        }
        final double ground = body.dryGround(body.position());
        final int points = Math.max(0, body.elytra() - 2);
        final int level = body.unbreaking();
        final double seconds = Math.max(points, points * (level + 1) - UNLUCKY * Math.sqrt(points * level * (level + 1)));
        return Double.isNaN(ground) ? 0 : (body.position().y - ground) / Math.max(1, seconds * 20 - WORN_SPARE_TICKS);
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
        final double hurry = this.hurry(body);
        this.dives = hurry > EASY_SINK && height > FLARE_HEIGHT - motion.y * FLARE_TICKS;
        final double climb = this.dives ? -EASY_CLIMB - (hurry - EASY_SINK) * CLIMB_PER_SINK
                : height >= GROUND_SEARCH ? -HIGH_CLIMB : height > FLARE_HEIGHT ? -EASY_CLIMB : motion.length() > 0.7 ? 0.1 : 0;
        final Vec3 wanted = SwarmPilot.unit(round.add(0, climb, 0));
        // on the way down it may brush the edge of a higher place
        final boolean save = !this.dives && this.fallen > FALL_BLOCKS && this.nearGround(body);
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
            this.watch(other.name, other.red);
            final SwarmSight sight = this.sights.computeIfAbsent(other.name, x -> new SwarmSight(this.sightDelay));
            final boolean moved = sight.see(other.at, now);
            // who stands still in a fire is hurt as well. then it's the old place once more
            if (moved || this.hits.contains(other.name) && sight.fix() != null) {
                final SwarmFix fix = sight.fix();
                final JsonObject saw = this.line("saw");
                saw.addProperty("t", fix.time - this.setBack);
                saw.addProperty("other", other.name);
                saw.add("p", vec(fix.at));
                saw.addProperty("gliding", other.gliding);
                if (this.hits.remove(other.name)) {
                    saw.addProperty("hurt", true);
                }
                this.out.add(saw.toString());
            }
        }
    }

    /**
     * A hit starts the count of red ticks over, whoever it came from and whatever it cost. It's said with the next line about them
     */
    private void watch(final String who, final int red) {
        final Integer before = this.reds.put(who, red);
        if (red > (before == null ? 0 : before)) {
            this.hits.add(who);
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
        this.watch(this.name, body.red());
        if (this.hits.remove(this.name)) {
            state.addProperty("hurt", true);
        }
        state.addProperty("gliding", body.gliding());
        state.addProperty("rockets", body.fireworks());
        // for a scout the others count as well, because it puts them on in the air
        state.addProperty("wing", body.elytra() + (this.scouts && body.elytra() > 0 ? body.spareElytra() : 0));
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
