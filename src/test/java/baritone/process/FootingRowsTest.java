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

package baritone.process;

import baritone.api.utils.BetterBlockPos;
import org.junit.Test;

import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * What he had walked along up on a wall he took down from its middle, and climbed up again for every few blocks of the rest
 */
public class FootingRowsTest {

    private static BetterBlockPos at(int x, int z) {
        return new BetterBlockPos(x, 80, z);
    }

    private static Set<BetterBlockPos> row(int from, int to) {
        return IntStream.rangeClosed(from, to).mapToObj(x -> at(x, 0)).collect(Collectors.toSet());
    }

    private static Set<BetterBlockPos> set(BetterBlockPos... pos) {
        return new HashSet<>(List.of(pos));
    }

    private static FootingRows rows(Collection<BetterBlockPos> tops, BetterBlockPos... climbedOn) {
        return new FootingRows(tops, set(climbedOn));
    }

    @Test
    public void theEndsFirst() {
        assertEquals(set(at(0, 0), at(20, 0)), rows(row(0, 20)).first());
        assertEquals(set(at(0, 0)), rows(row(0, 0)).first());
    }

    @Test
    public void notWhereItMeetsTheWayDown() {
        FootingRows rows = rows(row(0, 20), at(20, 1), at(20, 1).below());
        assertEquals(set(at(0, 0)), rows.first());
        rows = rows(row(0, 20), at(21, 0).below()); // one step down
        assertEquals(set(at(0, 0)), rows.first());
        assertEquals("up along the row, not onto it", 2, rows(row(0, 20), at(21, 0), at(21, 0).above()).first().size());
        assertEquals("the last one goes from there", row(5, 5), rows(row(5, 5), at(5, 1)).first());
        assertEquals("one between two ways down", row(5, 5), rows(row(5, 5), at(4, 0), at(6, 0)).first());
    }

    @Test
    public void aRingAnywhere() {
        Set<BetterBlockPos> ring = new HashSet<>();
        for (int i = 0; i <= 6; i++) {
            Collections.addAll(ring, at(i, 0), at(i, 6), at(0, i), at(6, i));
        }
        assertEquals(ring, rows(ring).first());
        ring.remove(at(3, 0));
        assertEquals(set(at(2, 0), at(4, 0)), rows(ring).first());
        ring.addAll(set(at(3, 0), at(7, 3)));
        assertEquals("what sticks out of it goes before", set(at(7, 3)), rows(ring).first());
    }

    @Test
    public void aFloorFromItsCorners() {
        Set<BetterBlockPos> floor = new HashSet<>();
        for (int x = 0; x < 3; x++) {
            for (int z = 0; z < 3; z++) {
                floor.add(at(x, z));
            }
        }
        Set<BetterBlockPos> first = rows(floor).first();
        assertTrue(first.containsAll(set(at(0, 0), at(2, 0), at(0, 2), at(2, 2))));
        while (!floor.isEmpty()) {
            first = rows(floor).first();
            assertTrue(!first.isEmpty());
            floor.remove(first.iterator().next());
        }
    }

    @Test
    public void backAlongTheRow() {
        assertEquals(List.of(at(3, 0)), rows(row(0, 20)).stepsBack(at(0, 0)));
        assertEquals(List.of(at(1, 0)), rows(row(0, 1)).stepsBack(at(0, 0)));
        assertEquals(List.of(), rows(row(0, 0)).stepsBack(at(0, 0)));
        assertEquals("down on what he came up on", List.of(at(0, 1).below()), rows(row(0, 0), at(0, 1).below()).stepsBack(at(0, 0)));
    }

    @Test
    public void staysUpAsLongAsThereIsMore() {
        assertTrue(rows(row(0, 9), at(5, 1).below()).leadsToOne(at(5, 1).below()));
        assertTrue(rows(row(0, 9), at(5, 1)).leadsToOne(at(5, 1)));
        assertFalse(rows(row(0, 9), at(5, 1).below(5)).leadsToOne(at(5, 1).below(5)));
        assertFalse(rows(row(0, 9), at(5, 3)).leadsToOne(at(5, 3)));
        assertFalse("he takes that one from a step further back", rows(row(0, 9)).leadsToOne(at(0, 0)));
    }

    @Test
    public void upOntoTheOthers() {
        Set<BetterBlockPos> two = row(0, 9);
        Set<BetterBlockPos> other = row(20, 29);
        two.addAll(other);
        two.addAll(row(40, 42)); // reached from below
        FootingRows rows = rows(two, at(5, 1).below(), at(30, 0).below(9));
        assertEquals(other, rows.inLongRowsButNotAt(at(3, 0)));
        assertEquals("on the step to it", other, rows.inLongRowsButNotAt(at(5, 1).below()));
        assertEquals("still on his way up", 20, rows.inLongRowsButNotAt(at(30, 0).below(9)).size());
        assertEquals("on the ground", 20, rows.inLongRowsButNotAt(at(5, 1).below(16)).size());
    }
}
