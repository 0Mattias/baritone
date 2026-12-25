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
 * How a scout gets far: down for speed and up again with it, over and over. Done right a glide gains more height on the way up
 * than it lost on the way down, so it goes on for as long as the elytra lasts, at the speed of fireworks and without any.
 * They are only for getting up there, and for when the land comes too near. The numbers were found by trying some hundreds of
 * them over made-up land, see {@code swarm/scouts}.
 */
final class SwarmWave {

    // on the way down it pulls up at this speed, and on the way up it goes down again at that one, in blocks a tick over the
    // ground. the first two win height, the others are quicker
    private static final double WIN_FAST = 2.78;
    private static final double WIN_SLOW = 0.6;
    private static final double FAST = 2.9;
    private static final double SLOW = 0.44;
    private static final double DOWN = -32.4;
    private static final double UP = 41.4;
    // degrees a tick
    private static final double TURN = 10.1;
    // up to this far over the floor it is out to win height
    private static final double WANTED = 160;
    // a dive that sinks this fast goes on down for so many times as much while it pulls out
    private static final double PULL_OUT = 15.4;
    // this near to the floor and this slow only a firework helps, and then up to there
    private static final double KICK_BELOW = 32;
    private static final double KICK_SLOW = 1.05;
    private static final double KICK_TO = 125;
    private static final double KICK_UP = 36;
    // a dive that is stopped by something in between would only fall
    private static final double LEAST_SPEED = 0.15;
    private static final double HARDLY_UP = 100;
    // a dive that the floor ends before it is this fast leads to a lower one, and so on. so there is a firework on the way up,
    // once it's this slow, when that has the most of it
    private static final double FAST_ENOUGH = 2.27;
    private static final double LIFT_SLOW = 1.26;

    private boolean down;
    private boolean kicks;
    private boolean lifts;
    private double pitch;

    /**
     * To be asked once a tick
     *
     * @param way   where to, only the direction over the ground counts
     * @param floor how low it may get. what is ahead reaches up to a little below that
     * @param high  no higher than about this
     */
    SwarmSoar.Step steer(final Vec3 at, final Vec3 vel, final Vec3 way, final double floor, final double high) {
        final double speed = Math.sqrt(vel.x * vel.x + vel.z * vel.z);
        final double over = at.y - floor;
        if (over < KICK_BELOW && speed < KICK_SLOW || over < 0 || speed < LEAST_SPEED && over < HARDLY_UP) {
            this.kicks = true;
        }
        if (this.lifts && !this.down && speed < LIFT_SLOW) {
            this.kicks = true;
            this.lifts = false;
        }
        if (this.kicks && over > KICK_TO) {
            this.kicks = false;
        }
        if (this.kicks) {
            this.down = false;
            this.pitch = KICK_UP;
            return new SwarmSoar.Step(tip(way, KICK_UP), false);
        }
        final boolean win = over < WANTED;
        if (this.down) {
            final boolean low = over < PULL_OUT * Math.max(0, -vel.y);
            if (low || speed > (win ? WIN_FAST : FAST)) {
                this.down = false;
                this.lifts = low && speed < FAST_ENOUGH;
            }
        } else if (speed < (win ? WIN_SLOW : SLOW)) {
            this.down = true;
        }
        final double wanted = this.down ? DOWN : at.y > high ? 0 : UP;
        this.pitch += Math.max(-TURN, Math.min(TURN, wanted - this.pitch));
        return new SwarmSoar.Step(tip(way, this.pitch), true);
    }

    private static Vec3 tip(final Vec3 way, final double degrees) {
        final double length = Math.max(Math.sqrt(way.x * way.x + way.z * way.z), 1e-9);
        final double level = Math.cos(Math.toRadians(degrees));
        return new Vec3(way.x / length * level, Math.sin(Math.toRadians(degrees)), way.z / length * level);
    }
}
