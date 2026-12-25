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

package baritone.process.swarm;

import baritone.TestSettings;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.core.Direction;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.Strategy;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SwarmLandTest {

    private static final int SECTIONS = 6;
    private static final LevelChunkSection[][] ALONE = new LevelChunkSection[4][];
    private static BlockState stone;
    private static BlockState grass;
    private static BlockState water;

    @BeforeClass
    public static void bootstrap() {
        TestSettings.get();
        stone = Blocks.STONE.defaultBlockState();
        grass = Blocks.GRASS_BLOCK.defaultBlockState();
        water = Blocks.WATER.defaultBlockState();
    }

    private interface Land {

        BlockState at(int x, int y, int z);
    }

    private static LevelChunkSection[] chunk(final Land land) {
        final LevelChunkSection[] sections = new LevelChunkSection[SECTIONS];
        for (int s = 0; s < SECTIONS; s++) {
            final PalettedContainer<BlockState> states = new PalettedContainer<>(Blocks.AIR.defaultBlockState(), Strategy.createForBlockStates(net.minecraft.world.level.block.Block.BLOCK_STATE_REGISTRY));
            for (int i = 0; i < 4096; i++) {
                final BlockState state = land.at(i & 15, s << 4 | i >> 8, i >> 4 & 15);
                if (state != null) {
                    states.set(i & 15, i >> 8, i >> 4 & 15, state);
                }
            }
            sections[s] = new LevelChunkSection(states, null);
        }
        return sections;
    }

    private static Land flat(final int top) {
        return (x, y, z) -> y < top ? stone : y == top ? grass : null;
    }

    /**
     * Reads it the way the planner does
     */
    private static final class Read {

        final SwarmLand.Cut cut;
        final int[] cells;

        Read(final SwarmLand.Cut cut) {
            this.cut = cut;
            final int height = cut.high - cut.low << 4;
            this.cells = new int[height << 8];
            int at = 0;
            int i = 0;
            while (i < cut.runs.length) {
                final int[] pair = new int[2];
                for (int k = 0; k < 2; k++) {
                    int shift = 0;
                    do {
                        pair[k] |= (cut.runs[i] & 127) << shift;
                        shift += 7;
                    } while (cut.runs[i++] < 0);
                }
                for (int k = 0; k < pair[0]; k++) {
                    this.cells[at++] = pair[1];
                }
            }
            assertEquals("all of it and no more", this.cells.length, at);
        }

        String at(final int x, final int y, final int z) {
            final int height = this.cut.high - this.cut.low << 4;
            final int up = y - (this.cut.low << 4);
            final int number = up < 0 ? SwarmLand.UNSEEN : up >= height ? SwarmLand.AIR : this.cells[(x << 4 | z) * height + up];
            return number == SwarmLand.UNSEEN ? null : number == SwarmLand.AIR ? "" : this.cut.names.get(number - 2);
        }
    }

    private static Read read(final Land land, final LevelChunkSection[][] beside) {
        return new Read(SwarmLand.cut(chunk(land), beside, true, null));
    }

    @Test
    public void onlyTheTopOfLevelGroundIsSeen() {
        final Read seen = read(flat(70), ALONE);
        assertEquals("grass_block[snowy=false]", seen.at(3, 70, 12));
        assertEquals("", seen.at(3, 71, 12));
        assertNull(seen.at(3, 69, 12));
        assertEquals(4, seen.cut.low);
        assertEquals(5, seen.cut.high);
        assertEquals(1, seen.cut.names.size());
        assertTrue("a few bytes, not " + seen.cut.runs.length, seen.cut.runs.length < 1600);
        assertEquals(70, seen.cut.tops[12 << 4 | 3]);
    }

    @Test
    public void nothingAtAllIsNoTrouble() {
        final Read seen = read((x, y, z) -> null, ALONE);
        assertEquals(0, seen.cut.runs.length);
        assertEquals(seen.cut.low, seen.cut.high);
    }

    @Test
    public void aCaveIsSeenAsFarAsDaylightGets() {
        // a tunnel that opens into a pit
        final Land land = (x, y, z) -> x == 0 && y > 40 ? null : y > 40 && y < 44 && z == 8 ? null : flat(70).at(x, y, z);
        final Read seen = read(land, ALONE);
        assertEquals("stone", seen.at(0, 40, 5));
        assertEquals("", seen.at(5, 42, 8));
        assertEquals("stone", seen.at(5, 40, 8));
        assertEquals("stone", seen.at(5, 44, 8));
        assertNull("rock", seen.at(5, 50, 8));
        assertNull("a room that nothing leads to", read((x, y, z) -> x > 4 && x < 9 && y == 30 && z == 8 ? null : flat(70).at(x, y, z), ALONE).at(6, 29, 8));
    }

    @Test
    public void aCliffToTheNextChunkIsSeen() {
        final LevelChunkSection[][] beside = new LevelChunkSection[4][];
        beside[1] = chunk(flat(50)); // east
        final Read seen = read(flat(70), beside);
        for (int y = 51; y <= 70; y++) {
            assertFalse("at " + y, seen.at(15, y, 7) == null || seen.at(15, y, 7).isEmpty());
        }
        assertNull(seen.at(15, 50, 7));
        assertNull(seen.at(14, 60, 7));
        assertNull("nobody knows what is there", seen.at(0, 60, 7));
    }

    @Test
    public void theGroundUnderAnOverhangAndUnderTreesIsSeen() {
        final Read seen = read((x, y, z) -> y == 75 && x < 8 ? stone : y == 80 ? Blocks.OAK_LEAVES.defaultBlockState() : flat(70).at(x, y, z), ALONE);
        assertEquals("oak_leaves", seen.at(12, 80, 4));
        assertEquals("grass_block[snowy=false]", seen.at(12, 70, 4));
        assertEquals("grass_block[snowy=false]", seen.at(2, 70, 4));
        assertEquals("", seen.at(2, 73, 4));
    }

    @Test
    public void theSeaHasABottomWhereItIsShallow() {
        final Land sea = (x, y, z) -> y <= (x < 8 ? 55 : 20) ? stone : y <= 62 ? water : null;
        final Read seen = read(sea, ALONE);
        assertEquals("water[level=0]", seen.at(3, 62, 3));
        assertEquals("stone", seen.at(3, 55, 3));
        assertEquals("water[level=0]", seen.at(14, 62, 3));
        assertNull(seen.at(14, 20, 3));
    }

    @Test
    public void withoutTheSkyItShowsTheRoomsAndNotTheRoof() {
        final Land nether = (x, y, z) -> y == 90 || y < 30 || y > 60 && y < 90 ? stone : null;
        final Read seen = new Read(SwarmLand.cut(chunk(nether), ALONE, false, new int[]{0, 88}));
        assertEquals("stone", seen.at(4, 29, 4));
        assertEquals("", seen.at(4, 40, 4));
        assertEquals("stone", seen.at(4, 61, 4));
        assertNull(seen.at(4, 62, 4));
        assertEquals(4, seen.cut.high);
    }

    @Test
    public void namesSayWhatABlockLooksLike() {
        assertEquals("spruce_log[axis=x]", SwarmLand.name(Blocks.SPRUCE_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X)));
        assertEquals("oak_leaves", SwarmLand.name(Blocks.OAK_LEAVES.defaultBlockState()));
        assertEquals("dirt", SwarmLand.name(Blocks.DIRT.defaultBlockState()));
        assertTrue(SwarmLand.name(Blocks.OAK_SLAB.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true)).contains("waterlogged=true"));
    }

    /**
     * What is written is there in the chunk, and every block that has air with a way to the sky beside it is written
     */
    @Test
    public void randomLandIsToldAsItIs() {
        final Random random = new Random(7);
        for (int round = 0; round < 20; round++) {
            final int[] tops = random.ints(256, 40, 80).toArray();
            final BlockState[] odd = new BlockState[SECTIONS << 12];
            for (int i = 0; i < odd.length; i++) {
                odd[i] = random.nextInt(4) == 0 ? null : random.nextInt(3) == 0 ? grass : stone;
            }
            final Land land = (x, y, z) -> y > tops[z << 4 | x] ? null : odd[y << 8 | z << 4 | x];
            final Read seen = read(land, ALONE);
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    boolean open = true;
                    for (int y = SECTIONS * 16 - 1; y >= 0; y--) {
                        final BlockState state = land.at(x, y, z);
                        final String told = seen.at(x, y, z);
                        if (told != null) {
                            assertEquals(state == null ? "" : SwarmLand.name(state), told);
                        }
                        if (open) {
                            assertFalse("nothing over " + x + " " + y + " " + z, told == null);
                        }
                        open &= state == null;
                    }
                }
            }
        }
    }

    @Test
    public void theSameLandIsToldTheSameWay() {
        assertArrayEquals(read(flat(70), ALONE).cut.runs, read(flat(70), ALONE).cut.runs);
    }
}
