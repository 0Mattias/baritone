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
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

public class SwarmAirTest {

    // one block, a player's box with the clearance around it, and a way along one axis
    private static SwarmAir.Blocks block(final int x, final int y, final int z) {
        return (feet, way) -> Math.min(feet.x, feet.x + way.x) - 0.6 < x + 1 && Math.max(feet.x, feet.x + way.x) + 0.6 > x
                && Math.min(feet.y, feet.y + way.y) - 0.3 < y + 1 && Math.max(feet.y, feet.y + way.y) + 0.9 > y
                && Math.min(feet.z, feet.z + way.z) - 0.6 < z + 1 && Math.max(feet.z, feet.z + way.z) + 0.6 > z;
    }

    @Test
    public void theGameMovesAroundACorner() {
        // a tick of 1.18 along x and then 1.17 along z. the straight line keeps clear of the block, and the way along x
        // ends in it
        final Vec3 from = new Vec3(0.5, 80, 0.5);
        final Vec3 look = SwarmPilot.unit(new Vec3(1.01, 0, 1));
        final Vec3 motion = look.scale(1.683);
        final SwarmAir.Blocks corner = block(2, 80, -1);
        assertEquals(0, SwarmAir.clearTicks(from, motion, look, true, corner));
        assertNotEquals(look, SwarmAir.avoid(from, motion, look, true, corner));
        // the other way round it isn't there
        assertEquals(SwarmAir.LOOKAHEAD_TICKS, SwarmAir.clearTicks(from, motion, look, true, block(-1, 80, 2)));
    }

    @Test
    public void aThinWallIsSeen() {
        final Vec3 look = new Vec3(1, 0, 0);
        assertEquals(3, SwarmAir.clearTicks(new Vec3(0.5, 80, 0.5), new Vec3(1.683, 0, 0), look, true, block(7, 80, 0)));
    }
}
