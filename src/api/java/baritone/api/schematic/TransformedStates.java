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

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

/**
 * The lists of block states that a schematic was last asked about, with every state transformed in some way.
 * <p>
 * The builder asks a schematic about every block near the player with the same list of placeable states, and
 * transforming all of them again for each block took far longer than finding the block. Lists are recognized by
 * what is in them, so one that has changed since is transformed again.
 * <p>
 * A transformed list is handed out as often as it is asked for, so it must not be modified.
 */
final class TransformedStates {

    private final UnaryOperator<BlockState> transformation;

    // two of them, because the builder asks about each block twice: first with no placeable states at all to
    // find out if the block is to be skipped, then with the ones in the inventory
    private volatile Entry last;
    private volatile Entry lastButOne;

    TransformedStates(UnaryOperator<BlockState> transformation) {
        this.transformation = transformation;
    }

    List<BlockState> of(List<BlockState> states) {
        if (states == null) {
            return null;
        }
        Entry first = this.last;
        if (first != null && first.states.equals(states)) {
            return first.transformed;
        }
        Entry second = this.lastButOne;
        if (second != null && second.states.equals(states)) {
            return second.transformed;
        }
        Entry entry = new Entry(states, transformation);
        this.lastButOne = first;
        this.last = entry;
        return entry.transformed;
    }

    private static final class Entry {

        final List<BlockState> states;
        final List<BlockState> transformed;

        Entry(List<BlockState> states, UnaryOperator<BlockState> transformation) {
            this.states = new ArrayList<>(states);
            this.transformed = new ArrayList<>(this.states.size());
            for (BlockState state : this.states) {
                this.transformed.add(transformation.apply(state));
            }
        }
    }
}
