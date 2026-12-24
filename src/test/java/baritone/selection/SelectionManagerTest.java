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

package baritone.selection;

import baritone.TestBaritone;
import baritone.api.selection.ISelection;
import baritone.api.utils.BetterBlockPos;
import baritone.cache.WorldData;
import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

/**
 * A selection is a place in one world. #sel cleararea in another one has to leave the same coordinates there alone.
 */
public class SelectionManagerTest {

    @Test
    public void selectionsStayInTheirWorld() {
        WorldData overworld = TestBaritone.allocate(WorldData.class);
        WorldData nether = TestBaritone.allocate(WorldData.class);
        SelectionManager manager = new SelectionManager(TestBaritone.with(TestBaritone.context((proxy, method, args) -> {
            throw new UnsupportedOperationException(method.getName());
        })));

        manager.enterWorld(nether);
        ISelection inTheNether = manager.addSelection(new BetterBlockPos(0, 64, 0), new BetterBlockPos(4, 66, 4));

        manager.enterWorld(overworld);
        assertEquals("there are none here yet", 0, manager.getSelections().length);
        ISelection here = manager.addSelection(new BetterBlockPos(100, 64, 0), new BetterBlockPos(104, 66, 4));
        assertArrayEquals(new ISelection[]{here}, manager.getSelections());

        manager.enterWorld(nether);
        assertArrayEquals("they come back", new ISelection[]{inTheNether}, manager.getSelections());
        manager.removeAllSelections();
        manager.enterWorld(overworld);
        assertArrayEquals("only the ones of the nether were cleared", new ISelection[]{here}, manager.getSelections());
    }
}
