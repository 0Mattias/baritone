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

import net.minecraft.world.phys.Vec3;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * A path that goes down a shaft of 12 blocks and on from its bottom, as at 698 100 -38 in the nether of seed 20260101.
 * With a firework burning, the flight may aim 5, 10 or 20 blocks above a point of its path.
 */
public class ElytraShaftTest {

    private static final int[] HEIGHTS = {5, 10, 20};
    private static final Vec3 BOTTOM = new Vec3(698, 90, -38);

    @Test
    public void goesDownTheShaftWithAFirework() {
        for (int height : HEIGHTS) {
            // recorded: a firework was lit in the shaft here, and the flight went back up to 101
            assertFalse(ElytraBehavior.canAimAbove(new Vec3(697.7, 97.3, -42), BOTTOM, height));
            // straight above the bottom
            assertFalse(ElytraBehavior.canAimAbove(new Vec3(698, 101, -38), BOTTOM, height));
        }
    }

    @Test
    public void stillGainsHeightOnTheWay() {
        for (int height : HEIGHTS) {
            // from the tunnel that leads to the shaft
            assertTrue(ElytraBehavior.canAimAbove(new Vec3(702.2, 101.4, -15.4), BOTTOM, height));
        }
    }

    @Test
    public void stillClimbsWhereThePathDoes() {
        for (int height : HEIGHTS) {
            assertTrue(ElytraBehavior.canAimAbove(new Vec3(698, 80, -38), BOTTOM, height));
            assertTrue(ElytraBehavior.canAimAbove(new Vec3(699, 90, -40), BOTTOM, height));
        }
    }

    @Test
    public void theDirectionMakesNoDifference() {
        for (int height : HEIGHTS) {
            for (int angle = 0; angle < 360; angle += 15) {
                double x = Math.sin(Math.toRadians(angle));
                double z = Math.cos(Math.toRadians(angle));
                double near = height - 0.5;
                double far = height + 0.5;
                assertFalse(ElytraBehavior.canAimAbove(BOTTOM.add(x * near, 8, z * near), BOTTOM, height));
                assertTrue(ElytraBehavior.canAimAbove(BOTTOM.add(x * far, 8, z * far), BOTTOM, height));
            }
        }
    }
}
