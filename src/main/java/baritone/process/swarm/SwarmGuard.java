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

import java.util.List;

/**
 * How a bot stays close to a player who flies, and when it leaves that place to go for somebody who comes near. At equal speed
 * whoever falls behind stays behind, and whoever only looks at its place overshoots it. So this flies the next moments in its
 * head, for many ways to look, with a firework and without, and takes the one that ends nearest to the place and at its speed.
 * The planner's reference for this is {@code swarm/crates/pilot/src/guard.rs}, and so are the numbers.
 */
public final class SwarmGuard {

    // from here on in it works like that. further off it flies to where its place will be
    private static final double NEAR = 40;
    private static final int TICKS = 12;
    // how much worse it is to be behind the place than ahead of it: whoever is ahead can always wait
    private static final double LATE = 0.7;
    // a firework that burns goes on for about this long
    private static final int BURNS = 8;
    // lower than this it doesn't glide without one
    private static final double LOW = 12;
    // to be at another speed than the place costs this many blocks for each block a tick
    private static final double SPEED = 5;
    // somebody seen longer ago than this isn't gone for
    private static final int FRESH_TICKS = 10;
    // it goes for nobody while it is further from the player than this, beyond the distance in its order
    private static final double BACK = 10;
    private static final int[][] RINGS = {{0, 1}, {6, 6}, {14, 8}, {28, 8}, {50, 8}};

    private SwarmGuard() {}

    /**
     * @param order  a {@link SwarmOrder.Kind#GUARD}
     * @param player what we see of the player to stay with ourselves, or {@code null}
     * @param foes   what we see of those who may be hit, in the order's own order, {@code null} for whoever we don't see
     */
    public static SwarmSoar.Step steer(final SwarmSoar.Me me, final SwarmOrder order, final SwarmFix player, final List<SwarmFix> foes, final long now) {
        final boolean own = player != null && (player.time >= order.told.time || now - player.time <= FRESH_TICKS);
        final SwarmFix fix = own ? player : order.told;
        final Vec3 here = fix.on(now);
        final SwarmFix foe = me.at.distanceTo(here) < order.out + BACK ? foe(me, order, here, foes, now) : null;
        return foe != null ? SwarmSoar.strike(me, foe, now) : keep(me, new SwarmFix(fix.at.add(order.off), fix.vel, fix.time), now);
    }

    /**
     * Its own one, or else the one who is nearest to the player, and a little to this bot as well
     */
    private static SwarmFix foe(final SwarmSoar.Me me, final SwarmOrder order, final Vec3 here, final List<SwarmFix> foes, final long now) {
        SwarmFix best = null;
        double least = Double.POSITIVE_INFINITY;
        for (int i = 0; i < foes.size(); i++) {
            final SwarmFix foe = foes.get(i);
            if (foe == null || now - foe.time > FRESH_TICKS) {
                continue;
            }
            final double off = foe.on(now).distanceTo(here);
            if (off >= order.out) {
                continue;
            }
            if (i == 0) {
                return foe;
            }
            final double far = off + 0.3 * foe.on(now).distanceTo(me.at);
            if (far < least) {
                least = far;
                best = foe;
            }
        }
        return best;
    }

    static SwarmSoar.Step keep(final SwarmSoar.Me me, final SwarmFix place, final long now) {
        final Vec3 d = place.on(now).subtract(me.at);
        if (d.length() > NEAR) {
            return new SwarmSoar.Step(SwarmPilot.steer(me.at, new SwarmOrder(0, 0, SwarmOrder.Kind.FLY, place, null, false), null, now), false);
        }
        // where it will be soon, seen from here
        final Vec3 ahead = d.add(place.vel.scale(10));
        final Vec3 base = SwarmPilot.unit(ahead.length() < 1 ? me.vel : ahead);
        final Vec3 along = SwarmPilot.unit(place.vel.length() > 0.3 ? place.vel : base);
        double least = Double.POSITIVE_INFINITY;
        SwarmSoar.Step best = new SwarmSoar.Step(base, false);
        for (final Vec3 middle : new Vec3[]{base, along}) {
            final Vec3 side = SwarmPilot.unit(Math.abs(middle.y) > 0.98 ? new Vec3(1, 0, 0) : new Vec3(-middle.z, 0, middle.x));
            final Vec3 up = side.cross(middle);
            for (final int[] ring : RINGS) {
                final double off = Math.toRadians(ring[0]);
                for (int i = 0; i < ring[1]; i++) {
                    final double around = i * 2 * Math.PI / ring[1];
                    final Vec3 look = middle.scale(Math.cos(off))
                            .add(side.scale(Math.sin(off) * Math.cos(around)))
                            .add(up.scale(Math.sin(off) * Math.sin(around)));
                    for (int c = 0; c < 2; c++) {
                        final boolean coast = c == 1;
                        if (coast && me.ground < LOW) {
                            continue;
                        }
                        final double cost = cost(me, d, place.vel, along, look, coast);
                        if (cost < least) {
                            least = cost;
                            best = new SwarmSoar.Step(look, coast);
                        }
                    }
                }
            }
        }
        return best;
    }

    private static double cost(final SwarmSoar.Me me, final Vec3 d, final Vec3 vel, final Vec3 along, final Vec3 look, final boolean coast) {
        Vec3 pos = Vec3.ZERO;
        Vec3 move = me.vel;
        double cost = 0;
        for (int tick = 0; tick < TICKS; tick++) {
            move = SwarmAir.glide(move, look, !coast || me.burning && tick < BURNS);
            pos = pos.add(move);
            final Vec3 gap = d.add(vel.scale(tick + 1)).subtract(pos);
            final double off = gap.length() + Math.max(gap.dot(along), 0) * LATE;
            cost += off * (tick + 4 > TICKS ? 1 : 0.25);
        }
        return cost + SPEED * move.subtract(vel).length();
    }
}
