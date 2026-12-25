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

package baritone.utils;

import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class InViewTest {

    // the way the game turns the world for its camera
    private static Matrix4f looking(double yaw, double pitch) {
        return new Matrix4f().rotationX((float) Math.toRadians(pitch)).rotateY((float) Math.toRadians(yaw + 180));
    }

    private static Matrix4f lens(double degrees, float width) {
        return new Matrix4f().setPerspective((float) Math.toRadians(degrees), width, 0.05F, 640);
    }

    @Test
    public void whatIsInThePictureIsNeverLeftOut() {
        Random random = new Random(1512);
        int seen = 0;
        int leftOut = 0;
        for (int i = 0; i < 200_000; i++) {
            Matrix4f lens = lens(30 + random.nextInt(81), 0.5F + random.nextFloat() * 2);
            Matrix4f turned = looking(random.nextDouble() * 360, random.nextDouble() * 180 - 90);
            double far = i % 2 == 0 ? 4 : 60;
            double x = (random.nextDouble() * 2 - 1) * far;
            double y = (random.nextDouble() * 2 - 1) * far;
            double z = (random.nextDouble() * 2 - 1) * far;
            boolean canSee = new InView(lens, turned).canSee(x, y, z, x + 1, y + 2, z + 1);
            boolean inPicture = false;
            Matrix4f all = new Matrix4f(lens).mul(turned);
            for (int p = 0; p < 40; p++) {
                Vector4f at = all.transform(new Vector4f((float) (x + random.nextDouble()), (float) (y + 2 * random.nextDouble()), (float) (z + random.nextDouble()), 1));
                inPicture |= at.w > 0 && Math.abs(at.x) <= at.w && Math.abs(at.y) <= at.w && Math.abs(at.z) <= at.w;
            }
            assertTrue("left out what is at " + x + " " + y + " " + z, canSee || !inPicture);
            seen += inPicture ? 1 : 0;
            leftOut += canSee ? 0 : 1;
        }
        assertTrue(seen > 10_000);
        assertTrue(leftOut > 100_000); // or else it's of no use
    }

    /**
     * The goal is a little outside, but its lines are some pixels wide, and half of them reach into the picture
     */
    @Test
    public void thereIsRoomForWideLines() {
        Matrix4f lens = lens(70, 16 / 9F);
        InView south = new InView(lens, looking(0, 0));
        double edge = 20 / lens.m00(); // where the picture ends at this distance
        assertTrue(south.canSee(edge * 1.05, 0, 20, edge * 1.05 + 1, 1, 20.01));
        assertFalse(south.canSee(edge * 1.2, 0, 20, edge * 1.2 + 1, 1, 20.01));
        assertTrue(south.canSee(-edge * 1.05 - 1, 0, 20, -edge * 1.05, 1, 20.01));
    }

    @Test
    public void whatIsBehindTheCameraIsLeftOut() {
        InView south = new InView(lens(70, 16 / 9F), looking(0, 0));
        assertTrue(south.canSee(-0.5, -1, 10, 0.5, 1, 11));
        assertFalse(south.canSee(-0.5, -1, -11, 0.5, 1, -10));
        assertTrue("he stands in it", south.canSee(-0.5, -1.6, -0.5, 0.5, 0.4, 0.5));
    }
}
