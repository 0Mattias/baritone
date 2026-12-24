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
 * The last moments before a glide comes to the ground. Ground that isn't flat has steps, and whoever runs into the side of
 * one at full speed is hurt by all the speed that it takes. So this goes on with the glide until it stands, and when that
 * hurts it takes the look nearby that hurts least: up, which costs speed, or past it.
 */
final class SwarmTouchdown {

    private static final int TICKS = 24;
    private static final double[] TURNS = {0, 15, -15, 35, -35, 60, -60, 90, -90};
    private static final double[] CLIMBS = {0, 0.15, 0.3, 0.45, 0.6, 0.75};
    // what something is worth that only just hurts less, so that it doesn't turn away for nothing
    private static final double TURN_COST = 0.4;
    // the clearance of Blocks. only what is above the feet is a wall, the ground right below them isn't
    private static final double CLEARANCE = 0.301;
    private static final double BEHIND = 0.3;
    // what is left of the speed after a tick on the ground
    private static final double GROUND_SLOWS = 0.546;
    private static final int DRY_AROUND = 3;
    private static final double NOWHERE = 10000;
    // for each of the places around it that isn't dry. more than any wall costs
    private static final double WET = 100;
    private static final double HURTS = 0.1;

    private SwarmTouchdown() {}

    /**
     * @param look where it would look on this tick, without a firework
     */
    static Vec3 soften(final SwarmBot.Body body, final Vec3 look) {
        double least = harm(body, look, Double.POSITIVE_INFINITY);
        if (least % NOWHERE % WET < HURTS) {
            return look;
        }
        Vec3 best = look;
        final double ahead = Math.atan2(look.z, look.x);
        for (final double turn : TURNS) {
            final double angle = ahead + Math.toRadians(turn);
            for (final double climb : CLIMBS) {
                final double flat = Math.sqrt(1 - climb * climb);
                final Vec3 other = new Vec3(Math.cos(angle) * flat, climb, Math.sin(angle) * flat);
                final double cost = TURN_COST * (1 + Math.abs(turn) / 90);
                final double harm = cost + harm(body, other, least - cost);
                if (harm < least) {
                    least = harm;
                    best = other;
                }
            }
        }
        return best;
    }

    /**
     * The health that it takes to hold this look from here on, or more than the most when it is more than that
     */
    private static double harm(final SwarmBot.Body body, final Vec3 look, final double most) {
        Vec3 pos = body.position();
        Vec3 move = body.motion();
        double harm = 0;
        double fallen = 1;
        int ground = 0;
        for (int tick = 0; tick < TICKS && harm < most; tick++) {
            if (move.y > -0.5) {
                fallen = Math.min(fallen, 1);
            }
            // the glide goes on for one more tick on the ground, and then it slides
            move = ground < 2 ? SwarmAir.glide(move, look, false) : new Vec3(move.x * GROUND_SLOWS, -0.08, move.z * GROUND_SLOWS);
            double x = move.x;
            double y = move.y;
            double z = move.z;
            final Vec3 feet = pos.add(0, CLEARANCE, 0);
            // the step ahead isn't below it yet, only within the clearance
            final Vec3 behind = feet.subtract(Math.signum(x) * BEHIND, 0, Math.signum(z) * BEHIND);
            if (body.touches(y < 0 ? behind : feet, new Vec3(0, y, 0))) {
                if (y < 0) {
                    harm += Math.max(0, Math.ceil(fallen - 3));
                    fallen = 0;
                    ground++;
                }
                y = 0;
            } else {
                fallen += Math.max(0, -y);
            }
            final boolean zFirst = Math.abs(x) < Math.abs(z);
            Vec3 at = feet.add(0, y, 0);
            for (int leg = 0; leg < 2; leg++) {
                final boolean alongZ = zFirst == (leg == 0);
                final Vec3 way = alongZ ? new Vec3(0, 0, z) : new Vec3(x, 0, 0);
                if (!body.touches(at, way)) {
                    at = at.add(way);
                } else if (alongZ) {
                    z = 0;
                } else {
                    x = 0;
                }
            }
            harm += Math.max(0, (Math.sqrt(move.x * move.x + move.z * move.z) - Math.sqrt(x * x + z * z)) * 10 - 3);
            move = new Vec3(x, y, z);
            pos = at.subtract(0, CLEARANCE, 0);
            if (ground > 3) {
                break;
            }
        }
        return harm < most ? harm + wet(body, pos) : harm;
    }

    private static double wet(final SwarmBot.Body body, final Vec3 pos) {
        double wet = 0;
        for (int x = -DRY_AROUND; x <= DRY_AROUND; x += DRY_AROUND) {
            for (int z = -DRY_AROUND; z <= DRY_AROUND; z += DRY_AROUND) {
                if (Double.isNaN(body.dryGround(pos.add(x, 0.5, z)))) {
                    wet += x == 0 && z == 0 ? NOWHERE : WET;
                }
            }
        }
        return wet;
    }
}
