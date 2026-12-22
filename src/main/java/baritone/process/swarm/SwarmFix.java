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
 * Where something is, how far it moves in a tick, and on which server tick that was true.
 */
public final class SwarmFix {

    public final Vec3 at;
    public final Vec3 vel;
    public final long time;

    public SwarmFix(final Vec3 at, final Vec3 vel, final long time) {
        this.at = at;
        this.vel = vel;
        this.time = time;
    }

    public Vec3 on(final long tick) {
        return this.at.add(this.vel.scale(tick - this.time));
    }
}
