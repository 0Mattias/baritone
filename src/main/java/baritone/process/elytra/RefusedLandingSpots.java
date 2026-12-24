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

package baritone.process.elytra;

import baritone.api.utils.BetterBlockPos;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Landing spots that the flight could not get to or not land on, so that the search passes over them. That can be for
 * how things were just then: lava in the way that has moved on since, or the player in a corner with no way out. So
 * they are not refused for good, or a flight with no other spot around circled there until its fireworks were gone.
 */
public final class RefusedLandingSpots {

    private static final long NANOS_REFUSED = TimeUnit.SECONDS.toNanos(10);

    private final Set<BetterBlockPos> spots = new HashSet<>();
    private long lastRefusedAt;

    public void refuse(BetterBlockPos spot, long now) {
        this.spots.add(spot);
        this.lastRefusedAt = now;
    }

    public boolean contains(BetterBlockPos spot) {
        return this.spots.contains(spot);
    }

    /**
     * There is nowhere else to land. If the last of these was refused a while ago, all of them can be tried again
     *
     * @return Whether there are any to try again
     */
    public boolean foundNothingElse(long now) {
        if (this.spots.isEmpty() || now - this.lastRefusedAt <= NANOS_REFUSED) {
            return false;
        }
        this.spots.clear();
        return true;
    }

    public void clear() {
        this.spots.clear();
    }
}
