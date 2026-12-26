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
 * hurts it takes the look that hurts least: up or back, which costs speed, or past it.
 */
final class SwarmTouchdown {

    private static final int TICKS = 24;
    private static final double[] TURNS = {0, 15, -15, 35, -35, 60, -60, 90, -90, 135, -135, 180};
    private static final double[] CLIMBS = {0, 0.2, 0.45, 0.75};
    // out of a pocket in a roof the only way is down. with a firework burning, and only with this many ticks of room below
    private static final double[] UNDER_ROOF = {0, 0.2, 0.45, 0.75, -0.3, -0.6};
    private static final double ROOF = 16;
    private static final double DOWN_TICKS = 7;
    // what something is worth that only just hurts less, so that it doesn't turn away for nothing
    private static final double TURN_COST = 0.4;
    // the clearance of Blocks. only what is above the feet is a wall, the ground right below them isn't
    private static final double CLEARANCE = 0.301;
    private static final double BEHIND = 0.3;
    // what is left of the speed after a tick on the ground
    private static final double GROUND_SLOWS = 0.546;
    private static final int DRY_AROUND = 3;
    // down in lava or water, and over it at the end of what it looks at
    private static final double NOWHERE = 10000;
    private static final double OVER = 1000;
    // the game counts a glide that sinks faster than this as a fall
    private static final double SINK = 0.5;
    private static final double SINK_COST = 10;
    // for each of the places around it that isn't dry. more than any wall costs
    private static final double WET = 100;
    private static final double HURTS = 0.1;

    private SwarmTouchdown() {}

    /**
     * @param look    where it would look on this tick
     * @param boosted whether a firework pushes it. nobody knows for how much longer, so a look has to do for both: when it's
     *                over right away, and when it goes on
     * @param fallen  how far it has fallen already, for the damage of the first touch
     */
    static Vec3 soften(final SwarmBot.Body body, final Vec3 look, final boolean boosted, final double fallen) {
        double least = harm(body, look, boosted, fallen, Double.POSITIVE_INFINITY);
        if (least < NOWHERE && least % WET < HURTS) {
            return look;
        }
        Vec3 best = look;
        final double ahead = Math.atan2(look.z, look.x);
        final double[] climbs = boosted && body.touches(body.position(), new Vec3(0, ROOF, 0)) ? UNDER_ROOF : CLIMBS;
        for (final double turn : TURNS) {
            final double angle = ahead + Math.toRadians(turn);
            for (final double climb : climbs) {
                if (climb < 0 && body.touches(body.position(), new Vec3(0, climb * DOWN_TICKS, 0))) {
                    continue;
                }
                final double flat = Math.sqrt(1 - climb * climb);
                final Vec3 other = new Vec3(Math.cos(angle) * flat, climb, Math.sin(angle) * flat);
                final double cost = TURN_COST * (1 + Math.abs(turn) / 90);
                final double harm = cost + harm(body, other, boosted, fallen, least - cost);
                if (harm < least) {
                    least = harm;
                    best = other;
                }
            }
        }
        return best;
    }

    /**
     * Whether there's no way up from here, because it has just flown up against something or would touch nothing a little lower
     */
    static boolean isUnderRoof(final SwarmBot.Body body) {
        return Math.abs(body.motion().y) < 1e-3 || !body.touches(body.position().subtract(0, CLEARANCE, 0));
    }

    /**
     * The health that it takes to hold this look from here on, or more than the most when it is more than that
     */
    private static double harm(final SwarmBot.Body body, final Vec3 look, final boolean boosted, final double fallen, final double most) {
        final double harm = harm(body, look, boosted ? 1 : 0, fallen, most);
        return boosted && harm < most ? Math.max(harm, harm(body, look, TICKS, fallen, most)) : harm;
    }

    private static double harm(final SwarmBot.Body body, final Vec3 look, final int boost, final double before, final double most) {
        Vec3 pos = body.position();
        Vec3 move = body.motion();
        double harm = 0;
        double fallen = Math.max(1, before);
        int ground = 0;
        for (int tick = 0; tick < TICKS && harm < most; tick++) {
            if (move.y > -0.5) {
                fallen = Math.min(fallen, 1);
            }
            // the glide goes on for one more tick on the ground, and then it slides
            move = ground < 2 ? SwarmAir.glide(move, look, tick < boost) : new Vec3(move.x * GROUND_SLOWS, -0.08, move.z * GROUND_SLOWS);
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
        if (ground == 0) {
            // it would fall on. whoever has no speed left and looks up does that, and level it would float down
            harm += Math.max(0, -move.y - SINK) * SINK_COST;
        }
        if (harm >= body.health()) {
            harm += NOWHERE; // or it would rather die at a wall than come out over lava, which it can still leave
        }
        return harm < most ? harm + wet(body, pos, ground > 0) : harm;
    }

    private static double wet(final SwarmBot.Body body, final Vec3 pos, final boolean down) {
        double wet = 0;
        for (int x = -DRY_AROUND; x <= DRY_AROUND; x += DRY_AROUND) {
            for (int z = -DRY_AROUND; z <= DRY_AROUND; z += DRY_AROUND) {
                if (Double.isNaN(body.dryGround(pos.add(x, 0.5, z)))) {
                    wet += x == 0 && z == 0 ? down ? NOWHERE : OVER : WET;
                }
            }
        }
        return wet;
    }
}
