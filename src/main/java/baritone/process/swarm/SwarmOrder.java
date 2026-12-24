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
         * Hold a look and light no fireworks. Only a test's runner is told to
         */
        GLIDE,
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
     * The point to be at, or where the planner has the player. For a glide, its {@code vel} is the look to hold
     */
    public final SwarmFix told;
    /**
     * The player to meet
     */
    public final String other;
    /**
     * With nowhere to cut the player off, turn in behind it instead of flying alongside. Only there to compare with.
     */
    public final boolean alone;

    public SwarmOrder(final long n, final long until, final Kind kind, final SwarmFix told, final String other, final boolean alone) {
        this.n = n;
        this.until = until;
        this.kind = kind;
        this.told = told;
        this.other = other;
        this.alone = alone;
    }

    /**
     * This order on a clock that is this much ahead, except for {@link #until}
     */
    SwarmOrder later(final long ticks) {
        if (this.told == null || ticks == 0) {
            return this;
        }
        return new SwarmOrder(this.n, this.until, this.kind, new SwarmFix(this.told.at, this.told.vel, this.told.time + ticks), this.other, this.alone);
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
            case "land":
                return new SwarmOrder(n, until, Kind.LAND, null, null, false);
            default:
                return new SwarmOrder(n, until, Kind.UNKNOWN, null, null, false);
        }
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
