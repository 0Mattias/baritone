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

package baritone.utils.schematic;

import baritone.api.schematic.AbstractSchematic;
import baritone.api.schematic.IStaticSchematic;
import baritone.api.utils.Helper;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Default implementation of {@link IStaticSchematic}
 *
 * @author Brady
 * @since 12/23/2019
 */
public class StaticSchematic extends AbstractSchematic implements IStaticSchematic {

    private static final int MAX_UNKNOWN_LOGGED = 10;

    protected BlockState[][][] states;

    public StaticSchematic() {}

    public StaticSchematic(BlockState[][][] states) {
        this.states = states;
        boolean empty = states.length == 0 || states[0].length == 0 || states[0][0].length == 0;
        this.x = empty ? 0 : states.length;
        this.z = empty ? 0 : states[0].length;
        this.y = empty ? 0 : states[0][0].length;
    }

    /**
     * Nothing is wanted where a file has a block that this version of the game doesn't, so what is there stays
     */
    @Override
    public boolean inSchematic(int x, int y, int z, BlockState currentState) {
        return super.inSchematic(x, y, z, currentState) && this.states[x][z][y] != null;
    }

    @Override
    public BlockState desiredState(int x, int y, int z, BlockState current, List<BlockState> approxPlaceable) {
        return this.states[x][z][y];
    }

    @Override
    public BlockState getDirect(int x, int y, int z) {
        return this.states[x][z][y];
    }

    @Override
    public BlockState[] getColumn(int x, int z) {
        return this.states[x][z];
    }

    /**
     * @param unknown The names of blocks that a file has and this version of the game doesn't, and how many of each
     */
    public static void logUnknown(Map<String, Integer> unknown) {
        if (!unknown.isEmpty()) {
            int more = unknown.size() - MAX_UNKNOWN_LOGGED; // from a modded world it can be hundreds
            Helper.HELPER.logDirect("The schematic has blocks that I don't know. I'll leave whatever is in their places: "
                    + unknown.entrySet().stream()
                    .sorted(Map.Entry.comparingByValue(Comparator.reverseOrder()))
                    .limit(MAX_UNKNOWN_LOGGED)
                    .map(e -> e.getValue() + "x " + e.getKey())
                    .collect(Collectors.joining(", "))
                    + (more > 0 ? " and " + more + " more kinds" : ""));
        }
    }
}
