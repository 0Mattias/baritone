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
import baritone.api.IBaritone;
import baritone.api.Settings;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalRunAway;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.BlockOptionalMetaLookup;
import baritone.api.utils.IPlayerContext;
import baritone.pathing.movement.CalculationContext;
import baritone.utils.BaritoneProcessHelper;
import baritone.utils.BlockStateInterface;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * #mine, in the tick after the last ore that it knows of is gone.
 */
public class MineProcessTest {

    private final List<Runnable> restore = new ArrayList<>();
    private Settings settings;
    private GameType mode = GameType.SURVIVAL;

    /**
     * Never made with this constructor
     */
    private static final class TestPlayer extends LocalPlayer {

        private TestPlayer() {
            super(null, null, null, null, null, false, false);
        }

        @Override
        public BlockPos blockPosition() {
            return new BlockPos(0, 64, 0);
        }

        @Override
        public ItemStack getItemBySlot(EquipmentSlot slot) {
            return ItemStack.EMPTY;
        }
    }

    /**
     * Never made with this constructor. One chunk with nothing in it is loaded
     */
    private static final class TestChunks extends ClientChunkCache {

        private LevelChunk chunk;

        private TestChunks() {
            super(null, 0);
        }

        @Override
        public LevelChunk getChunk(int x, int z, ChunkStatus status, boolean load) {
            return x == 0 && z == 0 ? chunk : null;
        }

        @Override
        public boolean hasChunk(int x, int z) {
            return x == 0 && z == 0;
        }
    }

    private <T> void set(Settings.Setting<T> setting, T value) {
        T before = setting.value;
        restore.add(() -> setting.value = before);
        setting.value = value;
    }

    @Before
    public void setUp() {
        settings = TestSettings.get();
        // what these are about isn't there: things in the inventory, food, effects, entities, and other threads
        set(settings.allowPlace, false);
        set(settings.allowWaterBucketFall, false);
        set(settings.allowSprint, false);
        set(settings.considerPotionEffects, false);
        set(settings.mineScanDroppedItems, false);
        set(settings.legitMine, false);
        set(settings.legitMineYLevel, settings.legitMineYLevel.defaultValue);
        set(settings.mineGoalUpdateInterval, 0);
        set(settings.notificationOnMineFail, false);
        set(settings.logger, message -> {});
        // chat goes through Minecraft.execute, which does it right away on the thread of the game
        Minecraft mc = Minecraft.getInstance();
        TestBaritone.set(Minecraft.class, mc, "gameThread", Thread.currentThread());
        restore.add(() -> TestBaritone.set(Minecraft.class, mc, "gameThread", null));
    }

    @After
    public void restore() {
        restore.forEach(Runnable::run);
    }

    // it knows of one diamond ore, and that has just been mined
    private MineProcess afterTheLastOre() {
        return withAnOre(Blocks.AIR);
    }

    // it knows of one diamond ore, at 5, 64, 5, where there is this now
    private MineProcess withAnOre(Block there) {
        return withAnOre(there, 5);
    }

    private MineProcess withAnOre(Block there, int xz) {
        LevelChunkSection[] sections = new LevelChunkSection[24];
        for (int i = 0; i < sections.length; i++) {
            sections[i] = new LevelChunkSection(new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES), null);
        }
        sections[(64 + 64) >> 4].setBlockState(xz, 64 & 15, xz, there.defaultBlockState(), false);
        LevelChunk chunk = TestBaritone.allocate(LevelChunk.class);
        TestBaritone.set(ChunkAccess.class, chunk, "sections", sections);
        TestBaritone.set(ChunkAccess.class, chunk, "chunkPos", new ChunkPos(0, 0));
        TestBaritone.set(ChunkAccess.class, chunk, "levelHeightAccessor", LevelHeightAccessor.create(-64, 384));
        TestChunks chunks = TestBaritone.allocate(TestChunks.class);
        chunks.chunk = chunk;
        ClientLevel world = TestBaritone.allocate(ClientLevel.class);
        TestBaritone.set(ClientLevel.class, world, "chunkSource", chunks);
        TestBaritone.set(Level.class, world, "worldBorder", new WorldBorder());
        TestBaritone.set(Level.class, world, "dimensionTypeRegistration", VanillaRegistries.createLookup().lookupOrThrow(Registries.DIMENSION_TYPE).getOrThrow(BuiltinDimensionTypes.OVERWORLD));
        Minecraft mc = TestBaritone.allocate(Minecraft.class);
        TestBaritone.set(Minecraft.class, mc, "gameThread", Thread.currentThread());
        TestPlayer player = TestBaritone.allocate(TestPlayer.class);
        TestBaritone.set(Player.class, player, "inventory", new Inventory(player));

        IPlayerContext ctx = TestBaritone.context((proxy, method, args) -> {
            switch (method.getName()) {
                case "minecraft":
                    return mc;
                case "playerController":
                    return TestBaritone.controller(mode);
                case "player":
                    return player;
                case "world":
                    return world;
                case "entities":
                    return Collections.emptyList();
                case "worldData": // there is no cache either
                    return null;
                case "playerFeet":
                    return new BetterBlockPos(0, 64, 0);
                case "getSelectedBlock":
                    return Optional.empty();
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        Baritone baritone = TestBaritone.with(ctx);
        baritone.bsi = new BlockStateInterface(ctx);
        MineProcess process = new MineProcess(baritone);
        TestBaritone.set(MineProcess.class, process, "filter", new BlockOptionalMetaLookup(Blocks.DIAMOND_ORE));
        TestBaritone.set(MineProcess.class, process, "knownOreLocations", new ArrayList<>(Collections.singletonList(new BlockPos(xz, 64, xz))));
        TestBaritone.set(MineProcess.class, process, "blacklist", new ArrayList<BlockPos>());
        TestBaritone.set(MineProcess.class, process, "anticipatedDrops", new HashMap<BlockPos, Long>());
        return process;
    }

    @Test
    public void goesToTheOreThatIsStillThere() {
        set(settings.exploreForBlocks, true); // which comes second
        MineProcess process = withAnOre(Blocks.DIAMOND_ORE);
        for (int i = 0; i < 2; i++) {
            PathingCommand command = process.onTick(false, true);
            assertTrue("goes to " + command.goal, command.goal.isInGoal(5, 64, 5) && !command.goal.isInGoal(0, 64, 0));
            assertEquals(PathingCommandType.REVALIDATE_GOAL_AND_PATH, command.commandType);
        }
        assertTrue(process.isActive());
    }

    /**
     * As in the lobby of a server. The game doesn't even start to break anything there
     */
    @Test
    public void endsInAdventureMode() {
        set(settings.exploreForBlocks, true); // that would never end
        MineProcess process = withAnOre(Blocks.DIAMOND_ORE);
        assertNotNull(process.onTick(false, true));
        mode = GameType.ADVENTURE;
        assertNull(process.onTick(false, true));
        assertFalse(process.isActive());
    }

    @Test
    public void goesLookingForMore() {
        set(settings.exploreForBlocks, true);
        MineProcess process = afterTheLastOre();
        PathingCommand command = process.onTick(false, true);
        assertTrue("a goal of nothing can't be reached, and that ends the mine: " + command.goal, command.goal instanceof GoalRunAway);
        assertTrue(process.isActive());
    }

    /**
     * The search for it may still run when it's gone, and then fail
     */
    @Test
    public void theSearchForTheLastOreFailingDoesNotEndTheMine() {
        set(settings.exploreForBlocks, true);
        MineProcess process = afterTheLastOre();
        process.onTick(false, true);
        PathingCommand command = process.onTick(true, true);
        assertTrue("gave up", process.isActive());
        assertTrue(command.goal instanceof GoalRunAway);
        // but when there's no way to go looking either, that's the end of it
        process.onTick(false, true);
        assertNull(process.onTick(true, true));
        assertFalse(process.isActive());
    }

    /**
     * A search gives back what it has when a block costs less than ten times what the goal is worth
     */
    @Test
    public void tunnelsThroughDeepslateWhenThereIsNoOtherWay() {
        set(settings.exploreForBlocks, true);
        MineProcess process = afterTheLastOre();
        Goal goal = process.onTick(false, true).goal;
        double before = goal.heuristic(0, -59, 0) - goal.heuristic(1, -59, 0);
        goal = process.onTick(true, true).goal;
        double after = goal.heuristic(0, -59, 0) - goal.heuristic(1, -59, 0);
        assertTrue("only " + after + " after " + before, after * 10 > 99); // a wooden pickaxe
        assertSame("a new goal every time is a new search every time", goal, process.onTick(false, true).goal);
    }

    @Test
    public void doesNotExploreBetweenTheBedrockOfTheNether() {
        set(settings.exploreForBlocks, true);
        MineProcess process = afterTheLastOre();
        Goal goal = process.onTick(false, true).goal;
        assertTrue(goal.heuristic(5, -59, 5) < goal.heuristic(5, -49, 5));

        process = afterTheLastOre();
        Level world = ((IPlayerContext) TestBaritone.get(BaritoneProcessHelper.class, process, "ctx")).world();
        TestBaritone.set(Level.class, world, "dimensionTypeRegistration", VanillaRegistries.createLookup().lookupOrThrow(Registries.DIMENSION_TYPE).getOrThrow(BuiltinDimensionTypes.NETHER));
        goal = process.onTick(false, true).goal;
        assertTrue("goes down to the bedrock", goal.heuristic(5, 15, 5) < goal.heuristic(5, 4, 5));
        assertTrue(goal.heuristic(5, 15, 5) < goal.heuristic(5, 30, 5));

        settings.legitMineYLevel.value = 40;
        process.mine(0, new BlockOptionalMetaLookup(Blocks.DIAMOND_ORE));
        goal = process.onTick(false, true).goal;
        assertTrue("that was asked for", goal.heuristic(5, 40, 5) < goal.heuristic(5, 39, 5));
    }

    /**
     * That's what it's turned on for in the middle of a #mine
     */
    @Test
    public void legitMineForgetsWhatWasFoundThroughTheWalls() {
        MineProcess process = withAnOre(Blocks.DIAMOND_ORE, 12); // further away than it looks around
        assertTrue(process.onTick(false, true).goal.isInGoal(12, 64, 12));
        settings.legitMine.value = true;
        PathingCommand command = process.onTick(false, true);
        assertTrue("goes to " + command.goal, command.goal instanceof GoalRunAway);
        assertTrue(process.isActive());
    }

    /**
     * As on running water. It only looks for ores and items every few ticks, and that is too late
     */
    @Test
    public void goesAfterAnItemThatDriftsAway() {
        set(settings.mineScanDroppedItems, true);
        MineProcess process = afterTheLastOre();
        for (int x = 5; x < 10; x++) {
            // stands for the item. what's in one is only known with the mixins
            TestBaritone.set(MineProcess.class, process, "anticipatedDrops", new HashMap<>(Collections.singletonMap(new BlockPos(x, 64, 5), Long.MAX_VALUE)));
            Goal goal = process.onTick(false, true).goal;
            assertTrue("at " + x + " it goes to " + goal, goal.isInGoal(x, 64, 5));
            assertFalse(x > 5 && goal.isInGoal(5, 64, 5));
        }
    }

    private static void goTo(ResourceKey<Level> dimension, MineProcess process) {
        Level world = ((IPlayerContext) TestBaritone.get(BaritoneProcessHelper.class, process, "ctx")).world();
        TestBaritone.set(Level.class, world, "dimension", dimension);
    }

    /**
     * After a death or a portal the ores it knows of are somewhere else, and nobody asked it to dig there
     */
    @Test
    public void endsInAnotherDimension() {
        set(settings.exploreForBlocks, true);
        MineProcess process = afterTheLastOre();
        goTo(Level.NETHER, process);
        set(settings.legitMine, true); // or it would scan the chunk for ores right away
        process.mine(0, new BlockOptionalMetaLookup(Blocks.DIAMOND_ORE));
        settings.legitMine.value = false;
        assertTrue(process.onTick(false, true).goal instanceof GoalRunAway);
        assertTrue(process.isActive());

        goTo(Level.OVERWORLD, process);
        assertNull("goes on in the overworld", process.onTick(false, true));
        assertFalse(process.isActive());
    }

    @Test
    public void isDoneIfItMayNotExplore() {
        set(settings.exploreForBlocks, false);
        MineProcess process = afterTheLastOre();
        assertNull(process.onTick(false, true));
        assertFalse(process.isActive());
    }

    private static void scan(MineProcess process, Runnable meanwhile) throws Exception {
        List<BlockPos> already = new ArrayList<BlockPos>() {
            @Override
            public Object[] toArray() { // once everything else is searched, these are added
                meanwhile.run();
                return super.toArray();
            }
        };
        Method rescan = MineProcess.class.getDeclaredMethod("rescan", List.class, CalculationContext.class);
        rescan.setAccessible(true);
        rescan.invoke(process, already, new CalculationContext((IBaritone) TestBaritone.get(BaritoneProcessHelper.class, process, "baritone")));
    }

    @Test
    public void legitMineDoesNotTakeWhatAScanStillFinds() throws Exception {
        set(settings.exploreForBlocks, true);
        MineProcess process = afterTheLastOre();
        List<BlockPos> seen = new ArrayList<>();
        scan(process, () -> {
            settings.legitMine.value = true;
            TestBaritone.set(MineProcess.class, process, "knownOreLocations", seen);
        });
        assertSame("those are from behind the walls", seen, TestBaritone.get(MineProcess.class, process, "knownOreLocations"));
    }

    /**
     * Another #mine can be given while the world is still searched for the ores of the last one
     */
    private void anotherMineDuringAScan() throws Exception {
        MineProcess process = afterTheLastOre();
        BlockOptionalMetaLookup iron = new BlockOptionalMetaLookup(Blocks.IRON_ORE);
        List<BlockPos> ironOres = Collections.singletonList(new BlockPos(7, 64, 7));
        scan(process, () -> {
            TestBaritone.set(MineProcess.class, process, "filter", iron);
            TestBaritone.set(MineProcess.class, process, "knownOreLocations", ironOres);
        });
        assertSame("the scan for the last ores ended it", iron, TestBaritone.get(MineProcess.class, process, "filter"));
        assertSame("those are for the last one", ironOres, TestBaritone.get(MineProcess.class, process, "knownOreLocations"));
    }

    @Test
    public void whatWasFoundForTheLastMineIsNotForThisOne() throws Exception {
        set(settings.exploreForBlocks, true);
        anotherMineDuringAScan();
    }

    @Test
    public void nothingFoundForTheLastMineDoesNotEndThisOne() throws Exception {
        set(settings.exploreForBlocks, false);
        anotherMineDuringAScan();
    }
}
