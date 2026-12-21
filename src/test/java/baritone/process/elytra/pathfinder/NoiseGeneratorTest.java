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

package baritone.process.elytra.pathfinder;

import org.junit.Test;

import java.util.Arrays;
import java.util.Random;

import static org.junit.Assert.assertArrayEquals;

public class NoiseGeneratorTest {

    @Test
    public void sizesWithNoSamplesLeaveTheArrayAlone() {
        // the generator only ever asks for 5 by 17 by 5, but these always came back without touching anything
        final NoiseGeneratorImproved noise = new NoiseGeneratorImproved(new Random(42));
        final double[] array = new double[425];
        Arrays.fill(array, 0.5);
        final int[][] sizes = {
                {5, -1, 5},
                {5, Integer.MIN_VALUE, 5},
                {0, Integer.MAX_VALUE, 5},
                {5, Integer.MAX_VALUE, 0},
                {-1, 17, 5},
                {5, 17, -3},
                {0, 0, 0}
        };
        for (int[] size : sizes) {
            noise.populateNoiseArray(array, 1.5, 2.5, 3.5, size[0], size[1], size[2], 0.37, 0.73, 0.41, 1.0);
            noise.populateNoiseArray(null, 1.5, 2.5, 3.5, size[0], size[1], size[2], 0.37, 0.73, 0.41, 1.0);
        }
        final double[] untouched = new double[425];
        Arrays.fill(untouched, 0.5);
        assertArrayEquals(untouched, array, 0.0);

        // -1 by -1 by 5 is an array of 5, with no samples to put in it
        final double[] octaves = new NoiseGeneratorOctaves(new Random(42), 4).generateNoiseOctaves(0, 0, 0, -1, -1, 5, 1.0, 1.0, 1.0);
        assertArrayEquals(new double[5], octaves, 0.0);
    }
}
