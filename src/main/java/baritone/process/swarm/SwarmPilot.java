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
 * Which way to look for an order. The same rule as the planner's own {@code swarm-pilot}, which its simulation is flown
 * with: {@code SwarmPilotTest} holds this to the directions that one takes. Knows nothing about walls, see
 * {@link SwarmAir} for those.
 */
public final class SwarmPilot {

    /**
     * What an elytra does on fireworks, in blocks per tick
     */
    public static final double CRUISE = 1.683;
    // from here on in, straight at the player. any further out, and a bot falls in behind it at equal speed, out of reach
    private static final double TURN_IN = 3;
    // close in, a bot aims this many ticks ahead of where it sees the player: half as many as the place is old, within these
    // two. over a network a place is older, and with too little lead a bot ends up behind the player, just out of reach
    private static final double LEAST_LEAD_TICKS = 0.5;
    private static final double MOST_LEAD_TICKS = 1.4;

    private SwarmPilot() {}

    /**
     * @param eye what we see of the player to meet ourselves, or {@code null}
     * @return a direction one block long
     */
    public static Vec3 steer(final Vec3 me, final SwarmOrder order, final SwarmFix eye, final long now) {
        if (order.kind == SwarmOrder.Kind.MEET) {
            // our own eyes, unless what the planner says is newer
            final boolean own = eye != null && (eye.time >= order.told.time || now - eye.time <= 10);
            return cutOff(me, own ? eye : order.told, now, order.alone);
        }
        return order.kind == SwarmOrder.Kind.GLIDE ? unit(order.told.vel) : join(me, order.told, now);
    }

    /**
     * In how many ticks something flying at {@link #CRUISE} from here can be where {@code d}, moving by {@code vel}, will
     * be. NaN if it never can.
     */
    static double meeting(final Vec3 d, final Vec3 vel) {
        return meeting(d, vel, CRUISE);
    }

    static double meeting(final Vec3 d, final Vec3 vel, final double speed) {
        final double a = vel.dot(vel) - speed * speed;
        final double b = 2 * vel.dot(d);
        final double c = d.dot(d);
        if (Math.abs(a) < 0.05) {
            return b < -1e-6 ? -c / b : Double.NaN;
        }
        final double q = b * b - 4 * a * c;
        if (q < 0) {
            return Double.NaN;
        }
        final double s = Math.sqrt(q);
        final double one = (-b - s) / (2 * a);
        final double two = (-b + s) / (2 * a);
        if (one > 0 && two > 0) {
            return Math.min(one, two);
        }
        return one > 0 ? one : two > 0 ? two : Double.NaN;
    }

    /**
     * Straight to where the player can be met. When there is no such place, alongside it and not behind it: at equal speed
     * nobody is caught from behind, but one that's kept between us has to turn into somebody.
     */
    private static Vec3 cutOff(final Vec3 me, final SwarmFix player, final long now, final boolean alone) {
        final Vec3 seen = player.at.subtract(me);
        final double near = seen.length();
        // close in, aim at where it is seen: that is where a hit is judged. a little ahead of that, to stay there afterwards
        final double lead = Math.max(LEAST_LEAD_TICKS, Math.min(MOST_LEAD_TICKS, (now - player.time) * 0.5));
        final Vec3 d = near > 12 ? player.on(now).subtract(me) : seen.add(player.vel.scale(lead));
        final double ticks = meeting(d, player.vel);
        if (ticks < 400) { // false for NaN
            return unit(d.add(player.vel.scale(ticks)));
        }
        if (near > TURN_IN && !alone) {
            // come in faster while there is room, or a player that turns finds a gap that is still open
            return unit(unit(player.vel).add(unit(d).scale(near > 25 ? 0.3 : 0.15)));
        }
        return unit(d);
    }

    /**
     * To a point that may move, and then along with it
     */
    private static Vec3 join(final Vec3 me, final SwarmFix point, final long now) {
        final Vec3 d = point.on(now).subtract(me);
        if (point.vel.length() < 0.3) {
            if (d.length() > 24) {
                return unit(d);
            }
            // wait by circling, 12 blocks out
            final double r = Math.max(Math.sqrt(d.x * d.x + d.z * d.z), 0.01);
            final double in = (r - 12) / 12 / r;
            return unit(new Vec3(-d.z / r + d.x * in, d.y * 0.05, d.x / r + d.z * in));
        }
        final Vec3 along = unit(point.vel);
        if (d.length() < 10) {
            return unit(along.add(d.subtract(along.scale(d.dot(along))).scale(0.05)));
        }
        final double ticks = meeting(d, point.vel);
        if (ticks < 2400) {
            return unit(d.add(point.vel.scale(ticks)));
        }
        return unit(along.add(unit(d).scale(0.15)));
    }

    // Vec3.normalize gives zero for a short vector, and there is no looking nowhere
    static Vec3 unit(final Vec3 v) {
        final double length = v.length();
        return length < 1e-9 ? new Vec3(1, 0, 0) : v.scale(1 / length);
    }
}
