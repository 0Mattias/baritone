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

import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.Settings;
import baritone.process.swarm.SwarmBox;
import baritone.utils.schematic.StaticSchematic;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * What a part of a building still needs. The plan is 4 wide, 3 high and 4 long, at 10, 64, 20.
 */
public class SwarmPlanTest {

    private static final int X = 10;
    private static final int Y = 64;
    private static final int Z = 20;

    private final Settings settings = TestSettings.get();
    private final BlockState[][][] plan = new BlockState[4][4][3];
    private final Map<BlockPos, BlockState> world = new HashMap<>();
    private final Set<Long> scaffolding = new HashSet<>();

    public SwarmPlanTest() {
        for (final BlockState[][] slice : this.plan) {
            for (final BlockState[] column : slice) {
                Arrays.fill(column, Blocks.AIR.defaultBlockState());
            }
        }
    }

    private SwarmPlan part(final int minX, final int minY, final int minZ, final int maxX, final int maxY, final int maxZ) {
        return new SwarmPlan(new StaticSchematic(this.plan), new int[]{X, Y, Z}, new SwarmBox(X + minX, Y + minY, Z + minZ, X + maxX, Y + maxY, Z + maxZ), this.scaffolding);
    }

    /**
     * The last steps hung outside below the eaves of a hall, and it tried them from all along the wall inside
     */
    @Test
    public void knowsWhatIsBehindAWall() {
        final BlockState[][][] room = new BlockState[7][7][4];
        for (int x = 0; x < 7; x++) {
            for (int z = 0; z < 7; z++) {
                for (int y = 0; y < 4; y++) {
                    room[x][z][y] = (x == 0 || z == 0 || x == 6 || z == 6 ? x == 3 && y == 1 ? Blocks.AIR : Blocks.GLASS : Blocks.AIR).defaultBlockState();
                }
            }
        }
        final SwarmPlan part = new SwarmPlan(new StaticSchematic(room), new int[]{X, Y, Z}, new SwarmBox(X, Y, Z, X + 6, Y + 3, Z + 6), this.scaffolding);
        final BlockPos step = new BlockPos(X + 1, Y + 2, Z - 2);
        assertTrue("in the room", part.isBehindAWall(X + 1, Y, Z + 1, step));
        assertFalse("out there", part.isBehindAWall(X + 1, Y, Z - 2, step));
        assertFalse("round the corner", part.isBehindAWall(X - 1, Y, Z - 1, step));
        assertFalse("through the window", part.isBehindAWall(X + 3, Y, Z + 1, new BlockPos(X + 3, Y + 1, Z - 1)));
        assertTrue("past the window", part.isBehindAWall(X + 5, Y, Z + 1, step));
    }

    /**
     * At a hall it ran to and fro along the edge of the roof for two minutes, for the steps below that
     */
    @Test
    public void doesNotSeeThroughARoofOfStairs() {
        final BlockState[][][] roof = new BlockState[7][3][4];
        for (int x = 0; x < 7; x++) {
            for (int z = 0; z < 3; z++) {
                for (int y = 0; y < 4; y++) {
                    roof[x][z][y] = y == 3 ? Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH) : Blocks.AIR.defaultBlockState();
                }
            }
        }
        final SwarmPlan part = new SwarmPlan(new StaticSchematic(roof), new int[]{X, Y, Z}, new SwarmBox(X, Y, Z, X + 6, Y + 3, Z + 2), this.scaffolding);
        assertTrue("from the roof", part.isBehindAWall(X + 3, Y + 4, Z + 1, new BlockPos(X + 3, Y, Z - 1)));
        assertFalse("from over the edge", part.isBehindAWall(X + 3, Y + 4, Z - 1, new BlockPos(X + 3, Y, Z - 1)));
        assertFalse("from below", part.isBehindAWall(X + 3, Y, Z + 1, new BlockPos(X + 3, Y, Z - 1)));
    }

    @Test
    public void knowsWhatIsHighOutside() {
        final BlockState[][][] tower = new BlockState[7][7][7];
        for (int x = 0; x < 7; x++) {
            for (int y = 0; y < 7; y++) {
                for (int z = 0; z < 7; z++) { // a tower five wide, with a balcony all around it on top
                    final boolean wall = x > 0 && x < 6 && z > 0 && z < 6 && (x == 1 || x == 5 || z == 1 || z == 5);
                    tower[x][z][y] = (wall || y == 6 ? Blocks.STONE : Blocks.AIR).defaultBlockState();
                }
            }
        }
        final SwarmPlan part = new SwarmPlan(new StaticSchematic(tower), new int[]{X, Y, Z}, new SwarmBox(X, Y, Z, X + 6, Y + 6, Z + 6), this.scaffolding);
        assertTrue(part.isHighOutside(X, Y + 5, Z + 3));
        assertTrue("beside the plan too", part.isHighOutside(X - 1, Y + 5, Z + 3));
        assertTrue("and on top of it", part.isHighOutside(X + 3, Y + 7, Z + 3));
        assertFalse("there are walls around it", part.isHighOutside(X + 3, Y + 5, Z + 3));
        assertFalse("anybody reaches that from the ground", part.isHighOutside(X, Y + 3, Z + 3));
        assertTrue("but it is no room", part.isOutOfTheWalls(X, Y + 3, Z + 3));
        assertFalse(part.isOutOfTheWalls(X + 3, Y + 3, Z + 3));
        assertTrue(part.isAtTheEdge(X + 1, Y + 5, Z + 3));
        assertTrue("the balcony", part.isAtTheEdge(X, Y + 6, Z + 3));
        assertFalse("the floor behind it", part.isAtTheEdge(X + 1, Y + 6, Z + 3));
    }

    /**
     * Five cobblestones lay on the roofs of a castle's towers once all of it was whole. Four bots walked to each of them in vain,
     * one after the other, for more than a minute
     */
    @Test
    public void leavesWhatLiesOnTheRoofOfATower() {
        final BlockState[][][] tower = new BlockState[7][7][9];
        for (int x = 0; x < 7; x++) {
            for (int y = 0; y < 9; y++) {
                for (int z = 0; z < 7; z++) { // five wide and seven high, with a ladder up to a hole in the roof, and a pillar beside it
                    final boolean wall = x > 0 && x < 6 && z > 0 && z < 6 && (x == 1 || x == 5 || z == 1 || z == 5) && y < 7 && !(x == 3 && z == 1 && y < 2);
                    tower[x][z][y] = (wall || y == 6 && x > 0 && x < 6 && z > 0 && z < 6 || x == 0 && z == 0 && y < 5 ? Blocks.STONE : Blocks.AIR).defaultBlockState();
                }
            }
        }
        final SwarmBox area = new SwarmBox(X, Y, Z, X + 6, Y + 8, Z + 6);
        final SwarmPlan closed = new SwarmPlan(new StaticSchematic(tower), new int[]{X, Y, Z}, area, this.scaffolding);
        assertTrue("on the roof", closed.isOutOfReach(drop(X + 3, Y + 7, Z + 3)));
        assertTrue("on the pillar", closed.isOutOfReach(drop(X, Y + 5, Z)));
        assertFalse("beside it", closed.isOutOfReach(drop(X, Y, Z + 3)));
        assertFalse("on the floor in there", closed.isOutOfReach(drop(X + 3, Y, Z + 3)));
        assertFalse("on a hill beside the plan", closed.isOutOfReach(drop(X - 1, Y + 7, Z + 3)));
        for (int y = 0; y < 7; y++) {
            tower[2][3][y] = Blocks.LADDER.defaultBlockState();
        }
        final SwarmPlan open = new SwarmPlan(new StaticSchematic(tower), new int[]{X, Y, Z}, area, this.scaffolding);
        assertFalse("up the ladder", open.isOutOfReach(drop(X + 3, Y + 7, Z + 3)));
        assertTrue("there's still no way up that", open.isOutOfReach(drop(X, Y + 5, Z)));
    }

    /**
     * Never made with this constructor
     */
    private static final class Drop extends ItemEntity {

        private Drop() {
            super(null, null);
        }
    }

    private static ItemEntity drop(final int x, final int y, final int z) {
        final Drop drop = TestBaritone.allocate(Drop.class);
        TestBaritone.set(Entity.class, drop, "blockPosition", new BlockPos(x, y, z));
        return drop;
    }

    private void put(final int x, final int y, final int z, final BlockState state) {
        this.world.put(new BlockPos(X + x, Y + y, Z + z), state);
    }

    private void put(final int x, final int y, final int z, final Block block) {
        this.put(x, y, z, block.defaultBlockState());
    }

    private void want(final int x, final int y, final int z, final BlockState state) {
        this.plan[x][z][y] = state;
    }

    private void want(final int x, final int y, final int z, final Block block) {
        this.want(x, y, z, block.defaultBlockState());
    }

    private BlockState get(final int x, final int y, final int z) {
        return this.world.getOrDefault(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState());
    }

    private SwarmPlan.Count count(final SwarmPlan part) {
        final SwarmPlan.Count count = new SwarmPlan.Count(part, this::get);
        int ticks = 0;
        while (!count.isOver()) {
            count.go(70);
            assertTrue(++ticks < 1000);
        }
        assertTrue(count.isWhole());
        return count;
    }

    private void assertCount(final String need, final int extra, final int left, final SwarmPlan part) {
        final SwarmPlan.Count count = this.count(part);
        assertEquals(need, count.need().toString());
        assertEquals("extra", extra, count.extra());
        assertEquals("left", left, count.left());
    }

    @Test
    public void countsItsOwnPartOnly() {
        for (int x = 0; x < 4; x++) {
            for (int z = 0; z < 4; z++) {
                this.want(x, 0, z, Blocks.OAK_PLANKS);
            }
        }
        this.assertCount("{oak_planks=16}", 0, 16, this.part(0, 0, 0, 3, 2, 3));
        this.assertCount("{oak_planks=4}", 0, 4, this.part(0, 0, 0, 0, 2, 3));
        this.put(0, 0, 0, Blocks.OAK_PLANKS);
        this.put(0, 0, 1, Blocks.DIRT); // has to go, and a plank has to come
        this.put(0, 0, 2, Blocks.SHORT_GRASS); // a plank just goes there
        this.put(0, 2, 0, Blocks.DIRT); // where air is wanted
        this.put(1, 0, 0, Blocks.DIRT); // somebody else's
        this.assertCount("{oak_planks=3}", 2, 4, this.part(0, 0, 0, 0, 2, 3));
    }

    @Test
    public void takesAwayWhatItStoodOnAndNothingElseOutside() {
        this.put(-1, 0, 0, Blocks.DIRT);
        this.put(-2, 1, 0, Blocks.COBBLESTONE);
        this.put(-1, 0, 1, Blocks.STONE); // a slope
        this.put(-1, 0, 2, Blocks.OAK_LOG); // this one was in the way of the dirt, or somebody planted a tree
        this.put(0, 3, 0, Blocks.DIRT); // above
        this.put(3, 0, 0, Blocks.DIRT); // in another part, where the plan wants air
        this.put(3, 0, 1, Blocks.DIRT); // and where it wants dirt
        this.want(3, 0, 1, Blocks.DIRT);
        this.assertCount("{}", 0, 0, this.part(0, 0, 0, 1, 2, 3));
        for (final int[] at : new int[][]{{-1, 0, 0}, {-2, 1, 0}, {-1, 0, 2}, {0, 3, 0}, {3, 0, 0}, {3, 0, 1}}) {
            this.scaffolding.add(BlockPos.asLong(X + at[0], Y + at[1], Z + at[2]));
        }
        final SwarmPlan part = this.part(0, 0, 0, 1, 2, 3);
        this.assertCount("{}", 4, 4, part);
        // by now somebody else has that part, and does it
        part.leaveAlone(List.of(new SwarmBox(X + 2, Y, Z, X + 3, Y + 2, Z + 3)));
        this.assertCount("{}", 3, 3, part);
        this.assertCount("{}", 3, 3, this.part(-2, 0, -2, -1, 4, 5));
    }

    @Test
    public void bothHalvesOfADoorAreOneDoor() {
        final BlockState lower = Blocks.OAK_DOOR.defaultBlockState();
        this.want(1, 0, 0, lower);
        this.want(1, 1, 0, lower.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER));
        final BlockState foot = Blocks.BED.red().defaultBlockState().setValue(BedBlock.FACING, Direction.EAST);
        this.want(0, 0, 2, foot);
        this.want(1, 0, 2, foot.setValue(BlockStateProperties.BED_PART, BedPart.HEAD));
        this.assertCount("{oak_door=1, red_bed=1}", 0, 4, this.part(0, 0, 0, 3, 2, 3));
        // cut in two: whoever has the lower half places both
        this.assertCount("{oak_door=1, red_bed=1}", 0, 3, this.part(0, 0, 0, 3, 0, 3));
        this.assertCount("{}", 0, 1, this.part(0, 1, 0, 3, 2, 3));
    }

    @Test
    public void countsItemsAndNotBlocks() {
        this.want(0, 0, 0, Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.DOUBLE));
        this.want(1, 0, 0, Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP));
        this.want(2, 0, 0, Blocks.CANDLE.defaultBlockState().setValue(BlockStateProperties.CANDLES, 3));
        this.want(3, 0, 0, Blocks.WALL_TORCH);
        this.assertCount("{candle=3, oak_slab=3, torch=1}", 0, 4, this.part(0, 0, 0, 3, 2, 3));
    }

    /**
     * The other half goes on top of it, nothing has to go. Or a bot that ran out in between would say that it can't get there
     */
    @Test
    public void halfOfADoubleSlabIsHalfDone() {
        this.want(0, 0, 0, Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.DOUBLE));
        this.want(1, 0, 0, Blocks.SNOW.defaultBlockState().setValue(BlockStateProperties.LAYERS, 5));
        this.put(0, 0, 0, Blocks.OAK_SLAB);
        this.put(1, 0, 0, Blocks.SNOW.defaultBlockState().setValue(BlockStateProperties.LAYERS, 3));
        this.assertCount("{oak_slab=1, snow=2}", 0, 2, this.part(0, 0, 0, 3, 2, 3));
        this.put(0, 0, 0, Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP));
        this.assertCount("{oak_slab=2, snow=2}", 1, 2, this.part(0, 0, 0, 3, 2, 3));
    }

    @Test
    public void whatNoItemMakesHasTheNameOfTheBlock() {
        this.want(0, 0, 0, Blocks.NETHER_PORTAL);
        this.assertCount("{nether_portal=1}", 0, 1, this.part(0, 0, 0, 3, 2, 3));
    }

    @Test
    public void goesByTheSettingsOnWhatMayBeThereInstead() {
        this.settings.buildSubstitutes.value = Map.of(Blocks.OAK_PLANKS, List.of(Blocks.BIRCH_PLANKS, Blocks.SPRUCE_PLANKS));
        this.settings.buildSkipBlocks.value = List.of(Blocks.GLASS);
        try {
            this.want(0, 0, 0, Blocks.OAK_PLANKS);
            this.want(1, 0, 0, Blocks.OAK_PLANKS);
            this.want(2, 0, 0, Blocks.GLASS);
            this.put(0, 0, 0, Blocks.SPRUCE_PLANKS);
            this.assertCount("{birch_planks=1}", 0, 1, this.part(0, 0, 0, 3, 2, 3));
        } finally {
            this.settings.buildSubstitutes.reset();
            this.settings.buildSkipBlocks.reset();
        }
    }

    @Test
    public void aStairTheWrongWayRoundIsWrong() {
        final BlockState north = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH);
        this.want(0, 0, 0, north);
        this.put(0, 0, 0, north.setValue(StairBlock.FACING, Direction.EAST));
        this.assertCount("{oak_stairs=1}", 1, 1, this.part(0, 0, 0, 3, 2, 3));
    }

    /**
     * Nobody can take flowing water away, so a part next to it would never be done
     */
    @Test
    public void flowingWaterIsNobodysWork() {
        this.put(0, 0, 0, Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 3));
        this.assertCount("{}", 0, 0, this.part(0, 0, 0, 3, 2, 3));
        this.put(0, 0, 0, Blocks.WATER);
        this.assertCount("{}", 1, 1, this.part(0, 0, 0, 3, 2, 3));
    }

    @Test
    public void whatItCantSeeItDoesntCount() {
        final SwarmPlan.Count count = new SwarmPlan.Count(this.part(0, 0, 0, 3, 2, 3), (x, y, z) -> x == X + 3 ? null : Blocks.AIR.defaultBlockState());
        count.go(10_000);
        assertTrue(count.isOver());
        assertFalse(count.isWhole());
    }

    @Test
    public void goesOnlyAsFarAsItMayInATick() {
        final SwarmPlan.Count count = new SwarmPlan.Count(this.part(0, 0, 0, 3, 2, 3), this::get);
        assertEquals(0, count.go(10 * 8 * 10 - 1));
        assertFalse(count.isOver());
        assertEquals(6, count.go(7));
        assertTrue(count.isWhole());
    }

    /**
     * Beside the walls of a cellar all of the earth was to stay, and nobody got at its corners
     */
    @Test
    public void onlyWhatIsBelowOrBesideTheLowestLayerIsGround() {
        final SwarmPlan part = this.part(0, 0, 0, 3, 2, 3);
        final BlockState dirt = Blocks.DIRT.defaultBlockState();
        assertTrue(part.isGround(X + 1, Y - 1, Z + 1, dirt));
        assertTrue(part.isGround(X - 1, Y, Z + 1, dirt));
        assertFalse("beside a wall", part.isGround(X - 1, Y + 1, Z + 1, dirt));
    }

    @Test
    public void keepsWhatIsRightInTheRestOfTheBuilding() {
        final BlockState planks = Blocks.OAK_PLANKS.defaultBlockState();
        this.want(0, 0, 0, planks);
        this.want(3, 0, 0, planks);
        final SwarmPlan part = this.part(2, 0, 0, 3, 2, 3);
        // counted from 3 blocks before its own
        assertTrue("in another part", part.isKept(1, 3, 3, planks));
        assertFalse(part.isKept(1, 3, 3, Blocks.DIRT.defaultBlockState()));
        assertFalse("air is nothing to keep", part.isKept(2, 3, 3, Blocks.AIR.defaultBlockState()));
        assertFalse("not even in the building", part.isKept(-2, 3, 3, planks));
        // and as a schematic it's its own part alone
        assertFalse(part.inSchematic(1, 3, 3, planks));
        assertTrue(part.inSchematic(4, 3, 3, planks));
        assertEquals(planks, part.desiredState(4, 3, 3, planks, Collections.emptyList()));
        assertNull("nothing outside of the plan is wanted", this.part(-2, 0, 0, 5, 2, 3).wanted(X - 1, Y, Z, Blocks.OAK_LOG.defaultBlockState()));
    }

    /**
     * With a cellar the ground is further up than its lowest block
     */
    @Test
    public void picksUpOnTheGroundFloorOfAHouseWithACellar() {
        final BlockState[][][] house = new BlockState[7][7][10];
        for (int x = 0; x < 7; x++) {
            for (int z = 0; z < 7; z++) {
                for (int y = 0; y < 10; y++) {
                    final boolean isWall = (x % 6 == 0 || z % 6 == 0) && !(z == 0 && x == 3 && (y == 5 || y == 6));
                    house[x][z][y] = (y == 0 || y == 4 || y == 9 || isWall ? Blocks.STONE : Blocks.AIR).defaultBlockState();
                }
            }
        }
        final SwarmPlan plan = new SwarmPlan(new StaticSchematic(house), new int[]{2, 59, 2}, new SwarmBox(-1, 59, -1, 11, 71, 11), new HashSet<>());
        final SwarmPlan.Count.BlockGetter world = (x, y, z) -> (y < 64 ? Blocks.STONE : Blocks.AIR).defaultBlockState();
        assertFalse(plan.isOutOfReach(drop(5, 64, 5), world));
        assertTrue("on the roof", plan.isOutOfReach(drop(5, 69, 5), world));
    }
}
