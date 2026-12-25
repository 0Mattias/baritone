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
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * An order from the planner, as swarm-link version 1 describes it.
 */
public final class SwarmOrder {

    public enum Kind {
        /**
         * Be at a point that moves, and stay with it
         */
        FLY,
        /**
         * Cut a player off and hit it
         */
        MEET,
        /**
         * Go to a place however far off, by Baritone's own pathfinder
         */
        TRAVEL,
        /**
         * Hold a look and light no fireworks. Only a test's runner is told to
         */
        GLIDE,
        /**
         * Like {@link #FLY}, up on fireworks and down without them where that is quicker
         */
        SWEEP,
        /**
         * Stay beside a player and keep others off
         */
        GUARD,
        /**
         * Go to the supplies, and take fireworks and an elytra there
         */
        REFILL,
        /**
         * Go that way high over the land and with hardly any fireworks, to see it
         */
        SCOUT,
        LAND,
        /**
         * Something a newer planner came up with
         */
        UNKNOWN
    }

    public final long n;
    /**
     * The last server tick it is good for
     */
    public final long until;
    public final Kind kind;
    /**
     * The point to be at or to go to, or where the planner has the player. For a glide, its {@code vel} is the look to hold
     */
    public final SwarmFix told;
    /**
     * The player to meet, or to stay with
     */
    public final String other;
    /**
     * With nowhere to cut the player off, turn in behind it instead of flying alongside. Only there to compare with.
     */
    public final boolean alone;
    /**
     * Come down at the end of a journey, instead of circling there
     */
    public final boolean land;
    /**
     * The dimension that a journey's end or the supplies are in, or {@code null} if the planner didn't say
     */
    public final String dimension;
    /**
     * For {@link Kind#GUARD}: where to be, seen from the player
     */
    public final Vec3 off;
    /**
     * For {@link Kind#GUARD}: who may be hit, this bot's own one first. Nobody else ever is
     */
    public final List<String> foes;
    /**
     * For {@link Kind#GUARD}: go for one of them who is within this many blocks of the player. For {@link Kind#SCOUT}: no higher
     * than about this
     */
    public final double out;
    /**
     * Unless it's told otherwise, a scout flies no higher than about this
     */
    private static final double SCOUT_HIGH = 330;
    /**
     * For {@link Kind#REFILL}: until it has this many fireworks, and this much is left of its elytra. The supplies are in
     * {@link #told}
     */
    public final int rockets;
    public final int wing;

    public SwarmOrder(final long n, final long until, final Kind kind, final SwarmFix told, final String other, final boolean alone) {
        this(n, until, kind, told, other, alone, false, null);
    }

    private SwarmOrder(final long n, final long until, final Kind kind, final SwarmFix told, final String other, final boolean alone, final boolean land, final String dimension) {
        this.n = n;
        this.until = until;
        this.kind = kind;
        this.told = told;
        this.other = other;
        this.alone = alone;
        this.land = land;
        this.dimension = dimension;
        this.off = Vec3.ZERO;
        this.foes = Collections.emptyList();
        this.out = 0;
        this.rockets = 0;
        this.wing = 0;
    }

    private SwarmOrder(final long n, final long until, final Kind kind, final SwarmFix told, final String other, final Vec3 off, final List<String> foes, final double out, final int rockets, final int wing, final String dimension) {
        this.n = n;
        this.until = until;
        this.kind = kind;
        this.told = told;
        this.other = other;
        this.alone = false;
        this.land = false;
        this.dimension = dimension;
        this.off = off;
        this.foes = foes;
        this.out = out;
        this.rockets = rockets;
        this.wing = wing;
    }

    /**
     * The way to the supplies of this order
     */
    SwarmOrder toSupplies() {
        return new SwarmOrder(this.n, this.until, Kind.TRAVEL, this.told, null, false, true, this.dimension);
    }

    /**
     * This order, but to wait around a point
     */
    SwarmOrder waitingAt(final Vec3 at, final long now) {
        return new SwarmOrder(this.n, this.until, Kind.FLY, new SwarmFix(at, Vec3.ZERO, now), null, false);
    }

    /**
     * This order on a clock that is this much ahead, except for {@link #until}
     */
    SwarmOrder later(final long ticks) {
        if (this.told == null || ticks == 0 || this.kind == Kind.REFILL || this.kind == Kind.SCOUT) {
            return this;
        }
        final SwarmFix told = new SwarmFix(this.told.at, this.told.vel, this.told.time + ticks);
        if (this.kind == Kind.GUARD) {
            return new SwarmOrder(this.n, this.until, this.kind, told, this.other, this.off, this.foes, this.out, 0, 0, null);
        }
        return new SwarmOrder(this.n, this.until, this.kind, told, this.other, this.alone, this.land, this.dimension);
    }

    public static SwarmOrder land(final long n) {
        return new SwarmOrder(n, Long.MAX_VALUE, Kind.LAND, null, null, false);
    }

    /**
     * @throws RuntimeException if a field is missing or isn't what it should be
     */
    public static SwarmOrder read(final JsonObject order) {
        return readAct(order.get("n").getAsLong(), order.get("until").getAsLong(), order.getAsJsonObject("act"));
    }

    public static SwarmOrder readAct(final long n, final long until, final JsonObject act) {
        switch (act.get("do").getAsString()) {
            case "fly":
                return new SwarmOrder(n, until, Kind.FLY, readFix(act, "from"), null, false);
            case "meet":
                return new SwarmOrder(n, until, Kind.MEET, readFix(act, "from"), act.get("other").getAsString(), act.has("alone") && act.get("alone").getAsBoolean());
            case "glide":
                return new SwarmOrder(n, until, Kind.GLIDE, new SwarmFix(Vec3.ZERO, readVec(act.getAsJsonArray("way")), 0), null, false);
            case "travel":
                return new SwarmOrder(n, until, Kind.TRAVEL, new SwarmFix(readVec(act.getAsJsonArray("to")), Vec3.ZERO, 0), null, false,
                        act.has("land") && act.get("land").getAsBoolean(), act.has("dim") ? act.get("dim").getAsString() : null);
            case "sweep":
                return new SwarmOrder(n, until, Kind.SWEEP, readFix(act, "from"), null, false);
            case "guard":
                return new SwarmOrder(n, until, Kind.GUARD, readFix(act, "from"), act.get("other").getAsString(), readVec(act.getAsJsonArray("off")),
                        names(act), act.has("out") ? act.get("out").getAsDouble() : 0, 0, 0, null);
            case "refill":
                return new SwarmOrder(n, until, Kind.REFILL, new SwarmFix(readVec(act.getAsJsonArray("at")), Vec3.ZERO, 0), null, Vec3.ZERO, Collections.emptyList(), 0,
                        act.get("rockets").getAsInt(), act.get("wing").getAsInt(), act.has("dim") ? act.get("dim").getAsString() : null);
            case "scout":
                return new SwarmOrder(n, until, Kind.SCOUT, new SwarmFix(readVec(act.getAsJsonArray("to")), Vec3.ZERO, 0), null, Vec3.ZERO, Collections.emptyList(),
                        act.has("high") ? act.get("high").getAsDouble() : SCOUT_HIGH, 0, 0, null);
            case "land":
                return new SwarmOrder(n, until, Kind.LAND, null, null, false);
            default:
                return new SwarmOrder(n, until, Kind.UNKNOWN, null, null, false);
        }
    }

    private static List<String> names(final JsonObject act) {
        final List<String> names = new ArrayList<>();
        if (act.has("foes")) {
            act.getAsJsonArray("foes").forEach(name -> names.add(name.getAsString()));
        }
        return Collections.unmodifiableList(names);
    }

    public static SwarmFix readFix(final JsonObject from, final String time) {
        return new SwarmFix(readVec(from.getAsJsonArray("at")), readVec(from.getAsJsonArray("vel")), from.get(time).getAsLong());
    }

    public static Vec3 readVec(final JsonArray v) {
        final Vec3 vec = new Vec3(v.get(0).getAsDouble(), v.get(1).getAsDouble(), v.get(2).getAsDouble());
        if (!(Math.abs(vec.x) < 1e8 && Math.abs(vec.y) < 1e8 && Math.abs(vec.z) < 1e8)) {
            throw new IllegalArgumentException("a place outside the world");
        }
        return vec;
    }
}
