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
import baritone.api.utils.IPlayerController;
import baritone.behavior.Behavior;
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
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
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
import net.minecraft.world.level.chunk.Strategy;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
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
    private final List<String> chat = new ArrayList<>();
    private Baritone baritone;
    private TestPlayer player;
    private Runnable meanwhile = () -> {}; // whenever something works out a way

    /**
     * Never made with this constructor
     */
    private static final class TestPlayer extends LocalPlayer {

        private TestPlayer() {
            super(null, null, null, null, null, net.minecraft.world.entity.player.Input.EMPTY, false, null);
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
        set(settings.doDeathWaypoints, false);
        set(settings.mineScanDroppedItems, false);
        set(settings.legitMine, false);
        set(settings.legitMineYLevel, settings.legitMineYLevel.defaultValue);
        set(settings.mineGoalUpdateInterval, 0);
        set(settings.notificationOnMineFail, false);
        set(settings.logger, message -> chat.add(message.getString()));
        // chat goes through Minecraft.execute, which does it right away on the thread of the game
        Minecraft mc = Minecraft.getInstance();
        TestBaritone.set(Minecraft.class, mc, "gameThread", Thread.currentThread());
        restore.add(() -> TestBaritone.set(Minecraft.class, mc, "gameThread", null));
    }

    @After
    public void restore() {
        Collections.reverse(restore); // what was set twice has its first value back last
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
            sections[i] = new LevelChunkSection(new PalettedContainer<>(Blocks.AIR.defaultBlockState(), Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY)), null);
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
        TestBaritone.set(ClientLevel.class, world, "worldBorder", new WorldBorder());
        TestBaritone.set(Level.class, world, "dimensionTypeRegistration", VanillaRegistries.createLookup().lookupOrThrow(Registries.DIMENSION_TYPE).getOrThrow(BuiltinDimensionTypes.OVERWORLD));
        Minecraft mc = TestBaritone.allocate(Minecraft.class);
        TestBaritone.set(Minecraft.class, mc, "gameThread", Thread.currentThread());
        wakeUp();
        player.getInventory().setItem(0, TestBaritone.toolFor(Items.IRON_PICKAXE, Blocks.DIAMOND_ORE));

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
                    meanwhile.run();
                    return null;
                case "playerFeet":
                    return new BetterBlockPos(0, 64, 0);
                case "getSelectedBlock":
                    return Optional.empty();
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        baritone = TestBaritone.with(ctx);
        baritone.bsi = new BlockStateInterface(ctx);
        MineProcess process = new MineProcess(baritone);
        TestBaritone.set(MineProcess.class, process, "filter", new BlockOptionalMetaLookup(Blocks.DIAMOND_ORE));
        TestBaritone.set(MineProcess.class, process, "knownOreLocations", new ArrayList<>(Collections.singletonList(new BlockPos(xz, 64, xz))));
        TestBaritone.set(MineProcess.class, process, "blacklist", new ArrayList<BlockPos>());
        TestBaritone.set(MineProcess.class, process, "anticipatedDrops", new HashMap<BlockPos, Long>());
        return process;
    }

    // with nothing
    private void wakeUp() {
        player = TestBaritone.allocate(TestPlayer.class);
        TestBaritone.giveInventory(player);
    }

    private long said(String what) {
        return chat.stream().filter(line -> line.contains(what)).count();
    }

    /**
     * From a bed it would go on without a pickaxe, and what it had lies somewhere else
     */
    @Test
    public void endsAfterADeath() {
        MineProcess process = withAnOre(Blocks.DIAMOND_ORE);
        goTo(Level.OVERWORLD, process);
        TestBaritone.set(MineProcess.class, process, "dimension", Level.OVERWORLD);
        assertNotNull(process.onTick(false, true));
        baritone.getGameEventHandler().onPlayerDeath();
        assertNotNull("not before it's clear where that is", process.onTick(false, true));
        wakeUp();
        assertNull(process.onTick(false, true));
        assertFalse(process.isActive());
        assertEquals(1, said("I died, so I stopped mining. Say mine again"));
    }

    @Test
    public void whatIsAskedForAfterADeathGoesOn() {
        set(settings.exploreForBlocks, true);
        MineProcess process = withAnOre(Blocks.DIAMOND_ORE);
        goTo(Level.OVERWORLD, process);
        baritone.getGameEventHandler().onPlayerDeath();
        wakeUp();
        player.getInventory().setItem(3, TestBaritone.toolFor(Items.IRON_PICKAXE, Blocks.DIAMOND_ORE));
        settings.legitMine.value = true; // or it would scan the chunk for ores right away
        process.mine(0, new BlockOptionalMetaLookup(Blocks.DIAMOND_ORE));
        settings.legitMine.value = false;
        assertNotNull(process.onTick(false, true));
        assertEquals(0, said("I died"));
    }

    /**
     * After #pause we may have died a while ago, and have our things back when we say #resume. A build goes on then too
     */
    @Test
    public void resumeKnowsOfTheDeath() {
        MineProcess process = withAnOre(Blocks.DIAMOND_ORE);
        TestBaritone.set(Baritone.class, baritone, "mineProcess", process);
        TestBaritone.set(Level.class, baritone.getPlayerContext().world(), "dimension", Level.OVERWORLD);
        TestBaritone.set(MineProcess.class, process, "dimension", Level.OVERWORLD);
        baritone.getCommandManager().execute("pause");
        baritone.getGameEventHandler().onPlayerDeath();
        wakeUp();
        player.getInventory().setItem(3, TestBaritone.toolFor(Items.IRON_PICKAXE, Blocks.DIAMOND_ORE));
        baritone.getCommandManager().execute("resume");
        PathingCommand command = process.onTick(false, true);
        assertNotNull("ended: " + chat, command);
        assertTrue(command.goal.isInGoal(5, 64, 5));
    }

    /**
     * The swarm's planner knows of the death and says what comes next
     */
    @Test
    public void whatASwarmMinesIsNotOursToEnd() {
        MineProcess process = withAnOre(Blocks.DIAMOND_ORE);
        goTo(Level.OVERWORLD, process);
        TestBaritone.set(MineProcess.class, process, "dimension", Level.OVERWORLD);
        TestBaritone.set(MineProcess.class, process, "onlyKnown", true);
        baritone.getGameEventHandler().onPlayerDeath();
        wakeUp();
        for (int i = 0; i < 100; i++) {
            assertTrue(process.onTick(false, true).goal.isInGoal(5, 64, 5));
        }
        assertEquals(1, said("No usable tool"));
    }

    /**
     * An ore that is dug with a tool that is too poor for it is gone, and nothing comes of it
     */
    @Test
    public void endsWhenTheLastPickaxeIsGone() {
        set(settings.exploreForBlocks, true); // nor does it go looking for more
        MineProcess process = withAnOre(Blocks.DIAMOND_ORE);
        assertNotNull(process.onTick(false, true).goal);
        player.getInventory().setItem(0, TestBaritone.toolFor(Items.STONE_PICKAXE, Blocks.COAL_ORE));
        int ticks = 0;
        for (PathingCommand command = process.onTick(false, true); command != null; command = process.onTick(false, true)) {
            assertNull("digs on without one", command.goal);
            assertTrue("never ends", ++ticks < 100);
        }
        assertTrue("one that changes places is gone for a moment: " + ticks, ticks >= 20);
        assertFalse(process.isActive());
        assertEquals(1, said("No usable tool"));
        assertEquals(1, said("say mine again to go on"));
    }

    @Test
    public void goesOnWhenThePickaxeIsBack() {
        MineProcess process = withAnOre(Blocks.DIAMOND_ORE);
        ItemStack pickaxe = player.getInventory().removeItemNoUpdate(0);
        for (int i = 0; i < 10; i++) {
            assertNull(process.onTick(false, true).goal);
        }
        player.getInventory().setItem(5, pickaxe);
        assertTrue(process.onTick(false, true).goal.isInGoal(5, 64, 5));
        assertEquals(0, said("No usable tool"));
    }

    /**
     * Only so many of the nearest are known, and all of these can be some that it has no tool for
     */
    @Test
    public void looksOnceMoreForTheOthers() {
        set(settings.exploreForBlocks, false);
        MineProcess process = withAnOre(Blocks.DIAMOND_ORE);
        set(settings.mineGoalUpdateInterval, 5);
        TestBaritone.set(MineProcess.class, process, "rescanning", true); // it's at it
        TestBaritone.set(MineProcess.class, process, "filter", new BlockOptionalMetaLookup(Blocks.DIAMOND_ORE, Blocks.COAL_ORE));
        player.getInventory().setItem(0, TestBaritone.toolFor(Items.STONE_PICKAXE, Blocks.COAL_ORE));
        assertNotNull("ends without having looked", process.onTick(false, true));
        TestBaritone.set(MineProcess.class, process, "knownOreLocations", new ArrayList<BlockPos>());
        assertNotNull("nor when it knows of none any more", process.onTick(false, true));
        settings.mineGoalUpdateInterval.value = 0; // nobody will
        assertNull(process.onTick(false, true));
    }

    /**
     * Of what it's after it has no tool for the one, and allowBreak leaves out the other
     */
    private void endsWithoutAnythingItMayMine(boolean explores) {
        set(settings.exploreForBlocks, explores);
        MineProcess process = withAnOre(Blocks.DIAMOND_ORE);
        TestBaritone.set(MineProcess.class, process, "filter", new BlockOptionalMetaLookup(Blocks.DIAMOND_ORE, Blocks.OAK_LOG));
        set(settings.mineGoalUpdateInterval, 5);
        TestBaritone.set(MineProcess.class, process, "rescanning", true); // it's at it
        player.getInventory().setItem(0, ItemStack.EMPTY);
        set(settings.allowBreakAnyway, Collections.singletonList(Blocks.DIAMOND_ORE));
        set(settings.allowBreak, false);
        for (int ticks = 0; process.isActive(); ticks++) {
            assertTrue("goes on for ever", ticks < 100);
            PathingCommand command = process.onTick(false, true);
            assertTrue("walks off to look for nothing", command == null || command.goal == null);
        }
        assertEquals(1, said("say mine again to go on"));
        assertEquals("the log isn't left alone for want of a tool", 0, said("leaving that alone"));
    }

    @Test
    public void endsWhenAllItMayMineNeedsATool() {
        endsWithoutAnythingItMayMine(false);
    }

    @Test
    public void doesNotExploreWhenAllItMayMineNeedsATool() {
        endsWithoutAnythingItMayMine(true);
    }

    /**
     * What the last pickaxe got out of the last ore is still taken along
     */
    @Test
    public void picksUpWhatFellBeforeItEnds() {
        MineProcess process = withAnOre(Blocks.DIAMOND_ORE);
        player.getInventory().setItem(0, ItemStack.EMPTY);
        set(settings.mineScanDroppedItems, true);
        // stands for the item. what's in one is only known with the mixins
        TestBaritone.set(MineProcess.class, process, "anticipatedDrops", new HashMap<>(Collections.singletonMap(new BlockPos(9, 64, 5), Long.MAX_VALUE)));
        for (int i = 0; i < 100; i++) {
            Goal goal = process.onTick(false, true).goal;
            assertTrue(goal.isInGoal(9, 64, 5));
            assertFalse("the ore it has no tool for", goal.isInGoal(5, 64, 5));
        }
        TestBaritone.set(MineProcess.class, process, "anticipatedDrops", new HashMap<>());
        assertNull(process.onTick(false, true));
        assertFalse(process.isActive());
    }

    @Test
    public void leavesOnlyThatAloneWhichItHasNoToolFor() {
        MineProcess process = withAnOre(Blocks.DIAMOND_ORE);
        TestBaritone.set(MineProcess.class, process, "filter", new BlockOptionalMetaLookup(Blocks.DIAMOND_ORE, Blocks.COAL_ORE));
        LevelChunk chunk = (LevelChunk) ((IPlayerContext) TestBaritone.get(BaritoneProcessHelper.class, process, "ctx")).world().getChunk(0, 0);
        chunk.getSections()[(64 + 64) >> 4].setBlockState(9, 64 & 15, 9, Blocks.COAL_ORE.defaultBlockState(), false);
        TestBaritone.set(MineProcess.class, process, "knownOreLocations", new ArrayList<>(List.of(new BlockPos(5, 64, 5), new BlockPos(9, 64, 9))));
        player.getInventory().setItem(0, TestBaritone.toolFor(Items.STONE_PICKAXE, Blocks.COAL_ORE));
        for (int i = 0; i < 100; i++) {
            Goal goal = process.onTick(false, true).goal;
            assertTrue(goal.isInGoal(9, 64, 9));
            assertFalse(goal.isInGoal(5, 64, 5));
        }
        assertEquals(1, said("No usable tool"));
        assertEquals(1, said("leaving that alone"));
    }

    // knows of a diamond ore, which it has no tool for, and is after something else as well
    private MineProcess legitWithoutATool() {
        MineProcess process = withAnOre(Blocks.DIAMOND_ORE);
        settings.legitMine.value = true;
        TestBaritone.set(MineProcess.class, process, "wasLegit", true);
        TestBaritone.set(MineProcess.class, process, "filter", new BlockOptionalMetaLookup(Blocks.DIAMOND_ORE, Blocks.COAL_ORE));
        player.getInventory().setItem(0, TestBaritone.toolFor(Items.STONE_PICKAXE, Blocks.COAL_ORE));
        return process;
    }

    @Test
    public void legitMineGivesUpWhenOnlyWhatItHasNoToolForIsThere() {
        MineProcess process = legitWithoutATool();
        assertNotNull(process.onTick(false, true));
        int failed = 0;
        while (process.onTick(true, true) != null) {
            assertTrue("fails forever", ++failed < 10);
            assertNotNull(process.onTick(false, true)); // while it looks once more
        }
        assertEquals("once more at any cost, and once more off its level", 2, failed);
        assertFalse(process.isActive());
    }

    @Test
    public void whatItHasNoToolForDoesNotHideTheRest() {
        MineProcess process = legitWithoutATool();
        set(settings.mineMaxOreLocationsCount, 1); // the nearest
        LevelChunk chunk = (LevelChunk) ((IPlayerContext) TestBaritone.get(BaritoneProcessHelper.class, process, "ctx")).world().getChunk(0, 0);
        chunk.getSections()[(64 + 64) >> 4].setBlockState(9, 64 & 15, 9, Blocks.COAL_ORE.defaultBlockState(), false);
        TestBaritone.set(MineProcess.class, process, "knownOreLocations", new ArrayList<>(List.of(new BlockPos(5, 64, 5), new BlockPos(9, 64, 9))));
        Goal goal = process.onTick(false, true).goal;
        assertTrue(goal.isInGoal(9, 64, 9));
        assertFalse(goal.isInGoal(5, 64, 5));
        player.getInventory().setItem(1, TestBaritone.toolFor(Items.IRON_PICKAXE, Blocks.DIAMOND_ORE));
        assertTrue("still knows of it", process.onTick(false, true).goal.isInGoal(5, 64, 5));
    }

    @Test
    public void needsNoToolInCreative() {
        mode = GameType.CREATIVE;
        MineProcess process = withAnOre(Blocks.DIAMOND_ORE);
        player.getInventory().setItem(0, ItemStack.EMPTY);
        for (int i = 0; i < 100; i++) {
            assertTrue(process.onTick(false, true).goal.isInGoal(5, 64, 5));
        }
    }

    // the slots that something was taken from
    private List<Integer> movesItems() {
        InventoryMenu menu = TestBaritone.allocate(InventoryMenu.class);
        TestBaritone.set(Player.class, player, "inventoryMenu", menu);
        TestBaritone.set(Player.class, player, "containerMenu", menu);
        List<Integer> clicks = new ArrayList<>();
        IPlayerController controller = (IPlayerController) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IPlayerController.class}, (proxy, method, args) -> {
            clicks.add((Integer) args[1]);
            assertNotEquals("the slot that the one that's fastest on stone goes back to", 0, args[2]);
            ItemStack before = player.getInventory().removeItemNoUpdate((Integer) args[2]);
            player.getInventory().setItem((Integer) args[2], player.getInventory().removeItemNoUpdate((Integer) args[1]));
            player.getInventory().setItem((Integer) args[1], before);
            return null;
        });
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.context((proxy, method, args) -> method.getName().equals("player") ? player : controller));
        return clicks;
    }

    /**
     * It only gets there by itself while there is a way to walk, and there is none any more
     */
    @Test
    public void takesThePickaxeOutOfTheBag() {
        set(settings.allowInventory, true);
        set(settings.ticksBetweenInventoryMoves, 0);
        MineProcess process = withAnOre(Blocks.DIAMOND_ORE);
        List<Integer> clicks = movesItems();
        player.getInventory().setItem(20, player.getInventory().removeItemNoUpdate(0));
        assertNotNull(process.onTick(false, true));
        assertEquals(List.of(20), clicks);
        assertTrue(process.onTick(false, true).goal.isInGoal(5, 64, 5));
        assertEquals(0, said("No usable tool"));
    }

    /**
     * Two kinds, and the tool for the second one is in the bag. All slots are full, and what it needs for the first one stays
     */
    @Test
    public void takesTheToolForTheOtherKindOutOfTheBagToo() {
        set(settings.allowInventory, true);
        set(settings.ticksBetweenInventoryMoves, 0);
        for (int slot = 1; slot < 8; slot++) {
            MineProcess process = withAnOre(Blocks.DIAMOND_ORE);
            List<Integer> clicks = movesItems();
            TestBaritone.set(MineProcess.class, process, "filter", new BlockOptionalMetaLookup(Blocks.DIAMOND_ORE, Blocks.SNOW_BLOCK));
            LevelChunk chunk = (LevelChunk) ((IPlayerContext) TestBaritone.get(BaritoneProcessHelper.class, process, "ctx")).world().getChunk(0, 0);
            chunk.getSections()[(64 + 64) >> 4].setBlockState(9, 64 & 15, 9, Blocks.SNOW_BLOCK.defaultBlockState(), false);
            TestBaritone.set(MineProcess.class, process, "knownOreLocations", new ArrayList<>(List.of(new BlockPos(5, 64, 5), new BlockPos(9, 64, 9))));
            for (int i = 0; i < 9; i++) {
                player.getInventory().setItem(i, new ItemStack(Items.BREAD));
            }
            player.getInventory().setItem(slot, TestBaritone.toolFor(Items.IRON_PICKAXE, Blocks.DIAMOND_ORE));
            player.getInventory().setItem(20, TestBaritone.toolFor(Items.IRON_SHOVEL, Blocks.SNOW_BLOCK));
            for (int i = 0; i < 100; i++) {
                assertNotNull(process.onTick(false, true));
            }
            assertEquals(List.of(20), clicks);
            Goal goal = process.onTick(false, true).goal;
            assertTrue(goal.isInGoal(5, 64, 5));
            assertTrue(goal.isInGoal(9, 64, 9));
        }
        assertEquals(0, said("No usable tool"));
    }

    /**
     * There's one kind that it can go on with
     */
    @Test
    public void doesNotWaitForTheOtherToolWhileAChestIsOpen() {
        set(settings.allowInventory, true);
        MineProcess process = withAnOre(Blocks.DIAMOND_ORE);
        TestBaritone.set(MineProcess.class, process, "filter", new BlockOptionalMetaLookup(Blocks.DIAMOND_ORE, Blocks.SNOW_BLOCK));
        TestBaritone.set(Player.class, player, "inventoryMenu", TestBaritone.allocate(InventoryMenu.class));
        TestBaritone.set(Player.class, player, "containerMenu", TestBaritone.allocate(InventoryMenu.class));
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.context((proxy, method, args) -> player));
        player.getInventory().setItem(20, TestBaritone.toolFor(Items.IRON_SHOVEL, Blocks.SNOW_BLOCK));
        for (int i = 0; i < 200; i++) {
            assertTrue(process.onTick(false, true).goal.isInGoal(5, 64, 5));
        }
        assertEquals(1, said("No usable tool"));
    }

    /**
     * With a chest open the game wouldn't take it out of there
     */
    @Test
    public void waitsForThePickaxeWhileAChestIsOpen() {
        set(settings.allowInventory, true);
        MineProcess process = withAnOre(Blocks.DIAMOND_ORE);
        TestBaritone.set(Player.class, player, "inventoryMenu", TestBaritone.allocate(InventoryMenu.class));
        TestBaritone.set(Player.class, player, "containerMenu", TestBaritone.allocate(InventoryMenu.class));
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.context((proxy, method, args) -> player));
        player.getInventory().setItem(20, player.getInventory().removeItemNoUpdate(0));
        for (int i = 0; i < 200; i++) {
            assertNotNull(process.onTick(false, true));
        }
        assertTrue(process.isActive());
        assertEquals(0, said("No usable tool"));
    }

    /**
     * There is a block in the hand after a bridge, and with autoTool off nobody but the player takes the pickaxe again
     */
    @Test
    public void withAutoToolOffAPickaxeOnTheHotbarWillDo() {
        set(settings.autoTool, false);
        MineProcess process = withAnOre(Blocks.DIAMOND_ORE);
        player.getInventory().setItem(4, new ItemStack(Items.COBBLESTONE));
        player.getInventory().setSelectedSlot(4);
        for (int i = 0; i < 100; i++) {
            assertTrue(process.onTick(false, true).goal.isInGoal(5, 64, 5));
        }
    }

    /**
     * What it has no tool for stays on the list, but there's nothing to go to on it
     */
    @Test
    public void looksForTheOtherKindWhenOnlyWhatItHasNoToolForIsThere() {
        set(settings.exploreForBlocks, true);
        MineProcess process = withAnOre(Blocks.DIAMOND_ORE);
        TestBaritone.set(MineProcess.class, process, "filter", new BlockOptionalMetaLookup(Blocks.DIAMOND_ORE, Blocks.COAL_ORE));
        player.getInventory().setItem(0, TestBaritone.toolFor(Items.STONE_PICKAXE, Blocks.COAL_ORE));
        assertTrue(process.onTick(false, true).goal instanceof GoalRunAway);
        assertTrue(process.onTick(true, true).goal instanceof GoalRunAway);
        process.onTick(false, true);
        assertNull("searches the same for ever", process.onTick(true, true));
        assertFalse(process.isActive());
        assertEquals(0, said("blacklisting"));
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
     * Over the bottom of the nether lie open caves, and walking there costs next to nothing
     */
    @Test
    public void staysOnItsLevelWithLegitMine() {
        set(settings.exploreForBlocks, true);
        settings.legitMineYLevel.value = 60;
        MineProcess process = afterTheLastOre();
        Goal goal = process.onTick(false, true).goal; // at y 64
        assertTrue("a cave far away finds as much for who sees through walls", goal.heuristic(300, 95, 5) < goal.heuristic(5, 64, 5));

        settings.legitMine.value = true;
        goal = process.onTick(false, true).goal;
        assertTrue("goes up into the caves", goal.heuristic(300, 95, 5) > goal.heuristic(5, 64, 5));
        assertTrue("can't get around lava", goal.heuristic(50, 68, 5) < goal.heuristic(5, 64, 5));

        settings.legitMineYLevel.value = -50; // the way down is long, and there may be a hill on it
        process.mine(0, new BlockOptionalMetaLookup(Blocks.DIAMOND_ORE));
        goal = process.onTick(false, true).goal;
        assertTrue(goal.heuristic(50, 68, 5) - goal.heuristic(50, 64, 5) < 40);
        assertTrue(goal.heuristic(5, 0, 5) < goal.heuristic(5, 64, 5));
    }

    /**
     * In a hole between bedrock and lava the only way on is up
     */
    @Test
    public void leavesItsLevelWhenThereIsNoOtherWay() {
        set(settings.exploreForBlocks, true);
        settings.legitMine.value = true;
        settings.legitMineYLevel.value = 64;
        MineProcess process = afterTheLastOre();
        process.onTick(false, true);
        Goal goal = process.onTick(true, true).goal; // at any cost
        assertTrue(goal.heuristic(50, 80, 5) > goal.heuristic(5, 64, 5));
        process.onTick(false, true);
        goal = process.onTick(true, true).goal;
        assertTrue("stays in the hole", goal.heuristic(50, 80, 5) < goal.heuristic(5, 64, 5));
        process.onTick(false, true);
        assertNull("for ever", process.onTick(true, true));
        process.mine(0, new BlockOptionalMetaLookup(Blocks.DIAMOND_ORE));
        goal = process.onTick(false, true).goal;
        assertTrue("a new one starts on its level", goal.heuristic(50, 80, 5) > goal.heuristic(5, 64, 5));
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

    /**
     * A scan that finds nothing ends it from another thread, and can do so while this one works out where to go
     */
    @Test
    public void aScanCanEndItAtAnyTime() throws Exception {
        set(settings.exploreForBlocks, false);
        MineProcess process = withAnOre(Blocks.DIAMOND_ORE);
        LevelChunk chunk = (LevelChunk) ((IPlayerContext) TestBaritone.get(BaritoneProcessHelper.class, process, "ctx")).world().getChunk(0, 0);
        chunk.getSections()[(64 + 64) >> 4].setBlockState(5, 65 & 15, 5, Blocks.STONE.defaultBlockState(), false);
        Thread scan = new Thread(process::cancel);
        meanwhile = () -> {
            meanwhile = () -> {};
            scan.start();
            try {
                scan.join(200);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        };
        Method updateGoal = MineProcess.class.getDeclaredMethod("updateGoal");
        updateGoal.setAccessible(true);
        updateGoal.invoke(process);
        scan.join();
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

    /**
     * Logs come off by hand too, but whoever has an axe wants it to be used
     */
    @Test
    public void theAxeStaysWhenTheShovelComes() {
        set(settings.allowInventory, true);
        set(settings.ticksBetweenInventoryMoves, 0);
        for (int round = 0; round < 70; round++) { // it picks a slot at random
            MineProcess process = withAnOre(Blocks.OAK_LOG);
            movesItems();
            TestBaritone.set(MineProcess.class, process, "filter", new BlockOptionalMetaLookup(Blocks.OAK_LOG, Blocks.SNOW_BLOCK));
            for (int i = 0; i < 9; i++) {
                player.getInventory().setItem(i, new ItemStack(Items.BREAD));
            }
            ItemStack axe = TestBaritone.toolFor(Items.IRON_AXE, Blocks.OAK_LOG);
            player.getInventory().setItem(1 + round % 7, axe);
            player.getInventory().setItem(20, TestBaritone.toolFor(Items.IRON_SHOVEL, Blocks.SNOW_BLOCK));
            for (int i = 0; i < 100; i++) {
                assertNotNull(process.onTick(false, true));
            }
            assertNotSame(axe, player.getInventory().getItem(20));
        }
    }
}
