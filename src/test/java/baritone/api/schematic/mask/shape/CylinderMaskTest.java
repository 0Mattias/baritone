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

package baritone.api.schematic.mask.shape;

import net.minecraft.core.Direction;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * A cylinder is as wide as the selection it's made from, and round.
 */
public class CylinderMaskTest {

    // one layer of a cylinder that stands along the axis
    private static String[] layer(int a, int b, boolean filled, Direction.Axis axis) {
        CylinderMask mask;
        switch (axis) {
            case X:
                mask = new CylinderMask(3, a, b, filled, axis);
                break;
            case Y:
                mask = new CylinderMask(a, 3, b, filled, axis);
                break;
            default:
                mask = new CylinderMask(a, b, 3, filled, axis);
                break;
        }
        String[] rows = new String[b];
        for (int j = 0; j < b; j++) {
            StringBuilder row = new StringBuilder();
            for (int i = 0; i < a; i++) {
                boolean part = axis == Direction.Axis.X ? mask.partOfMask(1, i, j) : axis == Direction.Axis.Y ? mask.partOfMask(i, 1, j) : mask.partOfMask(i, j, 1);
                row.append(part ? '#' : '.');
            }
            rows[j] = row.toString();
        }
        return rows;
    }

    private static void assertLayer(String expected, int a, int b, boolean filled) {
        for (Direction.Axis axis : Direction.Axis.values()) {
            assertEquals(axis.toString(), expected, String.join("\n", layer(a, b, filled, axis)));
        }
    }

    @Test
    public void smallOnes() {
        assertLayer("#", 1, 1, true);
        assertLayer("##\n##", 2, 2, true);
        assertLayer("###\n###\n###", 3, 3, true);
        assertLayer(".###.\n#####\n#####\n#####\n.###.", 5, 5, true);
        assertLayer(".###.\n#...#\n#...#\n#...#\n.###.", 5, 5, false);
        assertLayer(".####.\n######\n######\n.####.", 6, 4, true);
    }

    @Test
    public void everyWidthReachesTheSides() {
        for (int width = 1; width <= 60; width++) {
            for (boolean filled : new boolean[]{true, false}) {
                String[] rows = layer(width, width, filled, Direction.Axis.Y);
                String message = width + " wide" + (filled ? "" : ", hollow");
                assertTrue(message, rows[0].contains("#"));
                assertTrue(message, rows[width - 1].contains("#"));
                assertEquals(message, '#', rows[width / 2].charAt(0));
                assertEquals(message, '#', rows[width / 2].charAt(width - 1));
            }
        }
    }

    @Test
    public void itIsAsWideAsASphere() {
        // which is widest in the middle, and only has a middle layer if its height is odd
        for (int a = 1; a <= 20; a++) {
            for (int b = 1; b <= 20; b++) {
                CylinderMask cylinder = new CylinderMask(a, 21, b, true, Direction.Axis.Y);
                SphereMask sphere = new SphereMask(a, 21, b, true);
                for (int x = 0; x < a; x++) {
                    for (int z = 0; z < b; z++) {
                        assertEquals(a + " x " + b, sphere.partOfMask(x, 10, z), cylinder.partOfMask(x, 5, z));
                    }
                }
            }
        }
    }
}
