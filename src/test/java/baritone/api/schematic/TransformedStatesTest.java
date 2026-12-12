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

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

public class TransformedStatesTest {

    private static List<BlockState> states;

    @BeforeClass
    public static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();

        // mostly blocks that are something else once they are rotated or mirrored
        states = new ArrayList<>();
        for (Block block : new Block[]{Blocks.STONE, Blocks.AIR, Blocks.OAK_STAIRS, Blocks.OAK_LOG, Blocks.RAIL, Blocks.OAK_SIGN, Blocks.OAK_DOOR, Blocks.LEVER, Blocks.COBBLESTONE_WALL, Blocks.PISTON}) {
            states.addAll(block.getStateDefinition().getPossibleStates());
        }
    }

    /**
     * A schematic that remembers which placeable states it was last asked with
     */
    private static final class Asked implements ISchematic {

        List<BlockState> with;

        @Override
        public BlockState desiredState(int x, int y, int z, BlockState current, List<BlockState> approxPlaceable) {
            with = approxPlaceable == null ? null : new ArrayList<>(approxPlaceable);
            return Blocks.STONE.defaultBlockState();
        }

        @Override
        public int widthX() {
            return 16;
        }

        @Override
        public int heightY() {
            return 16;
        }

        @Override
        public int lengthZ() {
            return 16;
        }
    }

    // what the schematics used to do for every block that they were asked about
    private static List<BlockState> everyTime(List<BlockState> states, UnaryOperator<BlockState> transformation) {
        if (states == null) {
            return null;
        }
        return states.stream()
                .map(s -> s == null ? null : transformation.apply(s))
                .collect(Collectors.toList());
    }

    private static List<BlockState> some(Random rand, int count) {
        List<BlockState> some = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            some.add(states.get(rand.nextInt(states.size())));
        }
        return some;
    }

    @Test
    public void wrappedSchematicsAreAskedWithTransformedStates() {
        Random rand = new Random(5503);
        for (Rotation rotation : Rotation.values()) {
            for (Mirror mirror : Mirror.values()) {
                Rotation inverse = rotation.getRotated(rotation).getRotated(rotation);
                Asked asked = new Asked();
                ISchematic rotated = new RotatedSchematic(asked, rotation);
                ISchematic mirrored = new MirroredSchematic(asked, mirror);

                List<List<BlockState>> lists = new ArrayList<>();
                lists.add(some(rand, 36));
                lists.add(some(rand, 36));
                lists.add(some(rand, 9));
                lists.add(new ArrayList<>());
                lists.add(new ArrayList<>(Arrays.asList(states.get(3), null, states.get(40))));
                lists.add(null);
                for (int call = 0; call < 3000; call++) {
                    // the same list for a while, two of them taking turns, or any of them
                    List<BlockState> list = lists.get((call >> 6) % 3 == 0 ? call % 2 * 3 : (call >> 6) % 3 == 1 ? (call >> 8) % 3 : rand.nextInt(lists.size()));
                    if (list != null && rand.nextInt(50) == 0) {
                        // lists change, for example when a block in the inventory runs out
                        switch (rand.nextInt(3)) {
                            case 0:
                                list.add(states.get(rand.nextInt(states.size())));
                                break;
                            case 1:
                                if (!list.isEmpty()) {
                                    list.set(rand.nextInt(list.size()), states.get(rand.nextInt(states.size())));
                                }
                                break;
                            default:
                                if (list.size() > 1) {
                                    list.remove(rand.nextInt(list.size()));
                                }
                                break;
                        }
                    }
                    rotated.desiredState(rand.nextInt(16), rand.nextInt(16), rand.nextInt(16), states.get(rand.nextInt(states.size())), list);
                    assertEquals(everyTime(list, s -> s.rotate(inverse)), asked.with);
                    mirrored.desiredState(rand.nextInt(16), rand.nextInt(16), rand.nextInt(16), states.get(rand.nextInt(states.size())), list);
                    assertEquals(everyTime(list, s -> s.mirror(mirror)), asked.with);
                }
            }
        }
    }

    @Test
    public void listsAreRememberedByWhatIsInThem() {
        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockState dirt = Blocks.DIRT.defaultBlockState();
        BlockState glass = Blocks.GLASS.defaultBlockState();
        int[] transformed = {0};
        TransformedStates toGlass = new TransformedStates(state -> {
            transformed[0]++;
            return state == stone ? glass : state;
        });

        List<BlockState> placeable = new ArrayList<>(Arrays.asList(stone, dirt));
        List<BlockState> first = toGlass.of(placeable);
        assertEquals(Arrays.asList(glass, dirt), first);
        assertSame(first, toGlass.of(placeable));
        // the builder makes a new list every tick, and it's the same states until the inventory changes
        assertSame(first, toGlass.of(new ArrayList<>(placeable)));
        // and it asks about every block with no states at all in between
        List<BlockState> none = toGlass.of(Collections.emptyList());
        assertEquals(Collections.emptyList(), none);
        assertSame(first, toGlass.of(placeable));
        assertSame(none, toGlass.of(Collections.emptyList()));
        assertEquals(2, transformed[0]);

        placeable.set(1, stone);
        assertEquals(Arrays.asList(glass, glass), toGlass.of(placeable));
        assertEquals(4, transformed[0]);

        assertNull(toGlass.of(null));
    }
}
