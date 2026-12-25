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
 * How a scout gets far: down for speed and up again with it, over and over. A slow wave gains a little height each time, and
 * goes on for ever without a firework, at 28 blocks a second. A quick one gets there with 35 and loses a little, so now and then
 * it needs some. These numbers are for 32 blocks a second and about two fireworks a minute, so that a stack of them and an
 * elytra with Unbreaking III are used up together. They were found by trying thousands of them over real land.
 */
final class SwarmWave {

    // on the way down it pulls up at this speed, and on the way up it goes down again at that one, in blocks a tick over the
    // ground. the first two are for low over the land
    private static final double WIN_FAST = 2.64;
    private static final double WIN_SLOW = 0.45;
    private static final double FAST = 2.45;
    private static final double SLOW = 0.65;
    private static final double DOWN = -36.7;
    private static final double UP = 37.9;
    // degrees a tick
    private static final double TURN = 6.9;
    // up to this far over the floor it is out to win height
    private static final double WANTED = 110;
    // a dive that sinks this fast goes on down for so many times as much while it pulls out
    private static final double PULL_OUT = 15.5;
    // this near to the floor and this slow only a firework helps, and then up to there
    private static final double KICK_BELOW = 47;
    private static final double KICK_SLOW = 0.97;
    private static final double KICK_TO = 112;
    private static final double KICK_UP = 52.6;
    // a dive that is stopped by something in between would only fall
    private static final double LEAST_SPEED = 0.15;
    private static final double HARDLY_UP = 100;

    private boolean down;
    private boolean kicks;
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
            if (over < PULL_OUT * Math.max(0, -vel.y) || speed > (win ? WIN_FAST : FAST)) {
                this.down = false;
            }
        } else if (speed < (win ? WIN_SLOW : SLOW) || at.y > high) {
            this.down = true;
        }
        final double wanted = this.down ? DOWN : UP;
        this.pitch += Math.max(-TURN, Math.min(TURN, wanted - this.pitch));
        return new SwarmSoar.Step(tip(way, this.pitch), true);
    }

    private static Vec3 tip(final Vec3 way, final double degrees) {
        final double length = Math.max(Math.sqrt(way.x * way.x + way.z * way.z), 1e-9);
        final double level = Math.cos(Math.toRadians(degrees));
        return new Vec3(way.x / length * level, Math.sin(Math.toRadians(degrees)), way.z / length * level);
    }
}
