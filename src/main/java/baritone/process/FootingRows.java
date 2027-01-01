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
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What we've climbed on and walked along up there. Whoever takes a block out of the middle of that has to climb up again
 * to get at the rest
 */
final class FootingRows {

    private static final int LONG = 3; // more than we'd reach from below in one go
    private static final int STEPS_BACK = 3; // from there we still reach it

    private final Set<BetterBlockPos> tops;
    private final Set<BetterBlockPos> climbedOn;
    private final Set<BetterBlockPos> first = new HashSet<>();
    private final Set<BetterBlockPos> inLongRows = new HashSet<>();

    /**
     * @param tops      the highest ones, those go first
     * @param climbedOn what we've put down to get up to them, and get down on again
     */
    FootingRows(Collection<BetterBlockPos> tops, Set<BetterBlockPos> climbedOn) {
        this.tops = new HashSet<>(tops);
        this.climbedOn = climbedOn;
        Set<BetterBlockPos> seen = new HashSet<>();
        for (BetterBlockPos start : this.tops) {
            if (seen.contains(start)) {
                continue;
            }
            List<BetterBlockPos> row = new ArrayList<>(stepsFrom(start, Integer.MAX_VALUE).keySet());
            row.retainAll(this.tops);
            seen.addAll(row);
            if (row.size() > LONG) {
                inLongRows.addAll(row);
            }
            int before = first.size();
            row.stream().filter(this::isEnd).forEach(first::add);
            if (first.size() == before) { // it goes round in a ring
                first.addAll(row);
            }
        }
    }

    /**
     * @return Those that don't cut anything off
     */
    Set<BetterBlockPos> first() {
        return first;
    }

    /**
     * @return All of the rows that take more than one climb from below, but not the one that this belongs to
     */
    Set<BetterBlockPos> inLongRowsButNotAt(BetterBlockPos pos) {
        Set<BetterBlockPos> others = new HashSet<>(inLongRows);
        for (int up = 0; up <= 1; up++) {
            if (up == 0 && tops.contains(pos) || climbedOn.contains(pos)) {
                others.removeAll(stepsFrom(pos.above(up), Integer.MAX_VALUE).keySet());
            }
        }
        return others;
    }

    /**
     * @return Whether that's a step up to one, which would be out of reach without it
     */
    boolean leadsToOne(BetterBlockPos pos) {
        return climbedOn.contains(pos) && (stepsFrom(pos, Integer.MAX_VALUE).keySet().stream().anyMatch(tops::contains) || stepsFrom(pos.above(), Integer.MAX_VALUE).keySet().stream().anyMatch(tops::contains));
    }

    /**
     * @return Where to stand to take that one, along the row it's at the end of. Empty if it's the last one
     */
    List<BetterBlockPos> stepsBack(BetterBlockPos end) {
        Map<BetterBlockPos, Integer> steps = stepsFrom(end, STEPS_BACK);
        int most = steps.values().stream().mapToInt(i -> i).max().orElse(0);
        List<BetterBlockPos> back = new ArrayList<>();
        steps.forEach((pos, far) -> {
            if (far == most && far > 0) {
                back.add(pos);
            }
        });
        return back;
    }

    // all at the height of the first one
    private Map<BetterBlockPos, Integer> stepsFrom(BetterBlockPos start, int atMost) {
        Map<BetterBlockPos, Integer> steps = new LinkedHashMap<>();
        steps.put(start, 0);
        List<BetterBlockPos> row = new ArrayList<>();
        row.add(start);
        for (int i = 0; i < row.size(); i++) {
            int far = steps.get(row.get(i));
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BetterBlockPos next = far < atMost ? at(start.y, row.get(i).relative(side)) : null;
                if (next != null && steps.putIfAbsent(next, far + 1) == null) {
                    row.add(next);
                }
            }
        }
        return steps;
    }

    // whether those beside it hang together without it
    private boolean isEnd(BetterBlockPos pos) {
        int beside = 0;
        int joined = 0;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            if (at(pos.y, pos.relative(side)) == null) {
                continue;
            }
            beside++;
            Direction next = side.getClockWise();
            if (at(pos.y, pos.relative(next)) != null && at(pos.y, pos.relative(side).relative(next)) != null) {
                joined++;
            }
        }
        return beside - joined <= 1;
    }

    // a column that we've climbed up on may end one lower
    private BetterBlockPos at(int y, BlockPos column) {
        BetterBlockPos pos = new BetterBlockPos(column.getX(), y, column.getZ());
        if (tops.contains(pos)) {
            return pos;
        }
        if (climbedOn.contains(pos.above())) {
            return null;
        }
        return climbedOn.contains(pos) ? pos : climbedOn.contains(pos.below()) ? pos.below() : null;
    }
}
