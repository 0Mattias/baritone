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

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.pathing.goals.GoalComposite;
import baritone.api.pathing.movement.ActionCosts;
import baritone.api.schematic.CompositeSchematic;
import baritone.api.schematic.FillSchematic;
import baritone.api.schematic.ISchematic;
import baritone.api.schematic.MirroredSchematic;
import baritone.api.schematic.ReplaceSchematic;
import baritone.api.schematic.RotatedSchematic;
import baritone.api.schematic.SubstituteSchematic;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.BlockOptionalMeta;
import baritone.api.utils.BlockOptionalMetaLookup;
import baritone.pathing.movement.CalculationContext;
import baritone.process.BuilderProcess.BuilderCalculationContext;
import baritone.utils.BlockStateInterface;
import baritone.utils.pathing.BetterWorldBorder;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Method;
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
 * #sel replace, of a selection that reaches further than we can see.
 */
public class ReplaceUnseenBlocksTest {

    /**
     * A row of blocks along x at y 64, loaded up to some x. What isn't loaded reads as air, or as stone if it's cached
     */
    private static final class World extends BlockStateInterface {

        private final Block[] row;
        private int loadedTo;
        private boolean cached;

        private World(Block... row) {
            super(new BetterWorldBorder(new WorldBorder()), -64, 384);
            this.row = row;
        }

        @Override
        protected BlockState getUncached(int x, int y, int z) {
            if (y + minY != 64 || z != 0 || x < 0 || x >= row.length) {
                return Blocks.AIR.defaultBlockState();
            }
            if (x >= loadedTo) {
                return (cached ? Blocks.STONE : Blocks.AIR).defaultBlockState();
            }
            return row[x].defaultBlockState();
        }

        @Override
        public boolean isLoaded(int x, int z) {
            return cached || x < loadedTo;
        }

        @Override
        public boolean worldContainsLoadedChunk(int blockX, int blockZ) {
            return blockX < loadedTo;
        }
    }

    private BuilderProcess builder;

    @Before
    public void setUp() {
        TestSettings.get();
        Baritone baritone = TestBaritone.with(TestBaritone.context((proxy, method, args) -> {
            if (method.getName().equals("playerFeet")) {
                return new BetterBlockPos(0, 65, 0);
            }
            throw new UnsupportedOperationException(method.getName());
        }));
        builder = new BuilderProcess(baritone);
    }

    // dirt with glass, the way SelCommand makes it
    private static ISchematic dirtWithGlass(int length) {
        return dirtWith(Blocks.GLASS, length);
    }

    private static ISchematic dirtWith(Block block, int length) {
        ISchematic fill = new FillSchematic(length, 1, 1, new BlockOptionalMeta(block));
        CompositeSchematic composite = new CompositeSchematic(0, 0, 0);
        composite.put(new ReplaceSchematic(fill, new BlockOptionalMetaLookup(Blocks.DIRT)), 0, 0, 0);
        return composite;
    }

    private BuilderCalculationContext start(ISchematic schematic, World world) {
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
        TestBaritone.set(BuilderCalculationContext.class, bcc, "placeable", List.of());
        return bcc;
    }

    // the x of everything that is left to do
    private Set<Integer> left(BuilderCalculationContext bcc) throws Exception {
        Method fullRecalc = BuilderProcess.class.getDeclaredMethod("fullRecalc", BuilderCalculationContext.class);
        fullRecalc.setAccessible(true);
        fullRecalc.invoke(builder, bcc);
        return leftNow();
    }

    @SuppressWarnings("unchecked")
    private Set<Integer> leftNow() {
        Set<Integer> xs = new HashSet<>();
        for (BetterBlockPos pos : (Set<BetterBlockPos>) TestBaritone.get(BuilderProcess.class, builder, "incorrectPositions")) {
            xs.add(pos.x);
        }
        return xs;
    }

    private static Set<Integer> set(Integer... xs) {
        return new HashSet<>(Arrays.asList(xs));
    }

    private void findsTheRestOnceItIsLoaded(boolean cached) throws Exception {
        World world = new World(Blocks.GLASS, Blocks.PODZOL, Blocks.DIRT, Blocks.PODZOL, Blocks.DIRT);
        world.loadedTo = 2;
        world.cached = cached;
        BuilderCalculationContext bcc = start(dirtWithGlass(5), world);
        assertEquals("we don't know what the rest is yet", set(2, 3, 4), left(bcc));
        world.loadedTo = 5;
        assertEquals("the dirt, and nothing else", set(2, 4), left(bcc));
    }

    @Test
    public void whatWasNeverSeenIsLookedAt() throws Exception {
        findsTheRestOnceItIsLoaded(false);
    }

    @Test
    public void whatIsOnlyCachedIsLookedAt() throws Exception {
        findsTheRestOnceItIsLoaded(true);
    }

    @Test
    public void unseenBlocksHaveAStateToAimFor() throws Exception {
        World world = new World(Blocks.DIRT, Blocks.DIRT);
        Method getSchematic = BuilderCalculationContext.class.getDeclaredMethod("getSchematic", int.class, int.class, int.class, BlockState.class);
        getSchematic.setAccessible(true);
        Map<Block, List<Block>> glassOrTinted = new HashMap<>();
        glassOrTinted.put(Blocks.GLASS, Arrays.asList(Blocks.TINTED_GLASS, Blocks.GLASS));
        for (ISchematic schematic : new ISchematic[]{dirtWithGlass(2), new SubstituteSchematic(dirtWithGlass(2), glassOrTinted)}) {
            BuilderCalculationContext bcc = start(schematic, world);
            for (boolean cached : new boolean[]{false, true}) {
                world.cached = cached;
                assertNotNull(getSchematic.invoke(bcc, 1, 64, 0, world.get0(1, 64, 0)));
            }
        }
    }

    @Test
    public void whatTurnsOutToBeSomethingElseIsLeftAlone() throws Exception {
        World world = new World(Blocks.PODZOL, Blocks.PODZOL);
        BuilderCalculationContext bcc = start(dirtWithGlass(2), world);
        TestBaritone.set(BuilderProcess.class, builder, "incorrectPositions", new HashSet<>(Arrays.asList(new BetterBlockPos(0, 64, 0), new BetterBlockPos(1, 64, 0))));
        world.loadedTo = 2;
        Method assemble = BuilderProcess.class.getDeclaredMethod("assemble", BuilderCalculationContext.class, List.class);
        assemble.setAccessible(true);
        assertNull("wants to break podzol that isn't to be replaced", assemble.invoke(builder, bcc, Collections.emptyList()));
        assertEquals(set(), leftNow());
    }

    @Test
    public void unseenBlocksToRemoveAreNotMissingAir() throws Exception {
        World world = new World(Blocks.DIRT, Blocks.DIRT);
        BuilderCalculationContext bcc = start(dirtWith(Blocks.AIR, 2), world);
        left(bcc);
        Method assemble = BuilderProcess.class.getDeclaredMethod("assemble", BuilderCalculationContext.class, List.class);
        assemble.setAccessible(true);
        // with a full inventory there is no air among what we can place
        assertNotNull("goes to look", assemble.invoke(builder, bcc, Collections.emptyList()));
    }

    @Test
    public void aMaskThatChangesItsMindDoesNotThrow() {
        ISchematic schematic = dirtWithGlass(1);
        schematic.inSchematic(0, 0, 0, Blocks.PODZOL.defaultBlockState()); // so now it isn't
        assertEquals(Blocks.GLASS, schematic.desiredState(0, 0, 0, null, Collections.emptyList()).getBlock());
    }

    @Test
    public void whatWeSeeAndWhatWeDoNotAreOneGoal() throws Exception {
        World world = new World(Blocks.DIRT, Blocks.DIRT);
        world.loadedTo = 1;
        BuilderCalculationContext bcc = start(dirtWithGlass(2), world);
        assertEquals(set(0, 1), left(bcc));
        Method assemble = BuilderProcess.class.getDeclaredMethod("assemble", BuilderCalculationContext.class, List.class);
        assemble.setAccessible(true);
        Object goal = assemble.invoke(builder, bcc, Collections.singletonList(Blocks.GLASS.defaultBlockState()));
        // it would go for the one that isn't loaded, and turn around for the other as soon as that is
        assertFalse(goal instanceof BuilderProcess.JankyGoalComposite);
        assertTrue(((GoalComposite) goal).isInGoal(0, 64, 1) && ((GoalComposite) goal).isInGoal(1, 64, 1));
    }

    /**
     * Asking whether a furnace could also face the other way says nothing about what's there
     */
    @Test
    public void askingAboutOneThatTurnsIsNotLooking() throws Exception {
        World world = new World(Blocks.DIRT, Blocks.DIRT);
        world.loadedTo = 1;
        BuilderCalculationContext bcc = start(dirtWith(Blocks.FURNACE, 2), world);
        TestBaritone.set(BuilderProcess.class, builder, "carried", Collections.singleton(Blocks.FURNACE));
        assertEquals(set(0, 1), left(bcc));
        Method assemble = BuilderProcess.class.getDeclaredMethod("assemble", BuilderCalculationContext.class, List.class);
        assemble.setAccessible(true);
        assemble.invoke(builder, bcc, Collections.singletonList(Blocks.FURNACE.defaultBlockState()));
        world.loadedTo = 2;
        assertEquals("the dirt that we can see now", set(0, 1), left(bcc));
    }

    @Test
    public void whatIsNotReplacedIsNotTunneledThrough() {
        World world = new World(Blocks.DIRT, Blocks.PODZOL, Blocks.PODZOL);
        world.loadedTo = 2;
        for (ISchematic schematic : new ISchematic[]{dirtWithGlass(3), new RotatedSchematic(dirtWithGlass(3), Rotation.CLOCKWISE_180), new MirroredSchematic(dirtWithGlass(3), Mirror.FRONT_BACK), new SubstituteSchematic(dirtWithGlass(3), new HashMap<>())}) {
            BuilderCalculationContext bcc = start(schematic, world);
            TestBaritone.set(CalculationContext.class, bcc, "allowBreak", true);
            TestBaritone.set(BuilderCalculationContext.class, bcc, "steps", new LongOpenHashSet());
            assertEquals("dirt", 1, bcc.breakCostMultiplierAt(0, 64, 0, world.get0(0, 64, 0)), 0);
            assertEquals("to stay", ActionCosts.COST_INF, bcc.breakCostMultiplierAt(1, 64, 0, world.get0(1, 64, 0)), 0);
            assertEquals("not seen yet", 1, bcc.breakCostMultiplierAt(2, 64, 0, world.get0(2, 64, 0)), 0);
            assertEquals("outside", 40, bcc.breakCostMultiplierAt(3, 64, 0, world.get0(1, 64, 0)), 0);
            assertEquals("above", 40, bcc.breakCostMultiplierAt(1, 65, 0, world.get0(1, 64, 0)), 0);
            assertEquals("further off", 1, bcc.breakCostMultiplierAt(4, 64, 0, world.get0(1, 64, 0)), 0);
            TestBaritone.set(BuilderCalculationContext.class, bcc, "mayBreakKept", true);
            assertEquals("no way around", 1, bcc.breakCostMultiplierAt(1, 64, 0, world.get0(1, 64, 0)), 0);
            assertEquals("nobody puts that back", 40, bcc.breakCostMultiplierAt(1, 63, 0, world.get0(1, 64, 0)), 0);
        }
    }

    @Test
    public void looksForAWayAroundAgainAfterEachBlock() throws Exception {
        Method done = BuilderProcess.class.getDeclaredMethod("doneWithOne");
        done.setAccessible(true);
        for (int i = 1; i <= 3; i++) {
            foundNoWay();
            assertTrue(mayBreakKept());
            done.invoke(builder);
            assertFalse(mayBreakKept());
            done.invoke(builder); // from the same spot, so it says nothing about whether there is a way
        }
        foundNoWay();
        for (int i = 7; i < 16; i++) {
            done.invoke(builder);
            assertTrue("too much standing still", mayBreakKept());
        }
        done.invoke(builder);
        assertFalse(mayBreakKept());
    }

    @Test
    public void whatIsDoneIsKeptToo() throws Exception {
        World world = new World(Blocks.DIRT, Blocks.PODZOL);
        world.loadedTo = 2;
        BuilderCalculationContext bcc = start(dirtWithGlass(2), world);
        TestBaritone.set(CalculationContext.class, bcc, "allowBreak", true);
        assertEquals(set(0), left(bcc));
        world.row[0] = Blocks.GLASS;
        assertEquals(set(), left(bcc));
        // or the way out would be through the glass, with new glass behind us, for ever
        assertEquals(ActionCosts.COST_INF, bcc.breakCostMultiplierAt(0, 64, 0, world.get0(0, 64, 0)), 0);
        TestBaritone.set(BuilderCalculationContext.class, bcc, "mayBreakKept", true);
        assertEquals(TestSettings.get().breakCorrectBlockPenaltyMultiplier.value * 10, bcc.breakCostMultiplierAt(0, 64, 0, world.get0(0, 64, 0)), 0); // there's nothing left of glass, and he has no more
    }

    @Test
    public void anOrdinaryBuildIsAsBefore() throws Exception {
        World world = new World(Blocks.GLASS);
        world.loadedTo = 1;
        BuilderCalculationContext bcc = start(new FillSchematic(1, 1, 1, new BlockOptionalMeta(Blocks.GLASS)), world);
        TestBaritone.set(CalculationContext.class, bcc, "allowBreak", true);
        assertEquals(TestSettings.get().breakCorrectBlockPenaltyMultiplier.value * 10, bcc.breakCostMultiplierAt(0, 64, 0, world.get0(0, 64, 0)), 0); // there's nothing left of glass, and he has no more
    }

    @Test
    public void keptBlocksTurnWithTheSchematic() {
        BlockState podzol = Blocks.PODZOL.defaultBlockState();
        CompositeSchematic lastTwoOfFive = new CompositeSchematic(0, 0, 0);
        lastTwoOfFive.put(new ReplaceSchematic(new FillSchematic(2, 1, 1, new BlockOptionalMeta(Blocks.GLASS)), new BlockOptionalMetaLookup(Blocks.DIRT)), 3, 0, 0);
        ISchematic half = new RotatedSchematic(lastTwoOfFive, Rotation.CLOCKWISE_180);
        ISchematic quarter = new RotatedSchematic(lastTwoOfFive, Rotation.CLOCKWISE_90);
        ISchematic mirrored = new MirroredSchematic(lastTwoOfFive, Mirror.FRONT_BACK);
        for (int i = 0; i < 5; i++) {
            assertEquals(i >= 3, lastTwoOfFive.isKept(i, 0, 0, podzol));
            assertEquals(i < 2, half.isKept(i, 0, 0, podzol));
            assertEquals(i >= 3, quarter.isKept(0, 0, i, podzol));
            assertEquals(i < 2, mirrored.isKept(i, 0, 0, podzol));
        }
        assertFalse("not seen", lastTwoOfFive.isKept(3, 0, 0, null));
        ISchematic tinted = new SubstituteSchematic(dirtWithGlass(1), Collections.singletonMap(Blocks.GLASS, Collections.singletonList(Blocks.TINTED_GLASS)));
        assertFalse(tinted.isKept(0, 0, 0, Blocks.DIRT.defaultBlockState()));
        assertTrue("done, with something else", tinted.isKept(0, 0, 0, Blocks.TINTED_GLASS.defaultBlockState()));
        assertFalse("to be replaced", dirtWithGlass(1).isKept(0, 0, 0, Blocks.DIRT.defaultBlockState()));
    }

    private void foundNoWay() {
        TestBaritone.set(BuilderProcess.class, builder, "paused", true); // which is as far as a tick gets here
        try {
            builder.onTick(true, true);
        } catch (RuntimeException e) {
            // there is no player
        }
    }

    private boolean mayBreakKept() {
        return (boolean) TestBaritone.get(BuilderProcess.class, builder, "mayBreakKept");
    }
}
