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
import net.minecraft.world.phys.Vec3;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * No firework at the top of a shaft: the fall gives the glide its speed, and with one burning it can't pull up at the bottom.
 */
public class FireworkBeforeDropTest {

    /** A path that goes from (0, 100, 0) so far to the east and up or down for each of these */
    private static NetherPath path(int[]... legs) {
        final List<BetterBlockPos> path = new ArrayList<>();
        double x = 0;
        double y = 100;
        path.add(new BetterBlockPos(0, 100, 0));
        for (final int[] leg : legs) {
            final int steps = Math.max(1, (int) Math.hypot(leg[0], leg[1]) / 4);
            for (int i = 0; i < steps; i++) {
                x += (double) leg[0] / steps;
                y += (double) leg[1] / steps;
                path.add(new BetterBlockPos((int) x, (int) y, 0));
            }
        }
        return new NetherPath(path);
    }

    private static boolean drops(final int[]... legs) {
        return ElytraBehavior.dropsAhead(path(legs), 0, new Vec3(0, 100, 0), new Vec3(8, 96, 0));
    }

    @Test
    public void waitsAboveAShaft() {
        assertTrue(drops(new int[]{8, -2}, new int[]{0, -50}, new int[]{40, 0}));
        assertTrue(drops(new int[]{0, -60}));
        assertTrue("a slope is enough", drops(new int[]{60, -40}));
    }

    @Test
    public void lightsOneOnTheLevel() {
        assertFalse(drops(new int[]{80, 0}));
        assertFalse(drops(new int[]{80, 30}));
        assertFalse("too flat to keep the speed", drops(new int[]{80, -20}));
        assertFalse("too short to get to speed", drops(new int[]{4, -6}, new int[]{60, 0}));
        assertFalse("it's burnt out before the shaft", drops(new int[]{40, 0}, new int[]{0, -50}));
        assertFalse("the path goes up again", drops(new int[]{0, -12}, new int[]{5, 20}));
    }

    @Test
    public void looksOnlyAtWhatIsAhead() {
        final NetherPath path = path(new int[]{0, -40}, new int[]{60, 0});
        assertFalse(ElytraBehavior.dropsAhead(path, 9, new Vec3(0, 62, 0), new Vec3(0, 60, 0)));
        assertFalse(ElytraBehavior.dropsAhead(path, path.size() - 1, new Vec3(60, 60, 0), new Vec3(60, 59, 0)));
    }

    @Test
    public void overAMountainWithADropBehindIt() {
        // the solver aims at its top, and the glide alone would hang before it for seconds
        assertFalse(ElytraBehavior.dropsAhead(path(new int[]{8, 6}, new int[]{0, -50}), 0, new Vec3(0, 100, 0), new Vec3(8, 106, 0)));
        assertTrue(ElytraBehavior.dropsAhead(path(new int[]{8, 6}, new int[]{0, -50}), 0, new Vec3(0, 100, 0), new Vec3(8, 60, 0)));
    }
}
