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

package baritone.api.schematic;

import net.minecraft.world.level.block.state.BlockState;
import org.junit.Test;

import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class CompositeSchematicTest {

    private static ISchematic box(int x, int y, int z) {
        return new AbstractSchematic(x, y, z) {
            @Override
            public BlockState desiredState(int x, int y, int z, BlockState current, List<BlockState> approxPlaceable) {
                return null;
            }
        };
    }

    // every third column isn't part of it
    private static ISchematic masked(ISchematic schematic) {
        return new MaskSchematic(schematic) {
            @Override
            protected boolean partOfMask(int x, int y, int z, BlockState currentState) {
                return x % 3 != 0;
            }
        };
    }

    @Test
    public void nextXLeavesNothingOut() {
        Random random = new Random(1);
        for (int run = 0; run < 200; run++) {
            CompositeSchematic composite = new CompositeSchematic(0, 0, 0);
            for (int i = random.nextInt(4); i >= 0; i--) {
                ISchematic box = box(1 + random.nextInt(5), 1 + random.nextInt(3), 1 + random.nextInt(3));
                composite.put(random.nextBoolean() ? masked(box) : box, random.nextInt(20), random.nextInt(3), random.nextInt(3));
            }
            ISchematic schematic = random.nextBoolean() ? masked(composite) : composite;
            for (int y = 0; y < schematic.heightY(); y++) {
                for (int z = 0; z < schematic.lengthZ(); z++) {
                    int next = schematic.nextX(0, y, z);
                    for (int x = 0; x < schematic.widthX(); x++) {
                        if (x == next) {
                            next = schematic.nextX(x + 1, y, z);
                            assertTrue("it has to go on", next > x);
                        } else {
                            assertTrue("left out " + x + " " + y + " " + z, !schematic.inSchematic(x, y, z, null));
                        }
                    }
                    assertTrue(next >= schematic.widthX());
                }
            }
        }
    }

    @Test
    public void nextXSkipsWhatIsBetween() {
        CompositeSchematic composite = new CompositeSchematic(0, 0, 0);
        composite.put(box(3, 1, 3), 0, 0, 0);
        composite.put(box(3, 1, 3), 1_000_000, 0, 0);
        ISchematic schematic = masked(composite);
        assertEquals(2, schematic.nextX(2, 0, 0));
        assertEquals(1_000_000, schematic.nextX(3, 0, 0));
        assertEquals(1_000_003, schematic.nextX(1_000_003, 0, 0));
        assertEquals("no more after the last one", 1_000_003, schematic.nextX(3, 1, 0));
    }
}
