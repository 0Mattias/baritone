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
import baritone.api.pathing.movement.ActionCosts;
import baritone.api.pathing.goals.Goal;
import baritone.api.schematic.AbstractSchematic;
import baritone.api.schematic.ISchematic;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.IPlayerController;
import baritone.pathing.movement.CalculationContext;
import baritone.process.BuilderProcess.BuilderCalculationContext;
import baritone.utils.BlockStateInterface;
import baritone.utils.Refused;
import baritone.utils.pathing.BetterWorldBorder;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.border.WorldBorder;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * A build with something in it that the bot may not or can't break, or that it has no blocks for.
 */
public class BuilderForbiddenBlocksTest {

    private static final int LENGTH = 130; // more than incorrectSize

    /**
     * Some rows of blocks along x, one on top of the other from y 64 up. Loaded within some distance of the player
     */
    private final class World extends BlockStateInterface {

        private final Block[][] rows;
        private Block beside = Blocks.AIR; // west of the rows
        private int rock; // so many of them from below have nothing beside them that flows

        private World(Block[]... rows) {
            super(new BetterWorldBorder(new WorldBorder()), -64, 384);
            this.rows = rows;
        }

        @Override
        protected BlockState getUncached(int x, int y, int z) {
            int row = y + minY - 64;
            if (row >= rock && row < rows.length && z == 0 && x == -1) {
                return beside.defaultBlockState();
            }
            if (row < 0 || row >= rows.length || z != 0 || x < 0 || x >= LENGTH) {
                return Blocks.AIR.defaultBlockState();
            }
            return (worldContainsLoadedChunk(x, z) ? rows[row][x] : Blocks.STONE).defaultBlockState();
        }

        @Override
        public boolean isLoaded(int x, int z) {
            return true;
        }

        @Override
        public boolean worldContainsLoadedChunk(int blockX, int blockZ) {
            return Math.abs(blockX - feet.x) <= view;
        }
    }

    private Settings settings;
    private BuilderProcess builder;
    private BetterBlockPos feet;
    private int view;
    private GameType gameType;
    private int lowest; // rows of the schematic that are part of it for now
    private int highest;
    private int asked; // how often it was asked for a block

    @Before
    public void setUp() {
        settings = TestSettings.get();
        feet = new BetterBlockPos(0, 64, 1);
        view = LENGTH;
        gameType = GameType.SURVIVAL;
        lowest = 0;
        highest = Integer.MAX_VALUE;
        IPlayerController controller = (IPlayerController) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IPlayerController.class}, (proxy, method, args) -> {
            if (method.getName().equals("getGameType")) {
                return gameType;
            }
            throw new UnsupportedOperationException(method.getName());
        });
        builder = new BuilderProcess(TestBaritone.with(TestBaritone.context((proxy, method, args) -> {
            switch (method.getName()) {
                case "playerFeet":
                    return feet;
                case "playerController":
                    return controller;
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        })));
    }

    @After
    public void restore() {
        settings.allowBreak.reset();
        settings.allowBreakAnyway.reset();
        settings.blocksToDisallowBreaking.reset();
        settings.buildInLayers.reset();
        settings.skipFailedLayers.reset();
        settings.layerHeight.reset();
        settings.layerOrder.reset();
    }

    private static Block[] row(Block block) {
        Block[] row = new Block[LENGTH];
        Arrays.fill(row, block);
        return row;
    }

    // the rest is the last five
    private static Block[] row(Block first, Block rest) {
        Block[] row = row(rest);
        Arrays.fill(row, 0, LENGTH - 5, first);
        return row;
    }

    private BuilderCalculationContext start(World world, Block[]... rows) {
        ISchematic schematic = new ISchematic() {
            @Override
            public BlockState desiredState(int x, int y, int z, BlockState current, List<BlockState> approxPlaceable) {
                asked++;
                return rows[y][x].defaultBlockState();
            }

            @Override
            public boolean inSchematic(int x, int y, int z, BlockState current) {
                return ISchematic.super.inSchematic(x, y, z, current) && y >= lowest && y <= highest;
            }

            @Override
            public int widthX() {
                return LENGTH;
            }

            @Override
            public int heightY() {
                return rows.length;
            }

            @Override
            public int lengthZ() {
                return 1;
            }
        };
        TestBaritone.set(BuilderProcess.class, builder, "schematic", schematic);
        TestBaritone.set(BuilderProcess.class, builder, "origin", new Vec3i(0, 64, 0));
        TestBaritone.set(BuilderProcess.class, builder, "observedCompleted", new LongOpenHashSet());
        TestBaritone.set(BuilderProcess.class, builder, "approxPlaceable", Collections.emptyList());
        BuilderCalculationContext bcc = TestBaritone.allocate(BuilderCalculationContext.class);
        TestBaritone.set(CalculationContext.class, bcc, "bsi", world);
        TestBaritone.set(BuilderCalculationContext.class, bcc, "this$0", builder);
        TestBaritone.set(BuilderCalculationContext.class, bcc, "schematic", schematic);
        TestBaritone.set(BuilderCalculationContext.class, bcc, "originX", 0);
        TestBaritone.set(BuilderCalculationContext.class, bcc, "originY", 64);
        TestBaritone.set(BuilderCalculationContext.class, bcc, "originZ", 0);
        TestBaritone.set(BuilderCalculationContext.class, bcc, "standingAbout", Collections.emptyList());
        return bcc;
    }

    private BuilderCalculationContext clear(World world) {
        Block[][] air = new Block[world.rows.length][];
        Arrays.fill(air, row(Blocks.AIR));
        return start(world, air);
    }

    private void carry(Block... blocks) {
        List<BlockState> states = new ArrayList<>();
        for (Block block : blocks) {
            states.add(block.defaultBlockState());
        }
        TestBaritone.set(BuilderProcess.class, builder, "approxPlaceable", states);
        TestBaritone.set(BuilderProcess.class, builder, "carried", new HashSet<>(Arrays.asList(blocks)));
    }

    private Object call(String name, Object... args) throws Exception {
        for (Method method : BuilderProcess.class.getDeclaredMethods()) {
            if (method.getName().equals(name) && method.getParameterCount() == args.length) {
                method.setAccessible(true);
                try {
                    return method.invoke(builder, args);
                } catch (InvocationTargetException e) {
                    throw new AssertionError(name, e.getCause());
                }
            }
        }
        throw new NoSuchMethodException(name);
    }

    // whether there's anything left, whatever it is
    private boolean isLeft(BuilderCalculationContext bcc) throws Exception {
        return (boolean) call("recalc", bcc);
    }

    private Object goal(BuilderCalculationContext bcc) throws Exception {
        return call("assemble", bcc, TestBaritone.get(BuilderProcess.class, builder, "approxPlaceable"));
    }

    // what it means to do something about
    @SuppressWarnings("unchecked")
    private Set<BetterBlockPos> toDo() {
        return (Set<BetterBlockPos>) TestBaritone.get(BuilderProcess.class, builder, "incorrectPositions");
    }

    @SuppressWarnings("unchecked")
    private Map<BlockState, Integer> told(String field) {
        return (Map<BlockState, Integer>) TestBaritone.get(BuilderProcess.class, builder, field);
    }

    private void assertLeavesAlone(BuilderCalculationContext bcc) throws Exception {
        assertTrue("it isn't done", isLeft(bcc));
        assertEquals(Collections.emptySet(), toDo());
        assertNull("nor has it anywhere to go", goal(bcc));
    }

    private void assertBreaks(BuilderCalculationContext bcc) throws Exception {
        assertTrue(isLeft(bcc));
        assertFalse(toDo().isEmpty());
        assertNotNull(goal(bcc));
    }

    @Test
    public void bedrockIsLeftAlone() throws Exception {
        assertLeavesAlone(clear(new World(row(Blocks.BEDROCK))));
    }

    @Test
    public void bedrockDoesNotKeepUsFromTheRest() throws Exception {
        BuilderCalculationContext bcc = clear(new World(row(Blocks.BEDROCK, Blocks.DIRT)));
        assertBreaks(bcc);
        for (BetterBlockPos pos : toDo()) {
            assertTrue("at " + pos.x, pos.x >= LENGTH - 5);
        }
        assertEquals(5, toDo().size());
    }

    @Test
    public void bedrockDoesNotKeepUsFromWhatIsAbove() throws Exception {
        assertBreaks(clear(new World(row(Blocks.BEDROCK), row(Blocks.DIRT))));
        for (BetterBlockPos pos : toDo()) {
            assertEquals(65, pos.y);
        }
    }

    @Test
    public void creativeModeBreaksBedrock() throws Exception {
        gameType = GameType.CREATIVE;
        assertBreaks(clear(new World(row(Blocks.BEDROCK))));
    }

    @Test
    public void inAdventureModeEverythingIsLeftAlone() throws Exception {
        BuilderCalculationContext bcc = clear(new World(row(Blocks.DIRT)));
        TestBaritone.set(CalculationContext.class, bcc, "breaksNothing", true);
        assertLeavesAlone(bcc);
    }

    // as in somebody's claim, for the first three of the row
    private static void putBack(BuilderCalculationContext bcc, BlockState state) {
        Refused refused = new Refused();
        for (int i = 0; i < 3 * 3; i++) { // six in a row before it leaves anything alone
            refused.changed(new BlockPos(i % 3, 64, 0), state);
            for (int j = 0; j < 10; j++) {
                refused.tick(pos -> state, (pos, ticks) -> false);
            }
        }
        TestBaritone.set(CalculationContext.class, bcc, "refused", refused.known());
    }

    @Test
    public void whatTheServerPutsBackIsLeftAlone() throws Exception {
        Block[] row = row(Blocks.DIRT);
        BuilderCalculationContext bcc = clear(new World(row));
        putBack(bcc, Blocks.DIRT.defaultBlockState());
        assertBreaks(bcc);
        for (BetterBlockPos pos : toDo()) {
            assertTrue("at " + pos.x, pos.x >= 3);
        }
        Arrays.fill(row, 3, LENGTH, Blocks.AIR);
        TestBaritone.set(BuilderProcess.class, builder, "incorrectPositions", null);
        assertLeavesAlone(bcc);
        assertEquals(Collections.singletonMap(Blocks.DIRT.defaultBlockState(), 3), told("inTheWay"));
    }

    @Test
    public void holesThatTheServerKeepsOpenStayOpen() throws Exception {
        Block[] row = row(Blocks.STONE);
        Arrays.fill(row, 0, 3, Blocks.AIR);
        carry(Blocks.STONE);
        BuilderCalculationContext bcc = start(new World(row), row(Blocks.STONE));
        assertTrue(isLeft(bcc));
        assertEquals(3, toDo().size());
        putBack(bcc, Blocks.AIR.defaultBlockState());
        TestBaritone.set(BuilderProcess.class, builder, "incorrectPositions", null);
        assertLeavesAlone(bcc);
        assertEquals(Collections.singletonMap(Blocks.STONE.defaultBlockState(), 3), told("inTheWay"));
    }

    @Test
    public void allowBreakIsHeeded() throws Exception {
        World world = new World(row(Blocks.DIRT, Blocks.OAK_PLANKS));
        assertBreaks(clear(world));
        settings.allowBreak.value = false;
        TestBaritone.set(BuilderProcess.class, builder, "incorrectPositions", null);
        assertLeavesAlone(clear(world));
        settings.allowBreakAnyway.value = Collections.singletonList(Blocks.OAK_PLANKS);
        assertBreaks(clear(world));
        assertEquals(5, toDo().size());
        settings.allowBreak.value = true;
        assertBreaks(clear(world));
    }

    // what it costs to put something at x 0, the first of the row
    private double costOfPlacing(BuilderCalculationContext bcc, boolean hasThrowaway) {
        TestBaritone.set(CalculationContext.class, bcc, "worldBorder", new BetterWorldBorder(new WorldBorder()));
        TestBaritone.set(CalculationContext.class, bcc, "hasThrowaway", hasThrowaway);
        TestBaritone.set(BuilderCalculationContext.class, bcc, "placeable", Arrays.asList(Blocks.OAK_PLANKS.defaultBlockState(), Blocks.CARPET.white().defaultBlockState(), Blocks.OAK_FENCE.defaultBlockState()));
        TestBaritone.set(BuilderCalculationContext.class, bcc, "placeIncorrectCost", 2D);
        TestBaritone.set(BuilderCalculationContext.class, bcc, "placeIncorrectCost", 40D);
        return bcc.costOfPlacingAt(0, 64, 0, Blocks.AIR.defaultBlockState());
    }

    @Test
    public void doesNotPlanToPillarWithNothingToPlace() {
        World world = new World(row(Blocks.AIR));
        assertEquals("up to the ceiling of what we clear", ActionCosts.COST_INF, costOfPlacing(clear(world), false), 0);
        assertEquals(40, costOfPlacing(clear(world), true), 0);
        assertEquals("a block of the build itself", 0, costOfPlacing(start(world, row(Blocks.OAK_PLANKS)), false), 0);
        assertEquals("one that we lack", ActionCosts.COST_INF, costOfPlacing(start(world, row(Blocks.GLASS)), false), 0);
    }

    /**
     * All four of them stood on the flags of a castle for good, as the tip of a flagpole was a fence nobody climbs back over
     */
    @Test
    public void aFlagpoleIsNoFence() {
        BlockState fence = Blocks.SPRUCE_FENCE.defaultBlockState();
        assertTrue(BuilderProcess.keepsPeopleOff(fence, Blocks.STONE.defaultBlockState()));
        assertTrue(BuilderProcess.keepsPeopleOff(Blocks.COBBLESTONE_WALL.defaultBlockState(), Blocks.AIR.defaultBlockState()));
        assertFalse(BuilderProcess.keepsPeopleOff(fence, fence));
        assertFalse(BuilderProcess.keepsPeopleOff(Blocks.OAK_PLANKS.defaultBlockState(), fence));
    }

    /**
     * At the foot of a castle's tower he walked up over the one that was still missing, and dug his way to it from below later on
     */
    @Test
    public void doesNotWalkItsWayOverWhatIsMissing() {
        for (boolean below : new boolean[]{false, true}) {
            BuilderCalculationContext bcc = start(new World(row(below ? Blocks.OAK_PLANKS : Blocks.AIR), row(Blocks.AIR)), row(Blocks.OAK_PLANKS), row(Blocks.OAK_PLANKS));
            costOfPlacing(bcc, true);
            assertEquals(below ? 0 : 40, bcc.costOfPlacingAhead(0, 65, 0, Blocks.AIR.defaultBlockState()), 0);
            assertEquals("up a pillar that comes on our way", 0, bcc.costOfPlacingAt(0, 65, 0, Blocks.AIR.defaultBlockState()), 0);
        }
    }

    /**
     * Further up nobody digs through the ground for it. He looked twice as long for a way at every wall, and left more steps behind
     */
    @Test
    public void onlyTheFootOfItIsGotAtThroughTheGround() {
        BuilderCalculationContext bcc = start(new World(row(Blocks.OAK_PLANKS), row(Blocks.AIR), row(Blocks.AIR)), row(Blocks.OAK_PLANKS), row(Blocks.OAK_PLANKS), row(Blocks.OAK_PLANKS));
        costOfPlacing(bcc, true);
        assertEquals(0, bcc.costOfPlacingAhead(0, 66, 0, Blocks.AIR.defaultBlockState()), 0);
    }

    /**
     * It would put one under its feet, break it as it can't stand on it, and put it there again
     */
    @Test
    public void doesNotPlanToStandOnACarpet() {
        World world = new World(row(Blocks.AIR));
        for (Block block : new Block[]{Blocks.CARPET.white(), Blocks.OAK_FENCE}) {
            assertEquals("a throwaway, then", 60, costOfPlacing(start(world, row(block)), true), 0);
            assertEquals(ActionCosts.COST_INF, costOfPlacing(start(world, row(block)), false), 0);
        }
    }

    @Test
    public void whatWasAllowedIsNotAnyLonger() throws Exception {
        BuilderCalculationContext bcc = clear(new World(row(Blocks.DIRT)));
        assertBreaks(bcc);
        settings.allowBreak.value = false;
        assertNull(goal(bcc));
        assertLeavesAlone(bcc);
    }

    @Test
    public void blocksToDisallowBreakingAreHeeded() throws Exception {
        settings.blocksToDisallowBreaking.value = Collections.singletonList(Blocks.OAK_PLANKS);
        settings.allowBreakAnyway.value = Collections.singletonList(Blocks.OAK_PLANKS);
        assertBreaks(clear(new World(row(Blocks.OAK_PLANKS, Blocks.DIRT))));
        assertEquals(5, toDo().size());
    }

    @Test
    public void isDoneWithoutAnythingInTheWay() throws Exception {
        assertFalse(isLeft(clear(new World(row(Blocks.AIR)))));
    }

    @Test
    public void doesNotGoBackToBedrockItHasSeen() throws Exception {
        World world = new World(row(Blocks.BEDROCK));
        view = 20;
        BuilderCalculationContext bcc = clear(world);
        assertBreaks(bcc); // goes to look at the rest
        for (int x = 0; x < LENGTH; x += 10) {
            feet = new BetterBlockPos(x, 64, 1);
            isLeft(bcc);
            goal(bcc);
        }
        assertLeavesAlone(bcc);
        settings.allowBreak.value = false; // and still knows why
        assertLeavesAlone(bcc);
        gameType = GameType.CREATIVE;
        assertLeavesAlone(bcc);
        settings.allowBreak.value = true;
        assertBreaks(bcc);
    }

    @Test
    public void whatWeLackDoesNotKeepUsFromTheRest() throws Exception {
        BuilderCalculationContext bcc = start(new World(row(Blocks.AIR)), row(Blocks.GOLD_BLOCK, Blocks.COBBLESTONE));
        carry(Blocks.COBBLESTONE);
        assertTrue(isLeft(bcc));
        assertEquals("the cobblestone", 5, toDo().size());
        carry(Blocks.GOLD_BLOCK);
        assertNull("no cobblestone any more", goal(bcc));
        assertTrue(isLeft(bcc));
        assertFalse("but gold", toDo().isEmpty());
    }

    @Test
    public void doesNotStartOnTheRoofWithoutTheWalls() throws Exception {
        BuilderCalculationContext bcc = start(new World(row(Blocks.AIR), row(Blocks.AIR)), row(Blocks.GOLD_BLOCK), row(Blocks.COBBLESTONE));
        feet = new BetterBlockPos(0, 64, 100); // not from anywhere near, that is
        carry(Blocks.COBBLESTONE);
        assertTrue(isLeft(bcc));
        assertEquals(Collections.emptySet(), toDo());
        settings.buildInLayers.value = true;
        settings.skipFailedLayers.value = true;
        assertTrue(isLeft(bcc));
        assertFalse("we're asked to", toDo().isEmpty());
    }

    @Test
    public void grassAndSnowMakeWay() throws Exception {
        settings.allowBreak.value = false;
        for (Block block : new Block[]{Blocks.SHORT_GRASS, Blocks.SNOW}) {
            BuilderCalculationContext bcc = start(new World(row(block, Blocks.STONE)), row(Blocks.OAK_PLANKS));
            TestBaritone.set(BuilderProcess.class, builder, "incorrectPositions", null);
            carry(Blocks.OAK_PLANKS);
            assertBreaks(bcc);
            for (BetterBlockPos pos : toDo()) {
                assertTrue("the stone stays", pos.x < LENGTH - 5);
            }
        }
        settings.allowBreak.value = true;
        settings.blocksToDisallowBreaking.value = Collections.singletonList(Blocks.SHORT_GRASS);
        TestBaritone.set(BuilderProcess.class, builder, "incorrectPositions", null);
        assertBreaks(start(new World(row(Blocks.SHORT_GRASS)), row(Blocks.OAK_PLANKS)));
    }

    @Test
    public void grassStaysWhereNothingOfOursGoes() throws Exception {
        settings.allowBreak.value = false;
        carry(Blocks.OAK_PLANKS);
        assertLeavesAlone(clear(new World(row(Blocks.SHORT_GRASS))));
        carry(Blocks.COBBLESTONE);
        assertLeavesAlone(start(new World(row(Blocks.SHORT_GRASS)), row(Blocks.OAK_PLANKS)));
        assertEquals("it's the planks we lack", Collections.singletonMap(Blocks.OAK_PLANKS.defaultBlockState(), LENGTH), told("missing"));
        assertEquals(Collections.emptyMap(), told("inTheWay"));
    }

    @Test
    public void doesNotDigOutWhatItCannotReplace() throws Exception {
        World world = new World(row(Blocks.DIRT));
        BuilderCalculationContext bcc = start(world, row(Blocks.GLASS));
        assertBreaks(bcc); // what we get from it may be what we need
        int dug = toDo().size();
        assertTrue(dug < LENGTH - 10);
        Arrays.fill(world.rows[0], 0, dug, Blocks.AIR);
        assertNull("nothing but holes left on the list", goal(bcc));
        assertLeavesAlone(bcc);
        assertTrue("" + told("missing"), told("missing").get(Blocks.GLASS.defaultBlockState()) > dug);
        carry(Blocks.GLASS);
        assertTrue(isLeft(bcc));
        assertFalse("there's something to put there again", toDo().isEmpty());
        Arrays.fill(world.rows[0], 0, dug, Blocks.GLASS);
        toDo().clear();
        assertTrue("then the rest", isLeft(bcc));
        assertEquals(LENGTH - dug, toDo().size());
    }

    private boolean waits(World world, Block block, int y) throws Exception {
        return (boolean) call("wouldFallWrong", world, TestBaritone.get(BuilderProcess.class, builder, "schematic"), new Vec3i(0, 64, 0), 0, y, 0, block.defaultBlockState());
    }

    @Test
    public void sandWaitsForWhatGoesBelowIt() throws Exception {
        World world = new World(row(Blocks.AIR), row(Blocks.AIR));
        BuilderCalculationContext bcc = start(world, row(Blocks.SANDSTONE), row(Blocks.SAND));
        carry(Blocks.SAND);
        assertTrue(isLeft(bcc));
        assertNull("it would only fall", goal(bcc));
        for (Block block : new Block[]{Blocks.AIR, Blocks.WATER, Blocks.SHORT_GRASS}) {
            world.rows[0][0] = block;
            assertTrue("falls through " + block, waits(world, Blocks.SAND, 65));
            assertFalse(waits(world, Blocks.STONE, 65));
        }
        for (Block block : new Block[]{Blocks.SANDSTONE, Blocks.DIRT}) {
            world.rows[0][0] = block;
            assertFalse("lies on " + block, waits(world, Blocks.SAND, 65));
        }
    }

    /**
     * Free is only what stays there when we step on it
     */
    @Test
    public void sandOverLavaIsNoStep() throws Exception {
        World world = new World(row(Blocks.STONE), row(Blocks.LAVA), row(Blocks.AIR));
        BuilderCalculationContext bcc = start(world, row(Blocks.STONE), row(Blocks.LAVA), row(Blocks.SAND));
        carry(Blocks.SAND);
        assertTrue(isLeft(bcc));
        TestBaritone.set(CalculationContext.class, bcc, "hasThrowaway", false);
        TestBaritone.set(CalculationContext.class, bcc, "worldBorder", new BetterWorldBorder(new WorldBorder()));
        TestBaritone.set(BuilderCalculationContext.class, bcc, "placeable", List.of(Blocks.SAND.defaultBlockState()));
        TestBaritone.set(BuilderCalculationContext.class, bcc, "placeIncorrectCost", 2D);
        lowest = 2; // what's below is nobody's, so it may fall there
        assertEquals("with nothing but sand", ActionCosts.COST_INF, bcc.costOfPlacingAt(0, 66, 0, Blocks.AIR.defaultBlockState()), 0);
        TestBaritone.set(CalculationContext.class, bcc, "hasThrowaway", true);
        assertTrue("dirt does it", bcc.costOfPlacingAt(0, 66, 0, Blocks.AIR.defaultBlockState()) > 0);
        world.rows[1][0] = Blocks.STONE;
        assertEquals(0, bcc.costOfPlacingAt(0, 66, 0, Blocks.AIR.defaultBlockState()), 0);
    }

    @Test
    public void sandMayFallWhereItIsNotInTheWay() throws Exception {
        World world = new World(row(Blocks.STONE), row(Blocks.AIR), row(Blocks.AIR), row(Blocks.AIR));
        start(world, row(Blocks.STONE), row(Blocks.AIR), row(Blocks.SAND), row(Blocks.SAND));
        assertTrue("there should be air below", waits(world, Blocks.SAND, 66));
        assertFalse("there's sand wanted below", waits(new World(row(Blocks.STONE), row(Blocks.STONE), row(Blocks.AIR), row(Blocks.AIR)), Blocks.SAND, 67));
        lowest = 2; // it doesn't matter what is below then, and some more of it reaches up from the stone
        assertFalse(waits(world, Blocks.SAND, 66));
        world.rows[0][0] = Blocks.AIR;
        assertTrue("it's lost", waits(world, Blocks.SAND, 66));
    }

    @Test
    public void halfOfADoubleSlabGetsTheOther() throws Exception {
        BlockState half = Blocks.OAK_SLAB.defaultBlockState();
        BlockState both = half.setValue(SlabBlock.TYPE, SlabType.DOUBLE);
        BuilderCalculationContext bcc = start(new World(row(Blocks.OAK_SLAB)), row(Blocks.OAK_SLAB));
        ISchematic schematic = new AbstractSchematic(LENGTH, 1, 1) {
            @Override
            public BlockState desiredState(int x, int y, int z, BlockState current, List<BlockState> approxPlaceable) {
                return both;
            }
        };
        TestBaritone.set(BuilderProcess.class, builder, "schematic", schematic);
        TestBaritone.set(BuilderCalculationContext.class, bcc, "schematic", schematic);
        carry(Blocks.OAK_SLAB);
        assertTrue(isLeft(bcc));
        Goal goal = (Goal) goal(bcc);
        assertTrue("beside it", goal.isInGoal(0, 64, 1) && goal.isInGoal(0, 65, 1));
        assertFalse("from below it could only be broken", goal.isInGoal(0, 63, 1));
        carry();
        TestBaritone.set(BuilderProcess.class, builder, "incorrectPositions", null);
        assertLeavesAlone(bcc);
        assertTrue("" + told("missing"), told("missing").containsKey(both));
        assertEquals(Collections.emptyMap(), told("inTheWay"));
    }

    private boolean canBeMadeOf(BlockState wanted, BlockState placeable) throws Exception {
        return (boolean) call("containsBlockState", Collections.singletonList(placeable), wanted);
    }

    @Test
    public void slabsAndSnowAreStacked() throws Exception {
        BlockState slab = Blocks.OAK_SLAB.defaultBlockState();
        BlockState both = slab.setValue(SlabBlock.TYPE, SlabType.DOUBLE);
        assertTrue(canBeMadeOf(both, slab));
        assertTrue(canBeMadeOf(slab, slab));
        assertFalse(canBeMadeOf(slab, both));
        assertFalse(canBeMadeOf(both, slab.setValue(SlabBlock.TYPE, SlabType.TOP)));
        assertFalse(canBeMadeOf(slab.setValue(SlabBlock.TYPE, SlabType.TOP), slab));
        assertFalse(canBeMadeOf(both, Blocks.BIRCH_SLAB.defaultBlockState()));
        BlockState snow = Blocks.SNOW.defaultBlockState();
        assertTrue(canBeMadeOf(snow.setValue(SnowLayerBlock.LAYERS, 5), snow));
        assertFalse(canBeMadeOf(snow, snow.setValue(SnowLayerBlock.LAYERS, 2)));
    }

    @Test
    public void whatIsOutsideTheWorldIsLeftOut() throws Exception {
        for (int y : new int[]{319, -65}) { // one row is in it, one isn't
            feet = new BetterBlockPos(0, y, 1);
            BuilderCalculationContext bcc = start(new World(), row(Blocks.STONE), row(Blocks.STONE));
            TestBaritone.set(BuilderProcess.class, builder, "origin", new Vec3i(0, y, 0));
            TestBaritone.set(BuilderCalculationContext.class, bcc, "originY", y);
            TestBaritone.set(BuilderProcess.class, builder, "incorrectPositions", null);
            carry(Blocks.STONE);
            assertTrue(isLeft(bcc));
            assertFalse(toDo().isEmpty());
            for (BetterBlockPos pos : toDo()) {
                assertEquals(y == 319 ? 319 : -64, pos.y);
            }
            // now without the one that is in it
            lowest = y == 319 ? 1 : 0;
            highest = y == 319 ? 1 : 0;
            toDo().clear();
            assertLeavesAlone(bcc);
            assertEquals(LENGTH, TestBaritone.get(BuilderProcess.class, builder, "outsideWorld"));
            lowest = 0;
            highest = Integer.MAX_VALUE;
        }
    }

    @Test
    public void thereIsNothingToClearOutsideTheWorld() throws Exception {
        BuilderCalculationContext bcc = clear(new World(row(Blocks.AIR), row(Blocks.AIR)));
        TestBaritone.set(BuilderProcess.class, builder, "origin", new Vec3i(0, 319, 0));
        TestBaritone.set(BuilderCalculationContext.class, bcc, "originY", 319);
        assertFalse(isLeft(bcc));
    }

    @Test
    public void aHoleForAnotherBlockDoesNotKeepUsFromTheRest() throws Exception {
        World world = new World(row(Blocks.STONE), row(Blocks.AIR));
        Block[] torch = row(Blocks.AIR);
        torch[LENGTH - 1] = Blocks.WALL_TORCH; // there is no item that is one
        BuilderCalculationContext bcc = start(world, row(Blocks.COBBLESTONE), torch);
        assertBreaks(bcc);
        // dug out and filled up again with what we got from it, to the last one
        int done = 20;
        Arrays.fill(world.rows[0], 0, done, Blocks.COBBLESTONE);
        TestBaritone.set(BuilderProcess.class, builder, "incorrectPositions", null);
        assertBreaks(bcc);
        for (BetterBlockPos pos : toDo()) {
            assertEquals("the torch isn't something to do", 64, pos.y);
            assertTrue("at " + pos.x, pos.x >= done);
        }
        assertEquals("only the torch is missing", Collections.singletonMap(Blocks.WALL_TORCH.defaultBlockState(), 1), told("missing"));
        // but with a hole that needs the same, we'd only be digging more of them
        world.rows[0][LENGTH - 1] = Blocks.AIR;
        TestBaritone.set(BuilderProcess.class, builder, "incorrectPositions", null);
        assertLeavesAlone(bcc);
    }

    @Test
    public void goesOnlyOverTheNewLayer() throws Exception {
        settings.buildInLayers.value = true;
        settings.skipFailedLayers.value = true;
        settings.layerHeight.value = 2;
        Block[][] rows = new Block[7][];
        Block[][] air = new Block[7][];
        Arrays.setAll(rows, y -> row(y % 3 == 0 ? Blocks.GOLD_BLOCK : Blocks.GLASS, Blocks.STONE));
        Arrays.setAll(air, y -> row(Blocks.AIR, Blocks.BEDROCK));
        feet = new BetterBlockPos(0, 64, 100); // not near any of it
        for (boolean topToBottom : new boolean[]{false, true}) {
            settings.layerOrder.value = topToBottom;
            BuilderCalculationContext bcc = start(new World(air), rows);
            for (int layer = 1; layer <= 4; layer++) {
                lowest = topToBottom ? rows.length - layer * 2 : 0;
                highest = topToBottom ? rows.length - 1 : layer * 2 - 1;
                TestBaritone.set(BuilderProcess.class, builder, "layer", layer);
                TestBaritone.set(BuilderProcess.class, builder, "onlyNewLayer", layer > 1);
                asked = 0;
                assertLeavesAlone(bcc);
                if (layer > 1) {
                    assertEquals((layer == 4 ? 1 : 2) * LENGTH, asked);
                }
                Map<BlockState, Integer> missing = new HashMap<>(told("missing"));
                int inTheWay = told("inTheWay").get(Blocks.BEDROCK.defaultBlockState());
                call("fullRecalc", bcc);
                assertEquals("the same as going over all of it", told("missing"), missing);
                assertEquals(5 * Math.min(layer * 2, rows.length), inTheWay);
            }
        }
    }

    // what's to be dug out: water at x 3, with dirt beside it at 4 and 5
    private static Block[] pond() {
        Block[] row = row(Blocks.AIR);
        row[3] = Blocks.WATER;
        row[4] = Blocks.DIRT;
        row[5] = Blocks.DIRT;
        return row;
    }

    /**
     * The dirt may be what we've just filled it with, and once that's gone the water beside it is back
     */
    @Test
    public void digsNothingBesideWaterThatIsStillToBeFilledIn() throws Exception {
        BuilderCalculationContext bcc = clear(new World(pond()));
        TestBaritone.set(CalculationContext.class, bcc, "hasThrowaway", true);
        assertTrue(isLeft(bcc));
        Goal goal = (Goal) goal(bcc);
        assertTrue("to the water", goal.isInGoal(3, 65, 0));
        assertFalse("not to the dirt beside it", goal.isInGoal(4, 64, 1));
        assertTrue("the next one doesn't matter", goal.isInGoal(5, 64, 1));
        TestBaritone.set(CalculationContext.class, bcc, "hasThrowaway", false);
        assertTrue("with nothing to fill it, why wait", ((Goal) goal(bcc)).isInGoal(4, 64, 1));
    }

    @Test
    public void fillsADeepPondFromTheTop() throws Exception {
        BuilderCalculationContext bcc = clear(new World(pond(), pond()));
        TestBaritone.set(CalculationContext.class, bcc, "hasThrowaway", true);
        assertTrue(isLeft(bcc));
        Goal goal = (Goal) goal(bcc);
        assertTrue(goal.isInGoal(3, 66, 0));
        assertFalse("we'd be swimming there", goal.isInGoal(3, 65, 0));
    }

    /**
     * At the edge of the area, where the water from outside is back as soon as it's dug out again
     */
    @Test
    public void whatHoldsBackTheWaterIsLeftStanding() throws Exception {
        Block[] row = row(Blocks.AIR);
        World world = new World(row);
        world.beside = Blocks.WATER;
        BuilderCalculationContext bcc = clear(world);
        BetterBlockPos edge = new BetterBlockPos(0, 64, 0);
        BetterBlockPos inside = new BetterBlockPos(3, 64, 0);
        row[0] = row[3] = Blocks.WATER;
        assertTrue(isLeft(bcc));
        assertTrue(toDo().contains(edge) && toDo().contains(inside));
        row[0] = row[3] = Blocks.DIRT;
        assertTrue(isLeft(bcc));
        assertTrue("that can come out again", toDo().contains(inside));
        assertFalse("still digs in it", toDo().contains(edge));
        row[3] = Blocks.AIR;
        assertFalse(isLeft(bcc));
        // with nobody near it either
        TestBaritone.set(BuilderProcess.class, builder, "incorrectPositions", null);
        assertFalse(isLeft(bcc));
        assertFalse("it's needed", (boolean) call("takeOutDryDams", bcc));
        world.beside = Blocks.AIR;
        assertTrue("nothing left to hold back", (boolean) call("takeOutDryDams", bcc));
        TestBaritone.set(BuilderProcess.class, builder, "incorrectPositions", null);
        assertTrue(isLeft(bcc));
        assertTrue(toDo().contains(edge));
    }

    /**
     * Once that was gone the lake ran into all that was dug out, and there's nothing to be done about running water
     */
    @Test
    public void theGroundThatHoldsBackTheLakeIsLeftStanding() throws Exception {
        Block[] row = row(Blocks.STONE);
        World world = new World(row);
        world.beside = Blocks.WATER;
        BuilderCalculationContext bcc = clear(world);
        BetterBlockPos edge = new BetterBlockPos(0, 64, 0);
        isLeft(bcc); // all of it, and then what's near
        assertTrue(isLeft(bcc));
        assertFalse("digs it out", toDo().contains(edge));
        assertTrue("that has nothing behind it", toDo().contains(new BetterBlockPos(1, 64, 0)));
        world.beside = Blocks.AIR;
        assertTrue((boolean) call("takeOutDryDams", bcc));
        isLeft(bcc);
        assertTrue("nothing left to hold back", toDo().contains(edge));
    }

    @Test
    public void whatWaterRunsThroughHoldsNothingBack() throws Exception {
        Block[] row = row(Blocks.AIR);
        World world = new World(row);
        world.beside = Blocks.WATER;
        for (Block block : new Block[]{Blocks.TORCH, Blocks.OAK_FENCE, Blocks.SEAGRASS}) {
            row[0] = block;
            BuilderCalculationContext bcc = clear(world);
            assertTrue(isLeft(bcc));
            assertTrue(block + " stays", toDo().contains(new BetterBlockPos(0, 64, 0)));
        }
    }

    /**
     * We only fill in from above, so there's no way to that any more
     */
    @Test
    public void waterBelowWhatHoldsItBackIsLeftToo() throws Exception {
        Block[] deep = row(Blocks.AIR);
        Block[] top = row(Blocks.AIR);
        World world = new World(deep, top);
        world.beside = Blocks.WATER;
        BuilderCalculationContext bcc = clear(world);
        TestBaritone.set(CalculationContext.class, bcc, "hasThrowaway", true);
        BetterBlockPos below = new BetterBlockPos(0, 64, 0);
        BetterBlockPos inside = new BetterBlockPos(1, 64, 0);
        deep[0] = top[0] = Blocks.WATER;
        deep[1] = Blocks.DIRT;
        assertTrue(isLeft(bcc));
        assertTrue(toDo().contains(below) && toDo().contains(inside));
        top[0] = Blocks.DIRT;
        isLeft(bcc); // it goes from below, so what's inside takes one more tick
        isLeft(bcc);
        assertNull("stands there for ever to fill that in", goal(bcc));
        assertFalse(toDo().contains(below));
        assertFalse("the water would come in there", toDo().contains(inside));
        assertFalse(isLeft(bcc));
        // with nobody near it either
        TestBaritone.set(BuilderProcess.class, builder, "incorrectPositions", null);
        assertFalse(isLeft(bcc));
        world.beside = Blocks.AIR;
        assertTrue((boolean) call("takeOutDryDams", bcc));
        TestBaritone.set(BuilderProcess.class, builder, "incorrectPositions", null);
        assertTrue(isLeft(bcc));
        assertTrue("that can be filled in again", toDo().contains(below));
    }

    /**
     * In a shaft that goes down in rock below the lake, only what's on top holds anything back
     */
    @Test
    public void waterInAShaftBelowWhatHoldsBackTheLakeIsLeftToo() throws Exception {
        Block[] deep = row(Blocks.AIR);
        Block[] top = row(Blocks.AIR);
        World world = new World(deep, top);
        world.beside = Blocks.WATER;
        world.rock = 1;
        BuilderCalculationContext bcc = clear(world);
        TestBaritone.set(CalculationContext.class, bcc, "hasThrowaway", true);
        BetterBlockPos below = new BetterBlockPos(0, 64, 0);
        deep[0] = top[0] = Blocks.WATER;
        assertTrue(isLeft(bcc));
        top[0] = Blocks.DIRT;
        isLeft(bcc);
        isLeft(bcc);
        assertNull(goal(bcc));
        assertFalse(isLeft(bcc));
        assertFalse("it's below one that's needed, and nobody gets there", (boolean) call("takeOutDryDams", bcc));
        TestBaritone.set(BuilderProcess.class, builder, "incorrectPositions", null);
        assertFalse(isLeft(bcc));
        assertFalse(toDo().contains(below));
        world.beside = Blocks.AIR;
        assertTrue((boolean) call("takeOutDryDams", bcc));
        TestBaritone.set(BuilderProcess.class, builder, "incorrectPositions", null);
        assertTrue(isLeft(bcc));
    }

    @Test
    public void noDamWhereTheWaterMayStay() throws Exception {
        settings.okIfWater.value = true;
        try {
            Block[] row = row(Blocks.AIR);
            World world = new World(row);
            world.beside = Blocks.WATER;
            BuilderCalculationContext bcc = clear(world);
            row[0] = Blocks.WATER;
            row[1] = Blocks.STONE;
            assertTrue(isLeft(bcc));
            row[0] = Blocks.DIRT; // a bridge
            assertTrue(isLeft(bcc));
            assertTrue(toDo().contains(new BetterBlockPos(0, 64, 0)));
            row[0] = Blocks.STONE;
            assertTrue(isLeft(clear(world)));
            assertTrue(toDo().contains(new BetterBlockPos(0, 64, 0)));
        } finally {
            settings.okIfWater.reset();
        }
    }
}
