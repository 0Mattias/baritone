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
import baritone.TestWorld;
import java.util.HashSet;
import baritone.behavior.LookBehavior;
import baritone.api.Settings;
import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.movement.ActionCosts;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.schematic.CompositeSchematic;
import baritone.api.schematic.FillSchematic;
import baritone.api.schematic.ISchematic;
import baritone.api.schematic.ReplaceSchematic;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.BlockOptionalMeta;
import baritone.api.utils.BlockOptionalMetaLookup;
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.IPlayerController;
import baritone.api.utils.Rotation;
import baritone.api.utils.input.Input;
import baritone.behavior.Behavior;
import baritone.behavior.PathingBehavior;
import baritone.pathing.movement.CalculationContext;
import baritone.pathing.movement.MovementHelper;
import baritone.pathing.path.PathExecutor;
import baritone.pathing.movement.movements.MovementDescend;
import baritone.process.swarm.SwarmBox;
import baritone.utils.pathing.MutableMoveResult;
import baritone.utils.PathingCommandContext;
import baritone.utils.accessor.IChunkArray;
import baritone.utils.accessor.IClientChunkProvider;
import baritone.utils.BlockStateInterface;
import baritone.utils.accessor.ILoadedChunks;
import baritone.utils.pathing.BetterWorldBorder;
import baritone.utils.schematic.StaticSchematic;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CarvedPumpkinBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.FurnaceBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.NoteBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.Strategy;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.entity.TransientEntitySectionManager;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Whole ticks of a build that was started the way a command starts it: what the bot has with it, where it goes to place
 * it, what it clicks on when it stands right next to it, and what the search for a path is told may be broken.
 */
public class BuilderTickTest {

    // stone from 0, 64, 0 up
    private static final int SIZE = 8;

    /**
     * Never made with this constructor
     */
    private static final class TestPlayer extends LocalPlayer {

        private boolean inTheAir;
        private boolean sneaks;
        private boolean falls;

        private TestPlayer() {
            super(null, null, null, null, null, net.minecraft.world.entity.player.Input.EMPTY, false, null);
        }

        @Override
        public ItemStack getItemBySlot(EquipmentSlot slot) {
            return ItemStack.EMPTY;
        }

        @Override
        public boolean onGround() {
            return !inTheAir && !falls;
        }

        @Override
        public boolean isCrouching() {
            return sneaks;
        }

        @Override
        public boolean isShiftKeyDown() {
            return false;
        }

        @Override
        public boolean onClimbable() {
            return false;
        }

        @Override
        public boolean isSuppressingSlidingDownLadder() {
            return sneaks;
        }

        @Override
        public boolean isFallFlying() {
            return false;
        }

        @Override
        public boolean isSpectator() {
            return false;
        }

        @Override
        public boolean isSwimming() {
            return false;
        }
    }

    /**
     * Never made with this constructor. One chunk is loaded
     */
    private static final class TestChunks extends ClientChunkCache implements IClientChunkProvider {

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

        @Override
        public ILoadedChunks createThreadSafeCopy() {
            return (x, z) -> getChunk(x, z, ChunkStatus.FULL, false);
        }

        @Override
        public IChunkArray extractReferenceArray() {
            throw new UnsupportedOperationException();
        }
    }

    /**
     * Never made with this constructor
     */
    private static final class TestLevel extends ClientLevel {

        private AABB body; // of the bot, where a test has it stand in the way of a block. nobody else is in there

        private TestLevel() {
            super(null, null, null, null, 0, 0, null, false, 0, 0);
        }

        @Override
        public boolean isUnobstructed(Entity except, VoxelShape shape) {
            return except != null || body == null || shape.isEmpty() || !shape.bounds().intersects(body);
        }

        @Override
        public List<AbstractClientPlayer> players() {
            List<AbstractClientPlayer> players = super.players();
            return players == null ? Collections.emptyList() : players;
        }
    }

    /**
     * Never made with this constructor
     */
    private static final class Drop extends ItemEntity {

        private ItemStack stack;

        private Drop() {
            super(null, null);
        }

        @Override
        public ItemStack getItem() {
            return stack;
        }
    }

    private final List<Runnable> restore = new ArrayList<>();
    private final List<Entity> drops = new ArrayList<>();
    private final List<String> chat = new ArrayList<>();
    private Settings settings;
    private LevelChunk chunk;
    private TestLevel world;
    private TestPlayer player;
    private TestPlayer friend; // who isn't us, in the tests that have one
    private BetterBlockPos feet;
    private BlockPos lookingAt;
    private double reach = 4.5;
    private GameType gameType = GameType.SURVIVAL;
    private Baritone baritone;
    private BuilderProcess builder;

    private <T> void set(Settings.Setting<T> setting, T value) {
        T before = setting.value;
        restore.add(() -> setting.value = before);
        setting.value = value;
    }

    @Before
    public void setUp() {
        settings = TestSettings.get();
        // what these are about isn't there: food, effects, other programs
        set(settings.allowPlace, false);
        set(settings.allowWaterBucketFall, false);
        set(settings.allowSprint, false);
        set(settings.considerPotionEffects, false);
        set(settings.autoTool, false);
        set(settings.distanceTrim, false);
        set(settings.notificationOnBuildFinished, false);
        set(settings.logger, message -> chat.add(message.getString()));
        // chat goes through Minecraft.execute, which does it right away on the thread of the game
        Minecraft mc = Minecraft.getInstance();
        TestBaritone.set(Minecraft.class, mc, "gameThread", Thread.currentThread());
        restore.add(() -> TestBaritone.set(Minecraft.class, mc, "gameThread", null));
        // how far a rotation is off goes by how the mouse is set
        OptionInstance<?> sensitivity = TestBaritone.allocate(OptionInstance.class);
        TestBaritone.set(OptionInstance.class, sensitivity, "value", 0.5);
        Options options = TestBaritone.allocate(Options.class);
        TestBaritone.set(Options.class, options, "sensitivity", sensitivity);
        Object optionsBefore = TestBaritone.get(Minecraft.class, mc, "options");
        TestBaritone.set(Minecraft.class, mc, "options", options);
        restore.add(() -> TestBaritone.set(Minecraft.class, mc, "options", optionsBefore));

        LevelChunkSection[] sections = new LevelChunkSection[24];
        for (int i = 0; i < sections.length; i++) {
            sections[i] = new LevelChunkSection(new PalettedContainer<>(Blocks.AIR.defaultBlockState(), Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY)), null);
        }
        world = TestBaritone.allocate(TestLevel.class);
        chunk = TestBaritone.allocate(LevelChunk.class);
        TestBaritone.set(ChunkAccess.class, chunk, "sections", sections);
        TestBaritone.set(ChunkAccess.class, chunk, "chunkPos", new ChunkPos(0, 0));
        TestBaritone.set(ChunkAccess.class, chunk, "levelHeightAccessor", LevelHeightAccessor.create(-64, 384));
        TestBaritone.set(LevelChunk.class, chunk, "level", world);
        TestChunks chunks = TestBaritone.allocate(TestChunks.class);
        chunks.chunk = chunk;
        TestBaritone.set(ClientLevel.class, world, "chunkSource", chunks);
        TestBaritone.set(ClientLevel.class, world, "worldBorder", new WorldBorder());
        TestBaritone.set(ClientLevel.class, world, "entityStorage", new TransientEntitySectionManager<>(Entity.class, null));
        TestBaritone.set(ClientLevel.class, world, "dragonParts", new ArrayList<>());
        TestBaritone.set(Level.class, world, "dimensionTypeRegistration", VanillaRegistries.createLookup().lookupOrThrow(Registries.DIMENSION_TYPE).getOrThrow(BuiltinDimensionTypes.OVERWORLD));
        player = TestBaritone.allocate(TestPlayer.class);
        TestBaritone.giveInventory(player);
        TestBaritone.set(Entity.class, player, "level", world);
        TestBaritone.set(Entity.class, player, "eyeHeight", 1.62F);
        standAt(15, 64, 15); // too far away to reach any of it
        IPlayerController controller = (IPlayerController) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IPlayerController.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "getGameType":
                    return gameType;
                case "getBlockReachDistance":
                    return reach;
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });

        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                put(x, 63, z, Blocks.STONE);
            }
        }
        for (int x = 0; x < SIZE; x++) {
            for (int y = 64; y < 64 + SIZE; y++) {
                for (int z = 0; z < SIZE; z++) {
                    put(x, y, z, Blocks.STONE);
                }
            }
        }
        IPlayerContext ctx = TestBaritone.context((proxy, method, args) -> {
            switch (method.getName()) {
                case "minecraft":
                    return mc;
                case "player":
                    return player;
                case "playerController":
                    return controller;
                case "world":
                    return world;
                case "worldData": // there is no cache
                    return null;
                case "playerFeet":
                    return feet;
                case "playerRotations":
                    return new Rotation(0, 0);
                case "playerHead":
                    return player.position().add(0, 1.62, 0);
                case "isLookingAt":
                    return args[0].equals(lookingAt);
                case "entitiesStream":
                    return Stream.concat(friend == null ? Stream.of(player) : Stream.of(player, friend), drops.stream());
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        baritone = TestBaritone.with(ctx);
        TestBaritone.set(Behavior.class, baritone.getPathingBehavior(), "ctx", ctx);
        TestBaritone.set(Behavior.class, baritone.getLookBehavior(), "ctx", ctx);
        TestBaritone.set(baritone.getLookBehavior().getAimProcessor().getClass().getSuperclass(), baritone.getLookBehavior().getAimProcessor(), "ctx", ctx);
        builder = new BuilderProcess(baritone);
        TestWorld.joinGame(player); // what can be reached is asked of the one in the game
        restore.add(TestWorld::leaveGame);
    }

    @After
    public void restore() {
        Collections.reverse(restore); // a test can change what setUp has changed
        restore.forEach(Runnable::run);
    }

    private void put(int x, int y, int z, Block block) {
        chunk.getSections()[(y + 64) >> 4].setBlockState(x, y & 15, z, block.defaultBlockState(), false);
    }

    private void put(int x, int y, int z, BlockState state) {
        chunk.getSections()[(y + 64) >> 4].setBlockState(x, y & 15, z, state, false);
    }

    private void standAt(int x, int y, int z) {
        feet = new BetterBlockPos(x, y, z);
        TestBaritone.set(Entity.class, player, "position", new Vec3(x + 0.5, y, z + 0.5));
        TestBaritone.set(Entity.class, player, "bb", new AABB(x + 0.2, y, z + 0.2, x + 0.8, y + 1.8, z + 0.8));
        TestBaritone.set(Entity.class, player, "blockPosition", feet);
        player.xo = x + 0.5;
        player.yo = y;
        player.zo = z + 0.5;
    }

    private PathingCommand start() {
        builder.build("cube", new FillSchematic(SIZE, SIZE, SIZE, Blocks.STONE.defaultBlockState()), new Vec3i(0, 64, 0));
        return builder.onTick(false, true);
    }

    private boolean clicks() {
        return baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_LEFT);
    }

    private void assertSays(String start) {
        assertTrue("says " + chat, chat.stream().anyMatch(line -> line.contains(start)));
    }

    // what it has with it

    private void fillsAHole() {
        put(0, 65, 1, Blocks.AIR);
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        PathingCommand command = start();
        assertNotNull(command.goal);
        assertFalse(builder.isPaused());
        assertTrue("goes to " + command.goal, command.goal.isInGoal(0, 66, 1) || command.goal.isInGoal(-1, 64, 1));
        assertFalse("goes to " + command.goal, command.goal.isInGoal(12, 64, 12));
        assertFalse(clicks());
    }

    @Test
    public void fillsAHoleWithWhatItHas() {
        fillsAHole();
    }

    @Test
    public void fillsAHoleWithWhatItHas_inLayers() {
        set(settings.buildInLayers, true);
        fillsAHole();
    }

    @Test
    public void whatIsNotOnTheHotbarCounts() {
        set(settings.allowInventory, true);
        put(0, 65, 1, Blocks.AIR);
        player.getInventory().setItem(20, new ItemStack(Items.STONE, 64));
        assertNotNull(start().goal);
        assertFalse(builder.isPaused());
    }

    /**
     * Or it would go there and wait for a stack that nobody moves
     */
    @Test
    public void whatIsNotOnTheHotbarDoesNotCountWithoutAllowInventory() {
        put(0, 65, 1, Blocks.AIR);
        player.getInventory().setItem(20, new ItemStack(Items.STONE, 64));
        start();
        assertSays("1x " + Blocks.STONE.defaultBlockState());
        assertSays("in your inventory");
        int said = chat.size();
        player.getInventory().setItem(3, new ItemStack(Items.STICK));
        for (int i = 0; i < 100; i++) {
            assertEquals(null, builder.onTick(false, true).goal);
        }
        assertEquals("says it once, not " + chat, said, chat.size());
        // put on the hotbar, it goes on by itself. mostly another mod does that as soon as a stack is used up
        assertFalse(builder.isPaused());
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        assertNotNull(builder.onTick(false, true).goal);
    }

    @Test
    public void pausesAndSaysWhatIsMissing() {
        put(0, 65, 1, Blocks.AIR);
        player.getInventory().setItem(0, new ItemStack(Items.WHEAT_SEEDS, 64));
        start();
        assertTrue(builder.isPaused());
        assertSays("Missing materials");
        assertSays("1x " + Blocks.STONE.defaultBlockState());
    }

    @Test
    public void startsOverWithTheNextBuild() {
        pausesAndSaysWhatIsMissing();
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        assertNotNull(start().goal);
        assertFalse(builder.isPaused());
    }

    /**
     * Something else can have the first tick, and a path that is still being followed asks where the build wants a block
     */
    @Test
    public void canBeAskedBeforeItsFirstTick() {
        assertEquals(Collections.emptyList(), builder.getApproxPlaceable());
        builder.build("cube", new FillSchematic(SIZE, SIZE, SIZE, Blocks.STONE.defaultBlockState()), new Vec3i(0, 64, 0));
        assertEquals(Blocks.STONE.defaultBlockState(), builder.placeAt(0, 65, 1, Blocks.AIR.defaultBlockState()));
    }

    // what has to be placed from the right side

    // right next to the cube, east of it. we've got what it takes and are far away
    private PathingCommand want(BlockState state, Item item) {
        player.getInventory().setItem(0, new ItemStack(item, 64));
        builder.build("beam", new StaticSchematic(new BlockState[][][]{{{state}}}), new Vec3i(SIZE, 64, 1));
        return builder.onTick(false, true);
    }

    /**
     * With something above it already, it's placed from one further down. Where that is deep water we'd only go up and
     * down in it, and never have our feet on the ground
     */
    @Test
    public void doesNotPlaceItWhileSwimmingBesideIt() {
        put(10, 65, 10, Blocks.DIRT);
        put(10, 67, 10, Blocks.STONE);
        put(9, 65, 10, Blocks.WATER);
        put(9, 64, 10, Blocks.WATER);
        put(11, 65, 10, Blocks.WATER);
        put(11, 64, 10, Blocks.STONE);
        standAt(8, 64, 14);
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        builder.build("stone", new StaticSchematic(new BlockState[][][]{{{Blocks.STONE.defaultBlockState()}}}), new Vec3i(10, 66, 10));
        PathingCommand command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, command.goal.toString().contains("GoalAdjacent"));
        assertFalse("swims there " + command.goal, goesInto(command, 9, 65, 10));
        assertTrue("could stand there " + command.goal, goesInto(command, 11, 65, 10));
    }

    /**
     * On the edge of the block below it we're in the way ourselves, and on a ladder there's no middle to walk to
     */
    @Test
    public void doesNotStandForEverBesideWhatItCanNotPlaceFromThere() {
        Goal goal = want(Blocks.STONE.defaultBlockState(), Items.STONE).goal;
        BetterBlockPos spot = BlockPos.betweenClosedStream(5, 64, 0, 12, 65, 5).map(BetterBlockPos::new).filter(pos -> goal.isInGoal(pos.x, pos.y, pos.z)).findFirst().get();
        standAt(spot.x, spot.y, spot.z);
        reach = 0.1;
        Goal then = goal;
        for (int tick = 0; tick < 60; tick++) {
            then = builder.onTick(false, true).goal;
        }
        assertNotNull(then);
        assertFalse("still wants to stand at " + spot, then.isInGoal(spot.x, spot.y, spot.z));
    }

    /**
     * With our eyes in tall grass we can't click on anything but the grass, so it has to go first
     */
    @Test
    public void cutsItselfFreeOfTallGrass() {
        Goal goal = want(Blocks.STONE.defaultBlockState(), Items.STONE).goal;
        BetterBlockPos spot = BlockPos.betweenClosedStream(5, 64, 0, 12, 65, 5).map(BetterBlockPos::new).filter(pos -> goal.isInGoal(pos.x, pos.y, pos.z)).findFirst().get();
        standAt(spot.x, spot.y, spot.z);
        assertFalse("nothing in the way", clicksWithinASecond());
        put(spot.x, spot.y, spot.z, Blocks.TALL_GRASS.defaultBlockState());
        put(spot.x, spot.y + 1, spot.z, Blocks.TALL_GRASS.defaultBlockState().setValue(DoublePlantBlock.HALF, DoubleBlockHalf.UPPER));
        assertTrue("cuts the grass at " + spot, clicksWithinASecond());
    }

    private boolean clicksWithinASecond() {
        for (int tick = 0; tick < 20; tick++) {
            builder.onTick(false, true);
            if (clicks()) {
                return true;
            }
        }
        return false;
    }

    /**
     * With all the others in place there's nothing left to stand on right around it, but the bank is near enough
     */
    @Test
    public void theLastSlabInAPondIsPlacedFromTheBank() {
        BlockState slab = Blocks.OAK_SLAB.defaultBlockState();
        for (int x = 9; x < 16; x++) {
            for (int z = 9; z < 16; z++) {
                put(x, 62, z, Blocks.STONE);
                if (x > 9 && x < 13 && z > 9 && z < 13) {
                    put(x, 63, z, slab.setValue(SlabBlock.WATERLOGGED, true));
                }
            }
        }
        put(11, 63, 11, Blocks.WATER);
        player.getInventory().setItem(0, new ItemStack(Items.OAK_SLAB, 64));
        builder.build("slab", new StaticSchematic(new BlockState[][][]{{{slab}}}), new Vec3i(11, 63, 11));
        PathingCommand command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, command.goal.isInGoal(13, 64, 11));
        assertFalse("goes to " + command.goal, command.goal.isInGoal(15, 64, 11));
    }

    /**
     * On its way out through the last gap in a wall, or up through a hole in a roof, it's in there for a moment. If that made
     * the place next to it no good, it would turn around in there, for ever
     */
    @Test
    public void goesOnThroughTheGapThatItFillsAfterwards() {
        PathingCommand command = want(Blocks.STONE.defaultBlockState(), Items.STONE);
        assertTrue("goes to " + command.goal, goesInto(command, SIZE + 1, 64, 1));
        standAt(SIZE, 64, 1);
        world.body = new AABB(SIZE + 0.2, 64, 1.2, SIZE + 0.8, 65.8, 1.8);
        command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, goesInto(command, SIZE + 1, 64, 1));
        assertFalse("goes to " + command.goal, goesInto(command, SIZE, 64, 1));
    }

    /**
     * A path ends anywhere in its last block. At the edge of that it was in the way of the one beside it, and stood there
     * for ever: it is where it wants to be, only the block doesn't go in
     */
    @Test
    public void goesToTheMiddleWhereItIsInTheWayAtTheEdge() {
        want(Blocks.STONE.defaultBlockState(), Items.STONE);
        standAt(SIZE + 1, 64, 1);
        TestBaritone.set(Entity.class, player, "position", new Vec3(SIZE + 1.1, 64, 1.5));
        world.body = new AABB(SIZE + 0.8, 64, 1.2, SIZE + 1.4, 65.8, 1.8);
        for (int i = 0; i < 4; i++) {
            assertFalse(baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_RIGHT));
            builder.onTick(false, true);
        }
        assertTrue("walks", baritone.getInputOverrideHandler().isInputForcedDown(Input.MOVE_FORWARD));
        TestBaritone.set(Entity.class, player, "position", new Vec3(SIZE + 1.4, 64, 1.5));
        world.body = null;
        baritone.getInputOverrideHandler().clearAllKeys();
        builder.onTick(false, true);
        assertFalse("still walks", baritone.getInputOverrideHandler().isInputForcedDown(Input.MOVE_FORWARD));
    }

    /**
     * He leaned out over a hole from the stairs behind it, and was where he wanted to be with that. So he went on to the
     * middle of it, fell in, climbed out over the same stairs, and so on for ever
     */
    @Test
    public void goesBackOntoTheBlockWhenItOnlyHangsOverTheEdge() {
        set(settings.allowPlace, true);
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        put(SIZE, 64, 1, Blocks.STONE);
        put(SIZE + 1, 64, 1, Blocks.AIR);
        put(SIZE + 1, 64, 2, Blocks.STONE);
        world.body = new AABB(SIZE + 0.2, 65, 1.2, SIZE + 0.8, 66.8, 1.8); // so that nothing can be placed
        standAt(SIZE + 1, 65, 1);
        TestBaritone.set(Entity.class, player, "position", new Vec3(SIZE + 1.5, 65, 1.9));
        TestBaritone.set(Entity.class, player, "bb", new AABB(SIZE + 1.2, 65, 1.6, SIZE + 1.8, 66.8, 2.2));
        player.zo = 1.9;
        builder.build("one", new FillSchematic(1, 1, 1, Blocks.STONE.defaultBlockState()), new Vec3i(SIZE, 65, 1));
        PathingCommand command = null;
        for (int i = 0; i < 4; i++) {
            command = builder.onTick(false, true);
        }
        assertTrue("goes to " + command.goal, command.goal.isInGoal(SIZE + 1, 65, 1));
        assertTrue("walks", baritone.getInputOverrideHandler().isInputForcedDown(Input.MOVE_FORWARD));
        Rotation look = (Rotation) TestBaritone.get(TestBaritone.get(LookBehavior.class, baritone.getLookBehavior(), "target").getClass(), TestBaritone.get(LookBehavior.class, baritone.getLookBehavior(), "target"), "rotation");
        assertEquals("to the south", 0, Rotation.normalizeYaw(look.getYaw()), 1);
    }

    /**
     * What it had climbed on was gone, and nothing lay there. The game went down with that
     */
    @Test
    public void goesOnWhenWhatItClimbedOnIsGoneForGood() {
        BetterBlockPos step = climbsOnTheLastOne();
        PathingCommand command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, goesInto(command, 10, 64, 7));
        put(step.x, step.y, step.z, Blocks.AIR);
        builder.forgetLostFooting();
        for (int i = 0; i < 200 && !builder.isPaused(); i++) {
            builder.onTick(false, true);
        }
        assertTrue("says " + chat, builder.isPaused() && chat.toString().contains("Missing materials"));
    }

    /**
     * Four stairs hung in the air. While it jumped it was in the middle of one of them, which then couldn't be placed from
     * anywhere. So it put a block down to climb on, took it away again, and so on for ever
     */
    @Test
    public void knowsWhereToClimbWhileItJumps() {
        set(settings.allowPlace, true);
        set(settings.allowBreak, true);
        player.getInventory().setItem(0, new ItemStack(Items.OAK_STAIRS, 64));
        player.getInventory().setItem(1, new ItemStack(Items.COBBLESTONE, 64));
        BlockState air = Blocks.AIR.defaultBlockState();
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            BlockState stairs = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, facing).setValue(StairBlock.HALF, Half.TOP);
            Set<String> goals = new HashSet<>();
            for (double[] at : new double[][]{{10.5, 64, 11.5}, {10.5, 64.7, 11.5}, {10.5, 65.2, 11.2}, {10.2, 64.7, 11.2}}) {
                put(10, 63, 11, Blocks.COBBLESTONE);
                standAt(10, 64, 11);
                world.body = new AABB(at[0] - 0.3, at[1], at[2] - 0.3, at[0] + 0.3, at[1] + 1.8, at[2] + 0.3);
                builder.build("hangs", new StaticSchematic(new BlockState[][][]{{{stairs, stairs}, {air, air}}, {{air, air}, {stairs, stairs}}}), new Vec3i(9, 64, 10));
                ticks(3, i -> { });
                goals.add(String.valueOf(builder.onTick(false, true).goal));
            }
            assertEquals(facing + " " + goals, 1, goals.size());
        }
    }

    @Test
    public void doesNotStandWithItsHeadWhereABlockGoes() {
        Goal goal = new BuilderProcess.GoalAdjacent(new BlockPos(0, 64, 0), new BlockPos(1, 64, 0), true);
        assertFalse("right below it", goal.isInGoal(0, 63, 0));
        for (int[] pos : new int[][]{{0, 63, 1}, {0, 64, 1}, {-1, 63, 0}, {-1, 64, 0}, {0, 65, 0}}) {
            assertTrue("at " + Arrays.toString(pos), goal.isInGoal(pos[0], pos[1], pos[2]));
        }
    }

    private static BlockState log(Direction.Axis axis) {
        return Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, axis);
    }

    /**
     * On the ground where we are it would stand upright, but there it can be clicked on the side of the cube
     */
    @Test
    public void goesToWhereALogCanLieDown() {
        for (BlockState state : new BlockState[]{log(Direction.Axis.X), Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP)}) {
            PathingCommand command = want(state, state.getBlock().asItem());
            assertFalse("says " + chat, builder.isPaused());
            assertTrue("goes to " + command.goal, command.goal.isInGoal(SIZE + 1, 64, 1));
            assertTrue("goes to " + command.goal, command.goal.isInGoal(SIZE, 64, 2));
            assertFalse("not into the cube", command.goal.isInGoal(SIZE, 66, 1) || command.goal.isInGoal(12, 64, 12));
            assertFalse("nor on top, that takes one standing upright", command.goal.isInGoal(SIZE, 65, 1));
        }
    }

    @Test
    public void knowsWhenThereIsNothingToClickOn() {
        want(log(Direction.Axis.Z), Items.OAK_LOG); // that takes something north or south of it
        assertTrue(builder.isPaused());
        assertSays("found no way to place them");
        assertSays("1x " + log(Direction.Axis.Z));
        put(SIZE, 64, 2, Blocks.STONE);
        builder.resume();
        assertNotNull(builder.onTick(false, true).goal);
        assertFalse(builder.isPaused());
    }

    @Test
    public void givesUpWhereItCanNotGet() {
        want(log(Direction.Axis.X), Items.OAK_LOG);
        assertNotNull("may break more now", builder.onTick(true, true).goal);
        for (int i = 0; i < 5 && !builder.isPaused(); i++) { // there may be a way from further off
            builder.onTick(true, true);
        }
        assertTrue("instead of searching for ever", builder.isPaused());
        assertSays("found no way to place them");
        builder.resume();
        assertNotNull("tries again", builder.onTick(false, true).goal);
    }

    /**
     * Like the top of a hut that has to go, with nothing to climb on
     */
    @Test
    public void saysSoWhenThereIsNoWay() {
        put(0, 65, 1, Blocks.AIR);
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        start();
        int ticks = 0;
        while (!builder.isPaused()) {
            assertTrue("searches for ever", ++ticks < 1000);
            builder.onTick(true, true);
        }
        assertTrue("after only " + ticks + " ticks", ticks > 100);
        assertSays("Found no way to what's left");
        builder.resume();
        assertNotNull("tries again", builder.onTick(false, true).goal);
    }

    // up in the air there, to climb on. that takes a block that we don't have, as allowPlace is off
    private double climbs(PathingCommand command) {
        return ((BuilderProcess.BuilderCalculationContext) ((PathingCommandContext) command).desiredCalcContext).costOfPlacingAt(SIZE, 65, 1, Blocks.AIR.defaultBlockState());
    }

    /**
     * The one in its hand would sound of the stone it stands on. Up there it sounds of what is below it, like the plan says
     */
    @Test
    public void climbsOnANoteBlockWhateverItPlays() {
        player.getInventory().setItem(0, new ItemStack(Items.NOTE_BLOCK, 64));
        player.getInventory().setItem(1, new ItemStack(Items.GOLD_BLOCK, 64));
        for (NoteBlockInstrument instrument : new NoteBlockInstrument[]{NoteBlockInstrument.BELL, NoteBlockInstrument.HARP, NoteBlockInstrument.BASEDRUM}) {
            BlockState note = Blocks.NOTE_BLOCK.defaultBlockState().setValue(NoteBlock.INSTRUMENT, instrument);
            builder.build("bell", new StaticSchematic(new BlockState[][][]{{{Blocks.GOLD_BLOCK.defaultBlockState(), note}}}), new Vec3i(SIZE, 64, 1));
            assertEquals(instrument.toString(), 0, climbs(builder.onTick(false, true)), 0);
        }
    }

    /**
     * It may get us near what we want to place. When it doesn't, the first step of that way fails, and the next search
     * finds the same way again
     */
    @Test
    public void doesNotGoForEverWhereItHasNothingToClimbOn() {
        player.getInventory().setItem(0, new ItemStack(Items.OAK_LOG, 64));
        builder.build("beam", new StaticSchematic(new BlockState[][][]{{{log(Direction.Axis.X), Blocks.AIR.defaultBlockState()}}}), new Vec3i(SIZE, 64, 1));
        assertEquals("there may be another way", ActionCosts.COST_INF, climbs(builder.onTick(false, true)), 0);
        assertTrue("no other way", climbs(builder.onTick(true, true)) < ActionCosts.COST_INF);
        int ticks = 0;
        while (climbs(builder.onTick(false, true)) < ActionCosts.COST_INF) {
            assertTrue("never gives up", ++ticks < 200);
        }
        assertTrue("after only " + ticks + " ticks", ticks > 40);
        for (int i = 0; i < 5 && !builder.isPaused(); i++) {
            builder.onTick(true, true);
        }
        assertTrue(builder.isPaused());
        assertSays("found no way to place them");
    }

    @Test
    public void triesTheOtherSides() {
        Goal goal = new BuilderProcess.GoalBeside(new BlockPos(0, 64, 0), 62, Collections.singleton(new BetterBlockPos(1, 64, 0)));
        assertFalse(goal.isInGoal(1, 64, 0));
        for (int[] pos : new int[][]{{-1, 64, 0}, {0, 64, 1}, {0, 64, -1}, {1, 65, 0}, {1, 63, 0}, {1, 62, 0}, {0, 62, 0}}) {
            assertTrue("at " + Arrays.toString(pos), goal.isInGoal(pos[0], pos[1], pos[2]));
        }
        for (int[] pos : new int[][]{{0, 65, 0}, {0, 64, 0}, {0, 63, 0}, {1, 61, 0}, {1, 66, 0}, {1, 64, 1}, {2, 64, 0}}) {
            assertFalse("at " + Arrays.toString(pos), goal.isInGoal(pos[0], pos[1], pos[2]));
        }
    }

    private static BlockState upperSlab() {
        return Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP);
    }

    private boolean goesInto(PathingCommand command, int x, int y, int z) {
        return command.goal != null && command.goal.isInGoal(x, y, z);
    }

    /**
     * There's only the cube to click on, and looking at that turns it the wrong way wherever we stand. It went to each of
     * the places beside it to find that out
     */
    @Test
    public void doesNotGoAllAroundWhatCanNotBePlaced() {
        standAt(14, 64, 14);
        PathingCommand command = want(Blocks.CARVED_PUMPKIN.defaultBlockState().setValue(CarvedPumpkinBlock.FACING, Direction.WEST), Items.CARVED_PUMPKIN);
        assertTrue("goes to " + command.goal, goesInto(command, SIZE + 1, 64, 1));
        standAt(SIZE + 1, 64, 1);
        for (int i = 0; i < 15; i++) {
            command = builder.onTick(false, true);
        }
        assertNull("goes to " + command.goal, command.goal);
    }

    /**
     * Once there is something new to click on, what we've put there only to climb on for example, the places we've tried
     * are worth another look
     */
    @Test
    public void triesAgainWhenThereIsSomethingNewToClickOn() {
        standAt(14, 64, 14);
        PathingCommand command = want(Blocks.CARVED_PUMPKIN.defaultBlockState().setValue(CarvedPumpkinBlock.FACING, Direction.NORTH), Items.CARVED_PUMPKIN);
        assertTrue("goes to " + command.goal, goesInto(command, SIZE, 64, 0));
        standAt(SIZE, 64, 0);
        for (int i = 0; i < 15; i++) {
            command = builder.onTick(false, true);
        }
        assertFalse("stays there", goesInto(command, SIZE, 64, 0));
        put(SIZE, 64, 2, Blocks.STONE);
        standAt(14, 64, 14);
        for (int i = 0; i < 45 && !goesInto(command, SIZE, 64, 0); i++) {
            command = builder.onTick(false, true);
        }
        assertTrue("never goes back, but to " + command.goal, goesInto(command, SIZE, 64, 0));
    }

    /**
     * Nothing of a pane is left, and there may be no other. A wall is all there again afterwards
     */
    @Test
    public void ratherGoesThroughTheWallThanThroughTheWindow() {
        BlockState stone = Blocks.STONE.defaultBlockState();
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        put(10, 64, 10, Blocks.GLASS);
        put(11, 64, 10, Blocks.STONE);
        standAt(3, 64, 14);
        builder.build("wall", new StaticSchematic(new BlockState[][][]{{{Blocks.GLASS.defaultBlockState()}}, {{stone}}, {{stone}}}), new Vec3i(10, 64, 10));
        CalculationContext way = ((PathingCommandContext) builder.onTick(false, true)).desiredCalcContext;
        double pane = way.breakCostMultiplierAt(10, 64, 10, Blocks.GLASS.defaultBlockState());
        double wall = way.breakCostMultiplierAt(11, 64, 10, stone);
        assertTrue(pane + " and " + wall, pane >= 10 * wall && wall > 1);
        player.getInventory().setItem(1, new ItemStack(Items.GLASS, 9));
        way = ((PathingCommandContext) builder.onTick(false, true)).desiredCalcContext;
        pane = way.breakCostMultiplierAt(10, 64, 10, Blocks.GLASS.defaultBlockState());
        assertTrue("there are more " + pane, pane < 3 * wall && pane >= 2 * wall);
    }

    /**
     * One block up with nothing beside it, so we put dirt there to climb on. That is to go again, but not before there's a
     * furnace on it, or we'd put it back for ever
     */
    @Test
    public void keepsWhatThereIsToClickOnUntilItIsPlaced() {
        BlockState furnace = Blocks.FURNACE.defaultBlockState(); // the way we look, it turns out like this
        player.getInventory().setItem(0, new ItemStack(Items.FURNACE, 64));
        put(10, 64, 10, Blocks.DIRT);
        standAt(3, 64, 14); // too far away to place it
        builder.build("furnace", new StaticSchematic(new BlockState[][][]{{{Blocks.AIR.defaultBlockState(), furnace}}}), new Vec3i(10, 64, 10));
        PathingCommand command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, goesInto(command, 11, 64, 10));
        assertFalse("digs it out", goesInto(command, 10, 64, 10));
        assertEquals("digs through it", ActionCosts.COST_INF, ((PathingCommandContext) command).desiredCalcContext.breakCostMultiplierAt(10, 64, 10, Blocks.DIRT.defaultBlockState()), 0);
        standAt(11, 64, 9);
        lookingAt = new BlockPos(10, 64, 10);
        builder.onTick(false, true);
        assertFalse("breaks it", clicks());
        put(10, 65, 10, furnace);
        builder.onTick(false, true);
        assertTrue("leaves it there", clicks());
    }

    @Test
    public void putsSomethingBesideWhatIsUpInTheAir() {
        BlockState furnace = Blocks.FURNACE.defaultBlockState().setValue(FurnaceBlock.FACING, Direction.EAST); // not what it would be from here
        set(settings.allowPlace, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        player.getInventory().setItem(0, new ItemStack(Items.FURNACE, 64));
        standAt(3, 64, 14);
        builder.build("furnace", new StaticSchematic(new BlockState[][][]{{{furnace}}}), new Vec3i(10, 65, 10));
        builder.onTick(false, true);
        assertTrue("with nothing to put there", builder.isPaused());
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        builder.resume();
        PathingCommand command = builder.onTick(false, true);
        assertFalse("says " + chat, builder.isPaused());
        assertTrue("goes to " + command.goal, goesInto(command, 9, 66, 10) && goesInto(command, 10, 66, 11));
        assertFalse("from there it would face the other way", goesInto(command, 11, 66, 10));
        put(9, 65, 10, Blocks.DIRT);
        command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, command.goal.toString().contains("GoalBeside"));
        assertFalse("says " + chat, builder.isPaused());
    }

    /**
     * An upright log under the edge of a roof. It wanted to get on top of it, which is in the roof, and gave up
     */
    @Test
    public void placesAnUprightLogThatHangsUnderARoof() {
        set(settings.allowPlace, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        player.getInventory().setItem(0, new ItemStack(Items.OAK_LOG, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        put(10, 68, 4, Blocks.STONE);
        standAt(14, 64, 14);
        BlockState log = Blocks.OAK_LOG.defaultBlockState();
        builder.build("logs", new StaticSchematic(new BlockState[][][]{{{log, log, log}}}), new Vec3i(10, 65, 4));
        PathingCommand command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, goesInto(command, 10, 65, 4) && goesInto(command, 11, 65, 4));
        assertFalse("goes to " + command.goal, goesInto(command, 10, 68, 4) || goesInto(command, 11, 67, 4) || goesInto(command, 11, 68, 4));
        put(10, 64, 4, Blocks.DIRT);
        standAt(10, 65, 4); // two below the uppermost
        ticks(10, i -> { });
        assertTrue("places it from there", baritone.getInputOverrideHandler().isInputForcedDown(Input.SNEAK));
    }

    @Test
    public void buildsALogUnderARoofFromTheGroundUp() {
        set(settings.allowPlace, true);
        player.getInventory().setItem(0, new ItemStack(Items.OAK_LOG, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        put(10, 68, 4, Blocks.STONE);
        standAt(14, 64, 14);
        BlockState log = Blocks.OAK_LOG.defaultBlockState();
        builder.build("logs", new StaticSchematic(new BlockState[][][]{{{log, log, log, log}}}), new Vec3i(10, 64, 4));
        PathingCommand command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, goesInto(command, 11, 64, 4));
        assertFalse("goes to " + command.goal, goesInto(command, 11, 66, 4));
    }

    /**
     * The lowest log of a post under a pier. It wanted to look at it from the bottom of the water, found no way and gave up
     */
    @Test
    public void getsToThePostOfAPierAnotherWay() {
        set(settings.allowPlace, true);
        player.getInventory().setItem(0, new ItemStack(Items.OAK_LOG, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        for (int x = 7; x < 14; x++) {
            for (int z = 1; z < 8; z++) {
                put(x, 62, z, Blocks.WATER);
                put(x, 63, z, Blocks.WATER);
            }
        }
        put(10, 65, 4, Blocks.STONE);
        standAt(14, 64, 14);
        builder.build("post", new StaticSchematic(new BlockState[][][]{{{Blocks.OAK_LOG.defaultBlockState()}}}), new Vec3i(10, 64, 4));
        PathingCommand command = builder.onTick(false, true);
        for (int y = 61; y < 64; y++) {
            assertFalse("goes to " + command.goal, goesInto(command, 11, y, 4) || goesInto(command, 10, y, 4));
        }
        assertTrue("goes to " + command.goal, goesInto(command, 10, 65, 4)); // through the deck, that is closed again
    }

    @Test
    public void doesNotTurnRoundForAStepOnTheWayThere() {
        BlockState furnace = Blocks.FURNACE.defaultBlockState().setValue(FurnaceBlock.FACING, Direction.EAST);
        BlockState air = Blocks.AIR.defaultBlockState();
        set(settings.allowPlace, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        player.getInventory().setItem(0, new ItemStack(Items.FURNACE, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        standAt(13, 64, 13);
        builder.build("furnace", new StaticSchematic(new BlockState[][][]{{{furnace}}, {{air}}, {{air}}, {{air}}}), new Vec3i(10, 65, 10));
        for (int times = 1; times <= 3; times++) {
            put(13, 65, 10, Blocks.DIRT);
            ticks(5, i -> { });
            assertEquals("the " + times + ". time", times == 3, goesInto(builder.onTick(false, true), 9, 66, 10));
            if (times < 3) {
                put(13, 65, 10, Blocks.AIR);
                ticks(5, i -> { });
            }
        }
        assertFalse("says " + chat, builder.isPaused());
    }

    /**
     * We looked that way when it began, and set off to place it from right above, where nothing would have turned it that way
     */
    @Test
    public void putsSomethingBesideWhatItCouldPlaceLikeThatRightNow() {
        BlockState observer = Blocks.OBSERVER.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.SOUTH); // as we look
        set(settings.allowPlace, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        player.getInventory().setItem(0, new ItemStack(Items.OBSERVER, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        standAt(3, 64, 14);
        builder.build("observer", new StaticSchematic(new BlockState[][][]{{{observer}}}), new Vec3i(10, 66, 10));
        PathingCommand command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, goesInto(command, 10, 67, 11));
        assertFalse("goes to " + command.goal, goesInto(command, 10, 67, 10) || goesInto(command, 10, 67, 9));
    }

    /**
     * The one it stands against is on the wrong side of it: to click there we look west, and it would go up to the west
     */
    @Test
    public void putsSomethingBesideStairsThatGoUpAwayFromTheWall() {
        BlockState stairs = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST).setValue(StairBlock.HALF, Half.TOP);
        set(settings.allowPlace, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        player.getInventory().setItem(0, new ItemStack(Items.OAK_STAIRS, 64));
        put(9, 64, 4, Blocks.STONE);
        standAt(14, 64, 14);
        builder.build("stairs", new StaticSchematic(new BlockState[][][]{{{stairs}}}), new Vec3i(10, 64, 4));
        PathingCommand command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, goesInto(command, 10, 65, 3) && goesInto(command, 10, 65, 5));
        assertFalse("goes to " + command.goal, goesInto(command, 11, 64, 4));
    }

    @Test
    public void putsSomethingWhereAnUpperTrapdoorHangs() {
        BlockState trapdoor = Blocks.OAK_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.HALF, Half.TOP).setValue(TrapDoorBlock.FACING, Direction.EAST);
        set(settings.allowPlace, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        player.getInventory().setItem(0, new ItemStack(Items.OAK_TRAPDOOR, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        standAt(3, 64, 14);
        builder.build("trapdoor", new StaticSchematic(new BlockState[][][]{{{trapdoor}}}), new Vec3i(10, 65, 10));
        PathingCommand command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, goesInto(command, 9, 66, 10));
        assertFalse("goes to " + command.goal, goesInto(command, 11, 66, 10) || goesInto(command, 10, 66, 9));
        put(9, 65, 10, Blocks.DIRT);
        command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, goesInto(command, 11, 65, 10));
    }

    /**
     * It climbed up beside them again and again, and put more there to stand on
     */
    @Test
    public void leavesOutWhatHasNothingToStandOn() {
        BlockState lantern = Blocks.LANTERN.defaultBlockState();
        player.getInventory().setItem(0, new ItemStack(Items.LANTERN, 64));
        put(12, 64, 12, lantern);
        builder.build("lanterns", new StaticSchematic(new BlockState[][][]{{{lantern, lantern}}}), new Vec3i(12, 64, 12));
        builder.onTick(false, true);
        assertTrue(builder.isPaused());
        assertSays("Nobody can place these like that");
        assertSays("1x " + lantern);
    }

    /**
     * One door in a hillside, and a whole house waited for it
     */
    @Test
    public void oneBlockWithNoWayInDoesNotStopTheNextLayers() {
        set(settings.allowPlace, true);
        set(settings.buildInLayers, true);
        BlockState stone = Blocks.STONE.defaultBlockState();
        for (int x = 3; x < 6; x++) {
            for (int y = 64; y < 67; y++) {
                for (int z = 3; z < 6; z++) {
                    put(x, y, z, x == 4 && y == 65 && z == 4 ? Blocks.AIR : Blocks.BEDROCK);
                }
            }
        }
        put(4, 67, 4, Blocks.AIR);
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        player.getInventory().setItem(1, new ItemStack(Items.OAK_LOG, 64));
        standAt(4, 64, 8);
        BlockState rock = Blocks.BEDROCK.defaultBlockState();
        builder.build("pocket", new StaticSchematic(new BlockState[][][]{{{log(Direction.Axis.X), rock, stone}}}), new Vec3i(4, 65, 4));
        for (int i = 0; i < 40 && chat.stream().noneMatch(line -> line.contains("goes on with the next layer")); i++) {
            builder.onTick(true, true); // no path there
        }
        assertSays("goes on with the next layer");
        assertFalse("says " + chat, builder.isPaused());
        put(4, 67, 4, Blocks.STONE);
        ticks(20, i -> { });
        assertTrue("says " + chat, builder.isPaused());
    }

    /**
     * Over a lake, layer by layer. He stopped at the first one, with all of the walls still to build
     */
    @Test
    public void leavesOutADoorWithNothingUnderIt() {
        set(settings.allowPlace, true);
        set(settings.buildInLayers, true);
        BlockState door = Blocks.OAK_DOOR.defaultBlockState();
        BlockState stone = Blocks.STONE.defaultBlockState();
        put(4, 64, 4, Blocks.AIR);
        put(4, 65, 4, Blocks.AIR);
        put(4, 66, 4, Blocks.AIR);
        put(5, 65, 4, Blocks.STONE);
        put(5, 66, 4, Blocks.AIR);
        player.getInventory().setItem(0, new ItemStack(Items.OAK_DOOR, 64));
        player.getInventory().setItem(1, new ItemStack(Items.STONE, 64));
        standAt(4, 64, 8);
        builder.build("over a lake", new StaticSchematic(new BlockState[][][]{{{door, door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER)}}, {{stone, stone}}}), new Vec3i(4, 65, 4));
        ticks(5, i -> { });
        assertSays("Nobody can place these like that");
        assertFalse("says " + chat, builder.isPaused());
        put(5, 66, 4, Blocks.STONE);
        ticks(5, i -> { });
        assertTrue(builder.isPaused());
    }

    private void place(BlockState[][][] plan, Vec3i at) {
        for (int x = 0; x < plan.length; x++) {
            for (int z = 0; z < plan[x].length; z++) {
                for (int y = 0; y < plan[x][z].length; y++) {
                    put(at.getX() + x, at.getY() + y, at.getZ() + z, plan[x][z][y]);
                }
            }
        }
    }

    /**
     * It put the outer ones and the upper ones first, and gave up on what was left behind them
     */
    @Test
    public void takesOutWhatClosedTheWayToTheLastOne() {
        BlockState stairs = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST).setValue(StairBlock.HALF, Half.TOP);
        set(settings.allowPlace, true);
        set(settings.allowBreak, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        player.getInventory().setItem(0, new ItemStack(Items.OAK_STAIRS, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        BlockState[][][] plan = new BlockState[2][4][2];
        Arrays.stream(plan).flatMap(Arrays::stream).forEach(row -> Arrays.fill(row, stairs));
        Vec3i at = new Vec3i(11, 64, 9);
        standAt(9, 64, 11);
        builder.build("stairs", new StaticSchematic(plan), at);
        builder.onTick(false, true);
        place(plan, at);
        put(12, 64, 11, Blocks.AIR);
        for (int i = 0; i < 2000 && wayIn() == null && !builder.isPaused(); i++) {
            goTo(builder.onTick(false, true).goal);
        }
        assertNotNull("says " + chat, wayIn());
        @SuppressWarnings("unchecked")
        Set<BetterBlockPos> out = (Set<BetterBlockPos>) TestBaritone.get(wayIn().getClass(), wayIn(), "takeOut");
        assertFalse(out.isEmpty());
        for (BetterBlockPos pos : out) {
            assertEquals(stairs, world.getBlockState(pos));
            put(pos.x, pos.y, pos.z, Blocks.AIR);
        }
        BetterBlockPos stand = (BetterBlockPos) TestBaritone.get(wayIn().getClass(), wayIn(), "stand");
        if (!stand.equals(feet)) {
            PathingCommand command = builder.onTick(false, true);
            assertTrue("goes to " + command.goal, goesInto(command, stand.x, stand.y, stand.z) || goesInto(command, 13, 65, 11));
        }
        put(12, 64, 11, stairs);
        PathingCommand command = builder.onTick(false, true);
        assertNull(wayIn());
        assertNotNull("puts them back", command.goal);
        assertFalse(builder.isPaused());
        place(plan, at);
        builder.onTick(false, true);
        assertSays("Done building");
    }

    /**
     * The same with furnaces of its own. It said that it was unable to do it, as if there were something in them
     */
    @Test
    public void takesOutAFurnaceThatItHasJustPlaced() {
        closesInAFurnace();
        for (int i = 0; i < 2000 && wayIn() == null && !builder.isPaused(); i++) {
            goTo(builder.onTick(false, true).goal);
        }
        assertNotNull("says " + chat, wayIn());
        assertFalse(((Set<?>) TestBaritone.get(wayIn().getClass(), wayIn(), "takeOut")).isEmpty());
    }

    /**
     * While the build was paused somebody may have put something in there
     */
    @Test
    public void leavesFurnacesThatMayHoldSomethingAlone() {
        closesInAFurnace();
        builder.onTick(false, true);
        builder.pause();
        builder.onTick(false, true);
        builder.resume();
        for (int i = 0; i < 2000 && !builder.isPaused(); i++) {
            goTo(builder.onTick(false, true).goal);
            assertTrue(wayIn() == null || ((Set<?>) TestBaritone.get(wayIn().getClass(), wayIn(), "takeOut")).isEmpty());
        }
        assertSays("Unable to do it");
    }

    @Test
    public void leavesFurnacesAloneThatSomebodyStandsAt() {
        closesInAFurnace();
        TestPlayer somebody = TestBaritone.allocate(TestPlayer.class);
        TestBaritone.set(Entity.class, somebody, "position", new Vec3(11.5, 64, 7.5));
        TestBaritone.set(ClientLevel.class, player.level(), "players", Arrays.asList(player, somebody));
        for (int i = 0; i < 2000 && !builder.isPaused(); i++) {
            goTo(builder.onTick(false, true).goal);
            assertTrue(wayIn() == null || ((Set<?>) TestBaritone.get(wayIn().getClass(), wayIn(), "takeOut")).isEmpty());
        }
        assertSays("Unable to do it");
    }

    @Test
    public void leavesFurnacesBesideAHopperAlone() {
        closesInAFurnace();
        for (int x = 11; x < 13; x++) {
            for (int z = 9; z < 13; z++) {
                put(x, 66, z, Blocks.HOPPER);
            }
        }
        for (int i = 0; i < 2000 && !builder.isPaused(); i++) {
            goTo(builder.onTick(false, true).goal);
            assertTrue(wayIn() == null || ((Set<?>) TestBaritone.get(wayIn().getClass(), wayIn(), "takeOut")).stream().noneMatch(out -> ((BlockPos) out).getY() == 65));
        }
    }

    private void closesInAFurnace() {
        BlockState furnace = Blocks.FURNACE.defaultBlockState().setValue(FurnaceBlock.FACING, Direction.WEST);
        set(settings.allowPlace, true);
        set(settings.allowBreak, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        TestBaritone.set(ClientLevel.class, player.level(), "players", Collections.singletonList(player));
        player.getInventory().setItem(0, new ItemStack(Items.FURNACE, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        BlockState[][][] plan = new BlockState[2][4][2];
        Arrays.stream(plan).flatMap(Arrays::stream).forEach(row -> Arrays.fill(row, furnace));
        Vec3i at = new Vec3i(11, 64, 9);
        standAt(9, 64, 11);
        builder.build("furnaces", new StaticSchematic(plan), at);
        builder.onTick(false, true);
        place(plan, at);
        put(12, 64, 11, Blocks.AIR);
    }

    /**
     * Upper stairs with nothing but carpets beside them, which are too low to click on
     */
    @Test
    public void putsSomethingWhereACarpetGoesForUpperStairs() {
        BlockState stairs = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST).setValue(StairBlock.HALF, Half.TOP);
        BlockState carpet = Blocks.CARPET.red().defaultBlockState();
        BlockState planks = Blocks.OAK_PLANKS.defaultBlockState();
        set(settings.allowPlace, true);
        set(settings.allowBreak, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        player.getInventory().setItem(0, new ItemStack(Items.OAK_STAIRS, 64));
        player.getInventory().setItem(1, new ItemStack(Items.CARPET.red(), 64));
        player.getInventory().setItem(2, new ItemStack(Items.OAK_PLANKS, 64));
        player.getInventory().setItem(3, new ItemStack(Items.DIRT, 64));
        BlockState[][][] plan = {{{planks}, {carpet}, {stairs}, {carpet}, {planks}}, {{planks}, {planks}, {carpet}, {planks}, {planks}}};
        Vec3i at = new Vec3i(10, 64, 7);
        standAt(8, 64, 9);
        builder.build("carpets", new StaticSchematic(plan), at);
        builder.onTick(false, true);
        place(plan, at);
        put(10, 64, 9, Blocks.AIR);
        for (int i = 0; i < 2000 && wayIn() == null && !builder.isPaused(); i++) {
            goTo(builder.onTick(false, true).goal);
        }
        assertNotNull("says " + chat, wayIn());
        @SuppressWarnings("unchecked")
        Set<BetterBlockPos> out = (Set<BetterBlockPos>) TestBaritone.get(wayIn().getClass(), wayIn(), "takeOut");
        assertEquals(1, out.size());
        BetterBlockPos there = out.iterator().next();
        assertEquals(carpet, world.getBlockState(there));
        BetterBlockPos stand = (BetterBlockPos) TestBaritone.get(wayIn().getClass(), wayIn(), "stand");
        standAt(stand.x, stand.y, stand.z);
        lookingAt = there;
        for (int i = 0; i < 10 && !clicks(); i++) {
            builder.onTick(false, true);
        }
        assertTrue("leaves the carpet there", clicks());
        put(there.x, there.y, there.z, Blocks.DIRT);
        for (int i = 0; i < 10; i++) {
            builder.onTick(false, true);
            assertFalse("breaks it again before it's of any use", clicks());
        }
        assertNotNull("gave up on it", wayIn());
        put(10, 64, 9, stairs);
        for (int i = 0; i < 10 && !clicks(); i++) {
            builder.onTick(false, true);
        }
        assertNull(wayIn());
        assertTrue("leaves it there", clicks());
    }

    /**
     * With nothing beside either of them it put something beside the upper one, as that was nearer, and then there was no
     * way to the lower one any more
     */
    @Test
    public void startsWithTheLowerOneOfTwoUpperStairs() {
        BlockState stairs = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST).setValue(StairBlock.HALF, Half.TOP);
        set(settings.allowPlace, true);
        set(settings.allowBreak, true);
        player.getInventory().setItem(0, new ItemStack(Items.OAK_STAIRS, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        put(11, 65, 13, Blocks.STONE);
        standAt(11, 66, 13);
        builder.build("stairs", new StaticSchematic(new BlockState[][][]{{{stairs, stairs}}}), new Vec3i(11, 64, 11));
        PathingCommand command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, goesInto(command, 11, 65, 10) && goesInto(command, 11, 65, 12));
        assertFalse("goes to " + command.goal, goesInto(command, 11, 66, 10) || goesInto(command, 11, 66, 12) || goesInto(command, 12, 66, 11));
    }

    /**
     * Planks have no front, and it said that there's no way without a look for what it could take out
     */
    @Test
    public void takesOutWhatClosedTheWayToAPlank() {
        BlockState planks = Blocks.OAK_PLANKS.defaultBlockState();
        set(settings.allowPlace, true);
        set(settings.allowBreak, true);
        player.getInventory().setItem(0, new ItemStack(Items.OAK_PLANKS, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        BlockState[][][] plan = new BlockState[3][3][2];
        Arrays.stream(plan).flatMap(Arrays::stream).forEach(row -> Arrays.fill(row, planks));
        Vec3i at = new Vec3i(10, 64, 9);
        standAt(8, 64, 10);
        builder.build("planks", new StaticSchematic(plan), at);
        builder.onTick(false, true);
        place(plan, at);
        put(11, 64, 10, Blocks.AIR);
        for (int i = 0; i < 1000 && wayIn() == null && !builder.isPaused(); i++) {
            builder.onTick(true, true);
        }
        assertNotNull("says " + chat, wayIn());
        assertFalse(((Set<?>) TestBaritone.get(wayIn().getClass(), wayIn(), "takeOut")).isEmpty());
    }

    /**
     * The look for a way takes several ticks, and only in the first of them he knew that there's none to the planks either
     */
    @Test
    public void goesOnLookingForAWayToPlanksInTheNextTicks() {
        TestBaritone.set(BuilderProcess.class, builder, "nanosToLook", 1L);
        BlockState planks = Blocks.OAK_PLANKS.defaultBlockState();
        set(settings.allowPlace, true);
        set(settings.allowBreak, true);
        player.getInventory().setItem(0, new ItemStack(Items.OAK_PLANKS, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        BlockState[][][] plan = new BlockState[5][3][2];
        Arrays.stream(plan).flatMap(Arrays::stream).forEach(row -> Arrays.fill(row, planks));
        Vec3i at = new Vec3i(10, 64, 9);
        standAt(8, 64, 10);
        builder.build("planks", new StaticSchematic(plan), at);
        builder.onTick(false, true);
        place(plan, at);
        put(11, 64, 10, Blocks.AIR);
        put(13, 64, 10, Blocks.AIR);
        boolean searched = true; // each search fails
        for (int i = 0; i < 1000 && wayIn() == null && !builder.isPaused(); i++) {
            searched = builder.onTick(searched, true).goal != null;
        }
        assertNotNull("says " + chat, wayIn());
    }

    /**
     * With few blocks left in hand: a chunk comes into sight, and there's nothing of what was to be replaced
     */
    @Test
    public void looksForWhatHangsOnlyInThePlan() {
        set(settings.allowPlace, true);
        set(settings.allowBreak, true);
        set(settings.incorrectSize, 5);
        player.getInventory().setItem(0, new ItemStack(Items.COBBLESTONE, 5));
        player.getInventory().setItem(1, new ItemStack(Items.OAK_PLANKS, 64));
        standAt(14, 64, 14);
        ISchematic planks = new FillSchematic(3, 1, 3, Blocks.OAK_PLANKS.defaultBlockState());
        builder.build("replace", new ReplaceSchematic(planks, new BlockOptionalMetaLookup(new BlockOptionalMeta(Blocks.DIRT))), new Vec3i(9, 64, 1));
        Set<BetterBlockPos> unseen = new HashSet<>();
        IntStream.range(0, 9).forEach(n -> unseen.add(new BetterBlockPos(9 + n / 3, 64, 1 + n % 3)));
        TestBaritone.set(BuilderProcess.class, builder, "incorrectPositions", unseen);
        TestBaritone.set(BuilderProcess.class, builder, "observedCompleted", new LongOpenHashSet());
        builder.onTick(false, true);
    }

    /**
     * A log that lies under others has to be clicked onto something beside it. It could only stand on top of that to put it
     * there, went through what lies above it four times, and gave up
     */
    @Test
    public void putsSomethingBesideALogUnderACeiling() {
        BlockState log = Blocks.OAK_LOG.defaultBlockState().setValue(BlockStateProperties.AXIS, Direction.Axis.Z);
        BlockState air = Blocks.AIR.defaultBlockState();
        set(settings.allowPlace, true);
        set(settings.allowBreak, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        player.getInventory().setItem(0, new ItemStack(Items.OAK_LOG, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        BlockState[][][] plan = {{{air, log}, {log, log}, {air, log}}, {{log, log}, {air, log}, {log, log}}};
        Vec3i at = new Vec3i(10, 64, 9);
        standAt(8, 64, 7);
        builder.build("logs", new StaticSchematic(plan), at);
        builder.onTick(false, true);
        place(plan, at);
        put(10, 64, 10, Blocks.AIR);
        for (int i = 0; i < 1000 && wayIn() == null; i++) {
            PathingCommand command = builder.onTick(false, true);
            assertFalse("says " + chat, builder.isPaused());
            for (int z = 9; z < 12 && command.goal != null; z++) {
                assertFalse("goes to " + command.goal, goesInto(command, 10, 65, z));
            }
            goTo(command.goal);
        }
        assertTrue(((Set<?>) TestBaritone.get(wayIn().getClass(), wayIn(), "takeOut")).isEmpty());
        assertNotNull(TestBaritone.get(wayIn().getClass(), wayIn(), "supportOn"));
    }

    /**
     * It had put dirt there to climb on, others closed that in, and it dug up the ground to get at it from below
     */
    @Test
    public void takesOutAStepThatIsClosedInFromAbove() {
        BlockState planks = Blocks.OAK_PLANKS.defaultBlockState();
        set(settings.allowPlace, true);
        set(settings.allowBreak, true);
        player.getInventory().setItem(0, new ItemStack(Items.OAK_PLANKS, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        for (int x = 9; x < 14; x++) {
            for (int z = 8; z < 13; z++) {
                put(x, 63, z, Blocks.STONE);
            }
        }
        BlockState[][][] plan = new BlockState[3][3][2];
        Arrays.stream(plan).flatMap(Arrays::stream).forEach(row -> Arrays.fill(row, planks));
        Vec3i at = new Vec3i(10, 64, 9);
        standAt(8, 64, 10);
        builder.build("planks", new StaticSchematic(plan), at);
        builder.onTick(false, true);
        place(plan, at);
        put(11, 64, 10, Blocks.DIRT);
        for (int i = 0; i < 10 && wayIn() == null; i++) {
            builder.onTick(false, true);
        }
        assertNotNull(wayIn());
        assertEquals(new BetterBlockPos(11, 64, 10), TestBaritone.get(wayIn().getClass(), wayIn(), "pos"));
        assertFalse(((Set<?>) TestBaritone.get(wayIn().getClass(), wayIn(), "takeOut")).isEmpty());
    }

    /**
     * At the tower of a castle he had left one out behind the wall beside it, built on all around it, and dug up the ground to get at that from below
     */
    @Test
    public void putsInWhatIsClosedInNotFromBelow() {
        BlockState planks = Blocks.OAK_PLANKS.defaultBlockState();
        set(settings.allowPlace, true);
        set(settings.allowBreak, true);
        player.getInventory().setItem(0, new ItemStack(Items.OAK_PLANKS, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        for (int x = 9; x < 14; x++) {
            for (int z = 8; z < 13; z++) {
                put(x, 63, z, Blocks.STONE);
            }
        }
        BlockState[][][] plan = new BlockState[3][3][2];
        Arrays.stream(plan).flatMap(Arrays::stream).forEach(row -> Arrays.fill(row, planks));
        Vec3i at = new Vec3i(10, 64, 9);
        standAt(8, 64, 10);
        builder.build("planks", new StaticSchematic(plan), at);
        builder.onTick(false, true);
        place(plan, at);
        put(11, 64, 10, Blocks.AIR);
        for (int i = 0; i < 10 && wayIn() == null; i++) {
            builder.onTick(false, true);
        }
        assertNotNull(wayIn());
        assertEquals(new BetterBlockPos(11, 64, 10), TestBaritone.get(wayIn().getClass(), wayIn(), "pos"));
        assertFalse(((Set<?>) TestBaritone.get(wayIn().getClass(), wayIn(), "takeOut")).isEmpty());
    }

    /**
     * It dug through the wall that the build leans on
     */
    @Test
    public void digsNoWayInWhileItsOwnCanGo() {
        BlockState low = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH).setValue(StairBlock.HALF, Half.TOP);
        BlockState high = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH);
        set(settings.allowPlace, true);
        set(settings.allowBreak, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        player.getInventory().setItem(0, new ItemStack(Items.OAK_STAIRS, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        for (int x = 8; x < 14; x++) {
            for (int y = 64; y < 67; y++) {
                put(x, y, 10, Blocks.STONE);
            }
        }
        put(11, 64, 8, Blocks.STONE);
        put(11, 65, 8, Blocks.STONE);
        BlockState[][][] plan = {{{low, low, high}}, {{low, low, high}}, {{low, low, high}}};
        Vec3i at = new Vec3i(10, 64, 9);
        standAt(11, 64, 7);
        builder.build("stairs", new StaticSchematic(plan), at);
        builder.onTick(false, true);
        place(plan, at);
        put(11, 64, 9, Blocks.AIR);
        for (int i = 0; i < 2000 && wayIn() == null; i++) {
            PathingCommand command = builder.onTick(false, true);
            assertFalse("says " + chat, builder.isPaused());
            for (int y = 64; y < 66 && command.goal != null && wayIn() == null; y++) {
                assertFalse("goes to " + command.goal, goesInto(command, 11, y, 10));
            }
            goTo(command.goal);
        }
        assertNotNull(wayIn());
    }

    /**
     * It went to look past the edge of a block that it had to put under its feet to get there
     */
    @Test
    public void seesItFromWhereItGoes() {
        BlockState low = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH).setValue(StairBlock.HALF, Half.TOP);
        BlockState high = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH);
        set(settings.allowPlace, true);
        set(settings.allowBreak, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        player.getInventory().setItem(0, new ItemStack(Items.OAK_STAIRS, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        for (int x = 8; x < 13; x++) {
            for (int y = 64; y < 68; y++) {
                put(x, y, 11, Blocks.STONE);
            }
        }
        BlockState[][][] plan = {{{low, low, low}}, {{low, low, high}}};
        Vec3i at = new Vec3i(10, 64, 10);
        standAt(11, 64, 8);
        builder.build("stairs", new StaticSchematic(plan), at);
        builder.onTick(false, true);
        place(plan, at);
        for (int y = 64; y < 66; y++) { // as it had climbed
            put(11, y, 10, Blocks.AIR);
            put(11, y, 9, Blocks.DIRT);
            put(12, y, 10, Blocks.DIRT);
        }
        for (int i = 0; i < 2000 && wayIn() == null && !builder.isPaused(); i++) {
            goTo(builder.onTick(false, true).goal);
        }
        assertNotNull("says " + chat, wayIn());
        BetterBlockPos stand = (BetterBlockPos) TestBaritone.get(wayIn().getClass(), wayIn(), "stand");
        ((Set<?>) TestBaritone.get(wayIn().getClass(), wayIn(), "takeOut")).forEach(pos -> put(((BlockPos) pos).getX(), ((BlockPos) pos).getY(), ((BlockPos) pos).getZ(), Blocks.AIR));
        if (world.getBlockState(stand.below()).isAir()) {
            put(stand.x, stand.y - 1, stand.z, Blocks.DIRT);
        }
        standAt(stand.x, stand.y, stand.z);
        TestBaritone.set(Entity.class, player, "position", TestBaritone.get(wayIn().getClass(), wayIn(), "spot"));
        builder.onTick(false, true);
        assertFalse("not seen from " + stand, baritone.getInputOverrideHandler().isInputForcedDown(Input.MOVE_FORWARD));
        assertTrue(baritone.getInputOverrideHandler().isInputForcedDown(Input.SNEAK));
    }

    @Test
    public void leavesWhatStoodThereBefore() {
        BlockState stairs = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST).setValue(StairBlock.HALF, Half.TOP);
        set(settings.allowPlace, true);
        set(settings.allowBreak, true);
        player.getInventory().setItem(0, new ItemStack(Items.OAK_STAIRS, 64));
        BlockState[][][] plan = new BlockState[2][4][2];
        Arrays.stream(plan).flatMap(Arrays::stream).forEach(row -> Arrays.fill(row, stairs));
        Vec3i at = new Vec3i(11, 64, 9);
        place(plan, at);
        put(12, 64, 11, Blocks.AIR);
        standAt(9, 64, 11);
        builder.build("stairs", new StaticSchematic(plan), at);
        for (int i = 0; i < 2000 && !builder.isPaused(); i++) {
            goTo(builder.onTick(false, true).goal);
            assertNull(wayIn());
        }
        assertSays("found no way to place them like this");
    }

    private Object wayIn() {
        return TestBaritone.get(BuilderProcess.class, builder, "wayIn");
    }

    private void goTo(Goal goal) {
        if (goal == null || goal.isInGoal(feet.x, feet.y, feet.z)) {
            return;
        }
        for (boolean climbs : new boolean[]{false, true}) {
            for (BlockPos stand : BlockPos.betweenClosed(feet.offset(-6, -1, -6), feet.offset(6, 2, 6))) {
                if (!goal.isInGoal(stand.getX(), stand.getY(), stand.getZ()) || !world.getBlockState(stand).isAir() || !world.getBlockState(stand.above()).isAir() || !climbs && world.getBlockState(stand.below()).isAir()) {
                    continue;
                }
                if (climbs) {
                    put(stand.getX(), stand.getY() - 1, stand.getZ(), Blocks.DIRT);
                }
                standAt(stand.getX(), stand.getY(), stand.getZ());
                return;
            }
        }
        chat.add("no way to " + goal);
    }

    private PathingCommand doneWithFooting(BetterBlockPos... footing) {
        put(12, 64, 3, Blocks.STONE);
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        builder.build("done", new StaticSchematic(new BlockState[][][]{{{Blocks.STONE.defaultBlockState()}}}), new Vec3i(12, 64, 3));
        for (BetterBlockPos pos : footing) {
            put(pos.x, pos.y, pos.z, Blocks.DIRT);
            builder.onFooting(pos);
        }
        return builder.onTick(false, true);
    }

    @Test
    public void takesDownWhatItClimbedOn() {
        BetterBlockPos low = new BetterBlockPos(11, 64, 3);
        PathingCommand command = doneWithFooting(low, low.above());
        assertTrue("goes to " + command.goal, goesInto(command, 10, 64, 3));
        CalculationContext way = ((PathingCommandContext) command).desiredCalcContext;
        assertEquals("puts down more", ActionCosts.COST_INF, way.costOfPlacingAt(10, 64, 3, Blocks.AIR.defaultBlockState()), 0);
        assertEquals("digs through it", ActionCosts.COST_INF, way.breakCostMultiplierAt(12, 64, 3, Blocks.STONE.defaultBlockState()), 0);
        standAt(10, 64, 3);
        lookingAt = low;
        builder.onTick(false, true);
        assertFalse("the upper one would stay up there", clicks());
        lookingAt = low.above();
        builder.onTick(false, true);
        assertTrue(clicks());
        put(low.x, low.y + 1, low.z, Blocks.AIR);
        lookingAt = low;
        builder.onTick(false, true);
        assertTrue(clicks());
        put(low.x, low.y, low.z, Blocks.AIR);
        builder.onTick(false, true);
        assertSays("Done building");
        assertFalse(builder.isActive());
    }

    /**
     * With a server that isn't next door he let go of each of them right after the first blow, until that was answered, and began anew. So
     * after twenty seconds of that all of them stayed
     */
    @Test
    public void goesOnDiggingWhileTheServerHasNotAnsweredYet() {
        BetterBlockPos low = new BetterBlockPos(11, 64, 3);
        doneWithFooting(low);
        standAt(10, 64, 3);
        lookingAt = low;
        for (int i = 1; i <= 5; i++) {
            baritone.getPathingBehavior().getPlacedBlocks().onAsking(i);
            builder.onTick(false, true);
            assertTrue("lets go of it in tick " + i, clicks());
        }
        put(low.x, low.y, low.z, Blocks.AIR);
        builder.onTick(false, true);
        assertTrue("it may come back", builder.isActive());
        put(low.x, low.y, low.z, Blocks.DIRT);
        baritone.getPathingBehavior().getPlacedBlocks().onAnswer(4);
        builder.onTick(false, true);
        assertTrue("which is how it is without an answer to the last one", builder.isActive());
        put(low.x, low.y, low.z, Blocks.AIR);
        baritone.getPathingBehavior().getPlacedBlocks().onAnswer(5);
        builder.onTick(false, true);
        assertSays("Done building");
        assertFalse(builder.isActive());
    }

    /**
     * He was on a way up when he began to take away what was left. What that still put down nobody knew of, and a pillar stayed
     */
    @Test
    public void alsoTakesAwayWhatAWayStillPutsDownThatWasOnBefore() {
        BetterBlockPos low = new BetterBlockPos(11, 64, 3);
        doneWithFooting(low);
        BetterBlockPos late = new BetterBlockPos(14, 64, 3);
        put(late.x, late.y, late.z, Blocks.DIRT);
        builder.onFooting(late);
        assertTrue(((java.util.Map<?, ?>) TestBaritone.get(BuilderProcess.class, builder, "footing")).containsKey(late));
    }

    // whether it ends with all of it still there
    private void assertLeaves(int blocks) {
        for (int tick = 0; tick < 20 && builder.isActive(); tick++) {
            builder.onTick(false, true);
            assertFalse("breaks it", clicks());
        }
        assertSays("Done building");
        assertEquals(chat.toString(), blocks > 0, chat.contains("[Baritone] Left " + blocks + " blocks standing that I climbed on, I can't take them down from here"));
        assertFalse(builder.isActive());
        chat.clear();
    }

    /**
     * He stood on the bridge that he had built over it, and took it out from under his feet
     */
    @Test
    public void leavesABridgeOverLava() {
        put(11, 63, 3, Blocks.AIR);
        put(11, 62, 3, Blocks.LAVA);
        put(11, 61, 3, Blocks.STONE); // so that it's only one deep
        standAt(11, 65, 3);
        lookingAt = new BlockPos(11, 64, 3);
        doneWithFooting(new BetterBlockPos(11, 64, 3));
        assertLeaves(1);
    }

    /**
     * A hair over the edge of his last step his feet are beside it. It was the furthest one from there, so he took it first and
     * fell five blocks down the castle
     */
    @Test
    public void keepsTheStepThatHoldsHimWhenHisFeetAreBesideIt() {
        BetterBlockPos holdsHim = new BetterBlockPos(10, 74, 3);
        for (double over : new double[]{1.04, 1.25, 2.5}) { // the last one is off it, on the next step
            standAt(10, 75, 3);
            double x = holdsHim.x + over;
            feet = new BetterBlockPos((int) Math.floor(x), 75, 3);
            TestBaritone.set(Entity.class, player, "position", new Vec3(x, 75, 3.5));
            TestBaritone.set(Entity.class, player, "bb", new AABB(x - 0.3, 75, 3.2, x + 0.3, 76.8, 3.8));
            TestBaritone.set(Entity.class, player, "blockPosition", feet);
            TestBaritone.set(Entity.class, player, "onGround", true);
            lookingAt = holdsHim;
            put(12, 74, 3, over > 2 ? Blocks.BRICKS : Blocks.AIR);
            doneWithFooting(holdsHim);
            assertEquals("at " + x, over > 2, clicks());
            builder.onLostControl();
        }
    }

    @Test
    public void leavesWhatSomebodyHasUsedMeanwhile() {
        BetterBlockPos step = new BetterBlockPos(11, 64, 3);
        lookingAt = step;
        standAt(10, 64, 3);
        put(11, 65, 3, Blocks.TORCH);
        doneWithFooting(step);
        assertLeaves(1);
        put(11, 65, 3, Blocks.AIR);
        put(11, 64, 2, Blocks.BRICKS);
        put(11, 64, 4, Blocks.BRICKS);
        doneWithFooting(step);
        assertLeaves(1);
        set(settings.blocksToDisallowBreaking, Collections.singletonList(Blocks.DIRT));
        put(11, 64, 2, Blocks.AIR);
        put(11, 64, 4, Blocks.AIR);
        doneWithFooting(step);
        assertLeaves(1);
    }

    /**
     * It's gone, and what stands there now is of the same kind
     */
    @Test
    public void whatComesAfterItIsNotOurs() {
        BetterBlockPos step = new BetterBlockPos(11, 64, 3);
        put(12, 64, 3, Blocks.AIR);
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        builder.build("done", new StaticSchematic(new BlockState[][][]{{{Blocks.STONE.defaultBlockState()}}}), new Vec3i(12, 64, 3));
        put(step.x, step.y, step.z, Blocks.DIRT);
        builder.onFooting(step);
        builder.forgetLostFooting();
        put(step.x, step.y, step.z, Blocks.AIR);
        builder.forgetLostFooting(); // during a pause there's nothing else that looks
        put(step.x, step.y, step.z, Blocks.DIRT);
        put(12, 64, 3, Blocks.STONE);
        lookingAt = step;
        standAt(10, 64, 3);
        assertLeaves(0);
    }

    /**
     * It hung on the outside of a castle's wall, and he climbed over that for it, with a new one in the same place each time
     */
    @Test
    public void takesOneThatIsFiveAboveFromTheGround() {
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        BlockState[][][] wall = new BlockState[1][1][7];
        Arrays.fill(wall[0][0], Blocks.STONE.defaultBlockState());
        Vec3i at = new Vec3i(12, 64, 3);
        builder.build("wall", new StaticSchematic(wall), at);
        BetterBlockPos step = new BetterBlockPos(11, 69, 3);
        put(step.x, step.y, step.z, Blocks.DIRT);
        builder.onFooting(step);
        place(wall, at);
        standAt(4, 64, 3);
        PathingCommand command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, command.goal.isInGoal(9, 64, 3));
        assertFalse("too far to reach it", command.goal.isInGoal(8, 64, 3));
    }

    /**
     * There's no other way out of that hole
     */
    @Test
    public void leavesTheStepsOutOfAHole() {
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = 58; y <= 63; y++) {
                    put(x, y, z, Blocks.STONE);
                }
            }
        }
        BetterBlockPos[] steps = new BetterBlockPos[5];
        for (int i = 0; i < steps.length; i++) {
            put(11, 59 + i, 9, Blocks.AIR);
            steps[i] = new BetterBlockPos(11, 59 + i, 9);
        }
        standAt(11, 64, 10);
        doneWithFooting(steps);
        assertLeaves(steps.length);
    }

    /**
     * On a small island nobody gets twelve blocks away, and he took what he had climbed on for the only way out of a hole
     */
    @Test
    public void takesDownWhatItClimbedOnOnAnIsland() {
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                if (x < 9 || x > 13 || z < 1 || z > 5) {
                    put(x, 63, z, Blocks.AIR);
                }
            }
        }
        for (int y = 64; y < 70; y++) {
            put(12, y, 3, Blocks.STONE);
        }
        standAt(9, 64, 1);
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        builder.build("done", new FillSchematic(1, 6, 1, Blocks.STONE.defaultBlockState()), new Vec3i(12, 64, 3));
        put(12, 69, 3, Blocks.AIR);
        builder.onTick(false, true);
        put(12, 69, 3, Blocks.STONE);
        standAt(12, 70, 3);
        for (int y = 64; y < 69; y++) {
            put(11, y, 3, Blocks.DIRT);
            builder.onFooting(new BetterBlockPos(11, y, 3));
        }
        for (int tick = 0; tick < 40 && builder.isActive(); tick++) {
            builder.onTick(false, true);
        }
        assertTrue("leaves it: " + chat, builder.isActive());
    }

    /**
     * A gate up there can't be reached any more once those are gone
     */
    @Test
    public void shutsTheDoorsBeforeItTakesThatDown() {
        BlockState shut = Blocks.OAK_FENCE_GATE.defaultBlockState();
        BetterBlockPos step = new BetterBlockPos(5, 72, 5);
        put(11, 64, 9, shut.setValue(BlockStateProperties.OPEN, true));
        put(step.x, step.y, step.z, Blocks.DIRT);
        standAt(3, 64, 3);
        builder.build("gate", new StaticSchematic(new BlockState[][][]{{{shut}}}), new Vec3i(11, 64, 9));
        builder.onFooting(step);
        Goal goal = null;
        for (int tick = 0; tick < 20 && goal == null; tick++) {
            goal = builder.onTick(false, true).goal;
        }
        assertTrue("goes to " + goal, goal != null && goal.isInGoal(11, 64, 10));
    }

    /**
     * After 20 s of building he forgot in every tick where he had stood in vain, and stood there in front of it to the end
     */
    @Test
    public void goesWhereItCanSeeWhatItClimbedOn() {
        BetterBlockPos step = new BetterBlockPos(11, 64, 3);
        doneWithFooting(step);
        put(11, 64, 4, Blocks.OBSIDIAN);
        put(11, 65, 3, Blocks.OBSIDIAN);
        TestBaritone.set(BuilderProcess.class, builder, "inVainFor", 10000);
        standAt(11, 64, 5);
        PathingCommand command = null;
        for (int tick = 0; tick < 3; tick++) {
            command = builder.onTick(false, true);
        }
        assertFalse("stays where it can't see it", goesInto(command, 11, 64, 5));
        assertTrue("goes to " + command.goal, goesInto(command, 10, 64, 3));
    }

    private void drop(double x, double y, double z, Item item) {
        Drop drop = TestBaritone.allocate(Drop.class);
        drop.stack = new ItemStack(item);
        drop.setId(100 + drops.size());
        TestBaritone.set(Entity.class, drop, "position", new Vec3(x, y, z));
        TestBaritone.set(Entity.class, drop, "blockPosition", BlockPos.containing(x, y, z));
        drops.add(drop);
    }

    // two on the ground, one of them stands, and the only other one we had is what we've climbed on
    private BetterBlockPos climbsOnTheLastOne() {
        BetterBlockPos step = new BetterBlockPos(11, 64, 7);
        put(12, 64, 3, Blocks.COBBLESTONE);
        builder.build("exact", new StaticSchematic(new BlockState[][][]{{{Blocks.COBBLESTONE.defaultBlockState(), Blocks.COBBLESTONE.defaultBlockState()}}}), new Vec3i(12, 64, 3));
        put(step.x, step.y, step.z, Blocks.COBBLESTONE);
        builder.onFooting(step);
        return step;
    }

    /**
     * With exactly as many as the plan takes it gave up and only then took down what it had climbed on, with the last one
     * lying there
     */
    @Test
    public void takesBackTheLastOneThatItClimbedOn() {
        BetterBlockPos step = climbsOnTheLastOne();
        PathingCommand command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, goesInto(command, 10, 64, 7));
        put(step.x, step.y, step.z, Blocks.AIR);
        assertNull("waits for it to fall", builder.onTick(false, true).goal);
        drop(11.5, 64, 7.5, Items.COBBLESTONE);
        drop(9.5, 64, 9.5, Items.DIRT);
        command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, command.goal.isInGoal(11, 64, 7));
        assertFalse("wants the dirt", command.goal.isInGoal(9, 64, 9));
        assertEquals("puts down more", ActionCosts.COST_INF, ((PathingCommandContext) command).desiredCalcContext.costOfPlacingAt(10, 64, 3, Blocks.AIR.defaultBlockState()), 0);
        drops.remove(0);
        player.getInventory().setItem(0, new ItemStack(Items.COBBLESTONE));
        for (int i = 0; i < 20; i++) {
            command = builder.onTick(false, true);
        }
        assertFalse("says " + chat, builder.isPaused());
        assertEquals("says it's missing", Collections.emptyList(), chat);
        assertTrue("goes to " + command.goal, command.goal.toString().contains("GoalAdjacent{x=12,y=65,z=3}"));
    }

    /**
     * It placed the one on the ground first, and then had none to place the other one against
     */
    @Test
    public void startsWithWhatHangsWhileItHasTwo() {
        BlockState stone = Blocks.COBBLESTONE.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();
        for (int has = 2; has < 4; has++) {
            for (int x = 9; x < 14; x++) {
                put(x, 65, 3, Blocks.AIR);
                put(x, 64, 3, Blocks.AIR);
            }
            set(settings.allowPlace, true);
            set(settings.allowBreak, true);
            player.getInventory().setItem(0, new ItemStack(Items.COBBLESTONE, has));
            standAt(12, 64, 1);
            put(10, 64, 3, Blocks.COBBLESTONE);
            put(10, 65, 3, Blocks.COBBLESTONE);
            builder.build("exact", new StaticSchematic(new BlockState[][][]{{{stone, stone}}, {{stone, air}}, {{air, stone}}}), new Vec3i(10, 64, 3));
            for (int i = 0; i < 5; i++) {
                builder.onTick(false, true);
            }
            if (has > 2) {
                assertNull("it has one to spare", wayIn());
                continue;
            }
            assertNotNull(wayIn());
            assertEquals(new BetterBlockPos(12, 65, 3), TestBaritone.get(wayIn().getClass(), wayIn(), "pos"));
            builder.onLostControl();
        }
    }

    /**
     * It put its last one down to climb on for a place that it could see from the ground
     */
    @Test
    public void placesTheLastOneFromTheGround() {
        BlockState stone = Blocks.COBBLESTONE.defaultBlockState();
        set(settings.allowPlace, true);
        set(settings.allowBreak, true);
        player.getInventory().setItem(0, new ItemStack(Items.COBBLESTONE));
        standAt(8, 64, 1);
        put(11, 64, 3, Blocks.COBBLESTONE);
        put(11, 65, 3, Blocks.COBBLESTONE);
        builder.build("exact", new StaticSchematic(new BlockState[][][]{{{Blocks.AIR.defaultBlockState(), stone}}, {{stone, stone}}}), new Vec3i(10, 64, 3));
        builder.onTick(false, true);
        builder.onTick(false, true);
        assertNotNull("says " + chat, wayIn());
        assertEquals(64, ((BetterBlockPos) TestBaritone.get(wayIn().getClass(), wayIn(), "stand")).y);
    }

    @Test
    public void picksUpTheLastOneFromBesideWhenItLiesUnderABlock() {
        BetterBlockPos step = climbsOnTheLastOne();
        builder.onTick(false, true);
        put(step.x, step.y, step.z, Blocks.AIR);
        builder.onTick(false, true);
        put(11, 65, 7, Blocks.COBBLESTONE);
        drop(11.5, 64, 7.5, Items.COBBLESTONE);
        PathingCommand command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, command.goal.isInGoal(12, 64, 7));
        assertFalse("goes to " + command.goal, command.goal.isInGoal(11, 64, 7));
    }

    @Test
    public void takesItBackOnlyOnceWhenThatGetsItNoFurther() {
        BetterBlockPos step = climbsOnTheLastOne();
        builder.onTick(false, true);
        assertFalse(builder.isPaused());
        put(step.x, step.y, step.z, Blocks.AIR);
        builder.onTick(false, true);
        player.getInventory().setItem(0, new ItemStack(Items.COBBLESTONE));
        for (int i = 0; i < 20; i++) {
            builder.onTick(false, true);
        }
        player.getInventory().setItem(0, ItemStack.EMPTY); // up there again with the same one
        put(step.x, step.y, step.z, Blocks.COBBLESTONE);
        builder.onFooting(step);
        builder.onTick(false, true);
        assertFalse(builder.isPaused());
        put(step.x, step.y, step.z, Blocks.AIR);
        builder.onTick(false, true);
        assertTrue(builder.isPaused());
        assertSays("Missing materials");
    }

    /**
     * That one was dug out of a hole of the plan, and he paused before it had come down to him
     */
    @Test
    public void waitsForTheOneThatItHasJustTakenOut() {
        BlockState cobble = Blocks.COBBLESTONE.defaultBlockState();
        put(10, 64, 4, Blocks.COBBLESTONE);
        put(10, 64, 6, Blocks.COBBLESTONE);
        standAt(10, 64, 8);
        lookingAt = new BlockPos(10, 64, 6);
        builder.build("exact", new StaticSchematic(new BlockState[][][]{{{cobble}, {cobble}, {Blocks.AIR.defaultBlockState()}}}), new Vec3i(10, 64, 4));
        assertTrue(ticksUntil(this::clicks) >= 0);
        put(10, 64, 6, Blocks.AIR);
        builder.onTick(false, true);
        assertFalse("says " + chat, builder.isPaused());
        player.getInventory().setItem(0, new ItemStack(Items.COBBLESTONE));
        assertTrue(ticksUntil(() -> builder.getApproxPlaceable().contains(cobble) && builder.isActive() && !builder.isPaused()) >= 0);
        assertEquals("says it's missing", Collections.emptyList(), chat);
    }

    /**
     * It had only just broken it, and gave up on it while it still flew about
     */
    @Test
    public void waitsForWhatStillFalls() {
        BetterBlockPos step = climbsOnTheLastOne();
        standAt(10, 64, 7);
        lookingAt = step;
        ticks(30, i -> { });
        assertTrue(clicksWithinASecond());
        put(step.x, step.y, step.z, Blocks.AIR);
        builder.onTick(false, true);
        assertFalse("says " + chat, builder.isPaused());
        drop(11.5, 65.5, 7.5, Items.COBBLESTONE);
        builder.onTick(false, true);
        builder.onTick(true, true);
        assertFalse("says " + chat, builder.isPaused());
        ticks(20, i -> { });
        builder.onTick(true, true);
        builder.onTick(true, true);
        assertTrue("goes for it for ever", builder.isPaused());
    }

    @Test
    public void givesUpOnADropThatItCanNotGetTo() {
        put(12, 64, 3, Blocks.COBBLESTONE);
        drop(11.5, 64, 7.5, Items.COBBLESTONE);
        builder.build("exact", new StaticSchematic(new BlockState[][][]{{{Blocks.COBBLESTONE.defaultBlockState(), Blocks.COBBLESTONE.defaultBlockState()}}}), new Vec3i(12, 64, 3));
        assertTrue(builder.onTick(false, true).goal.isInGoal(11, 64, 7));
        builder.onTick(true, true);
        assertTrue(builder.isPaused());
        assertSays("Missing materials");
    }

    @Test
    public void leavesFootingThatHoldsBackWater() {
        put(10, 64, 3, Blocks.WATER);
        doneWithFooting(new BetterBlockPos(11, 64, 3));
        assertSays("Left 1 blocks standing that I climbed on");
        assertSays("Done building");
    }

    /**
     * It put something on one side of it after the other, and more to stand on, and then gave up
     */
    @Test
    public void putsSomethingWhereAnObserverLooks() {
        set(settings.allowPlace, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        player.getInventory().setItem(0, new ItemStack(Items.OBSERVER, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        standAt(3, 64, 14);
        for (Direction looks : new Direction[]{Direction.NORTH, Direction.EAST, Direction.WEST}) { // not what it would be from here
            builder.build("observer", new StaticSchematic(new BlockState[][][]{{{Blocks.OBSERVER.defaultBlockState().setValue(BlockStateProperties.FACING, looks)}}}), new Vec3i(10, 66, 10));
            PathingCommand command = builder.onTick(false, true);
            assertTrue(looks + " goes to " + command.goal, goesInto(command, 10 + looks.getStepX(), 67, 10 + looks.getStepZ()));
            assertFalse(looks + " goes to " + command.goal, goesInto(command, 10 - looks.getStepX(), 67, 10 - looks.getStepZ()));
        }
    }

    /**
     * Beside a platform, with nothing below it. Stepping over put it against the platform, and there it lay down. It was
     * dug out again and put back like that, for ever
     */
    @Test
    public void doesNotBridgeWithAnUprightLog() {
        set(settings.allowPlace, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        put(9, 66, 10, Blocks.STONE);
        standAt(8, 64, 14);
        player.getInventory().setItem(0, new ItemStack(Items.OAK_LOG, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        builder.build("log", new StaticSchematic(new BlockState[][][]{{{log(Direction.Axis.Y)}}}), new Vec3i(10, 66, 10));
        PathingCommand command = builder.onTick(false, true);
        assertFalse("says " + chat, builder.isPaused());
        assertFalse("steps onto it " + command.goal, goesInto(command, 10, 67, 10));
        assertTrue("goes to " + command.goal, goesInto(command, 10, 66, 10));
        put(10, 65, 10, Blocks.DIRT);
        command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, command.goal.toString().contains("GoalAdjacent"));
        assertFalse("nor into it " + command.goal, goesInto(command, 10, 66, 10));
    }

    /**
     * What stands for stone has an axis, but the stone doesn't. So it may lie
     */
    @Test
    public void whatStandsForStoneMayLie() {
        set(settings.allowPlace, true);
        set(settings.buildSubstitutes, Collections.singletonMap(Blocks.STONE, Collections.singletonList(Blocks.OAK_LOG)));
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        put(9, 66, 10, Blocks.STONE);
        standAt(8, 64, 14);
        player.getInventory().setItem(0, new ItemStack(Items.OAK_LOG, 64));
        builder.build("stone", new StaticSchematic(new BlockState[][][]{{{Blocks.STONE.defaultBlockState()}}}), new Vec3i(10, 66, 10));
        PathingCommand command = builder.onTick(false, true);
        assertFalse("says " + chat, builder.isPaused());
        assertNotNull("says " + chat, command.goal);
    }

    /**
     * The side of a lower slab has nothing up there, so that click never came. It walked from one place beside it to the
     * next for ever. Beside the other side the build wants air
     */
    @Test
    public void doesNotClickAnUpperSlabOnALowerOne() {
        set(settings.allowPlace, true);
        BlockState lower = Blocks.OAK_SLAB.defaultBlockState();
        BlockState upper = lower.setValue(SlabBlock.TYPE, SlabType.TOP);
        put(9, 66, 10, lower);
        put(9, 65, 10, Blocks.STONE);
        standAt(8, 64, 14);
        player.getInventory().setItem(0, new ItemStack(Items.OAK_SLAB, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        builder.build("slab", new StaticSchematic(new BlockState[][][]{{{lower}}, {{upper}}, {{Blocks.AIR.defaultBlockState()}}}), new Vec3i(9, 66, 10));
        PathingCommand command = builder.onTick(false, true);
        assertFalse("says " + chat, builder.isPaused());
        assertTrue("goes to " + command.goal, goesInto(command, 11, 67, 10));
        assertFalse("nothing to click on yet " + command.goal, command.goal.toString().contains("GoalBeside"));
        put(11, 66, 10, Blocks.DIRT);
        command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, command.goal.toString().contains("GoalBeside"));
        assertFalse("leaves the dirt until then " + command.goal, command.goal.toString().contains("GoalBreak"));
        put(11, 66, 10, Blocks.AIR);
        put(10, 66, 9, Blocks.OAK_FENCE); // has something up there
        command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, command.goal.toString().contains("GoalBeside"));
    }

    /**
     * It slid down before there was time to place anything, and climbed up again for ever
     */
    @Test
    public void placesFromALadder() {
        for (int y = 64; y < 67; y++) {
            put(10, y, 10, Blocks.STONE);
            put(11, y, 10, Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.EAST));
        }
        put(12, 65, 10, Blocks.STONE);
        standAt(11, 66, 10);
        player.inTheAir = true;
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        builder.build("stone", new StaticSchematic(new BlockState[][][]{{{Blocks.STONE.defaultBlockState()}}}), new Vec3i(12, 66, 10));
        PathingCommand command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, goesInto(command, 11, 66, 10));
        assertTrue("holds on", baritone.getInputOverrideHandler().isInputForcedDown(Input.SNEAK));
        player.sneaks = true;
        command = builder.onTick(false, true);
        assertEquals("places it", PathingCommandType.CANCEL_AND_SET_GOAL, command.commandType);
        assertTrue("and still holds on", baritone.getInputOverrideHandler().isInputForcedDown(Input.SNEAK));
    }

    // in the middle of still water, that many blocks deep
    private PathingCommand wantInAPond(int deep, BlockState state, Item item, BlockState beside) {
        for (int x = 9; x < 16; x++) {
            for (int z = 9; z < 16; z++) {
                for (int y = 63; y > 63 - deep; y--) {
                    put(x, y, z, Blocks.WATER);
                }
                put(x, 63 - deep, z, Blocks.STONE);
            }
        }
        put(11, 63, 12, beside);
        standAt(3, 64, 14);
        player.getInventory().setItem(0, new ItemStack(item, 64));
        builder.build("raft", new StaticSchematic(new BlockState[][][]{{{state}}}), new Vec3i(12, 63, 12));
        return builder.onTick(false, true);
    }

    /**
     * On the way to the place right above it we'd put it below our feet, and that made it a lower slab, or an upright log.
     * It was broken and placed like that again for ever
     */
    @Test
    public void placesWhatHasToBeTurnedFromBesideItInAPond() {
        BlockState stone = Blocks.STONE.defaultBlockState();
        for (BlockState state : new BlockState[]{upperSlab(), upperSlab().setValue(SlabBlock.WATERLOGGED, true), log(Direction.Axis.X)}) {
            for (BlockState beside : new BlockState[]{stone, upperSlab().setValue(SlabBlock.WATERLOGGED, true)}) {
                PathingCommand command = wantInAPond(1, state, state.getBlock().asItem(), beside);
                assertTrue(state + " goes to " + command.goal, goesInto(command, 13, 63, 12));
                assertFalse(state + " goes right above it", goesInto(command, 12, 64, 12));
            }
        }
        // we don't place anything while we swim
        PathingCommand command = wantInAPond(2, upperSlab(), Items.OAK_SLAB, stone);
        assertFalse("swims there", goesInto(command, 13, 63, 12));
        assertTrue("goes to " + command.goal, goesInto(command, 13, 64, 12));
    }

    @Test
    public void putsSomethingDownFirstWhereThereIsOnlyWater() {
        BlockState water = Blocks.WATER.defaultBlockState();
        wantInAPond(1, upperSlab(), Items.OAK_SLAB, water);
        assertTrue("with nothing to put there", builder.isPaused());
        assertSays("found no way to place them");
        set(settings.allowPlace, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        PathingCommand command = wantInAPond(1, upperSlab(), Items.OAK_SLAB, water);
        assertFalse("says " + chat, builder.isPaused());
        for (int[] beside : new int[][]{{11, 12}, {13, 12}, {12, 11}, {12, 13}}) {
            assertTrue("goes to " + command.goal, goesInto(command, beside[0], 64, beside[1]));
        }
        assertFalse("goes right above it", goesInto(command, 12, 64, 12));
    }

    /**
     * It works out where to stand for four of them a tick. It forgot them all again as long as it didn't know about the rest
     */
    @Test
    public void getsToTheEndOfManyThatCanNotBePlaced() {
        wantInAPond(3, upperSlab(), Items.OAK_STAIRS, Blocks.WATER.defaultBlockState());
        builder.build("floor", new FillSchematic(3, 1, 3, Blocks.OAK_STAIRS.defaultBlockState()), new Vec3i(11, 61, 11));
        PathingCommand command = null;
        for (int i = 0; i < 50 && !builder.isPaused() && (command == null || command.goal == null); i++) {
            command = builder.onTick(false, true);
        }
        assertTrue("does nothing, and says nothing", builder.isPaused() || command.goal != null);
    }

    /**
     * With no way in through what it has built itself it went in through the hill behind that
     */
    @Test
    public void digsUpNoHillBehindWhatItHasClosedItself() {
        BlockState stairs = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH).setValue(StairBlock.HALF, Half.TOP);
        BlockState chest = Blocks.CHEST.defaultBlockState(); // that stays
        set(settings.allowPlace, true);
        set(settings.allowBreak, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        player.getInventory().setItem(0, new ItemStack(Items.OAK_STAIRS, 64));
        player.getInventory().setItem(1, new ItemStack(Items.CHEST, 64));
        player.getInventory().setItem(2, new ItemStack(Items.DIRT, 64));
        for (int x = 8; x < 15; x++) {
            for (int y = 64; y < 69; y++) {
                put(x, y, 10, Blocks.STONE);
            }
        }
        BlockState[][][] plan = new BlockState[3][2][3];
        Arrays.stream(plan).flatMap(Arrays::stream).forEach(row -> Arrays.fill(row, chest));
        plan[1][1][0] = stairs;
        Vec3i at = new Vec3i(10, 64, 8);
        standAt(11, 64, 6);
        builder.build("chests", new StaticSchematic(plan), at);
        builder.onTick(false, true);
        place(plan, at);
        put(11, 64, 9, Blocks.AIR);
        for (int i = 0; i < 2000 && !builder.isPaused(); i++) {
            PathingCommand command = builder.onTick(false, true);
            for (int y = 63; y < 66 && command.goal != null; y++) {
                assertFalse("goes to " + command.goal, goesInto(command, 11, y, 10));
            }
            goTo(command.goal);
        }
        assertSays("Unable to do it");
    }

    /**
     * A click on the slab above it makes a double one of that
     */
    @Test
    public void putsSomethingBesideASlabUnderAnother() {
        BlockState[][][] plan = {{{upperSlab(), upperSlab()}}};
        set(settings.allowPlace, true);
        set(settings.allowBreak, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        player.getInventory().setItem(0, new ItemStack(Items.OAK_SLAB, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        put(10, 65, 10, upperSlab());
        standAt(7, 64, 10);
        builder.build("slabs", new StaticSchematic(plan), new Vec3i(10, 64, 10));
        PathingCommand command = builder.onTick(false, true);
        for (int i = 0; i < 100 && command.goal == null; i++) {
            command = builder.onTick(false, true);
        }
        assertNotNull("says " + chat, command.goal);
        assertTrue("goes to " + command.goal, goesInto(command, 9, 65, 10) || goesInto(command, 11, 65, 10) || goesInto(command, 10, 65, 9) || goesInto(command, 10, 65, 11));
    }

    /**
     * The side of the cube can also be seen from two further down, but not when that's in the ground
     */
    @Test
    public void digsNoPlaceToStandIntoTheGround() {
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                put(x, 62, z, Blocks.STONE);
            }
        }
        PathingCommand command = want(upperSlab(), Items.OAK_SLAB);
        assertTrue("goes to " + command.goal, goesInto(command, SIZE + 1, 64, 1));
        for (int y = 62; y < 64; y++) {
            assertFalse("digs to " + y, goesInto(command, SIZE + 1, y, 1) || goesInto(command, SIZE, y, 2) || goesInto(command, SIZE, y, 1));
        }
        put(SIZE, 63, 2, Blocks.AIR); // a ditch
        assertTrue("goes to " + command.goal, goesInto(builder.onTick(false, true), SIZE, 63, 2));
    }

    @Test
    public void digsNoPlaceToStandIntoAHill() {
        for (int[] beside : new int[][]{{SIZE + 1, 1}, {SIZE, 0}, {SIZE, 2}}) {
            for (int y = 64; y < 67; y++) {
                put(beside[0], y, beside[1], Blocks.DIRT);
            }
        }
        PathingCommand command = want(upperSlab(), Items.OAK_SLAB);
        assertTrue("looks in from the top of it, not " + command.goal, goesInto(command, SIZE, 67, 2));
        for (int y = 63; y < 67; y++) {
            assertFalse("digs to " + y, goesInto(command, SIZE + 1, y, 1) || goesInto(command, SIZE, y, 0) || goesInto(command, SIZE, y, 2));
        }
        put(SIZE, 66, 2, Blocks.AIR); // still no room for the head
        put(SIZE, 65, 2, Blocks.AIR);
        builder.resume();
        assertTrue("goes there", goesInto(builder.onTick(false, true), SIZE, 65, 2));
    }

    @Test
    public void digsItsWayIntoAClosedHoleWhenThatIsAllThereIsToDo() {
        for (int[] around : new int[][]{{SIZE + 1, 1}, {SIZE, 0}, {SIZE + 1, 2}, {SIZE, 3}}) {
            for (int y = 64; y < 67; y++) {
                put(around[0], y, around[1], Blocks.STONE);
            }
        }
        put(SIZE, 66, 1, Blocks.STONE);
        put(SIZE, 66, 2, Blocks.STONE);
        PathingCommand command = want(upperSlab(), Items.OAK_SLAB);
        assertTrue("goes to " + command.goal, goesInto(command, SIZE, 64, 2));
        assertFalse("digs beside it", goesInto(command, SIZE + 1, 64, 1) || goesInto(command, SIZE, 64, 0));
        standAt(SIZE, 64, 2);
        builder.resume();
        builder.onTick(false, true);
        assertFalse("says " + chat, builder.isPaused());
    }

    /**
     * Two of them were left high up on a tower. Each new one that he put down to climb up there on he took away again, as it was wrong too
     */
    @Test
    public void climbsForTheLastOfHisSteps() {
        set(settings.allowPlace, true);
        set(settings.allowBreak, true);
        gameType = GameType.SURVIVAL;
        for (int x = 4; x < 20; x++) {
            for (int z = 4; z < 20; z++) {
                put(x, 63, z, Blocks.STONE);
            }
        }
        BlockState[][][] tower = new BlockState[3][1][14];
        for (int y = 0; y < 14; y++) {
            tower[0][0][y] = Blocks.STONE.defaultBlockState();
            tower[1][0][y] = Blocks.AIR.defaultBlockState();
            tower[2][0][y] = Blocks.AIR.defaultBlockState();
        }
        Vec3i at = new Vec3i(10, 64, 9);
        place(tower, at);
        put(11, 76, 9, Blocks.DIRT);
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        standAt(8, 64, 12);
        builder.build("tower", new StaticSchematic(tower), at);
        for (int i = 0; i < 890; i++) {
            builder.onTick(false, true);
        }
        assertFalse("there may be a way", (Boolean) TestBaritone.get(BuilderProcess.class, builder, "takesFootingDown"));
        for (int i = 0; i < 30; i++) {
            builder.onTick(false, true);
        }
        assertTrue((Boolean) TestBaritone.get(BuilderProcess.class, builder, "takesFootingDown"));
        ((java.util.Map<BetterBlockPos, net.minecraft.world.level.block.Block>) TestBaritone.get(BuilderProcess.class, builder, "footing")).put(new BetterBlockPos(11, 64, 9), Blocks.DIRT);
        put(11, 64, 9, Blocks.DIRT);
        builder.onTick(false, true);
        assertTrue("goes on with that", (Boolean) TestBaritone.get(BuilderProcess.class, builder, "takesFootingDown"));
        ((java.util.Map<BetterBlockPos, net.minecraft.world.level.block.Block>) TestBaritone.get(BuilderProcess.class, builder, "leftFooting")).put(new BetterBlockPos(13, 64, 9), Blocks.DIRT);
        put(13, 64, 9, Blocks.DIRT);
        put(10, 65, 9, Blocks.AIR);
        ticks(3, i -> { });
        assertFalse("first what's missing", (Boolean) TestBaritone.get(BuilderProcess.class, builder, "takesFootingDown"));
        assertTrue("forgets the one it had left for now", ((java.util.Map<?, ?>) TestBaritone.get(BuilderProcess.class, builder, "footing")).containsKey(new BetterBlockPos(13, 64, 9)));
    }

    /**
     * For one inside a tower that he had closed he put up a pillar on the outside, took it down again, and did that six times
     */
    @Test
    @SuppressWarnings("unchecked")
    public void climbsOnlyOnceForOneItDoesNotGetTo() {
        set(settings.allowPlace, true);
        set(settings.allowBreak, true);
        gameType = GameType.SURVIVAL;
        for (int x = 4; x < 20; x++) {
            for (int z = 4; z < 20; z++) {
                put(x, 63, z, Blocks.STONE);
            }
        }
        BlockState[][][] tower = new BlockState[3][1][14];
        for (int y = 0; y < 14; y++) {
            tower[0][0][y] = Blocks.STONE.defaultBlockState();
            tower[1][0][y] = Blocks.AIR.defaultBlockState();
            tower[2][0][y] = Blocks.AIR.defaultBlockState();
        }
        Vec3i at = new Vec3i(10, 64, 9);
        place(tower, at);
        put(11, 76, 9, Blocks.DIRT);
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        standAt(8, 64, 12);
        builder.build("tower", new StaticSchematic(tower), at);
        ticks(3, i -> { });
        TestBaritone.set(BuilderProcess.class, builder, "climbsForTheLast", true);
        builder.onTick(false, true);
        int times = 0;
        for (int i = 0; i < 40 && (Boolean) TestBaritone.get(BuilderProcess.class, builder, "climbsForTheLast"); i++) {
            builder.onTick(true, true);
            if ((Boolean) TestBaritone.get(BuilderProcess.class, builder, "climbsToFooting") && (Boolean) TestBaritone.get(BuilderProcess.class, builder, "takesFootingDown")) {
                times++;
                put(11, 64, 9, Blocks.DIRT);
                builder.onFooting(new BetterBlockPos(11, 64, 9));
                builder.onTick(false, true);
                builder.onTick(true, true); // from up there it isn't within reach either
                builder.onTick(false, true);
                put(11, 64, 9, Blocks.AIR);
                builder.forgetLostFooting();
            }
        }
        assertEquals("climbs for it", 1, times);
        assertFalse("for ever", (Boolean) TestBaritone.get(BuilderProcess.class, builder, "climbsForTheLast"));
    }

    /**
     * For the last one on the rim of a tower he put down a step, took it away as the nearer wrong one, and did that again a few blocks further on
     */
    @Test
    public void climbsForTheLastOneOnceItHasTakenAwayThreeNewOnes() {
        set(settings.allowPlace, true);
        set(settings.allowBreak, true);
        gameType = GameType.SURVIVAL;
        for (int x = 4; x < 20; x++) {
            for (int z = 4; z < 20; z++) {
                put(x, 63, z, Blocks.STONE);
            }
        }
        BlockState[][][] tower = new BlockState[3][1][14];
        for (int y = 0; y < 14; y++) {
            tower[0][0][y] = Blocks.STONE.defaultBlockState();
            tower[1][0][y] = Blocks.AIR.defaultBlockState();
            tower[2][0][y] = Blocks.AIR.defaultBlockState();
        }
        Vec3i at = new Vec3i(10, 64, 9);
        place(tower, at);
        put(11, 76, 9, Blocks.DIRT);
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        standAt(6, 64, 14); // it sees them from there, and doesn't get at them
        builder.build("tower", new StaticSchematic(tower), at);
        ticks(3, i -> { });
        for (int times = 0; times < 3; times++) {
            assertFalse("may just have been in its way", (Boolean) TestBaritone.get(BuilderProcess.class, builder, "takesFootingDown"));
            put(11, 64 + times, 9, Blocks.DIRT);
            ticks(3, i -> { });
            put(11, 64 + times, 9, Blocks.AIR);
            ticks(3, i -> { });
        }
        assertTrue("does it for ever", (Boolean) TestBaritone.get(BuilderProcess.class, builder, "takesFootingDown"));
    }

    /**
     * There were two ways to the last brick of a wall, and up on the first step to one of them the other was the shorter one
     */
    @Test
    public void opensAWayInWhenItHasGoneRoundTheLastOneForLongEnough() {
        set(settings.allowPlace, true);
        BlockState[][][] block = new BlockState[3][3][3];
        for (int i = 0; i < 27; i++) {
            block[i / 9][i / 3 % 3][i % 3] = Blocks.STONE.defaultBlockState();
            put(10 + i / 9, 64 + i % 3, 8 + i / 3 % 3, Blocks.STONE);
        }
        put(11, 65, 9, Blocks.AIR);
        put(12, 65, 9, Blocks.AIR); // with something all around it that goes at once
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        builder.build("block", new StaticSchematic(block), new Vec3i(10, 64, 8));
        LongOpenHashSet ours = (LongOpenHashSet) TestBaritone.get(BuilderProcess.class, builder, "ours");
        for (int i = 0; i < 27; i++) {
            ours.add(BetterBlockPos.longHash(10 + i / 9, 64 + i % 3, 8 + i / 3 % 3));
        }
        for (int i = 0; i < 1250; i++) {
            builder.onTick(false, true);
        }
        assertNull("there may be a way", TestBaritone.get(BuilderProcess.class, builder, "wayIn"));
        for (int i = 0; i < 30; i++) {
            builder.onTick(false, true);
        }
        assertNotNull("goes round it for ever " + chat, TestBaritone.get(BuilderProcess.class, builder, "wayIn"));
    }

    /**
     * The same between the floor inside and a walkway outside, with a fence on that. A keep stopped with two of those
     */
    @Test
    public void opensAWayInToABrickBetweenAFloorAndAWalkway() {
        set(settings.allowPlace, true);
        gameType = GameType.SURVIVAL;
        BlockState[][][] keep = new BlockState[8][9][7];
        for (int x = 0; x < 8; x++) {
            for (int z = 0; z < 9; z++) {
                for (int y = 0; y < 7; y++) {
                    keep[x][z][y] = (x == 1 ? Blocks.STONE_BRICKS : y == 2 ? Blocks.SPRUCE_PLANKS : x == 0 && y == 3 ? Blocks.SPRUCE_FENCE : Blocks.AIR).defaultBlockState();
                }
            }
        }
        Vec3i at = new Vec3i(4, 64, 4);
        place(keep, at);
        put(5, 66, 8, Blocks.AIR);
        player.getInventory().setItem(0, new ItemStack(Items.STONE_BRICKS, 64));
        player.getInventory().setItem(1, new ItemStack(Items.COBBLESTONE, 64));
        player.getInventory().setItem(2, new ItemStack(Items.SPRUCE_PLANKS, 64));
        player.getInventory().setItem(3, new ItemStack(Items.SPRUCE_FENCE, 64));
        standAt(9, 67, 8);
        builder.build("keep", new StaticSchematic(keep), at);
        LongOpenHashSet ours = (LongOpenHashSet) TestBaritone.get(BuilderProcess.class, builder, "ours");
        for (int x = 0; x < 8; x++) {
            for (int z = 0; z < 9; z++) {
                for (int y = 0; y < 7; y++) {
                    ours.add(BetterBlockPos.longHash(4 + x, 64 + y, 4 + z));
                }
            }
        }
        for (int i = 0; i < 1300 && TestBaritone.get(BuilderProcess.class, builder, "wayIn") == null; i++) {
            builder.onTick(false, true);
        }
        assertNotNull("goes round it for ever " + chat, TestBaritone.get(BuilderProcess.class, builder, "wayIn"));
    }

    /**
     * He has dug his way in through the wall and the lid, and is half through. If it went on it would be in the water, fill in
     * what is above that, and have to break the next wall to get back down
     */
    @Test
    public void stopsInTheWallBeforeTheWaterThatItFillsIn() {
        for (int x = 10; x < 13; x++) {
            for (int y = 64; y < 67; y++) {
                for (int z = 10; z < 13; z++) {
                    put(x, y, z, Blocks.OAK_PLANKS);
                }
            }
        }
        put(11, 64, 11, Blocks.WATER);
        put(11, 65, 11, Blocks.WATER);
        put(11, 66, 11, Blocks.AIR);
        put(11, 66, 10, Blocks.AIR);
        player.getInventory().setItem(0, new ItemStack(Items.OAK_PLANKS, 64));
        builder.build("block", new FillSchematic(3, 3, 3, Blocks.OAK_PLANKS.defaultBlockState()), new Vec3i(10, 64, 10));
        sneakAt(11.5, 66, 10.9);
        PathingCommand command = builder.onTick(false, false); // in the middle of a step
        assertNotNull(command.goal);
        assertTrue("stays down there, at " + command.goal, goesInto(command, 11, 67, 10)); // up again, and this one goes back in below us
    }

    // sneaking, as we do to place something
    private void sneakAt(double x, double y, double z) {
        TestBaritone.set(Entity.class, player, "position", new Vec3(x, y, z));
        feet = new BetterBlockPos((int) x, (int) y, (int) z);
        world.body = new AABB(x - 0.3, y, z - 0.3, x + 0.3, y + 1.5, z + 0.3);
        TestBaritone.set(Entity.class, player, "bb", world.body);
    }

    /**
     * It just fits there, and then we'd have to go on bent
     */
    @Test
    public void putsNoSlabWhereItsHeadGoes() {
        put(10, 65, 9, Blocks.STONE);
        player.getInventory().setItem(0, new ItemStack(Items.OAK_SLAB, 64));
        builder.build("ceiling", new StaticSchematic(new BlockState[][][]{{{upperSlab()}}}), new Vec3i(10, 65, 10));
        sneakAt(10.5, 64, 10.5);
        PathingCommand command = builder.onTick(false, true);
        assertFalse("over its head", baritone.getInputOverrideHandler().isInputForcedDown(Input.SNEAK));
        assertTrue("goes to " + command.goal, goesInto(command, 11, 64, 10));
        assertFalse("stays there", goesInto(command, 10, 64, 10));
        sneakAt(11.2, 64, 10.5); // the edge of it is still above us
        builder.onTick(false, true);
        assertFalse("over the edge", baritone.getInputOverrideHandler().isInputForcedDown(Input.SNEAK));
        sneakAt(11.5, 64, 10.5);
        command = builder.onTick(false, true);
        assertEquals("places it from here", null, command.goal);
        assertTrue(baritone.getInputOverrideHandler().isInputForcedDown(Input.SNEAK));
    }

    /**
     * How often a tick looks at one block of the wall, with a furnace to put on that much of the floor of a closed room
     */
    private int looksAtTheWall(int length) {
        BlockState[][][] room = new BlockState[7][7][5];
        for (int x = 0; x < 7; x++) {
            for (int y = 0; y < 5; y++) {
                for (int z = 0; z < 7; z++) {
                    boolean inside = x > 0 && x < 6 && y > 0 && y < 4 && z > 0 && z < 6;
                    put(8 + x, 64 + y, 8 + z, inside ? Blocks.AIR : Blocks.STONE);
                    room[x][z][y] = (!inside ? Blocks.STONE : y == 1 && z <= length ? Blocks.FURNACE : Blocks.AIR).defaultBlockState();
                }
            }
        }
        int[] looks = new int[1];
        standAt(3, 64, 14);
        player.getInventory().setItem(0, new ItemStack(Items.FURNACE, 64));
        builder.build("room", new StaticSchematic(room) {
            @Override
            public BlockState desiredState(int x, int y, int z, BlockState current, List<BlockState> approxPlaceable) {
                if (x == 0 && y == 1 && z == 3) {
                    looks[0]++;
                }
                return super.desiredState(x, y, z, current, approxPlaceable);
            }
        }, new Vec3i(8, 64, 8));
        PathingCommand command = builder.onTick(false, true);
        assertNotNull("says " + chat, command.goal);
        return looks[0];
    }

    /**
     * It looked through all of the room again for every place in there, on every tick
     */
    @Test
    public void looksThroughAClosedRoomOnlyOnce() {
        int looks = looksAtTheWall(1);
        assertTrue(looks + " looks", looks > 0);
        assertTrue(looksAtTheWall(5) + " looks instead of " + looks, looksAtTheWall(5) <= 2 * looks);
    }

    // the cube with a room in it, and we're in there, below what we've broken on the way in
    private void getInThroughTheRoof(boolean door) {
        for (int x = 2; x < (door ? SIZE : 6); x++) {
            for (int z = x < 6 ? 2 : 3; z < (x < 6 ? 6 : 4); z++) {
                put(x, 69, z, Blocks.AIR);
                put(x, 70, z, Blocks.AIR);
            }
        }
        BlockState[][][] house = new BlockState[SIZE][SIZE][SIZE];
        for (int x = 0; x < SIZE; x++) {
            for (int y = 0; y < SIZE; y++) {
                for (int z = 0; z < SIZE; z++) {
                    house[x][z][y] = world.getBlockState(new BlockPos(x, 64 + y, z));
                }
            }
        }
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        standAt(3, 69, 3);
        put(5, 71, 5, Blocks.AIR); // or it would be done in between
        builder.build("house", new StaticSchematic(house), new Vec3i(0, 64, 0));
        builder.onTick(false, true);
        put(3, 71, 3, Blocks.AIR);
        builder.onTick(false, true);
        put(5, 71, 5, Blocks.STONE);
    }

    /**
     * From below the last hole in the roof of a house without a door it closed that, and stayed in there
     */
    @Test
    public void closesTheLastHoleFromOutside() {
        getInThroughTheRoof(false);
        PathingCommand command = null;
        for (int i = 0; i < 20; i++) {
            command = builder.onTick(false, true);
            assertNotNull("closes it from in there", command.goal);
        }
        for (int x = 2; x < 6; x++) {
            assertFalse("stays in there", goesInto(command, x, 69, 3));
        }
        assertTrue("goes to " + command.goal, goesInto(command, 3, 72, 2) || goesInto(command, 3, 72, 3));
        BuilderProcess.BuilderCalculationContext bcc = (BuilderProcess.BuilderCalculationContext) ((PathingCommandContext) command).desiredCalcContext;
        assertEquals("under the wall", ActionCosts.COST_INF, bcc.breakCostMultiplierAt(3, 63, 3, Blocks.STONE.defaultBlockState()), 0);
        assertTrue("may go out through the wall", mayBreak(command, 1, 69, 3));
        for (int i = 0; i < 8 && command.goal != null; i++) {
            command = builder.onTick(true, true);
        }
        assertNull("with no other way it's from in there", command.goal);
        assertFalse(builder.isPaused());
    }

    /**
     * Once there had been no other way for one of them he closed them all from inside. In a tower without a door he had come
     * in for a step, closed the wall behind him, and left the next step in there to get out
     */
    @Test
    public void closesTheNextHoleFromOutsideAgain() {
        getInThroughTheRoof(false);
        put(5, 69, 5, Blocks.DIRT);
        builder.onTick(false, true);
        TestBaritone.set(BuilderProcess.class, builder, "mayShutIn", true);
        builder.onTick(false, true);
        put(5, 69, 5, Blocks.AIR);
        for (int i = 0; i < 10; i++) {
            assertNotNull("closes it from in there", builder.onTick(false, true).goal);
        }
    }

    /**
     * Up under the roof of a tower he put in the last block of the floor. All was done but what he had climbed on, and that
     * stood outside
     */
    @Test
    public void getsOutOfWhatHeHasClosedForWhatHeHasClimbedOn() {
        getInThroughTheRoof(false);
        BetterBlockPos outside = new BetterBlockPos(12, 64, 12);
        put(outside.x, outside.y, outside.z, Blocks.DIRT);
        builder.onFooting(outside);
        ((LongOpenHashSet) TestBaritone.get(BuilderProcess.class, builder, "ours")).add(BetterBlockPos.longHash(1, 69, 3));
        put(3, 71, 3, Blocks.STONE);
        PathingCommand command = null;
        for (int i = 0; i < 5; i++) {
            command = builder.onTick(false, true);
        }
        assertTrue("goes to " + goalOf(command), goalOf(command).contains("x=12,y=64,z=12"));
        assertFalse("there may be a door", walksThrough(command, 1, 69, 3));
        command = builder.onTick(true, true);
        assertTrue("goes to " + goalOf(command), goalOf(command).contains("x=12,y=64,z=12"));
        assertTrue(walksThrough(command, 1, 69, 3));
        assertFalse("he hasn't placed that", walksThrough(command, 0, 69, 3));
        put(1, 69, 3, Blocks.AIR); // half way out. the wall may be thicker than that
        command = builder.onTick(false, true);
        assertTrue("goes on to " + goalOf(command), goalOf(command).contains("x=12,y=64,z=12"));
        assertTrue(walksThrough(command, 1, 69, 3));
        standAt(14, 64, 12);
        command = builder.onTick(false, true);
        assertFalse("closes it from outside, not " + goalOf(command), goalOf(command).contains("x=12,y=64,z=12"));
    }

    private static boolean walksThrough(PathingCommand command, int x, int y, int z) {
        return ((PathingCommandContext) command).desiredCalcContext.breakCostMultiplierAt(x, y, z, Blocks.STONE.defaultBlockState()) < ActionCosts.COST_INF;
    }

    /**
     * It broke a block of the wall, and closed that before it was in there, for a minute
     */
    @Test
    public void keepsTheWallOpenUntilItIsDoneInThere() {
        for (int y = 69; y < 71; y++) {
            for (int x = 2; x < 6; x++) {
                for (int z = 2; z < 6; z++) {
                    put(x, y, z, Blocks.AIR);
                }
            }
        }
        BlockState[][][] house = new BlockState[SIZE][SIZE][SIZE];
        for (int x = 0; x < SIZE; x++) {
            for (int y = 0; y < SIZE; y++) {
                for (int z = 0; z < SIZE; z++) {
                    house[x][z][y] = world.getBlockState(new BlockPos(x, 64 + y, z));
                }
            }
        }
        house[2][2][5] = Blocks.FURNACE.defaultBlockState().setValue(FurnaceBlock.FACING, Direction.SOUTH);
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        player.getInventory().setItem(1, new ItemStack(Items.FURNACE, 1));
        standAt(3, 72, 3);
        builder.build("house", new StaticSchematic(house), new Vec3i(0, 64, 0));
        PathingCommand command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, goesInto(command, 2, 69, 3));
        put(3, 71, 4, Blocks.AIR); // the way in
        for (int i = 0; i < 10; i++) {
            command = builder.onTick(false, true);
            assertNotNull("closes it again", command.goal);
        }
        assertTrue("goes to " + command.goal, goesInto(command, 2, 69, 3));
        assertFalse("waits to close it", goesInto(command, 3, 72, 3));
    }

    @Test
    public void closesTheHoleAboveItWhenThereIsADoor() {
        getInThroughTheRoof(true);
        PathingCommand command = builder.onTick(false, true);
        for (int i = 0; i < 8 && command.goal != null; i++) {
            command = builder.onTick(false, true);
        }
        assertNull("places it from here", command.goal);
    }

    // a hole in the cube, with only that one missing at the bottom of it
    private PathingCommand atTheBottom(BlockState state, Item item, int deep) {
        for (int y = 72 - deep; y < 72; y++) {
            put(3, y, 3, Blocks.AIR);
        }
        player.getInventory().setItem(0, new ItemStack(item, 64));
        builder.build("bottom", new StaticSchematic(new BlockState[][][]{{{state}}}), new Vec3i(3, 72 - deep, 3));
        PathingCommand command = builder.onTick(false, true);
        assertFalse("says " + chat, builder.isPaused());
        assertNotNull("goes nowhere", command.goal);
        return command;
    }

    /**
     * It dug up the ground beside it, though it only takes a look over the edge
     */
    @Test
    public void looksOverTheEdgeOfADeepHole() {
        for (int deep = 2; deep <= 3; deep++) {
            for (BlockState state : new BlockState[]{Blocks.TORCH.defaultBlockState(), Blocks.FURNACE.defaultBlockState()}) {
                PathingCommand command = atTheBottom(state, state.getBlock().asItem(), deep);
                assertTrue(deep + " deep, goes to " + command.goal, goesInto(command, 3, 72, 2) || goesInto(command, 3, 72, 4) || goesInto(command, 2, 72, 3) || goesInto(command, 4, 72, 3));
                for (int y = 72 - deep; y < 72; y++) {
                    assertFalse("digs to " + y, goesInto(command, 3, y, 2) || goesInto(command, 3, y, 4) || goesInto(command, 2, y, 3) || goesInto(command, 4, y, 3));
                }
            }
        }
    }

    @Test
    public void stepsUpToTheEdgeToLookIn() {
        atTheBottom(Blocks.TORCH.defaultBlockState(), Items.TORCH, 3);
        standAt(3, 72, 2);
        PathingCommand command = null;
        for (int i = 0; i < 6 && !baritone.getInputOverrideHandler().isInputForcedDown(Input.MOVE_FORWARD); i++) {
            command = builder.onTick(false, true);
        }
        assertTrue("stays in the middle, " + command.goal, baritone.getInputOverrideHandler().isInputForcedDown(Input.MOVE_FORWARD));
        assertTrue("over the edge", baritone.getInputOverrideHandler().isInputForcedDown(Input.SNEAK));
        TestBaritone.set(Entity.class, player, "position", new Vec3(3.5, 72, 2.8));
        TestBaritone.set(Entity.class, player, "bb", new AABB(3.2, 72, 2.5, 3.8, 73.8, 3.1));
        player.zo = 2.8;
        command = builder.onTick(false, true);
        assertNull("places it from there", command.goal);
    }

    /**
     * It paused at once. It takes room beside it, and only on the side where it turns out the right way round
     */
    @Test
    public void digsDownBesideWhatHasToBeTurnedInADeepHole() {
        PathingCommand command = atTheBottom(Blocks.FURNACE.defaultBlockState().setValue(FurnaceBlock.FACING, Direction.NORTH), Items.FURNACE, 5);
        assertTrue("goes to " + command.goal, goesInto(command, 3, 67, 2));
        assertFalse("from behind it", goesInto(command, 3, 67, 4) || goesInto(command, 2, 67, 3) || goesInto(command, 4, 67, 3));
        set(settings.allowBreak, false);
        builder.resume();
        for (int i = 0; i < 5; i++) {
            builder.onTick(false, true);
        }
        assertTrue("may not dig", builder.isPaused());
        assertSays("found no way to place them");
    }

    // from far away, with only that one missing
    private void goesForACarpet(int x, int y, int z) {
        chat.clear();
        player.getInventory().setItem(0, new ItemStack(Blocks.CARPET.red(), 64));
        builder.build("carpet", new FillSchematic(1, 1, 1, Blocks.CARPET.red().defaultBlockState()), new Vec3i(x, y, z));
        PathingCommand command = builder.onTick(false, true);
        assertFalse("says " + chat, builder.isPaused());
        assertNotNull("goes nowhere", command.goal);
    }

    /**
     * There's no room for us right beside those, but it doesn't take that to place a carpet
     */
    @Test
    public void placesACarpetWhereThereIsNoRoomBesideIt() {
        goesForACarpet(3, 64, SIZE + 1); // on the ground
        put(3, 65, 7, Blocks.AIR);
        put(3, 65, 6, Blocks.AIR);
        goesForACarpet(3, 65, 6); // at the back of a niche
        put(3, 71, 3, Blocks.AIR);
        put(3, 70, 3, Blocks.AIR);
        goesForACarpet(3, 70, 3); // at the bottom of a hole
    }

    @Test
    public void placesACarpetInAClosedRoom() {
        for (int x = 2; x < 6; x++) {
            for (int z = 2; z < 6; z++) {
                put(x, 65, z, Blocks.AIR);
                put(x, 66, z, Blocks.AIR);
            }
        }
        goesForACarpet(3, 65, 3);
    }

    /**
     * As near as it gets, and still no way to click on it
     */
    @Test
    public void doesNotStandAroundForEverWhereItCanNotPlaceACarpet() {
        put(3, 71, 3, Blocks.AIR);
        put(3, 70, 3, Blocks.AIR);
        goesForACarpet(3, 70, 3);
        reach = 2; // sees nothing of it from up there, and nothing from in there either
        for (int[] at : new int[][]{{3, 72, 2}, {3, 72, 4}, {2, 72, 3}, {4, 72, 3}, {4, 70, 3}}) {
            standAt(at[0], at[1], at[2]);
            for (int i = 0; i < 40 && !builder.isPaused(); i++) {
                builder.onTick(false, true);
            }
        }
        assertTrue(builder.isPaused());
        assertSays("found no way to place them");
    }

    /**
     * There was room beside it, and nothing came of that. Then it doesn't start to dig there as well
     */
    @Test
    public void digsForNoCarpetWhereThereWasRoom() {
        for (int y = 70; y < 72; y++) {
            put(3, y, 3, Blocks.AIR);
            put(4, y, 3, Blocks.AIR);
        }
        goesForACarpet(3, 70, 3);
        standAt(4, 70, 3);
        reach = 0.1; // sees nothing of it
        for (int i = 0; i < 15; i++) {
            builder.onTick(false, true);
        }
        assertFalse("there's still the place one up", builder.isPaused());
        put(4, 72, 3, Blocks.STONE);
        builder.onTick(false, true);
        assertTrue(builder.isPaused());
    }

    /**
     * We'd come up there, sink again and never have placed it
     */
    @Test
    public void doesNotPlaceAnythingFromDeepWater() {
        for (int x = SIZE; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                put(x, 61, z, Blocks.STONE);
                put(x, 62, z, Blocks.WATER);
                put(x, 63, z, Blocks.WATER);
            }
        }
        PathingCommand command = want(upperSlab(), Items.OAK_SLAB);
        assertTrue("goes to " + command.goal, goesInto(command, SIZE + 1, 64, 1)); // with something under our feet
        assertFalse("swims to " + command.goal, goesInto(command, SIZE + 1, 63, 1) || goesInto(command, SIZE, 63, 2));
        for (Block grows : new Block[]{Blocks.KELP_PLANT, Blocks.SEAGRASS, Blocks.TUBE_CORAL_FAN}) {
            for (int x = SIZE; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    put(x, 62, z, grows);
                }
            }
            command = builder.onTick(false, true);
            assertFalse("swims above " + grows + " to " + command.goal, goesInto(command, SIZE + 1, 63, 1) || goesInto(command, SIZE, 63, 2));
        }
        for (int x = SIZE; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                put(x, 62, z, Blocks.STONE);
            }
        }
        command = builder.onTick(false, true);
        assertTrue("one deep we stand in, goes to " + command.goal, goesInto(command, SIZE + 1, 63, 1));
    }

    /**
     * One closed room for all of them, not once more for each of them and each side
     */
    @Test
    public void goesOverAClosedRoomOnce() {
        for (int x = 1; x < 7; x++) {
            for (int z = 1; z < 7; z++) {
                put(x, 65, z, Blocks.AIR);
                put(x, 66, z, Blocks.AIR);
            }
        }
        int[] asked = {0};
        player.getInventory().setItem(0, new ItemStack(Items.OAK_SLAB, 64));
        builder.build("slabs", new FillSchematic(SIZE, SIZE, SIZE, Blocks.STONE.defaultBlockState()) {
            @Override
            public BlockState desiredState(int x, int y, int z, BlockState current, List<BlockState> approxPlaceable) {
                asked[0]++;
                return x > 0 && x < 7 && z > 0 && z < 7 && y > 0 && y < 3 ? y == 2 ? upperSlab() : Blocks.AIR.defaultBlockState() : super.desiredState(x, y, z, current, approxPlaceable);
            }
        }, new Vec3i(0, 64, 0));
        builder.onTick(false, true);
        assertTrue("asked " + asked[0] + " times", asked[0] < 10000);
    }

    /**
     * What we've put there only to climb on stays until we've clicked on it. If it didn't, we'd get down for that, take it
     * away, find nothing to click on, climb up there and so on for ever
     */
    @Test
    public void keepsWhatItClimbedOnUntilItHasClickedOnIt() {
        BlockState furnace = Blocks.FURNACE.defaultBlockState(); // faces the way it would from here
        player.getInventory().setItem(0, new ItemStack(Items.FURNACE, 64));
        builder.build("furnace", new StaticSchematic(new BlockState[][][]{{{Blocks.AIR.defaultBlockState(), furnace}}}), new Vec3i(11, 64, 11));
        PathingCommand command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, goesInto(command, 11, 66, 11));
        put(11, 64, 11, Blocks.DIRT);
        standAt(11, 64, 9);
        lookingAt = new BlockPos(11, 64, 11);
        for (int i = 0; i < 5; i++) {
            command = builder.onTick(false, true);
            assertFalse("takes it away", clicks());
        }
        put(11, 65, 11, furnace);
        builder.onTick(false, true);
        for (int i = 0; i < 5 && !clicks(); i++) {
            builder.onTick(false, true);
        }
        assertTrue("and then it does", clicks());
    }

    /**
     * Something above and around a hole, and the way to it leads through the ground
     */
    @Test
    public void placesTheLowerOneFirst() {
        put(SIZE + 1, 64, 1, Blocks.STONE);
        put(SIZE + 1, 65, 1, Blocks.STONE);
        for (int y = 64; y < 66; y++) {
            put(SIZE + 2, y, 1, Blocks.STONE);
        }
        BlockState stone = Blocks.STONE.defaultBlockState();
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        builder.build("wall", new StaticSchematic(new BlockState[][][]{{{stone, stone}}}), new Vec3i(SIZE, 64, 1));
        builder.onTick(false, true);
        standAt(SIZE + 2, 66, 1); // from here only the upper one can be seen
        PathingCommand command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, command.commandType == PathingCommandType.FORCE_REVALIDATE_GOAL_AND_PATH);
        put(SIZE, 64, 1, Blocks.STONE);
        builder.onTick(false, true);
        assertEquals("places the upper one then", PathingCommandType.CANCEL_AND_SET_GOAL, builder.onTick(false, true).commandType);
    }

    // from the ground, with one missing in the middle of the first layer
    private PathingCommand fillsTheSecondLayer(Block block) {
        for (int x = 0; x < SIZE; x++) {
            for (int z = 0; z < SIZE; z++) {
                put(x, 64, z, x == 1 && z == 1 ? Blocks.AIR : block);
                put(x, 65, z, Blocks.AIR);
                put(x, 66, z, Blocks.AIR);
            }
        }
        player.getInventory().setItem(0, new ItemStack(block, 64));
        builder.build("fill", new FillSchematic(SIZE, 2, SIZE, block.defaultBlockState()), new Vec3i(0, 64, 0));
        builder.onTick(false, true);
        standAt(SIZE, 64, 1); // from here we see on top of the first layer
        return builder.onTick(false, true);
    }

    /**
     * #sel fill takes a furnace whichever way it faces. With those around it placed from the ground, the only way to the
     * ones in the middle leads through the ground
     */
    @Test
    public void doesNotCloseOffTheMiddleOfAFill() {
        PathingCommand command = fillsTheSecondLayer(Blocks.FURNACE);
        assertEquals("goes up first", PathingCommandType.FORCE_REVALIDATE_GOAL_AND_PATH, command.commandType);
        assertTrue("goes to " + command.goal, goesInto(command, 1, 65, 1));
    }

    @Test
    public void fillsFromTheGroundWhatItCanNotStandOn() {
        assertEquals(PathingCommandType.CANCEL_AND_SET_GOAL, fillsTheSecondLayer(Blocks.ANVIL).commandType);
    }

    // what it clicks on

    // in the cube, right in front of us and under the crosshair
    private PathingCommand standInFrontOf(Block block) {
        put(SIZE - 1, 64, 1, block);
        lookingAt = new BlockPos(SIZE - 1, 64, 1);
        standAt(SIZE, 64, 1);
        return start();
    }

    private void assertLeavesAlone(Block block) {
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64)); // so not for want of something to put there
        standInFrontOf(block);
        assertFalse("clicks on it", clicks());
        assertTrue(builder.isPaused());
        assertSays("Not allowed or unable to break");
        assertSays("1x " + block.defaultBlockState());
        builder.resume();
        builder.onTick(false, true);
        assertFalse("clicks on it later", clicks());
    }

    @Test
    public void breaksWhatIsWrong() {
        assertEquals(null, standInFrontOf(Blocks.DIRT).goal);
        assertTrue(clicks());
        assertFalse(builder.isPaused());
    }

    @Test
    public void breaksWhatBreaksAtOnce() {
        standInFrontOf(Blocks.HONEY_BLOCK);
        assertTrue(clicks());
    }

    @Test
    public void grassMakesWayForWhatWeHave() {
        set(settings.allowBreak, false);
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        standInFrontOf(Blocks.SHORT_GRASS);
        assertTrue(clicks());
    }

    @Test
    public void doesNotClickWithoutAllowBreak() {
        set(settings.allowBreak, false);
        assertLeavesAlone(Blocks.DIRT);
    }

    @Test
    public void allowBreakAnywayIsHeeded() {
        set(settings.allowBreak, false);
        set(settings.allowBreakAnyway, Collections.singletonList(Blocks.DIRT));
        standInFrontOf(Blocks.DIRT);
        assertTrue(clicks());
    }

    @Test
    public void doesNotClickOnWhatIsNotToBeBroken() {
        set(settings.blocksToDisallowBreaking, Collections.singletonList(Blocks.OAK_PLANKS));
        assertLeavesAlone(Blocks.OAK_PLANKS);
    }

    @Test
    public void doesNotClickOnBedrock() {
        assertLeavesAlone(Blocks.BEDROCK);
    }

    @Test
    public void goesOnWithTheRestNextToWhatStays() {
        put(0, 65, 1, Blocks.DIRT); // out of reach
        PathingCommand command = standInFrontOf(Blocks.BEDROCK);
        assertFalse(clicks());
        assertNotNull(command.goal);
        assertFalse("not to the bedrock, but to " + command.goal, command.goal.isInGoal(SIZE, 64, 1));
    }

    // what the search for a path may break

    // #sel replace dirt glass, over a row of stone, stone, dirt, stone, glass
    private BuilderProcess.BuilderCalculationContext replace() {
        return replace(Blocks.STONE);
    }

    private BuilderProcess.BuilderCalculationContext replace(Block second) {
        put(4, 64, 12, Blocks.STONE);
        put(5, 64, 12, second);
        put(6, 64, 12, Blocks.DIRT);
        put(7, 64, 12, Blocks.STONE);
        put(8, 64, 12, Blocks.GLASS);
        player.getInventory().setItem(0, new ItemStack(Items.GLASS, 64));
        CompositeSchematic composite = new CompositeSchematic(0, 0, 0);
        composite.put(new ReplaceSchematic(new FillSchematic(5, 1, 1, new BlockOptionalMeta(Blocks.GLASS)), new BlockOptionalMetaLookup(Blocks.DIRT)), 0, 0, 0);
        builder.buildInPlace("Fill", composite, new Vec3i(4, 64, 12));
        PathingCommand command = builder.onTick(false, true);
        assertNotNull(command.goal);
        return (BuilderProcess.BuilderCalculationContext) ((PathingCommandContext) command).desiredCalcContext;
    }

    private void assertKeepsTheRest() {
        BuilderProcess.BuilderCalculationContext bcc = replace();
        for (int x : new int[]{4, 5, 7}) {
            assertEquals("at " + x, ActionCosts.COST_INF, bcc.breakCostMultiplierAt(x, 64, 12, Blocks.STONE.defaultBlockState()), 0);
        }
        assertEquals("what's done", ActionCosts.COST_INF, bcc.breakCostMultiplierAt(8, 64, 12, Blocks.GLASS.defaultBlockState()), 0);
        assertTrue(bcc.breakCostMultiplierAt(6, 64, 12, Blocks.DIRT.defaultBlockState()) < ActionCosts.COST_INF);
        // right next to it on every side is none of its business
        for (int[] pos : new int[][]{{3, 64, 12}, {9, 64, 12}, {5, 63, 12}, {5, 65, 12}, {5, 64, 11}, {5, 64, 13}}) {
            assertTrue("at " + pos[0] + " " + pos[1] + " " + pos[2], bcc.breakCostMultiplierAt(pos[0], pos[1], pos[2], Blocks.STONE.defaultBlockState()) < ActionCosts.COST_INF);
        }
    }

    // whether the way may go through that one, which is part of the cube and as it should be
    private boolean mayBreak(PathingCommand command, int x, int y, int z) {
        return ((BuilderProcess.BuilderCalculationContext) ((PathingCommandContext) command).desiredCalcContext).breakCostMultiplierAt(x, y, z, Blocks.STONE.defaultBlockState()) < ActionCosts.COST_INF;
    }

    // it was right, then we got through there, and then we've placed it again
    private PathingCommand getThroughAndClose(int x, int y, int z) {
        put(x, y, z, Blocks.AIR);
        builder.onTick(false, true);
        put(x, y, z, Blocks.STONE);
        return builder.onTick(false, true);
    }

    /**
     * When the way to the last block goes through one next to it, it would place the one, break the other, place that,
     * break the first and so on for ever
     */
    @Test
    public void doesNotBreakAndPlaceTheSameBlockForEver() {
        put(0, 71, 1, Blocks.AIR); // never gets there
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        standAt(SIZE + 1, 64, 1);
        assertTrue(mayBreak(start(), SIZE - 1, 64, 1));
        PathingCommand command = null;
        for (int i = 0; i < 4; i++) {
            command = getThroughAndClose(SIZE - 1, 64, 1);
            assertTrue("only that one", mayBreak(command, SIZE - 1, 64, 2));
            assertEquals("after " + (i + 1), i < 3, mayBreak(command, SIZE - 1, 64, 1));
        }
        builder.resume();
        assertTrue("tries again when told to", mayBreak(builder.onTick(false, true), SIZE - 1, 64, 1));
    }

    /**
     * In a keep he went through the same few blocks of the walls for hundreds of others. Then each was shut for good, and he gave
     * up with 65 of his steps left
     */
    @Test
    public void goesThroughTheSameWallAgainAsLongAsHeGetsOn() {
        put(0, 71, 2, Blocks.AIR);
        doesNotBreakAndPlaceTheSameBlockForEver();
        for (int i = 0; i < 4; i++) {
            getThroughAndClose(SIZE - 1, 64, 1);
        }
        put(0, 71, 2, Blocks.STONE);
        standAt(2, 72, 2); // close enough to see that
        builder.onTick(false, true);
        standAt(SIZE + 1, 64, 1);
        PathingCommand command = builder.onTick(false, true);
        assertFalse("another way first", mayBreak(command, SIZE - 1, 64, 1));
        for (int i = 0; i < 6 && !mayBreak(command, SIZE - 1, 64, 1); i++) {
            command = builder.onTick(true, true);
            assertFalse(builder.isPaused());
        }
        assertTrue("got on since", mayBreak(command, SIZE - 1, 64, 1));
        for (int i = 0; i < 4; i++) {
            getThroughAndClose(SIZE - 1, 64, 1);
        }
        for (int i = 0; i < 6; i++) {
            builder.onTick(true, true);
        }
        assertTrue("and not since then", builder.isPaused());
    }

    @Test
    public void saysSoWhenTheOnlyWayGoesThroughWhatIsRight() {
        doesNotBreakAndPlaceTheSameBlockForEver();
        for (int i = 0; i < 4; i++) {
            getThroughAndClose(SIZE - 1, 64, 1);
        }
        for (int i = 0; i < 6; i++) {
            builder.onTick(true, true);
        }
        assertTrue(builder.isPaused());
        assertSays("The only way to the rest goes through what's already right");
    }

    /**
     * What it has broken on its way down it closes from below, instead of climbing up there once more
     */
    @Test
    public void closesAboveItselfWhatItHasBroken() {
        put(0, 71, 1, Blocks.AIR); // or it would be done in between
        put(SIZE - 1, 67, 1, Blocks.AIR);
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        standAt(SIZE, 64, 1);
        assertNotNull("goes up for what was never there", start().goal);
        put(SIZE - 1, 67, 1, Blocks.STONE);
        builder.onTick(false, true);
        put(SIZE - 1, 67, 1, Blocks.AIR);
        PathingCommand command = builder.onTick(false, true);
        for (int i = 0; i < 8 && command.goal != null; i++) {
            command = builder.onTick(false, true);
        }
        assertEquals("places it from here", null, command.goal);
        assertFalse(builder.isPaused());
    }

    // on its way up to there
    private void climbTo(int x, int y, int z) {
        isOnTheWay(feet, new BetterBlockPos(x, y, z));
    }

    private void isOnTheWay(BetterBlockPos... way) {
        isOnTheWayTo(null, way);
    }

    private void isOnTheWayTo(Goal goal, BetterBlockPos... way) {
        List<BetterBlockPos> positions = Arrays.asList(way);
        IPath path = (IPath) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IPath.class}, (proxy, method, args) -> {
            if (method.getName().equals("positions")) {
                return positions;
            }
            if (method.getName().equals("getGoal")) { // it gets there
                return goal == null ? new GoalBlock(way[way.length - 1]) : goal;
            }
            if (method.getName().equals("getDest")) {
                return way[way.length - 1];
            }
            throw new UnsupportedOperationException(method.getName());
        });
        PathExecutor current = TestBaritone.allocate(PathExecutor.class);
        TestBaritone.set(PathExecutor.class, current, "path", path);
        TestBaritone.set(PathingBehavior.class, baritone.getPathingBehavior(), "current", current);
    }

    /**
     * With nothing else left to do, it would only climb back up there to close it. What it climbs on would have to go
     * again, it would break its way down to that, and so on for ever
     */
    @Test
    public void doesNotClimbOutOnlyToCloseTheWayIn() {
        put(4, 69, 1, Blocks.AIR); // or it would be done in between
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        standAt(SIZE, 64, 1);
        start();
        player.falls = true;
        put(SIZE - 1, 67, 1, Blocks.AIR);
        builder.onTick(false, true);
        climbTo(SIZE - 1, 68, 1);
        for (int i = 0; i < 3; i++) {
            assertNotNull("there's more to do up there", builder.onTick(false, true).goal);
        }
        put(4, 69, 1, Blocks.STONE);
        builder.onTick(false, true);
        for (int i = 0; i < 3; i++) {
            assertNull("waits until it has landed", builder.onTick(false, true).goal);
        }
        assertFalse(baritone.getInputOverrideHandler().isInputForcedDown(Input.SNEAK));
        player.falls = false;
        assertNull("places it from here", builder.onTick(false, true).goal);
        assertTrue(baritone.getInputOverrideHandler().isInputForcedDown(Input.SNEAK));
    }

    /**
     * What's far away is left for later when there's something to do nearby. But not for what it has just broken to get
     * there, or it would turn round and close that before it's through
     */
    @Test
    public void keepsGoingThroughWhatItHasBroken() {
        set(settings.distanceTrim, true);
        put(0, 71, 1, Blocks.AIR);
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        standAt(12, 64, 7);
        assertTrue(goesInto(start(), 0, 72, 1));
        put(SIZE - 1, 64, 7, Blocks.AIR);
        PathingCommand command = builder.onTick(false, true);
        assertTrue("still goes there, not only to " + command.goal, goesInto(command, 0, 72, 1));
    }

    /**
     * He was in a tower that's still open on top, with a step left outside, and opened the wall to get to it. He closed that
     * again right away, opened the next block of the wall, and so on
     */
    @Test
    public void leavesTheWallOpenUntilHeIsThrough() {
        leavesTheWallOpen(Blocks.AIR, Blocks.DIRT, false, false);
    }

    /**
     * The log in the middle of a heap has air below it and is only upright from a click from there, so one of four put dirt there.
     * Back up on top it looked like a step left in a room, and was taken out again, for ever
     */
    @Test
    public void leavesWhatHasToBeClickedOnBelowIt() {
        String[] rows = {"LL.L", "G.CL", "LGGG", "...G", ".C.G", "L.CG", "...C", "L..G", "G.LL", "LC.C", "CGG.", "L.G.", "...L", "CL.G", "LL.C", ".GLG", "LGLC", "GGG.", "....", "....", ".LC.", ".L.G", "G...", "GCL."};
        BlockState[][][] heap = new BlockState[4][6][4];
        for (int i = 0; i < rows.length; i++) {
            for (int x = 0; x < 4; x++) {
                char there = rows[i].charAt(x);
                heap[x][i % 6][i / 6] = (there == 'L' ? Blocks.OAK_LOG : there == 'G' ? Blocks.GLASS : there == 'C' ? Blocks.CHEST : Blocks.AIR).defaultBlockState();
            }
        }
        place(heap, new Vec3i(8, 64, 8));
        for (int x = 8; x < 12; x++) {
            for (int z = 8; z < 14; z++) {
                put(x, 63, z, Blocks.STONE);
                put(x, 67, z, Blocks.AIR);
            }
        }
        put(9, 66, 9, Blocks.AIR);
        player.getInventory().setItem(0, new ItemStack(Items.OAK_LOG, 30));
        player.getInventory().setItem(1, new ItemStack(Items.GLASS, 30));
        player.getInventory().setItem(2, new ItemStack(Items.CHEST, 15));
        player.getInventory().setItem(3, new ItemStack(Items.DIRT, 30));
        SwarmPlan all = new SwarmPlan(new StaticSchematic(heap), new int[]{8, 64, 8}, new SwarmBox(5, 61, 5, 14, 70, 16), new HashSet<>());
        standAt(8, 67, 9);
        builder.buildPart("heap", all, new Vec3i(all.site.minX, all.site.minY, all.site.minZ));
        builder.onTick(false, true);
        put(9, 65, 9, Blocks.DIRT);
        for (int i = 0; i < 3; i++) {
            builder.onTick(false, false); // on its way up
        }
        for (int i = 0; i < 3; i++) {
            builder.onTick(false, true);
            Object target = TestBaritone.get(LookBehavior.class, baritone.getLookBehavior(), "target");
            Rotation look = (Rotation) TestBaritone.get(target.getClass(), target, "rotation");
            assertTrue("looks down at it, " + look, look.getPitch() < 60);
        }
    }

    /**
     * Of four that had built a keep the last one was in its top room, and did that for as long as anybody looked
     */
    @Test
    public void leavesTheWallOpenAsTheLastOfMany() {
        leavesTheWallOpen(Blocks.AIR, Blocks.DIRT, true, false);
    }

    /**
     * It was the same with a brick to place on the other side. A keep stopped for that, with 433 to go
     */
    @Test
    public void leavesTheWallOpenOnTheWayToWhatIsMissing() {
        leavesTheWallOpen(Blocks.COBBLESTONE, Blocks.AIR, false, false);
    }

    /**
     * The way up a closed tower was too long to be found at once. What was found ended right behind the wall, he turned round and
     * closed that, and four of them took turns at it for good
     */
    @Test
    public void leavesTheWallOpenWhereHisWayWasCutOff() {
        leavesTheWallOpen(Blocks.COBBLESTONE, Blocks.AIR, true, true);
    }

    private void leavesTheWallOpen(Block wanted, Block there, boolean part, boolean isCutOff) {
        BlockState[][][] tower = new BlockState[8][8][3];
        for (int x = 0; x < 8; x++) {
            for (int z = 0; z < 8; z++) {
                for (int y = 0; y < 3; y++) {
                    tower[x][z][y] = (x < 5 && z < 5 && (x == 0 || z == 0 || x == 4 || z == 4) ? Blocks.COBBLESTONE : Blocks.AIR).defaultBlockState();
                }
            }
        }
        tower[7][7][0] = wanted.defaultBlockState();
        Vec3i at = new Vec3i(8, 64, 8);
        place(tower, at);
        put(15, 64, 15, there); // out of reach
        player.getInventory().setItem(0, new ItemStack(Items.COBBLESTONE, 64));
        standAt(10, 64, 10);
        if (part) {
            SwarmPlan all = new SwarmPlan(new StaticSchematic(tower), new int[]{8, 64, 8}, new SwarmBox(5, 61, 5, 18, 70, 18), new HashSet<>(Collections.singleton(BlockPos.asLong(15, 64, 15))));
            builder.buildPart("tower", all, new Vec3i(all.site.minX, all.site.minY, all.site.minZ));
            builder.tidiesUp(true);
        } else {
            builder.build("tower", new StaticSchematic(tower), at);
        }
        ticks(5, i -> { });
        BetterBlockPos inside = new BetterBlockPos(11, 64, 10);
        BetterBlockPos wall = new BetterBlockPos(12, 64, 10);
        BetterBlockPos outside = new BetterBlockPos(13, 64, 10);
        if (isCutOff) {
            isOnTheWayTo(new GoalBlock(14, 64, 15), feet, inside, wall, outside);
        } else {
            isOnTheWay(feet, inside, wall, outside, new BetterBlockPos(13, 64, 15), new BetterBlockPos(14, 64, 15));
        }
        put(12, 65, 10, Blocks.AIR);
        for (int i = 0; i < 10; i++) {
            PathingCommand command = builder.onTick(false, true);
            assertTrue("goes on to the step", command.goal != null && command.goal.isInGoal(14, 64, 15) && !command.goal.isInGoal(11, 64, 10));
            assertFalse("closes it again", baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_RIGHT));
        }
        standAt(12, 64, 10); // on the way through he took something out, and there's no path for a moment
        TestBaritone.set(PathingBehavior.class, baritone.getPathingBehavior(), "current", null);
        for (int i = 0; i < 5; i++) {
            PathingCommand command = builder.onTick(false, true);
            assertFalse("goes to " + goalOf(command), command.goal != null && (command.goal.isInGoal(11, 64, 10) || !command.goal.isInGoal(14, 64, 15)));
            assertFalse("closes it again", baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_RIGHT));
        }
        put(15, 64, 15, wanted); // with nothing else to do he goes back and closes it
        standAt(14, 64, 15);
        ticks(2, i -> { });
        standAt(13, 64, 10);
        TestBaritone.set(PathingBehavior.class, baritone.getPathingBehavior(), "current", null);
        boolean closes = false;
        for (int i = 0; i < 10; i++) {
            closes |= builder.onTick(false, true).goal == null;
        }
        assertTrue("leaves it open", closes);
    }

    /**
     * On the way up to one high above he turned round for the steps he was up on as soon as he was two blocks away from them,
     * and turned back when he was beside them, for ever
     */
    @Test
    public void goesOnUpWhenHeIsAStepAwayFromWhatHeCameUpOn() throws ReflectiveOperationException {
        BetterBlockPos cameUpOn = new BetterBlockPos(10, 66, 9);
        doneWithFooting(cameUpOn);
        TestBaritone.set(BuilderProcess.class, builder, "goFirst", Collections.singletonList(new BetterBlockPos(9, 74, 12)));
        Method waits = BuilderProcess.class.getDeclaredMethod("waitsForOneAbove", BetterBlockPos.class, BlockState.class, BlockState.class);
        waits.setAccessible(true);
        Object[] step = {cameUpOn, Blocks.DIRT.defaultBlockState(), Blocks.AIR.defaultBlockState()};
        standAt(11, 69, 11);
        assertEquals("he didn't come up there", false, waits.invoke(builder, step));
        standAt(11, 68, 10);
        assertEquals(true, waits.invoke(builder, step));
        standAt(11, 69, 11);
        assertEquals("turns round", true, waits.invoke(builder, step));
        standAt(11, 64, 10);
        assertEquals("down there he may take it out", false, waits.invoke(builder, step));
    }

    /**
     * In a tower without a door he took out what he had climbed on, and put it there again to get out through a window high
     * up, for ever. Through the wall at the bottom it takes no steps
     */
    @Test
    public void getsOutOfATowerThroughTheWallAndNotOverSteps() {
        set(settings.allowPlace, true);
        BlockState[][][] tower = new BlockState[8][5][8];
        for (int x = 0; x < 8; x++) {
            for (int z = 0; z < 5; z++) {
                for (int y = 0; y < 8; y++) {
                    tower[x][z][y] = (x < 5 && (x == 0 || z == 0 || x == 4 || z == 4 || y == 0 || y == 7) ? Blocks.COBBLESTONE : Blocks.AIR).defaultBlockState();
                }
            }
        }
        Vec3i at = new Vec3i(8, 64, 8);
        place(tower, at);
        put(12, 69, 10, Blocks.AIR); // the window he came in through
        put(12, 70, 10, Blocks.AIR);
        put(15, 64, 12, Blocks.DIRT); // what is left to do, outside
        player.getInventory().setItem(0, new ItemStack(Items.COBBLESTONE, 64));
        standAt(10, 65, 10);
        builder.build("tower", new StaticSchematic(tower), at);
        PathingCommand command = nextWay(false);
        assertEquals("a step in there", ActionCosts.COST_INF, costOfAStep(command, 11, 65, 10), 0);
        command = nextWay(true);
        assertEquals("with no other way through it", ActionCosts.COST_INF, costOfAStep(command, 11, 65, 10), 0);
        assertTrue(walksThrough(command, 12, 65, 10));
        assertTrue("outside he may", costOfAStep(command, 14, 65, 10) < ActionCosts.COST_INF);
        command = nextWay(true); // and there's no way at all
        for (int i = 0; i < 5 && costOfAStep(command, 11, 65, 10) >= ActionCosts.COST_INF; i++) {
            command = nextWay(true);
        }
        assertTrue("then over steps after all", costOfAStep(command, 11, 65, 10) < ActionCosts.COST_INF);
    }

    private PathingCommand nextWay(boolean calcFailed) {
        PathingCommand command = builder.onTick(calcFailed, true);
        for (int i = 0; i < 20 && !(command instanceof PathingCommandContext); i++) {
            command = builder.onTick(false, true);
        }
        assertTrue(command.commandType + " " + goalOf(command) + chat, command instanceof PathingCommandContext);
        return command;
    }

    private static double costOfAStep(PathingCommand command, int x, int y, int z) {
        return ((PathingCommandContext) command).desiredCalcContext.costOfPlacingAt(x, y, z, Blocks.AIR.defaultBlockState());
    }

    /**
     * Into a tower without a door he dug his way under the wall and up through the floor, and that way out again. The ground
     * stayed open, and with a hole in the floor of two of them he went from one to the other for ever
     */
    @Test
    public void ratherGoesThroughAWallThanUnderIt() {
        put(12, 64, 12, Blocks.DIRT);
        builder.build("clear", new FillSchematic(3, 1, 3, Blocks.AIR.defaultBlockState()), new Vec3i(12, 64, 12));
        standAt(7, 64, 7);
        CalculationContext way = ((PathingCommandContext) builder.onTick(false, true)).desiredCalcContext;
        BlockState stone = Blocks.STONE.defaultBlockState();
        assertEquals("under it", 40, way.breakCostMultiplierAt(13, 63, 13, stone), 0);
        assertEquals("beside it", 1, way.breakCostMultiplierAt(15, 63, 13, stone), 0);
        assertEquals("far below", 1, way.breakCostMultiplierAt(13, 50, 13, stone), 0);
    }

    /**
     * As the ground below the build cost more, he went down through the path of bricks beside it, and the lamp on that fell off
     */
    @Test
    public void ratherGoesThroughTheGroundThanThroughWhatSomebodyHasBuiltBesideIt() {
        put(12, 64, 12, Blocks.DIRT);
        builder.build("clear", new FillSchematic(3, 1, 3, Blocks.AIR.defaultBlockState()), new Vec3i(12, 64, 12));
        standAt(7, 64, 7);
        CalculationContext way = ((PathingCommandContext) builder.onTick(false, true)).desiredCalcContext;
        BlockState bricks = Blocks.BRICKS.defaultBlockState();
        assertTrue("path", way.breakCostMultiplierAt(15, 63, 13, bricks) >= way.breakCostMultiplierAt(13, 63, 13, Blocks.DIRT.defaultBlockState()));
        assertTrue("cellar", way.breakCostMultiplierAt(13, 63, 13, bricks) >= 10);
        assertEquals("ground beside it", 1, way.breakCostMultiplierAt(15, 63, 13, Blocks.DIRT.defaultBlockState()), 0);
        assertEquals("a step of his", 1, way.breakCostMultiplierAt(15, 64, 13, Blocks.COBBLESTONE.defaultBlockState()), 0);
        assertEquals("on the way there", 1, way.breakCostMultiplierAt(5, 64, 5, bricks), 0);
    }

    /**
     * What comes on top of a hole that a stream runs through waits until that is closed, and he goes there to close it
     */
    @Test
    public void closesTheHoleInAStreamBeforeWhatIsAboveIt() {
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        put(8, 64, 7, Blocks.STONE);
        put(8, 65, 7, Blocks.STONE);
        put(8, 64, 9, Blocks.STONE);
        put(8, 65, 9, Blocks.STONE);
        for (int x = 7; x <= 9; x++) {
            put(x, 64, 8, Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 5));
        }
        builder.build("wall", new FillSchematic(1, 2, 3, Blocks.STONE.defaultBlockState()), new Vec3i(8, 64, 7));
        standAt(1, 64, 8);
        assertNull("it may dry up", builder.onTick(false, true).goal);
        Goal goal = null;
        for (int i = 0; i < 400 && goal == null && !builder.isPaused(); i++) {
            goal = builder.onTick(false, true).goal;
        }
        assertFalse(builder.isPaused());
        assertNotNull(goal);
        assertTrue(goal.toString(), goal.isInGoal(8, 65, 8));
        assertFalse("that's where the other one is placed from " + goal, goal.isInGoal(8, 66, 8));
    }

    /**
     * He filled a wall in a stream from on top of it and came past one hole too late, with the one above it in by then. He
     * waited for that to dry, which it never does, and stopped
     */
    @Test
    public void closesTheHoleThatAStreamRunsThrough() {
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        for (int y = 64; y <= 65; y++) {
            for (int z = 7; z <= 9; z++) {
                put(8, y, z, Blocks.STONE);
            }
        }
        BlockState runs = Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 5);
        for (int x = 7; x <= 9; x++) {
            put(x, 64, 8, runs);
        }
        builder.build("wall", new FillSchematic(1, 2, 3, Blocks.STONE.defaultBlockState()), new Vec3i(8, 64, 7));
        standAt(1, 64, 8);
        Goal goal = null;
        for (int i = 0; i < 400 && goal == null && !builder.isPaused(); i++) {
            goal = builder.onTick(false, true).goal;
        }
        assertFalse(builder.isPaused());
        assertNotNull(goal);
        assertTrue("beside it, in the stream " + goal, goal.isInGoal(7, 64, 8));
    }

    /**
     * It had closed the last hole above its head, and dug its way out under the wall that it had just built
     */
    @Test
    public void digsNoWayOutUnderItsOwnWall() {
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        builder.build("floor", new FillSchematic(3, 1, 3, Blocks.STONE.defaultBlockState()), new Vec3i(8, 64, 8));
        standAt(3, 64, 8);
        builder.onTick(false, true);
        put(8, 64, 8, Blocks.STONE);
        BlockState stone = Blocks.STONE.defaultBlockState();
        CalculationContext way = null;
        for (int i = 0; i < 10; i++) {
            PathingCommand command = builder.onTick(false, true);
            way = command instanceof PathingCommandContext ? ((PathingCommandContext) command).desiredCalcContext : way;
        }
        assertNotNull(way);
        assertEquals("under it", ActionCosts.COST_INF, way.breakCostMultiplierAt(9, 63, 9, stone), 0);
        assertEquals("through it", 10, way.breakCostMultiplierAt(8, 64, 8, stone), 0);
        way = ((PathingCommandContext) builder.onTick(true, true)).desiredCalcContext;
        assertEquals("with no other way, but nobody puts that back", 40, way.breakCostMultiplierAt(9, 63, 9, stone), 0);
        builder.onFooting(new BetterBlockPos(9, 63, 9));
        way = ((PathingCommandContext) builder.onTick(false, true)).desiredCalcContext;
        assertEquals("a step of ours", 1, way.breakCostMultiplierAt(9, 63, 9, Blocks.DIRT.defaultBlockState()), 0);
    }

    /**
     * It knocked the top off the wall that the build leans on, only to climb up there with one step less
     */
    @Test
    public void ratherPutsUpAStepThanDigsIntoTheHillBesideIt() {
        put(12, 64, 12, Blocks.DIRT);
        builder.build("clear", new FillSchematic(3, 2, 3, Blocks.AIR.defaultBlockState()), new Vec3i(12, 64, 12));
        standAt(7, 64, 7);
        builder.onTick(false, true);
        put(11, 65, 13, Blocks.DIRT);
        builder.onFooting(new BetterBlockPos(11, 65, 13));
        CalculationContext way = ((PathingCommandContext) builder.onTick(false, true)).desiredCalcContext;
        BlockState stone = Blocks.STONE.defaultBlockState();
        assertEquals("beside it", 40, way.breakCostMultiplierAt(15, 64, 13, stone), 0);
        assertEquals("as high as its top", 40, way.breakCostMultiplierAt(15, 66, 13, stone), 0);
        assertEquals("further off", 1, way.breakCostMultiplierAt(16, 64, 13, stone), 0);
        assertEquals("a step of ours", 1, way.breakCostMultiplierAt(11, 65, 13, Blocks.DIRT.defaultBlockState()), 0);
        assertEquals("what isn't ground", 1, way.breakCostMultiplierAt(15, 64, 13, Blocks.COBBLESTONE.defaultBlockState()), 0);
    }

    /**
     * Steps hung inside a tower, one above the other. Each time he had taken out those that he saw from his own column he
     * took that down too, and put it up again for the next ones
     */
    @Test
    public void staysUpForWhatHangsAbove() {
        set(settings.allowPlace, true);
        BlockState[][][] nothing = new BlockState[5][1][12];
        for (BlockState[][] row : nothing) {
            Arrays.fill(row[0], Blocks.AIR.defaultBlockState());
        }
        standAt(14, 64, 12);
        builder.build("nothing", new StaticSchematic(nothing), new Vec3i(8, 64, 10));
        put(8, 75, 10, Blocks.DIRT);
        ticks(3, i -> { });
        for (int y = 64; y < 67; y++) {
            put(10, y, 10, Blocks.DIRT);
            builder.onFooting(new BetterBlockPos(10, y, 10));
        }
        standAt(10, 67, 10);
        ticks(3, i -> { });
        for (int i = 0; i < 5; i++) {
            PathingCommand command = builder.onTick(false, true);
            assertTrue("goes on up to it, not to " + command.goal, command.goal != null && goesInto(command, 9, 75, 10));
            assertFalse("goes down for the one below him", goesInto(command, 10, 66, 10) || goesInto(command, 11, 64, 10));
        }
        put(8, 75, 10, Blocks.AIR);
        ticks(3, i -> { });
        PathingCommand command = builder.onTick(false, true);
        assertTrue("then it goes", command.goal == null || goesInto(command, 10, 66, 10));
    }

    /**
     * Two steps apart, from beside the one he turned round for the other one, and back again there, until he gave up
     */
    @Test
    public void doesNotTurnRoundForTheStepHeHasJustPassed() {
        set(settings.allowPlace, true);
        BlockState[][][] nothing = new BlockState[8][1][12];
        for (BlockState[][] row : nothing) {
            Arrays.fill(row[0], Blocks.AIR.defaultBlockState());
        }
        standAt(14, 64, 14);
        builder.build("nothing", new StaticSchematic(nothing), new Vec3i(8, 64, 10));
        put(12, 75, 10, Blocks.DIRT);
        ticks(3, i -> { });
        for (int x : new int[]{9, 13}) {
            put(x, 65, 10, Blocks.DIRT);
            builder.onFooting(new BetterBlockPos(x, 65, 10));
        }
        standAt(10, 66, 10);
        ticks(3, i -> { });
        PathingCommand command = builder.onTick(false, true);
        assertFalse("goes back down for the one beside him: " + command.goal, goesInto(command, 9, 64, 10));
        standAt(12, 66, 10);
        ticks(3, i -> { });
        command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, goesInto(command, 11, 75, 10));
        assertFalse("turns round: " + command.goal, goesInto(command, 9, 64, 10));
        put(12, 75, 10, Blocks.AIR);
        ticks(3, i -> { });
        command = builder.onTick(false, true);
        assertTrue("then they go", command.goal == null || goesInto(command, 9, 64, 10));
    }

    /**
     * It can't place for a few ticks after it has broken something, like what it stood on. If it set off again in the
     * meantime, it would close the hole from above, and break the next one to get back down for what it climbed on
     */
    @Test
    public void waitsBelowTheHoleUntilItCanCloseIt() {
        put(0, 71, 1, Blocks.AIR);
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        standAt(SIZE, 64, 1);
        start();
        put(SIZE - 1, 67, 1, Blocks.AIR);
        baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_LEFT, true);
        PathingCommand command = builder.onTick(false, true);
        assertEquals("stays here", null, command.goal);
        assertFalse("not yet", baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_RIGHT));
        assertFalse(builder.isPaused());
    }

    /**
     * Below a slab in between, so only with the head down. It saw it from a bridge, where it sneaks, stopped for it, stood
     * up, and went on to the bridge again
     */
    @Test
    public void sneaksForWhatItOnlySeesFromLowerDown() {
        standAt(12, 64, 12);
        put(12, 65, 13, upperSlab());
        put(12, 65, 15, Blocks.STONE);
        builder.build("one block", new FillSchematic(1, 1, 1, Blocks.AIR.defaultBlockState()), new Vec3i(12, 65, 15));
        lookingAt = new BlockPos(12, 65, 13);
        PathingCommand command = builder.onTick(false, true);
        assertEquals("stays here", null, command.goal);
        assertTrue("sneaks", baritone.getInputOverrideHandler().isInputForcedDown(Input.SNEAK));
        assertFalse("would break the slab", clicks());
        lookingAt = new BlockPos(12, 65, 15);
        builder.onTick(false, true);
        assertTrue(clicks());
    }

    /**
     * In the water below it, it could never get out through there again, and would drown
     */
    @Test
    public void doesNotCloseItselfInUnderWater() {
        put(0, 71, 1, Blocks.AIR); // or it would be done in between
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        put(SIZE, 64, 1, Blocks.WATER);
        standAt(SIZE, 64, 1);
        start();
        put(SIZE - 1, 67, 1, Blocks.AIR);
        for (int i = 0; i < 10; i++) {
            assertNotNull("goes up for it instead of placing it from here", builder.onTick(false, true).goal);
        }
    }

    /**
     * Lying logs go up there whether they were there before or not
     */
    @Test
    public void putsNoLogOverItsHeadInTheWater() {
        put(SIZE, 64, 1, Blocks.WATER);
        put(SIZE, 65, 1, Blocks.WATER);
        standAt(SIZE, 64, 1);
        player.getInventory().setItem(0, new ItemStack(Items.OAK_LOG, 64));
        builder.build("lid", new StaticSchematic(new BlockState[][][]{{{log(Direction.Axis.X)}}}), new Vec3i(SIZE, 66, 1));
        for (int i = 0; i < 10; i++) {
            assertNotNull("gets out of there first", builder.onTick(false, true).goal);
        }
    }

    /**
     * With its pillar to dig out on the way down there's never the time to place anything, and then it climbs again
     */
    @Test
    public void stopsDiggingToCloseWhatItHasBroken() {
        put(0, 71, 1, Blocks.AIR); // or it would be done in between
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        standAt(SIZE, 64, 1);
        start();
        put(SIZE - 1, 67, 1, Blocks.AIR);
        for (int i = 0; i < 3; i++) {
            baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_LEFT, true); // as the path does
            assertEquals("goes on", null, builder.onTick(false, true).goal);
            assertFalse("goes on digging", clicks());
        }
        put(SIZE - 1, 67, 1, Blocks.STONE);
        assertNotNull("goes on when it's closed", builder.onTick(false, true).goal);
    }

    /**
     * On the way through a gap it would want to get on top of it, and back out of it to the side again, for ever
     */
    @Test
    public void wantsTheSameWhereverItStands() {
        put(0, 71, 1, Blocks.AIR);
        put(SIZE - 1, 66, 1, Blocks.AIR);
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        world.body = new AABB(SIZE - 0.8, 66, 1.2, SIZE - 0.2, 67.8, 1.8); // where it'll be in the gap
        Goal goal = start().goal;
        assertTrue("goes to " + goal, goal.isInGoal(SIZE, 66, 1));
        standAt(SIZE - 1, 66, 1);
        assertEquals(goal, builder.onTick(false, true).goal);
        assertFalse("not in the way itself", goal.isInGoal(SIZE - 1, 66, 1) || goal.isInGoal(SIZE - 1, 65, 1));
    }

    @Test
    public void replaceKeepsTheRest() {
        assertKeepsTheRest();
    }

    @Test
    public void replaceKeepsTheRest_inLayers() {
        set(settings.buildInLayers, true);
        assertKeepsTheRest();
    }

    @Test
    public void replaceKeepsTheRestAgainInTheNextBuild() {
        replace();
        assertTrue("there was no way that leaves it", mayBreakTheFirst(builder.onTick(true, true)));
        assertKeepsTheRest();
    }

    @Test
    public void replaceKeepsTheRestAgainAfterTheNextBlock() {
        replace(Blocks.DIRT);
        assertTrue(mayBreakTheFirst(builder.onTick(true, true)));
        // it got through to one of them, and there's the other
        put(6, 64, 12, Blocks.GLASS);
        standAt(6, 64, 10); // and look towards it. from the other side that would be out of the only chunk
        lookingAt = new BlockPos(5, 64, 12);
        assertFalse(mayBreakTheFirst(builder.onTick(false, false)));
    }

    /**
     * What it had left there to hold back water stayed for good once that was out of sight, whether it held anything back or not
     */
    @Test
    public void goesBackToADamOutOfSight() {
        standAt(8, 64, 12);
        builder.build("clear", new FillSchematic(20, 1, 1, Blocks.AIR.defaultBlockState()), new Vec3i(8, 64, 12));
        LongOpenHashSet done = new LongOpenHashSet();
        for (int x = 8; x < 28; x++) {
            done.add(BetterBlockPos.longHash(x, 64, 12));
        }
        TestBaritone.set(BuilderProcess.class, builder, "observedCompleted", done);
        LongOpenHashSet dams = new LongOpenHashSet(new long[]{BlockPos.asLong(20, 64, 12)});
        done.remove(BetterBlockPos.longHash(20, 64, 12));
        TestBaritone.set(BuilderProcess.class, builder, "dams", dams);
        PathingCommand command = builder.onTick(false, true);
        assertTrue("says " + chat, builder.isActive());
        assertTrue("goes to " + command.goal, goesInto(command, 19, 64, 12));
        // it's one after all, and then we're here again
        TestBaritone.set(BuilderProcess.class, builder, "dams", dams);
        TestBaritone.set(BuilderProcess.class, builder, "incorrectPositions", null);
        builder.onTick(false, true);
        assertSays("Left 1 blocks standing");
        assertFalse("doesn't go there for ever", builder.isActive());
    }

    // planks in the middle of a pond, 11 to 13 wide each way
    private PathingCommand buildInAPond(int deep) {
        for (int x = 9; x < 16; x++) {
            for (int z = 9; z < 16; z++) {
                put(x, 63 - deep, z, Blocks.STONE);
                for (int y = 64 - deep; y < 64; y++) {
                    put(x, y, z, Blocks.WATER);
                }
            }
        }
        set(settings.allowPlace, true);
        standAt(12, 64, 3); // too far away to reach any of it
        player.getInventory().setItem(0, new ItemStack(Items.OAK_PLANKS, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        builder.build("pier", new FillSchematic(3, deep, 3, Blocks.OAK_PLANKS.defaultBlockState()), new Vec3i(11, 64 - deep, 11));
        return builder.onTick(false, true);
    }

    /**
     * It dived for the ones at the bottom, and nearly drowned. With the top ones first it never got to the others
     */
    @Test
    public void fillsWaterWithItsBlocksFromBesideIt() {
        PathingCommand command = buildInAPond(3);
        assertTrue("goes to " + command.goal, goesInto(command, 11, 64, 10) && goesInto(command, 10, 64, 11));
        for (int y = 61; y <= 64; y++) {
            assertFalse("gets into the water at " + y, goesInto(command, 11, y, 11) || goesInto(command, 12, y, 12) || y < 64 && goesInto(command, 11, y, 10));
        }
        BuilderProcess.BuilderCalculationContext bcc = (BuilderProcess.BuilderCalculationContext) ((PathingCommandContext) command).desiredCalcContext;
        BlockState water = Blocks.WATER.defaultBlockState();
        assertTrue("walks out on what closes it", bcc.costOfPlacingAt(11, 63, 11, water) >= ActionCosts.COST_INF);
        assertTrue(bcc.costOfPlacingAt(11, 63, 10, water) < ActionCosts.COST_INF);
        put(11, 61, 11, Blocks.OAK_PLANKS);
        put(11, 62, 11, Blocks.OAK_PLANKS);
        bcc = (BuilderProcess.BuilderCalculationContext) ((PathingCommandContext) builder.onTick(false, true)).desiredCalcContext;
        assertEquals("the last one is for walking on", 0, bcc.costOfPlacingAt(11, 63, 11, water), 0);
    }

    @Test
    public void walksToTheEdgeToSeeTheBottom() {
        buildInAPond(3);
        put(12, 63, 10, Blocks.STONE);
        standAt(12, 64, 10);
        boolean walks = false;
        for (int tick = 0; tick < 5; tick++) {
            assertEquals(PathingCommandType.FORCE_REVALIDATE_GOAL_AND_PATH, builder.onTick(false, true).commandType);
            walks |= baritone.getInputOverrideHandler().isInputForcedDown(Input.MOVE_FORWARD);
            assertTrue("doesn't fall in", !walks || baritone.getInputOverrideHandler().isInputForcedDown(Input.SNEAK));
        }
        assertTrue(walks);
        leanOver(12, 64, 10);
        assertEquals("places it from there", PathingCommandType.CANCEL_AND_SET_GOAL, builder.onTick(false, true).commandType);
        assertFalse(clicks());
    }

    /**
     * From the edge we don't get to the ground of that, so it's still for diving
     */
    @Test
    public void divesWhereItIsTooDeepForThat() {
        PathingCommand command = buildInAPond(4);
        assertFalse("goes to " + command.goal, goesInto(command, 11, 64, 10));
        assertTrue("goes to " + command.goal, goesInto(command, 11, 64, 11));
    }

    /**
     * There's only the way in from above to that, and it broke and placed the block on top of it again and again
     */
    @Test
    public void getsIntoWaterInTheMiddleOfWhatIsBuilt() {
        buildInAPond(3);
        for (int x = 11; x < 14; x++) {
            for (int z = 11; z < 14; z++) {
                for (int y = 61; y < 65 && (x != 12 || z != 12); y++) {
                    put(x, y, z, Blocks.OAK_PLANKS);
                }
            }
        }
        builder.build("pier", new FillSchematic(3, 4, 3, Blocks.OAK_PLANKS.defaultBlockState()), new Vec3i(11, 61, 11));
        PathingCommand command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, goesInto(command, 12, 64, 12));
        put(11, 64, 12, Blocks.AIR); // we came through there
        for (int i = 0; i < 3; i++) {
            command = builder.onTick(false, true);
            assertTrue("goes to " + command.goal, goesInto(command, 12, 62, 12)); // and not only where that is
        }
    }

    /**
     * When there's no way beside it, any other way will do
     */
    @Test
    public void divesWhenThereIsNoOtherWay() {
        buildInAPond(3);
        PathingCommand command = builder.onTick(true, true);
        assertTrue("goes to " + command.goal, goesInto(command, 11, 62, 11) && goesInto(command, 11, 64, 11));
    }

    // two deep in the ground, to be cleared, from x 11 on
    private PathingCommand clearHoles(Block[]... columns) {
        set(settings.allowPlace, true);
        for (int x = 9; x < 16; x++) {
            for (int z = 8; z < 13; z++) {
                put(x, 62, z, Blocks.STONE);
                put(x, 61, z, Blocks.STONE);
            }
        }
        for (int i = 0; i < columns.length; i++) {
            put(11 + i, 63, 10, columns[i][0]);
            put(11 + i, 62, 10, columns[i][1]);
        }
        standAt(12, 64, 3); // too far away to reach any of it
        player.getInventory().setItem(0, new ItemStack(Items.DIRT, 64));
        builder.build("clear", new FillSchematic(columns.length, 2, 1, Blocks.AIR.defaultBlockState()), new Vec3i(11, 62, 10));
        return builder.onTick(false, true);
    }

    /**
     * It jumped in there, and with walls all around and too much water to jump from it never got out again
     */
    @Test
    public void fillsInAPitFromItsEdge() {
        PathingCommand command = clearHoles(new Block[]{Blocks.AIR, Blocks.WATER});
        assertTrue("goes to " + command.goal, goesInto(command, 11, 64, 9));
        assertFalse("goes to " + command.goal, goesInto(command, 11, 63, 10));
        standAt(11, 64, 9);
        builder.onTick(false, true);
        assertTrue("places it from there", baritone.getInputOverrideHandler().isInputForcedDown(Input.SNEAK));
    }

    /**
     * There's water behind all four sides of it that stays, so it jumped in for lack of a wall to click on
     */
    @Test
    public void fillsInAPitWithoutWallsFromItsEdge() {
        clearHoles(new Block[]{Blocks.AIR, Blocks.WATER});
        put(10, 62, 10, Blocks.WATER);
        put(12, 62, 10, Blocks.WATER);
        put(11, 62, 9, Blocks.WATER);
        put(11, 62, 11, Blocks.WATER);
        PathingCommand command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, goesInto(command, 11, 64, 9));
        assertFalse("goes to " + command.goal, goesInto(command, 11, 63, 10));
        standAt(11, 64, 9);
        assertEquals("places it from there", PathingCommandType.CANCEL_AND_SET_GOAL, builder.onTick(false, true).commandType);
    }

    // at the edge of that block, looking south
    private void leanOver(int x, int y, int z) {
        TestBaritone.set(Entity.class, player, "position", new Vec3(x + 0.5, y, z + 0.85));
        TestBaritone.set(Entity.class, player, "bb", new AABB(x + 0.2, y, z + 0.55, x + 0.8, y + 1.8, z + 1.15));
        player.zo = z + 0.85;
    }

    /**
     * One across a stream was never begun: running water can't be filled from beside it, it runs off once its spring is shut
     */
    @Test
    public void buildsAWallThroughRunningWater() {
        set(settings.allowPlace, true);
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        for (int x = 8; x < 14; x++) {
            put(x, 64, 11, Blocks.WATER.defaultBlockState().setValue(BlockStateProperties.LEVEL, 1 + x % 7));
        }
        standAt(11, 64, 5);
        builder.build("wall", new FillSchematic(1, 3, 1, Blocks.STONE.defaultBlockState()), new Vec3i(11, 64, 11));
        ticks(200, i -> { });
        assertFalse("says " + chat, builder.isPaused());
        assertNotNull(builder.onTick(false, true).goal);
    }

    /**
     * What he has filled in to hold back the lake isn't taken down for having been climbed on. The water came back, and he
     * began once more, for ever
     */
    @Test
    public void leavesADamThatItClimbedOn() {
        clearHoles(new Block[]{Blocks.STONE, Blocks.STONE}, new Block[]{Blocks.AIR, Blocks.STONE});
        for (BlockPos lake : new BlockPos[]{new BlockPos(11, 63, 9), new BlockPos(13, 62, 10), new BlockPos(9, 62, 10), new BlockPos(11, 62, 8), new BlockPos(11, 62, 12), new BlockPos(10, 61, 10)}) {
            put(lake.getX(), lake.getY(), lake.getZ(), Blocks.WATER);
        }
        BetterBlockPos step = new BetterBlockPos(5, 64, 12);
        put(step.x, step.y, step.z, Blocks.DIRT);
        builder.onFooting(step);
        standAt(12, 64, 11);
        for (int tick = 0; tick < 20; tick++) {
            builder.onTick(false, true);
            assertFalse("opens a dam", clicks());
        }
        assertFalse("says so too early " + chat, chat.stream().anyMatch(line -> line.contains("blocks standing")));
        put(step.x, step.y, step.z, Blocks.AIR);
        for (int tick = 0; tick < 20 && builder.isActive(); tick++) {
            builder.onTick(false, true);
        }
        assertSays("Left 3 blocks standing");
        assertFalse(builder.isActive());
    }

    /**
     * It dug around below the lake to get at it, and stayed down there
     */
    @Test
    public void leavesRockBehindItsDams() {
        clearHoles(new Block[]{Blocks.STONE, Blocks.STONE}, new Block[]{Blocks.AIR, Blocks.STONE});
        // held back by the one above it and the one beside it. the ground on its other sides has the lake behind it too
        for (BlockPos lake : new BlockPos[]{new BlockPos(11, 63, 9), new BlockPos(13, 62, 10), new BlockPos(9, 62, 10), new BlockPos(11, 62, 8), new BlockPos(11, 62, 12), new BlockPos(10, 61, 10)}) {
            put(lake.getX(), lake.getY(), lake.getZ(), Blocks.WATER);
        }
        standAt(12, 64, 11);
        for (int tick = 0; tick < 20 && builder.isActive(); tick++) {
            builder.onTick(false, true);
            assertFalse("opens a dam", clicks());
        }
        assertSays("Left 3 blocks standing");
        assertFalse(builder.isActive());
    }

    @Test
    public void opensTheLidOfAPitFromAbove() {
        PathingCommand command = clearHoles(new Block[]{Blocks.DIRT, Blocks.WATER});
        assertTrue("goes to " + command.goal, goesInto(command, 11, 64, 9));
        assertFalse("falls in with " + command.goal, goesInto(command, 11, 62, 10) || goesInto(command, 11, 63, 10));
        standAt(11, 64, 9);
        lookingAt = new BlockPos(11, 63, 10);
        assertEquals(PathingCommandType.CANCEL_AND_SET_GOAL, builder.onTick(false, true).commandType);
        assertTrue(clicks());
    }

    /**
     * That took getting in there, and what it put down to climb out was the next thing to dig up, for ever
     */
    @Test
    public void digsUpWhatFillsAPitFromItsEdge() {
        clearHoles(new Block[]{Blocks.AIR, Blocks.WATER});
        put(11, 62, 10, Blocks.DIRT);
        PathingCommand command = builder.onTick(false, true);
        assertTrue("on dry land it stays the way it was", goesInto(command, 11, 62, 10));
        TestBaritone.set(BuilderProcess.class, builder, "dams", new LongOpenHashSet(new long[]{BlockPos.asLong(5, 60, 5)}));
        command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, goesInto(command, 11, 64, 9));
        assertFalse("goes to " + command.goal, goesInto(command, 11, 62, 10));
        standAt(11, 64, 9);
        lookingAt = new BlockPos(11, 62, 10);
        assertEquals(PathingCommandType.CANCEL_AND_SET_GOAL, builder.onTick(false, true).commandType);
        assertTrue(clicks());
    }

    /**
     * With two such holes it climbed out of one of them and into the other for ever, and left a block behind each time
     */
    @Test
    public void digsUpWhatFillsAPitWithATunnelFromItsEdge() {
        clearHoles(new Block[]{Blocks.AIR, Blocks.DIRT});
        put(12, 62, 10, Blocks.AIR); // with something on it, that's too low for us
        TestBaritone.set(BuilderProcess.class, builder, "dams", new LongOpenHashSet(new long[]{BlockPos.asLong(5, 60, 5)}));
        PathingCommand command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, goesInto(command, 11, 64, 9));
        assertFalse("goes to " + command.goal, goesInto(command, 11, 62, 10));
        put(13, 62, 10, Blocks.AIR);
        command = builder.onTick(false, true);
        assertFalse("goes to " + command.goal, goesInto(command, 11, 62, 10));
    }

    /**
     * Or it would dig its way into the first hole while the water beside it still runs in from the top
     */
    @Test
    public void fillsInAllOfTheTopBeforeItDigsBelowIt() {
        PathingCommand command = clearHoles(new Block[]{Blocks.DIRT, Blocks.WATER}, new Block[]{Blocks.DIRT, Blocks.DIRT}, new Block[]{Blocks.WATER, Blocks.WATER});
        assertTrue("goes to " + command.goal, goesInto(command, 13, 64, 10));
        for (int x = 11; x <= 13; x++) {
            assertFalse("goes to " + command.goal, goesInto(command, x, 62, 10) || goesInto(command, x, 63, 10));
        }
        // when there's no way to that, the rest is better than nothing
        command = builder.onTick(true, true);
        assertTrue("goes to " + command.goal, goesInto(command, 11, 64, 9));
    }

    private static boolean mayBreakTheFirst(PathingCommand command) {
        return ((BuilderProcess.BuilderCalculationContext) ((PathingCommandContext) command).desiredCalcContext).breakCostMultiplierAt(4, 64, 12, Blocks.STONE.defaultBlockState()) < ActionCosts.COST_INF;
    }

    /**
     * Which way they lie or look goes by where we look when we place them. Where we look before that doesn't matter
     */
    @Test
    public void railsAndSignsTurnWithUs() {
        for (int yaw = 0; yaw < 360; yaw += 90) {
            player.setYRot(yaw);
            for (RailShape shape : new RailShape[]{RailShape.NORTH_SOUTH, RailShape.EAST_WEST}) {
                assertGoesBeside(want(Blocks.RAIL.defaultBlockState().setValue(BlockStateProperties.RAIL_SHAPE, shape), Items.RAIL));
                assertGoesBeside(want(Blocks.POWERED_RAIL.defaultBlockState().setValue(BlockStateProperties.RAIL_SHAPE_STRAIGHT, shape), Items.POWERED_RAIL));
            }
            for (int rotation = 0; rotation < 16; rotation += 4) {
                assertGoesBeside(want(Blocks.OAK_SIGN.defaultBlockState().setValue(BlockStateProperties.ROTATION_16, rotation), Items.OAK_SIGN));
            }
        }
        for (RailShape shape : new RailShape[]{RailShape.SOUTH_EAST, RailShape.NORTH_WEST, RailShape.ASCENDING_EAST, RailShape.ASCENDING_NORTH}) {
            assertGoesBeside(want(Blocks.RAIL.defaultBlockState().setValue(BlockStateProperties.RAIL_SHAPE, shape), Items.RAIL)); // that turns once there are others
        }
    }

    private static BlockState rail(RailShape shape) {
        return Blocks.RAIL.defaultBlockState().setValue(BlockStateProperties.RAIL_SHAPE, shape);
    }

    // round a corner, from the west to the south, with the player beside it. the corner is at 11, 64, 11
    private void buildACorner() {
        standAt(13, 64, 10);
        lookingAt = new BlockPos(11, 64, 11);
        player.getInventory().setItem(0, new ItemStack(Items.RAIL, 64));
        BlockState air = Blocks.AIR.defaultBlockState();
        builder.build("track", new StaticSchematic(new BlockState[][][]{
                {{rail(RailShape.EAST_WEST)}, {air}},
                {{rail(RailShape.SOUTH_WEST)}, {rail(RailShape.NORTH_SOUTH)}}}), new Vec3i(10, 64, 11));
    }

    private int ticksUntil(java.util.function.BooleanSupplier done) {
        for (int tick = 0; tick < 100; tick++) {
            builder.onTick(false, true);
            if (done.getAsBoolean()) {
                return tick;
            }
        }
        return -1;
    }

    /**
     * It lies flat until the last one is there, and only the server turns it then
     */
    @Test
    public void aCornerTurnsOnceBothEndsAreThere() {
        put(10, 64, 11, rail(RailShape.EAST_WEST));
        put(11, 64, 11, rail(RailShape.EAST_WEST));
        buildACorner();
        assertEquals("the other end is missing yet", -1, ticksUntil(this::clicks));
        assertTrue(builder.isActive());
        put(11, 64, 12, rail(RailShape.NORTH_SOUTH));
        for (int tick = 0; tick < 10; tick++) {
            builder.onTick(false, true);
            assertFalse(clicks());
            assertTrue("is done before it has turned", builder.isActive());
        }
        put(11, 64, 11, rail(RailShape.SOUTH_WEST));
        builder.onTick(false, true);
        assertFalse(builder.isActive());
        assertSays("Done building");
    }

    @Test
    public void aCornerThatTurnedAwayIsLaidOnceMore() {
        put(10, 64, 11, rail(RailShape.EAST_WEST));
        put(11, 64, 12, rail(RailShape.NORTH_SOUTH));
        put(11, 64, 11, rail(RailShape.NORTH_WEST));
        buildACorner();
        int after = ticksUntil(this::clicks);
        assertTrue("after " + after, after >= 15 && after < 60);
    }

    // a door, a gate or a trapdoor that stands otherwise than planned

    private int clicksUntilDone(BlockState there, BlockState wanted, boolean stays) {
        put(11, 64, 9, there);
        standAt(12, 64, 9);
        lookingAt = new BlockPos(11, 64, 9);
        builder.build("door", new StaticSchematic(new BlockState[][][]{{{wanted}}}), new Vec3i(11, 64, 9));
        int clicks = 0;
        BlockState now = there;
        for (int tick = 0; tick < 3000 && (tick == 0 || builder.isActive()); tick++) {
            builder.onTick(false, true);
            assertFalse("breaks it", clicks());
            if (baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_RIGHT)) {
                clicks++;
                now = now.cycle(BlockStateProperties.OPEN);
                put(11, 64, 9, stays ? now : there);
            }
        }
        assertFalse("never done", builder.isActive());
        assertSays("Done building");
        return clicks;
    }

    @Test
    public void opensAndShutsTheDoorsInTheEnd() {
        for (Block block : new Block[]{Blocks.OAK_DOOR, Blocks.OAK_FENCE_GATE, Blocks.OAK_TRAPDOOR}) {
            BlockState shut = block.defaultBlockState();
            BlockState open = shut.setValue(BlockStateProperties.OPEN, true);
            if (block != Blocks.OAK_TRAPDOOR) {
                assertEquals(1, clicksUntilDone(open, shut, true));
            }
            assertEquals(1, clicksUntilDone(shut, open, true));
            assertEquals(0, clicksUntilDone(shut, shut, true));
            assertEquals(0, clicksUntilDone(open, open, true));
        }
        assertFalse(chat.stream().anyMatch(line -> line.contains("Left")));
    }

    @Test
    public void doesNotOpenAndShutADoorForEver() {
        BlockState shut = Blocks.OAK_DOOR.defaultBlockState();
        int clicks = clicksUntilDone(shut.setValue(BlockStateProperties.OPEN, true), shut, false);
        assertTrue(clicks + " clicks", clicks > 0 && clicks < 6);
        assertSays("Left 1 door");
    }

    @Test
    public void shutsTheDoorAlsoWhenItPauses() {
        BlockState shut = Blocks.OAK_DOOR.defaultBlockState();
        put(11, 64, 9, shut.setValue(BlockStateProperties.OPEN, true));
        standAt(12, 64, 9);
        lookingAt = new BlockPos(11, 64, 9);
        builder.build("door", new StaticSchematic(new BlockState[][][]{{{shut, Blocks.AIR.defaultBlockState(), Blocks.GOLD_BLOCK.defaultBlockState()}}}), new Vec3i(11, 64, 9));
        assertTrue(ticksUntil(() -> baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_RIGHT)) >= 0);
        assertFalse(builder.isPaused());
        put(11, 64, 9, shut);
        assertTrue(ticksUntil(builder::isPaused) >= 0);
        assertSays("Missing materials");
    }

    @Test
    public void leavesADoorWithPowerAlone() {
        BlockState shut = Blocks.OAK_DOOR.defaultBlockState();
        assertEquals(0, clicksUntilDone(shut.setValue(BlockStateProperties.OPEN, true).setValue(BlockStateProperties.POWERED, true), shut, true));
    }

    @Test
    public void shutsADoorAtItsUpperHalfWhereItSeesOnlyThat() {
        BlockState shut = Blocks.OAK_DOOR.defaultBlockState();
        BlockState open = shut.setValue(BlockStateProperties.OPEN, true);
        put(11, 65, 6, open.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER));
        for (int x = 10; x < 13; x++) { // around the lower one, and he stands on the wall
            put(x, 64, 5, Blocks.STONE);
            put(x, 64, 7, Blocks.STONE);
        }
        put(10, 64, 6, Blocks.STONE);
        put(12, 64, 6, Blocks.STONE);
        put(11, 64, 6, open);
        put(11, 64, 9, Blocks.STONE);
        standAt(11, 65, 9);
        lookingAt = new BlockPos(11, 65, 6);
        builder.build("door", new StaticSchematic(new BlockState[][][]{{{shut, shut.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER)}}}), new Vec3i(11, 64, 6));
        assertTrue(ticksUntil(() -> baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_RIGHT)) >= 0);
    }

    /**
     * An open one is only as thick as a board at the edge, but it's placed shut and lies across all of the block then
     */
    @Test
    public void needsRoomForItAsItIsPlaced() {
        BlockState open = Blocks.OAK_TRAPDOOR.defaultBlockState().setValue(BlockStateProperties.OPEN, true); // to the north, so the board is in the south
        BlockPos pos = new BlockPos(11, 64, 9);
        assertTrue(builder.placementPlausible(pos, open));
        world.body = new AABB(11.2, 64, 8.8, 11.8, 65.8, 9.4);
        assertFalse(builder.placementPlausible(pos, open));
    }

    /**
     * It joins up with what he stands on, and is half a block higher. He clicked for it for a minute, half over the edge
     */
    @Test
    public void needsRoomForAFenceThatReachesOverToUs() {
        for (double north : new double[]{0, 0.35}) {
            put(12, 64, 8, Blocks.STONE);
            put(11, 64, 9, Blocks.STONE);
            standAt(11, 65, 9);
            world.body = new AABB(11.2, 65, 9.2 - north, 11.8, 66.8, 9.8 - north);
            player.getInventory().setItem(0, new ItemStack(Items.SPRUCE_FENCE, 64));
            builder.build("fence", new StaticSchematic(new BlockState[][][]{{{Blocks.SPRUCE_FENCE.defaultBlockState()}}}), new Vec3i(11, 64, 8));
            ticks(3, i -> { });
            PathingCommand command = builder.onTick(false, true);
            assertEquals(north + " to the north he goes to " + command.goal, north == 0, command.goal == null); // null while he places it from here
        }
    }

    @Test
    public void saysThatTwoSmallChestsAreNoBigOne() {
        BlockState small = Blocks.CHEST.defaultBlockState(); // it looks north, so the left one goes on to the east
        BlockState left = small.setValue(BlockStateProperties.CHEST_TYPE, net.minecraft.world.level.block.state.properties.ChestType.LEFT);
        BlockState right = small.setValue(BlockStateProperties.CHEST_TYPE, net.minecraft.world.level.block.state.properties.ChestType.RIGHT);
        for (boolean isBig : new boolean[]{true, false}) {
            chat.clear();
            put(11, 64, 11, isBig ? left : small);
            put(12, 64, 11, isBig ? right : small);
            builder.build("chest", new StaticSchematic(new BlockState[][][]{{{left}}, {{right}}}), new Vec3i(11, 64, 11));
            builder.onTick(false, true);
            assertFalse(builder.isActive());
            assertEquals(!isBig, chat.stream().anyMatch(line -> line.contains("11 64 11, 12 64 11") || line.contains("12 64 11, 11 64 11")));
        }
    }

    /**
     * Beside the end of another track it turns to that as soon as it's there. That's no reason to place it for ever
     */
    @Test
    public void aRailThatAlwaysTurnsAwayStaysAsItIs() {
        BlockState rail = Blocks.RAIL.defaultBlockState();
        standAt(13, 64, 11);
        player.getInventory().setItem(0, new ItemStack(Items.RAIL, 64));
        builder.build("track", new StaticSchematic(new BlockState[][][]{{{rail.setValue(BlockStateProperties.RAIL_SHAPE, RailShape.EAST_WEST)}}}), new Vec3i(11, 64, 11));
        for (int z = 8; z < 15; z++) {
            put(10, 64, z, Blocks.STONE);
        }
        player.setYRot(90);
        player.setXRot(35); // at it
        lookingAt = new BlockPos(11, 64, 11);
        int rounds = 0;
        for (; rounds < 12; rounds++) {
            put(11, 64, 11, Blocks.AIR);
            builder.onTick(false, true);
            put(11, 64, 11, rail);
            boolean takesItOut = false;
            for (int tick = 0; tick < 20 && builder.isActive() && !takesItOut; tick++) {
                builder.onTick(false, true);
                takesItOut = clicks();
            }
            if (!takesItOut) {
                break;
            }
        }
        assertTrue("took it out " + rounds + " times, " + chat, rounds > 1 && rounds < 6);
    }

    /**
     * From the ground we can see the top of a block that stands on it
     */
    @Test
    public void putsASignOnAPostFromTheGround() {
        put(SIZE, 64, 1, Blocks.STONE);
        player.getInventory().setItem(0, new ItemStack(Items.OAK_SIGN, 64));
        builder.build("sign", new StaticSchematic(new BlockState[][][]{{{Blocks.OAK_SIGN.defaultBlockState().setValue(BlockStateProperties.ROTATION_16, 4)}}}), new Vec3i(SIZE, 65, 1));
        PathingCommand command = builder.onTick(false, true);
        assertFalse("says " + chat, builder.isPaused());
        assertTrue("goes to " + command.goal, command.goal.isInGoal(SIZE + 1, 64, 1));
    }

    private void assertGoesBeside(PathingCommand command) {
        assertFalse("says " + chat, builder.isPaused());
        assertTrue("goes to " + command.goal, command.goal.isInGoal(SIZE + 1, 64, 1));
        assertFalse("the top of the floor can't be seen from there", command.goal.isInGoal(SIZE + 1, 62, 1));
    }

    // what never comes to an end

    private void ticks(int ticks, java.util.function.IntConsumer before) {
        for (int i = 0; i < ticks; i++) {
            before.accept(i);
            builder.onTick(false, true);
        }
    }

    // two holes in the cube, and one that is nearer. he stands between them and doesn't get to any
    private void goesRound() {
        put(0, 71, 0, Blocks.AIR);
        put(0, 71, 1, Blocks.AIR);
        put(7, 64, 7, Blocks.AIR);
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        standAt(12, 64, 12);
        start();
    }

    @Test
    public void triesTheRestAndThenSaysSoWhenItGoesRound() {
        goesRound();
        ticks(1100, i -> standAt(12 + i / 20 % 2, 64, 12));
        assertTrue("goes to the near one", builder.onTick(false, true).goal.isInGoal(7, 65, 7) || builder.onTick(false, true).goal.isInGoal(8, 64, 7));
        ticks(200, i -> standAt(12 + i / 20 % 2, 64, 12));
        assertFalse(builder.isPaused());
        PathingCommand rest = builder.onTick(false, true);
        assertFalse("leaves the near one", rest.goal.isInGoal(7, 65, 7) || rest.goal.isInGoal(8, 64, 7));
        assertTrue("goes to " + rest.goal, rest.goal.isInGoal(0, 72, 0));
        ticks(1300, i -> standAt(12 + i / 20 % 2, 64, 12));
        assertTrue(builder.isPaused());
        assertSays("back and forth");
        builder.resume();
        ticks(1100, i -> standAt(12 + i / 20 % 2, 64, 12));
        assertFalse(builder.isPaused());
    }

    @Test
    public void comesBackOnceTheRestIsDone() {
        goesRound();
        ticks(1300, i -> standAt(12 + i / 20 % 2, 64, 12));
        put(0, 71, 1, Blocks.STONE);
        ticks(3, i -> standAt(0, 72, 3));
        standAt(9, 64, 9);
        Goal rest = builder.onTick(false, true).goal;
        assertFalse("comes back after one", rest.isInGoal(7, 65, 7) || rest.isInGoal(8, 64, 7));
        put(0, 71, 0, Blocks.STONE);
        ticks(3, i -> standAt(0, 72, 3));
        standAt(12, 64, 12);
        rest = builder.onTick(false, true).goal;
        assertTrue("comes back once the rest is done", rest.isInGoal(7, 65, 7) || rest.isInGoal(8, 64, 7));
        ticks(1300, i -> standAt(12 + i / 20 % 2, 64, 12));
        assertTrue(builder.isPaused());
        assertSays("back and forth");
    }

    @Test
    public void takesThoseItLeftWhenThereIsNoWayWithoutThem() {
        goesRound();
        ticks(1300, i -> standAt(12 + i / 20 % 2, 64, 12));
        builder.onTick(true, true);
        Goal goal = builder.onTick(true, true).goal;
        assertTrue(goal.isInGoal(7, 65, 7) || goal.isInGoal(8, 64, 7));
    }

    private void breaks(int times, BlockState what, int x) {
        for (int i = 0; i < times; i++) {
            builder.onBroke(new BetterBlockPos(x, 64, 4 + i % 4), what);
        }
        builder.onTick(false, true);
        builder.onTick(false, true);
    }

    /**
     * For a furnace in a closed house he took hundreds of blocks out of its walls, and put them back
     */
    @Test
    public void doesNotBreakALotForOneBlock() {
        put(7, 71, 7, Blocks.AIR);
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        standAt(12, 64, 12);
        start();
        builder.onTick(false, true);
        breaks(100, Blocks.DIRT.defaultBlockState(), 9); // the ground is there to go through
        breaks(100, Blocks.OAK_PLANKS.defaultBlockState(), 40); // and what's on the way there
        breaks(100, Blocks.COBBLESTONE.defaultBlockState(), 1); // in the plan it's stone
        breaks(96, Blocks.OAK_PLANKS.defaultBlockState(), 9);
        assertFalse("says " + chat, builder.isPaused());
        breaks(1, Blocks.STONE.defaultBlockState(), 1); // as it should be
        assertTrue(builder.isPaused());
        assertSays("without breaking a lot");
        builder.resume();
        breaks(96, Blocks.STONE.defaultBlockState(), 1);
        assertFalse(builder.isPaused());
    }

    @Test
    public void whatComesAndGoesIsNoWork() {
        goesRound();
        standAt(9, 64, 7);
        ticks(3000, i -> put(7, 66, 7, i / 20 % 2 == 0 ? Blocks.DIRT : Blocks.STONE));
        assertTrue(builder.isPaused());
    }

    @Test
    public void slowWorkIsWork() {
        goesRound();
        ticks(6000, i -> {
            standAt(8 + i / 20 % 2, 64, 7);
            if (i % 1000 == 999) { // one block in that time
                put(7, 65 + i / 1000, 7, Blocks.STONE);
            } else if (i % 1000 == 0) {
                put(7, 65 + i / 1000, 7, Blocks.DIRT);
            }
        });
        assertFalse(builder.isPaused());
    }

    @Test
    public void aLongWayIsNoGoingRound() {
        goesRound();
        ticks(5000, i -> standAt(9 + i / 10 % 7, 64 + i / 70 % 60, 9 + i / 4200)); // never twice in the same place
        assertFalse(builder.isPaused());
    }

    /**
     * At 20 ticks a block he had paused before he was up there
     */
    @Test
    public void aLongWayUpIsNoGoingRound() {
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        builder.build("up there", new FillSchematic(1, 1, 1, Blocks.STONE.defaultBlockState()), new Vec3i(7, 184, 7));
        ticks(2400, i -> standAt(12, 64 + i / 20, 12));
        ticks(200, i -> standAt(12, 184, 12));
        assertFalse(builder.isPaused());
    }

    /**
     * Of what is built further away than that he sees nothing for a while
     */
    @Test
    public void buildingWithASmallScanRadiusIsNoGoingRound() {
        set(settings.builderTickScanRadius, 2);
        goesRound();
        ticks(6000, i -> {
            standAt(11 + i / 20 % 2, 64, 7);
            if (i % 1000 == 999) {
                put(7, 65 + i / 1000, 7, Blocks.STONE);
            } else if (i % 1000 == 0) {
                put(7, 65 + i / 1000, 7, Blocks.DIRT);
            }
        });
        assertFalse(builder.isPaused());
    }

    @Test
    public void waitsForSomebodyWhoStandsInTheLastPlace() {
        goesRound();
        put(0, 71, 0, Blocks.STONE);
        put(0, 71, 1, Blocks.STONE);
        friend = TestBaritone.allocate(TestPlayer.class);
        TestBaritone.set(Entity.class, friend, "level", world);
        TestBaritone.set(Entity.class, friend, "bb", new AABB(7.2, 64, 7.2, 7.8, 65.8, 7.8));
        ticks(6000, i -> standAt(12 + i / 20 % 2, 64, 12));
        assertFalse(builder.isPaused());
        friend = null;
        ticks(3000, i -> standAt(12 + i / 20 % 2, 64, 12));
        assertTrue(builder.isPaused());
    }

    @Test
    public void miningSomethingHardIsNoGoingRound() {
        put(8, 64, 9, Blocks.OBSIDIAN);
        builder.build("clear", new FillSchematic(1, 1, 1, Blocks.AIR.defaultBlockState()), new Vec3i(8, 64, 9));
        standAt(10, 64, 9);
        lookingAt = new BlockPos(8, 64, 9);
        ticks(5000, i -> { });
        assertTrue(clicks());
        assertFalse(builder.isPaused());
    }

    @Test
    public void jumpsDownFromARoofOnlyInCreative() {
        put(12, 64, 12, Blocks.DIRT);
        builder.build("clear", new FillSchematic(1, 1, 1, Blocks.AIR.defaultBlockState()), new Vec3i(12, 64, 12));
        standAt(7, 72, 7);
        for (GameType mode : new GameType[]{GameType.SURVIVAL, GameType.CREATIVE}) {
            gameType = mode;
            MutableMoveResult down = new MutableMoveResult();
            MovementDescend.cost(((PathingCommandContext) builder.onTick(false, true)).desiredCalcContext, 7, 72, 7, 8, 7, down);
            assertEquals(mode + " " + down.cost, mode == GameType.CREATIVE, down.cost < ActionCosts.COST_INF);
        }
    }

    /**
     * Up on his own wall in survival, with no way down but to dig through it
     */
    @Test
    public void putsAStepAtTheWallToGetDown() {
        set(settings.allowPlace, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        for (int y = 64; y < 74; y++) {
            put(7, y, 7, Blocks.STONE);
        }
        builder.build("wall", new FillSchematic(1, 11, 1, Blocks.STONE.defaultBlockState()), new Vec3i(7, 64, 7));
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        for (int top : new int[]{67, 68, 69, 74}) {
            standAt(15, 64, 15);
            CalculationContext context = ((PathingCommandContext) builder.onTick(false, true)).desiredCalcContext;
            MutableMoveResult down = new MutableMoveResult();
            MovementDescend.cost(context, 7, top, 7, 8, 7, down);
            assertEquals("from " + top, top == 67 ? 64 : top - 2, down.y);
            double through = MovementHelper.getMiningDurationTicks(context, 7, top - 1, 7, false) + MovementHelper.getMiningDurationTicks(context, 7, top - 2, 7, false);
            assertTrue(down.cost + ", through the wall " + through, down.cost < through);
        }
        assertEquals("elsewhere he doesn't", ActionCosts.COST_INF, new Object() {
            private double cost() {
                MutableMoveResult down = new MutableMoveResult();
                MovementDescend.cost(new CalculationContext(baritone), 7, 74, 7, 8, 7, down);
                return down.cost;
            }
        }.cost(), 0);
    }

    /**
     * With the plan as narrow as the wall those would stand beside it, and stay until the end
     */
    @Test
    public void takesOutTheStepHeCameDownOn() {
        set(settings.allowPlace, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        for (int y = 64; y < 74; y++) {
            put(7, y, 7, Blocks.STONE);
            put(7, y, 8, Blocks.STONE);
        }
        builder.build("wall", new FillSchematic(1, 11, 2, Blocks.STONE.defaultBlockState()), new Vec3i(7, 64, 7));
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        standAt(8, 74, 7);
        put(8, 71, 7, Blocks.DIRT);
        builder.onFooting(new BetterBlockPos(8, 71, 7));
        standAt(8, 72, 7);
        assertNotNull("not while he stands on it", builder.onTick(false, true).goal);
        put(8, 69, 8, Blocks.DIRT);
        standAt(8, 70, 8);
        put(8, 72, 7, Blocks.TORCH);
        assertNotNull("not with somebody's torch on it", builder.onTick(false, true).goal);
        put(8, 72, 7, Blocks.AIR);
        assertNull(builder.onTick(false, true).goal);
        put(8, 71, 7, Blocks.AIR);
        assertNotNull(builder.onTick(false, true).goal);
        builder.forgetLostFooting();
        put(8, 71, 7, Blocks.DIRT);
        assertNotNull("that's somebody else's", builder.onTick(false, true).goal);
    }

    /**
     * He gave up with the holes still open that he had cut into the walls
     */
    @Test
    public void closesWhatItHasOpenedBeforeItGivesUp() {
        put(7, 71, 7, Blocks.AIR);
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        standAt(9, 64, 4);
        start();
        builder.onTick(false, true);
        put(7, 65, 4, Blocks.AIR); // was right before
        breaks(97, Blocks.STONE.defaultBlockState(), 1);
        assertFalse("says " + chat, builder.isPaused());
        Goal goal = builder.onTick(false, true).goal;
        assertTrue("goes to " + goal, goal == null || goal.isInGoal(8, 65, 4) || goal.isInGoal(7, 66, 4));
        put(7, 65, 4, Blocks.STONE);
        for (int i = 0; i < 5; i++) {
            builder.onTick(false, true);
        }
        assertTrue(builder.isPaused());
        assertSays("without breaking a lot");
    }

    /**
     * What an old house has above the layer he's at goes too, and with buildIgnoreExisting a hill in the plan is ground like
     * the one beside it
     */
    @Test
    public void goesThroughWhatWouldGoLaterAndThroughAHillInThePlan() {
        put(7, 64, 7, Blocks.AIR);
        set(settings.buildInLayers, true);
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        standAt(12, 64, 12);
        start();
        builder.onTick(false, true);
        for (int i = 0; i < 200; i++) {
            builder.onBroke(new BetterBlockPos(1, 70, 4 + i % 4), Blocks.BRICKS.defaultBlockState());
        }
        builder.onTick(false, true);
        builder.onTick(false, true);
        assertFalse("says " + chat, builder.isPaused());
        set(settings.buildInLayers, false);
        set(settings.buildIgnoreExisting, true);
        for (int i = 0; i < 100; i++) {
            builder.onBroke(new BetterBlockPos(1, 64, 4 + i % 4), Blocks.DIRT.defaultBlockState());
        }
        builder.onTick(false, true);
        builder.onTick(false, true);
        assertFalse("says " + chat, builder.isPaused());
    }

    /**
     * With the layer of a door's upper half it paused, "Missing materials", and all below was still to be built
     */
    @Test
    public void fromTopToBottomADoorATorchAndSandComeWithTheLayerBelow() {
        fromTopToBottom(Blocks.AIR);
    }

    /**
     * It stood on dirt that the next layer digs out, and fell off again
     */
    @Test
    public void fromTopToBottomADoorWaitsForItsOwnFloor() {
        fromTopToBottom(Blocks.DIRT);
    }

    private void fromTopToBottom(Block floor) {
        set(settings.allowPlace, true);
        set(settings.buildInLayers, true);
        set(settings.layerOrder, true);
        BlockState[][][] plan = new BlockState[5][1][3];
        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockState door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.NORTH);
        for (int x = 0; x < 5; x++) {
            Arrays.fill(plan[x][0], stone);
        }
        plan[1][0][1] = door;
        plan[1][0][2] = door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER);
        plan[2][0][2] = Blocks.TORCH.defaultBlockState();
        plan[3][0][2] = Blocks.SAND.defaultBlockState();
        Vec3i at = new Vec3i(4, 64, 4);
        for (int x = 0; x < 5; x++) {
            put(4 + x, 66, 4, x == 0 || x == 4 ? Blocks.STONE : Blocks.AIR);
            put(4 + x, 65, 4, Blocks.AIR);
            put(4 + x, 64, 4, floor);
        }
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        player.getInventory().setItem(1, new ItemStack(Items.OAK_DOOR, 64));
        player.getInventory().setItem(2, new ItemStack(Items.TORCH, 64));
        player.getInventory().setItem(3, new ItemStack(Items.SAND, 64));
        standAt(6, 64, 9);
        builder.build("wall", new StaticSchematic(plan), at);
        ticks(20, i -> { });
        assertFalse("says " + chat, builder.isPaused());
        ISchematic layers = (ISchematic) TestBaritone.get(BuilderProcess.class, builder, "schematic");
        BlockState air = Blocks.AIR.defaultBlockState();
        assertTrue("has gone on to the next layer " + chat, layers.inSchematic(0, 1, 0, air));
        for (int x = 1; x < 4; x++) {
            assertEquals("and those come now, but the door has no floor yet", x > 1, layers.inSchematic(x, 2, 0, air));
        }
        assertFalse(layers.inSchematic(1, 1, 0, air));
    }

    /**
     * In a hill, where there's still dirt at its upper half
     */
    @Test
    public void inLayersADoorsUpperHalfComesWithTheLowerOne() {
        set(settings.allowPlace, true);
        set(settings.buildInLayers, true);
        BlockState door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.NORTH);
        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockState[][][] plan = {{{stone, door, door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER)}}, {{stone, stone, stone}}};
        put(4, 64, 4, Blocks.STONE);
        put(5, 64, 4, Blocks.STONE);
        put(4, 65, 4, Blocks.AIR);
        put(4, 66, 4, Blocks.DIRT);
        put(5, 65, 4, Blocks.STONE);
        put(5, 66, 4, Blocks.AIR);
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        player.getInventory().setItem(1, new ItemStack(Items.OAK_DOOR, 64));
        standAt(4, 64, 8);
        builder.build("wall", new StaticSchematic(plan), new Vec3i(4, 64, 4));
        ticks(5, i -> { });
        assertFalse("says " + chat, builder.isPaused());
        ISchematic layers = (ISchematic) TestBaritone.get(BuilderProcess.class, builder, "schematic");
        assertTrue("the dirt goes first", layers.inSchematic(0, 2, 0, Blocks.DIRT.defaultBlockState()));
        assertFalse(layers.inSchematic(1, 2, 0, Blocks.AIR.defaultBlockState()));
    }

    /**
     * Dirt was where the wall comes, and he hung the ladder on it. Behind that he didn't see the dirt any more
     */
    @Test
    public void hangsNoLadderOnDirtThatIsStillToComeOut() throws ReflectiveOperationException {
        set(settings.allowPlace, true);
        BlockState ladder = Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.SOUTH);
        BlockState[][][] plan = {{{Blocks.STONE.defaultBlockState()}, {ladder}}};
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        player.getInventory().setItem(1, new ItemStack(Items.LADDER, 64));
        put(4, 65, 4, Blocks.DIRT);
        standAt(4, 64, 6);
        builder.build("wall", new StaticSchematic(plan), new Vec3i(4, 65, 4));
        ticks(1, i -> { });
        assertTrue(hangsOnWhatComesOut(ladder));
        put(4, 65, 4, Blocks.STONE);
        assertFalse(hangsOnWhatComesOut(ladder));
    }

    private boolean hangsOnWhatComesOut(BlockState ladder) throws ReflectiveOperationException {
        return hangsOnWhatComesOut(builder.new BuilderCalculationContext(), ladder);
    }

    private boolean hangsOnWhatComesOut(BuilderProcess.BuilderCalculationContext bcc, BlockState ladder) throws ReflectiveOperationException {
        Method hangs = BuilderProcess.class.getDeclaredMethod("hangsOnWhatComesOut", BuilderProcess.BuilderCalculationContext.class, BetterBlockPos.class, BlockState.class);
        hangs.setAccessible(true);
        return (boolean) hangs.invoke(builder, bcc, new BetterBlockPos(4, 65, 5), ladder);
    }

    /**
     * Out of sight the map only says "stone" for planks. He took them for something that still has to come out, and didn't go
     * back to hang his last torch on them
     */
    @Test
    public void hangsATorchOnWhatHeCannotSeeFromHere() throws ReflectiveOperationException {
        set(settings.allowPlace, true);
        BlockState ladder = Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.SOUTH);
        player.getInventory().setItem(0, new ItemStack(Items.OAK_PLANKS, 64));
        player.getInventory().setItem(1, new ItemStack(Items.LADDER, 64));
        put(4, 65, 4, Blocks.STONE);
        standAt(4, 64, 6);
        builder.build("wall", new StaticSchematic(new BlockState[][][]{{{Blocks.OAK_PLANKS.defaultBlockState()}, {ladder}}}), new Vec3i(4, 65, 4));
        ticks(1, i -> { });
        assertTrue("and here he sees it", hangsOnWhatComesOut(ladder));
        BuilderProcess.BuilderCalculationContext farOff = builder.new BuilderCalculationContext();
        TestBaritone.set(CalculationContext.class, farOff, "bsi", new BlockStateInterface(new BetterWorldBorder(new WorldBorder()), -64, 384) {
            @Override
            protected BlockState getUncached(int x, int y, int z) {
                return Blocks.STONE.defaultBlockState();
            }

            @Override
            public boolean isLoaded(int x, int z) {
                return true;
            }

            @Override
            public boolean worldContainsLoadedChunk(int blockX, int blockZ) {
                return false;
            }
        });
        assertFalse(hangsOnWhatComesOut(farOff, ladder));
    }

    /**
     * On a wall that stands on ground that was there, he began at the top. The torch was to come with the layer below it, where
     * nothing was left to do, and he was done without it
     */
    @Test
    public void fromTopToBottomWhatWaitedComesEvenIfTheLayerBelowIsDone() {
        set(settings.allowPlace, true);
        set(settings.buildInLayers, true);
        set(settings.layerOrder, true);
        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState torch = Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.SOUTH);
        BlockState[][][] plan = new BlockState[SIZE][][];
        for (int x = 0; x < SIZE; x++) {
            plan[x] = new BlockState[][]{{stone, stone, stone}, {air, air, x == 0 ? torch : air}};
            for (int y = 64; y < 67; y++) {
                put(x, y, 0, y == 66 && (x == 0 || x == SIZE - 1) ? Blocks.AIR : Blocks.STONE);
                put(x, y, 1, Blocks.AIR);
            }
        }
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        player.getInventory().setItem(1, new ItemStack(Items.TORCH, 64));
        standAt(3, 64, 2);
        builder.build("garden wall", new StaticSchematic(plan), new Vec3i(0, 64, 0));
        ticks(1, i -> { });
        put(0, 66, 0, Blocks.STONE);
        ticks(1, i -> { });
        standAt(SIZE - 1, 64, 3); // not near enough to see the torch's place by chance
        put(SIZE - 1, 66, 0, Blocks.STONE);
        for (int i = 0; i < 10 && builder.isActive(); i++) {
            builder.onTick(false, true);
        }
        assertTrue("says " + chat, builder.isActive());
        standAt(2, 64, 3);
        put(0, 66, 1, torch);
        for (int i = 0; i < 10 && builder.isActive(); i++) {
            builder.onTick(false, true);
        }
        assertSays("Done building");
    }

    /**
     * A carpet needs something below it that isn't air, and water will do
     */
    @Test
    public void laysCarpetsOnWater() throws ReflectiveOperationException {
        Method holds = BuilderProcess.class.getDeclaredMethod("hasNothingToHoldIt", BuilderProcess.BuilderCalculationContext.class, BlockPos.class, BlockState.class);
        holds.setAccessible(true);
        set(settings.allowPlace, true);
        BlockState carpet = Blocks.CARPET.white().defaultBlockState();
        player.getInventory().setItem(0, new ItemStack(Items.CARPET.white(), 64));
        put(4, 64, 4, Blocks.WATER);
        put(4, 65, 4, Blocks.AIR);
        standAt(4, 64, 7);
        builder.build("canal", new StaticSchematic(new BlockState[][][]{{{carpet}}}), new Vec3i(4, 65, 4));
        ticks(1, i -> { });
        assertTrue(carpet.canSurvive(player.level(), new BlockPos(4, 65, 4)));
        assertFalse((boolean) holds.invoke(null, builder.new BuilderCalculationContext(), new BlockPos(4, 65, 4), carpet));
        assertTrue("and a torch falls in", (boolean) holds.invoke(null, builder.new BuilderCalculationContext(), new BlockPos(4, 65, 4), Blocks.TORCH.defaultBlockState()));
        put(4, 64, 4, Blocks.AIR);
        assertTrue((boolean) holds.invoke(null, builder.new BuilderCalculationContext(), new BlockPos(4, 65, 4), carpet));
    }

    /**
     * It has to be placed from outside, and he had only tried it from in here
     */
    @Test
    public void goesOutForADoorThatFacesTheOtherWay() {
        set(settings.allowPlace, true);
        BlockState door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.EAST);
        BlockState[][][] plan = {{{door, door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER)}}};
        BlockPos.betweenClosed(3, 64, 3, 9, 68, 9).forEach(pos -> put(pos.getX(), pos.getY(), pos.getZ(), Blocks.AIR));
        for (int z = 5; z <= 7; z++) {
            for (int y = 64; y <= 66; y++) {
                if (z != 6 || y == 66) {
                    put(6, y, z, Blocks.STONE);
                }
            }
        }
        player.getInventory().setItem(0, new ItemStack(Items.OAK_DOOR, 64));
        player.getInventory().setItem(1, new ItemStack(Items.COBBLESTONE, 64));
        standAt(7, 64, 6);
        builder.build("door", new StaticSchematic(plan), new Vec3i(6, 64, 6));
        for (int i = 0; i < 300 && !builder.isPaused() && TestBaritone.get(BuilderProcess.class, builder, "wayIn") == null; i++) {
            builder.onTick(true, true);
        }
        assertNotNull("says " + chat, TestBaritone.get(BuilderProcess.class, builder, "wayIn"));
    }

    /**
     * The searches ran out of time, and each took him to wherever it had got to. So there was never a word of no way at all
     */
    @Test
    public void opensTheWallWhenNoWayEverGetsHimToTheStep() {
        shutsAStepIn();
        for (int i = 0; i < 1000 && TestBaritone.get(BuilderProcess.class, builder, "wayIn") == null; i++) {
            standAt(2, 64, 4 + i / 30 % 5);
            builder.onTick(false, true);
        }
        assertNotNull("no way to it: " + chat, TestBaritone.get(BuilderProcess.class, builder, "wayIn"));
    }

    /**
     * He took out one, went off, and came back for the next with another hole
     */
    @Test
    public void takesAllTheStepsOutThroughTheSameHole() throws ReflectiveOperationException {
        shutsAStepIn();
        put(5, 65, 7, Blocks.COBBLESTONE);
        for (int i = 0; i < 300 && TestBaritone.get(BuilderProcess.class, builder, "wayIn") == null; i++) {
            builder.onTick(true, true);
        }
        Object wayIn = TestBaritone.get(BuilderProcess.class, builder, "wayIn");
        assertNotNull("no way to it: " + chat, wayIn);
        BetterBlockPos first = (BetterBlockPos) field(wayIn, "pos");
        BetterBlockPos stand = (BetterBlockPos) field(wayIn, "stand");
        for (Object out : (Set<?>) field(wayIn, "takeOut")) {
            put(((BetterBlockPos) out).x, ((BetterBlockPos) out).y, ((BetterBlockPos) out).z, Blocks.AIR);
        }
        put(first.x, first.y, first.z, Blocks.AIR);
        standAt(stand.x, stand.y, stand.z);
        builder.onTick(false, true);
        Object next = TestBaritone.get(BuilderProcess.class, builder, "wayIn");
        assertNotNull("goes off with the other one still in there", next);
        assertEquals(stand, field(next, "stand"));
        assertEquals(first.z == 6 ? 7 : 6, ((BetterBlockPos) field(next, "pos")).z);
    }

    /**
     * That one he doesn't take out from up there. He went off it and back for more than two minutes
     */
    @Test
    public void leavesTheStepHeStandsOnForAnotherWay() throws ReflectiveOperationException {
        shutsAStepIn();
        put(5, 65, 7, Blocks.COBBLESTONE);
        for (int i = 0; i < 300 && TestBaritone.get(BuilderProcess.class, builder, "wayIn") == null; i++) {
            builder.onTick(true, true);
        }
        Object wayIn = TestBaritone.get(BuilderProcess.class, builder, "wayIn");
        BetterBlockPos first = (BetterBlockPos) field(wayIn, "pos");
        BetterBlockPos above = new BetterBlockPos(5, 66, first.z == 6 ? 7 : 6);
        java.lang.reflect.Field stand = wayIn.getClass().getDeclaredField("stand");
        stand.setAccessible(true);
        stand.set(wayIn, above);
        put(first.x, first.y, first.z, Blocks.AIR);
        standAt(above.x, above.y, above.z);
        builder.onTick(false, true);
        Object next = TestBaritone.get(BuilderProcess.class, builder, "wayIn");
        assertFalse("stands on it", next != null && field(next, "pos").equals(above.below()) && field(next, "stand").equals(above));
    }

    /**
     * The row of stairs at the edge of a roof: he laid something as he came along, dug it out from below, and laid it again
     * on his way back, seven times
     */
    @Test
    public void doesNotLayTheWrongThingOnTheWayAgain() {
        set(settings.allowPlace, true);
        BlockState stairs = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH);
        player.getInventory().setItem(0, new ItemStack(Items.OAK_STAIRS, 64));
        player.getInventory().setItem(1, new ItemStack(Items.COBBLESTONE, 64));
        for (int x = 4; x < 7; x++) {
            put(x, 66, 4, Blocks.AIR);
        }
        put(4, 65, 4, Blocks.STONE);
        standAt(4, 64, 8);
        player.setYRot(180);
        builder.build("eave", new StaticSchematic(new BlockState[][][]{{{stairs}}, {{stairs}}, {{stairs}}}), new Vec3i(4, 66, 4));
        assertEquals("on the way", 0, costOfAStep(builder.onTick(false, true), 5, 66, 4), 0);
        put(5, 66, 4, stairs.setValue(StairBlock.FACING, Direction.WEST));
        builder.onTick(false, true);
        put(5, 66, 4, Blocks.AIR);
        PathingCommand command = builder.onTick(false, true);
        assertEquals("the same again", ActionCosts.COST_INF, costOfAStep(command, 5, 66, 4), 0);
        assertEquals(0, costOfAStep(command, 6, 66, 4), 0);
        player.setYRot(0);
        double before = costOfAStep(builder.onTick(false, true), 6, 66, 4); // a cobblestone to walk on
        for (int i = 0; i < 2; i++) {
            put(6, 66, 4, Blocks.COBBLESTONE);
            builder.onTick(false, true);
            put(6, 66, 4, Blocks.AIR);
            command = builder.onTick(false, true);
        }
        assertEquals("only where there's no other way", 10 * before, costOfAStep(command, 6, 66, 4), 1);
    }
    /**
     * A roof with its stairs the wrong way round was there before. He took them out, and then walked over none of the new ones
     */
    @Test
    public void laysStairsOnTheWayWhereOthersHadTheWrongOnes() {
        set(settings.allowPlace, true);
        BlockState stairs = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH);
        player.getInventory().setItem(0, new ItemStack(Items.OAK_STAIRS, 64));
        for (int x = 4; x < 7; x++) {
            put(x, 66, 4, x == 5 ? stairs.setValue(StairBlock.FACING, Direction.WEST) : Blocks.AIR.defaultBlockState());
        }
        put(4, 65, 4, Blocks.STONE);
        standAt(4, 64, 8);
        player.setYRot(180);
        builder.build("eave", new StaticSchematic(new BlockState[][][]{{{stairs}}, {{stairs}}, {{stairs}}}), new Vec3i(4, 66, 4));
        builder.onTick(false, true);
        put(5, 66, 4, Blocks.AIR);
        assertEquals(0, costOfAStep(builder.onTick(false, true), 5, 66, 4), 0);
        put(5, 66, 4, stairs.setValue(StairBlock.FACING, Direction.WEST));
        builder.onTick(false, true);
        put(5, 66, 4, Blocks.AIR);
        assertEquals("that one was his", ActionCosts.COST_INF, costOfAStep(builder.onTick(false, true), 5, 66, 4), 0);
    }

    /**
     * Planks turn out right from everywhere. Once there had been dirt in that place twice he never went on over them
     */
    @Test
    public void laysPlanksOnTheWayWhereDirtHasBeen() {
        set(settings.allowPlace, true);
        BlockState planks = Blocks.OAK_PLANKS.defaultBlockState();
        player.getInventory().setItem(0, new ItemStack(Items.OAK_PLANKS, 64));
        for (int x = 4; x < 7; x++) {
            put(x, 66, 4, Blocks.AIR);
        }
        put(4, 65, 4, Blocks.STONE);
        standAt(4, 64, 8);
        builder.build("deck", new StaticSchematic(new BlockState[][][]{{{planks}}, {{planks}}, {{planks}}}), new Vec3i(4, 66, 4));
        assertEquals("on the way", 0, costOfAStep(builder.onTick(false, true), 5, 66, 4), 0);
        for (int i = 0; i < 3; i++) {
            put(5, 66, 4, Blocks.DIRT);
            builder.onTick(false, true);
            put(5, 66, 4, Blocks.AIR);
            assertEquals("after " + i, 0, costOfAStep(builder.onTick(false, true), 5, 66, 4), 0);
        }
    }

    /**
     * In a hill he went through his own glass a hundred times, until he had no more of it, as a hole in the ground cost four times as much
     */
    @Test
    public void digsAHoleRatherThanOpenTheWallForEachOne() {
        builder.build("box", new FillSchematic(3, 4, 3, Blocks.COBBLESTONE.defaultBlockState()), new Vec3i(7, 64, 7));
        standAt(7, 65, 14); // sees them and can't reach them
        builder.onTick(false, true);
        for (int i = 0; i < 9; i++) {
            put(7 + i % 3, 64 + i / 3, 9, Blocks.COBBLESTONE);
        }
        CalculationContext way = ((PathingCommandContext) builder.onTick(false, true)).desiredCalcContext;
        BlockState dirt = Blocks.DIRT.defaultBlockState();
        assertEquals(40, way.breakCostMultiplierAt(8, 64, 10, dirt), 0);
        for (int i = 0; i < 8; i++) {
            put(7 + i % 3, 64 + i / 3, 9, Blocks.AIR);
        }
        builder.onTick(false, true);
        way = ((PathingCommandContext) builder.onTick(false, true)).desiredCalcContext;
        assertEquals(10, way.breakCostMultiplierAt(8, 64, 10, dirt), 0);
        assertEquals("somebody's", 40, way.breakCostMultiplierAt(8, 64, 11, Blocks.BRICKS.defaultBlockState()), 0);
    }


    /**
     * After 600 ticks without a block placed he looks at all of it again. On his way to a step that was the end of the game,
     * as soon as that one was out
     */
    @Test
    public void goesOnWhenTheWayToAStepTakesLong() throws ReflectiveOperationException {
        shutsAStepIn();
        for (int i = 0; i < 300 && TestBaritone.get(BuilderProcess.class, builder, "wayIn") == null; i++) {
            builder.onTick(true, true);
        }
        Object wayIn = TestBaritone.get(BuilderProcess.class, builder, "wayIn");
        assertNotNull("no way to it: " + chat, wayIn);
        TestBaritone.set(BuilderProcess.class, builder, "allStepsStay", true); // the last block took him that long as well
        for (int i = 0; i < 620; i++) {
            standAt(2, 64, 4 + i / 30 % 5);
            builder.onTick(false, true);
        }
        assertSame(wayIn, TestBaritone.get(BuilderProcess.class, builder, "wayIn"));
        BetterBlockPos step = (BetterBlockPos) field(wayIn, "pos");
        put(step.x, step.y, step.z, Blocks.AIR);
        builder.onTick(false, true);
        assertEquals(null, TestBaritone.get(BuilderProcess.class, builder, "wayIn"));
        assertFalse(builder.isPaused());
    }

    private static Object field(Object of, String name) throws ReflectiveOperationException {
        java.lang.reflect.Field field = of.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(of);
    }

    private void shutsAStepIn() {
        set(settings.allowPlace, true);
        BlockState[][][] box = new BlockState[5][5][5];
        LongOpenHashSet ours = (LongOpenHashSet) TestBaritone.get(BuilderProcess.class, builder, "ours");
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 5; z++) {
                for (int y = 0; y < 5; y++) {
                    boolean isWall = x == 0 || z == 0 || y == 0 || x == 4 || z == 4 || y == 4;
                    box[x][z][y] = (isWall ? Blocks.STONE : Blocks.AIR).defaultBlockState();
                }
            }
        }
        Vec3i at = new Vec3i(4, 64, 4);
        place(box, at);
        put(5, 65, 6, Blocks.COBBLESTONE);
        player.getInventory().setItem(0, new ItemStack(Items.COBBLESTONE, 64));
        player.getInventory().setItem(1, new ItemStack(Items.STONE, 64));
        standAt(2, 64, 6);
        builder.build("box", new StaticSchematic(box), at);
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 5; z++) {
                for (int y = 0; y < 5; y++) {
                    ours.add(BetterBlockPos.longHash(4 + x, 64 + y, 4 + z));
                }
            }
        }
    }

    /**
     * In a tower with a round roof. He went up to it and down again for ever
     */
    @Test
    public void opensTheWallForAStepThatHeHasShutIn() {
        shutsAStepIn();
        for (int i = 0; i < 300 && TestBaritone.get(BuilderProcess.class, builder, "wayIn") == null; i++) {
            builder.onTick(true, true);
        }
        assertNotNull("no way to it: " + chat, TestBaritone.get(BuilderProcess.class, builder, "wayIn"));
        assertFalse(builder.isPaused());
        LongOpenHashSet out = (LongOpenHashSet) TestBaritone.get(BuilderProcess.class, builder, "takenOut");
        assertEquals("only what's in between", 1, out.size());
        BlockPos opened = null;
        for (BlockPos pos : BlockPos.betweenClosed(4, 65, 4, 8, 68, 8)) {
            opened = out.contains(BetterBlockPos.longHash(pos.getX(), pos.getY(), pos.getZ())) ? pos.immutable() : opened;
        }
        assertNotNull("in the wall or the roof", opened);
        put(opened.getX(), opened.getY(), opened.getZ(), Blocks.AIR); // it's out now, so he sees it
        builder.onTick(false, true);
        assertNotNull(TestBaritone.get(BuilderProcess.class, builder, "wayIn"));
        put(5, 65, 6, Blocks.AIR);
        PathingCommand closes = builder.onTick(false, true);
        assertEquals(null, TestBaritone.get(BuilderProcess.class, builder, "wayIn"));
        assertFalse("and closes it again", builder.isPaused());
        assertTrue(builder.isActive());
    }

    @Test
    public void saysSoWhenABlockNeverBreaks() {
        put(8, 64, 9, Blocks.DIRT);
        builder.build("clear", new FillSchematic(1, 1, 1, Blocks.AIR.defaultBlockState()), new Vec3i(8, 64, 9));
        standAt(10, 64, 9);
        lookingAt = new BlockPos(8, 64, 9);
        ticks(1000, i -> { });
        assertFalse(builder.isPaused());
        ticks(2000, i -> { });
        assertTrue(builder.isPaused());
        assertSays("back and forth");
    }

    @Test
    public void leavesWhatItClimbsOnAgainAndAgain() {
        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        builder.build("two", new StaticSchematic(new BlockState[][][]{{{air, air, air, air, air, stone}}}), new Vec3i(10, 64, 5));
        standAt(12, 64, 5);
        lookingAt = new BlockPos(10, 64, 5);
        for (int times = 1; times <= 3; times++) {
            put(10, 64, 5, Blocks.DIRT);
            ticks(10, i -> { });
            assertEquals("takes it down the " + times + ". time", times < 3, clicks());
            assertEquals("has something to do right beside it", times < 3, builder.onTick(false, true).goal == null || builder.onTick(false, true).goal.isInGoal(11, 64, 5));
            if (times < 3) {
                put(10, 64, 5, Blocks.AIR);
                ticks(10, i -> { });
            }
        }
        put(10, 69, 5, Blocks.STONE);
        ticks(10, i -> { });
        assertTrue("and once all is placed it goes", clicks());
    }

    /**
     * In the middle of the jump onto his first step he was above the one that he was on his way to. So that was no longer
     * somewhere to go, the next way led elsewhere, and once he had landed it was the first one again. He hopped for minutes
     */
    @Test
    public void doesNotTurnRoundInTheMiddleOfAJump() {
        BlockState air = Blocks.AIR.defaultBlockState();
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        builder.build("up", new StaticSchematic(new BlockState[][][]{{{air, air, air, air, air, air, air, air, Blocks.STONE.defaultBlockState()}}}), new Vec3i(10, 64, 5));
        put(10, 64, 5, Blocks.DIRT);
        standAt(15, 64, 10);
        assertTrue(builder.onTick(false, true).goal.isInGoal(11, 64, 5));
        standAt(15, 65, 10);
        player.inTheAir = true;
        assertTrue("turns round", builder.onTick(false, true).goal.isInGoal(11, 64, 5));
        player.inTheAir = false;
        assertFalse("goes back down", builder.onTick(false, true).goal.isInGoal(11, 64, 5));
    }

    @Test
    public void doesNotGoDownForWhatItCameUpOn() {
        BlockState air = Blocks.AIR.defaultBlockState();
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        builder.build("up", new StaticSchematic(new BlockState[][][]{{{air, air, air, air, air, air, air, air, Blocks.STONE.defaultBlockState()}}}), new Vec3i(10, 64, 5));
        put(10, 64, 5, Blocks.DIRT);
        standAt(15, 64, 10);
        assertTrue("takes it out from down there", builder.onTick(false, true).goal.isInGoal(11, 64, 5));
        standAt(15, 70, 10);
        assertFalse("goes back down", builder.onTick(false, true).goal.isInGoal(11, 64, 5));
        put(10, 72, 5, Blocks.STONE);
        ticks(5, i -> { });
        assertTrue("and once all is placed it goes", builder.onTick(false, true).goal.isInGoal(11, 64, 5));
    }

    /**
     * On a roof with a step left in the room below he opened the roof, turned round to close it, as that was something to
     * place, and opened it again next to that, up to four times for each block of it, and then he gave up
     */
    @Test
    public void goesOnToAStepThroughTheHoleThatItHasOpenedForThat() {
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState stone = Blocks.STONE.defaultBlockState();
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        for (int times : new int[]{1, 3}) { // the third time it stays while there's something to place
            put(10, 64, 5, Blocks.DIRT);
            put(11, 71, 5, Blocks.STONE);
            builder.build("roof", new StaticSchematic(new BlockState[][][]{{{air, air, air, air, air, air, air, air}}, {{null, null, null, null, null, null, null, stone}}}), new Vec3i(10, 64, 5));
            standAt(12, 67, 7);
            for (int i = 1; i < times; i++) {
                ticks(3, tick -> { });
                put(10, 64, 5, Blocks.AIR);
                put(11, 71, 5, Blocks.AIR); // so that it isn't done in between
                ticks(3, tick -> { });
                put(10, 64, 5, Blocks.DIRT);
                put(11, 71, 5, Blocks.STONE);
            }
            standAt(11, 72, 5);
            ticks(3, tick -> { });
            assertTrue("doesn't set off, " + times, builder.onTick(false, true).goal.isInGoal(9, 64, 5));
            put(11, 71, 5, Blocks.AIR);
            standAt(11, 71, 5);
            ticks(3, tick -> { });
            assertTrue("turns round, " + times, builder.onTick(false, true).goal.isInGoal(9, 64, 5));
        }
    }

    @Test
    public void doesNotTurnRoundForTheFirstStepToOneFarAbove() {
        set(settings.distanceTrim, true);
        BlockState[] column = new BlockState[21];
        Arrays.fill(column, Blocks.AIR.defaultBlockState());
        column[20] = Blocks.STONE.defaultBlockState();
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        builder.build("spire", new StaticSchematic(new BlockState[][][]{{column}}), new Vec3i(10, 64, 5));
        standAt(12, 64, 5);
        lookingAt = new BlockPos(10, 64, 5);
        for (int times = 1; times <= 3; times++) {
            put(10, 64, 5, Blocks.DIRT);
            ticks(10, i -> { });
            assertEquals("takes it down the " + times + ". time", times < 3, clicks());
            if (times < 3) {
                put(10, 64, 5, Blocks.AIR);
                ticks(10, i -> { });
            }
        }
    }

    /**
     * The same with a whole column: he took down each new block of it twice before he went on up
     */
    @Test
    public void doesNotTurnRoundForAnyOfTheColumnUpToOneFarAbove() {
        set(settings.distanceTrim, true);
        set(settings.allowPlace, true);
        BlockState[] column = new BlockState[21];
        Arrays.fill(column, Blocks.AIR.defaultBlockState());
        column[20] = Blocks.STONE.defaultBlockState();
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        builder.build("spire", new StaticSchematic(new BlockState[][][]{{column}}), new Vec3i(10, 64, 5));
        standAt(13, 64, 5);
        ticks(3, i -> { });
        put(10, 64, 5, Blocks.DIRT);
        builder.onFooting(new BetterBlockPos(10, 64, 5));
        standAt(10, 65, 5);
        PathingCommand command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, goesInto(command, 10, 85, 5));
    }

    /**
     * Up there we'd have to climb again for them once the others are done
     */
    @Test
    public void takesTheColumnDownBeforeItGoesOnToTheNextSpire() {
        set(settings.distanceTrim, true);
        set(settings.allowPlace, true);
        BlockState[][][] two = new BlockState[21][1][21];
        for (BlockState[][] slice : two) {
            Arrays.fill(slice[0], Blocks.AIR.defaultBlockState());
        }
        two[0][0][20] = Blocks.STONE.defaultBlockState();
        two[20][0][20] = Blocks.STONE.defaultBlockState();
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        builder.build("spires", new StaticSchematic(two), new Vec3i(10, 64, 5));
        standAt(13, 64, 5);
        ticks(3, i -> { });
        put(10, 84, 5, Blocks.STONE);
        for (int y = 74; y < 84; y++) {
            put(10, y, 5, Blocks.DIRT);
            builder.onFooting(new BetterBlockPos(10, y, 5));
        }
        standAt(10, 85, 5);
        PathingCommand command = builder.onTick(false, true);
        assertFalse("goes to " + command.goal, goesInto(command, 30, 85, 5));
    }

    @Test
    public void digsOnUnderGravelThatKeepsFalling() {
        BlockState air = Blocks.AIR.defaultBlockState();
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        builder.build("two", new StaticSchematic(new BlockState[][][]{{{air, air, air, air, air, Blocks.STONE.defaultBlockState()}}}), new Vec3i(10, 64, 5));
        standAt(12, 64, 5);
        lookingAt = new BlockPos(10, 64, 5);
        for (int times = 1; times <= 9; times++) {
            put(10, 64, 5, Blocks.GRAVEL);
            ticks(10, i -> { });
            assertTrue("digs it the " + times + ". time", clicks());
            put(10, 64, 5, Blocks.AIR);
            ticks(10, i -> { });
        }
    }

    /**
     * An upright log is how the item says, but it only gets upright from a click on what is below or above it
     */
    @Test
    public void leavesTheOnlyBlockToClickOnForAnUprightLog() {
        BlockState air = Blocks.AIR.defaultBlockState();
        player.getInventory().setItem(0, new ItemStack(Items.OAK_LOG, 64));
        player.getInventory().setItem(1, new ItemStack(Items.COBBLESTONE, 64));
        put(10, 64, 4, Blocks.STONE); // nothing to click on: that would only lay it down
        builder.build("log", new StaticSchematic(new BlockState[][][]{{{air, Blocks.OAK_LOG.defaultBlockState()}}}), new Vec3i(10, 64, 5));
        put(10, 64, 5, Blocks.COBBLESTONE); // what he climbed on
        standAt(12, 64, 5);
        lookingAt = new BlockPos(10, 64, 5);
        builder.onTick(false, false); // on the way, and knows by now what there is to place
        ticks(10, i -> { });
        assertFalse("takes away what the log has to stand on", clicks());
        put(10, 65, 5, Blocks.OAK_LOG);
        ticks(10, i -> { });
        assertTrue("and once it's there that goes", clicks());
    }

    /**
     * What an upright log above a gap was clicked onto was closed in, and it dug for that from below
     */
    @Test
    public void closesAGapOnlyOnceTheLogAboveItIsThere() {
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState log = Blocks.OAK_LOG.defaultBlockState();
        set(settings.allowPlace, true);
        set(settings.allowBreak, true);
        player.getInventory().setItem(0, new ItemStack(Items.OAK_LOG, 64));
        player.getInventory().setItem(1, new ItemStack(Items.COBBLESTONE, 64));
        BlockState[][][] plan = {{{log, log}, {log, log}, {log, log}}, {{log, air}, {air, log}, {log, log}}, {{log, log}, {log, log}, {log, log}}};
        Vec3i at = new Vec3i(10, 64, 5);
        builder.build("logs", new StaticSchematic(plan), at);
        standAt(11, 64, 3);
        builder.onTick(false, true);
        place(plan, at);
        put(11, 64, 5, Blocks.AIR);
        put(11, 65, 6, Blocks.AIR);
        builder.onTick(false, true);
        ticks(10, i -> assertFalse("closes it", baritone.getInputOverrideHandler().isInputForcedDown(Input.SNEAK)));
        PathingCommand command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, goesInto(command, 11, 65, 6));
        put(11, 64, 6, Blocks.COBBLESTONE);
        put(11, 65, 6, Blocks.OAK_LOG);
        lookingAt = new BlockPos(11, 64, 6);
        assertTrue("leaves it in there", clicksWithinASecond());
        put(11, 64, 6, Blocks.AIR);
        assertTrue("leaves it open", ticksUntil(() -> baritone.getInputOverrideHandler().isInputForcedDown(Input.SNEAK)) >= 0);
        put(11, 64, 5, Blocks.OAK_LOG);
        builder.onTick(false, true);
        assertSays("Done building");
    }

    /**
     * To click on for a log that lies there has to be something beside it, two high here. One high he took it out again
     */
    @Test
    public void goesOnUpToPutSomethingBesideIt() {
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState log = Blocks.OAK_LOG.defaultBlockState().setValue(BlockStateProperties.AXIS, Direction.Axis.X);
        set(settings.allowPlace, true);
        player.getInventory().setItem(0, new ItemStack(Items.OAK_LOG, 64));
        player.getInventory().setItem(1, new ItemStack(Items.COBBLESTONE, 64));
        builder.build("log", new StaticSchematic(new BlockState[][][]{{{air, air}}, {{air, log}}, {{air, air}}}), new Vec3i(9, 64, 5));
        standAt(11, 64, 5);
        PathingCommand command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, goesInto(command, 11, 66, 5) && goesInto(command, 9, 66, 5));
        put(11, 64, 5, Blocks.COBBLESTONE);
        standAt(11, 65, 5);
        lookingAt = new BlockPos(11, 64, 5);
        for (int i = 0; i < 3; i++) {
            command = builder.onTick(false, true);
            assertTrue("goes to " + command.goal, goesInto(command, 11, 66, 5));
            assertFalse("takes out what he stands on", clicks());
        }
        put(11, 64, 5, Blocks.DIAMOND_BLOCK); // that's not from him
        builder.onTick(false, true);
        assertTrue("goes to " + command.goal, clicksWithinASecond() || !goesInto(builder.onTick(false, true), 11, 66, 5));
    }

    /**
     * What he stood on when he placed the one above it, with walls around it but for a gap one high
     */
    @Test
    public void takesOutAStepThroughTheGap() {
        BlockState air = Blocks.AIR.defaultBlockState();
        put(9, 64, 5, Blocks.STONE);
        put(10, 64, 4, Blocks.STONE);
        put(10, 64, 6, Blocks.STONE);
        put(10, 65, 5, Blocks.STONE);
        put(11, 65, 5, Blocks.STONE);
        put(10, 64, 5, Blocks.COBBLESTONE);
        builder.build("hole", new StaticSchematic(new BlockState[][][]{{{air}}}), new Vec3i(10, 64, 5));
        standAt(14, 64, 9);
        PathingCommand command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, goesInto(command, 12, 64, 5) && goesInto(command, 13, 64, 5));
        assertFalse("goes to " + command.goal, goesInto(command, 8, 64, 5) || goesInto(command, 12, 65, 5));
        put(11, 65, 5, Blocks.AIR);
        command = builder.onTick(false, true);
        assertFalse("goes to " + command.goal, goesInto(command, 12, 64, 5));
    }

    /**
     * In a wall there's always a way in from the front, also with what is beside it in the wall already there
     */
    @Test
    public void fillsTheWaterInAWallBesideWhatIsBuilt() {
        buildInAPond(3);
        for (int y = 61; y < 66; y++) {
            put(11, y, 12, Blocks.OAK_PLANKS);
            put(13, y, 12, Blocks.OAK_PLANKS);
        }
        builder.build("wall", new FillSchematic(3, 5, 1, Blocks.OAK_PLANKS.defaultBlockState()), new Vec3i(11, 61, 12));
        PathingCommand command = builder.onTick(false, true);
        assertFalse("goes to " + command.goal, goesInto(command, 12, 62, 12)); // not diving
    }

    // what it lacks for the first one is missing for good, so that waits, and then there's another one
    private void buildAfterOneThatWaits(BlockState wanted, BlockState besideIt, ISchematic then, Vec3i at) {
        standAt(14, 64, 9);
        builder.build("house", new StaticSchematic(new BlockState[][][]{{{wanted}}, {{besideIt}}, {{Blocks.DIAMOND_BLOCK.defaultBlockState()}}}), new Vec3i(11, 64, 9));
        for (int tick = 0; tick < 1500 && !builder.isPaused(); tick++) { // he'd shut the door first, and doesn't get there
            builder.onTick(false, true);
        }
        assertTrue(builder.isPaused());
        chat.clear();
        builder.build("other", then, at);
        for (int tick = 0; tick < 30 && builder.isActive(); tick++) {
            builder.onTick(false, true);
        }
        assertFalse(builder.isActive());
    }

    /**
     * The doors of the one before aren't in the next plan, and asking it about them would throw
     */
    @Test
    public void forgetsTheDoorsOfTheBuildBefore() {
        BlockState shut = Blocks.OAK_DOOR.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();
        put(11, 64, 9, shut.setValue(BlockStateProperties.OPEN, true));
        BlockState[][][] nothing = {{{null}}, {{air}}};
        CompositeSchematic area = new CompositeSchematic(0, 0, 0);
        area.put(new FillSchematic(2, 2, 2, air), 0, 0, 0);
        buildAfterOneThatWaits(shut, air, new FillSchematic(1, 1, 1, Blocks.STONE.defaultBlockState()), new Vec3i(2, 64, 2));
        buildAfterOneThatWaits(shut, air, new StaticSchematic(nothing), new Vec3i(11, 64, 9));
        buildAfterOneThatWaits(shut, air, area, new Vec3i(13, 66, 13));
    }

    @Test
    public void forgetsTheChestsOfTheBuildBefore() {
        BlockState small = Blocks.CHEST.defaultBlockState();
        put(11, 64, 9, small);
        put(12, 64, 9, small);
        buildAfterOneThatWaits(small.setValue(BlockStateProperties.CHEST_TYPE, ChestType.LEFT), small.setValue(BlockStateProperties.CHEST_TYPE, ChestType.RIGHT),
                new FillSchematic(1, 1, 1, Blocks.STONE.defaultBlockState()), new Vec3i(2, 64, 2));
        assertFalse("says " + chat, chat.stream().anyMatch(line -> line.contains("small chests")));
    }

    /**
     * In creative it's gone at once, and comes out of the hand flat. The server turns it a moment later
     */
    @Test
    public void aCornerThatIsLaidOnceMoreGetsItsTimeToTurn() {
        put(10, 64, 11, rail(RailShape.EAST_WEST));
        put(11, 64, 12, rail(RailShape.NORTH_SOUTH));
        put(11, 64, 11, rail(RailShape.NORTH_WEST));
        buildACorner();
        assertTrue(ticksUntil(this::clicks) >= 0);
        put(11, 64, 11, Blocks.AIR);
        builder.onTick(false, true);
        put(11, 64, 11, rail(RailShape.EAST_WEST));
        assertTrue(ticksUntil(this::clicks) >= 15);
    }

    /**
     * A trapdoor in a floor that is to stand open in the end
     */
    @Test
    public void doesNotOpenATrapdoorBelowSomebody() {
        BlockState shut = Blocks.OAK_TRAPDOOR.defaultBlockState().setValue(BlockStateProperties.HALF, Half.TOP);
        put(11, 63, 9, shut);
        standAt(12, 64, 9);
        lookingAt = new BlockPos(11, 63, 9);
        friend = TestBaritone.allocate(TestPlayer.class);
        TestBaritone.set(Entity.class, friend, "level", world);
        TestBaritone.set(Entity.class, friend, "bb", new AABB(11.2, 64, 9.2, 11.8, 65.8, 9.8));
        builder.build("lid", new StaticSchematic(new BlockState[][][]{{{shut.setValue(BlockStateProperties.OPEN, true)}}}), new Vec3i(11, 63, 9));
        for (int tick = 0; tick < 200; tick++) {
            builder.onTick(false, true);
            assertFalse(baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_RIGHT));
        }
        friend = null;
        assertTrue(ticksUntil(() -> baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_RIGHT)) >= 0);
    }

    /**
     * High up with one foot on a trapdoor that the plan wants open, and nothing but air under it
     */
    @Test
    public void doesNotOpenATrapdoorThatHoldsHim() {
        BlockState shut = Blocks.OAK_TRAPDOOR.defaultBlockState().setValue(BlockStateProperties.HALF, Half.TOP);
        for (double over : new double[]{0.5, 1.04, 1.25}) {
            BetterBlockPos lid = new BetterBlockPos(10, 74, 3);
            put(10, 74, 3, shut);
            standAt(10, 75, 3);
            double x = lid.x + over;
            feet = new BetterBlockPos((int) Math.floor(x), 75, 3);
            TestBaritone.set(Entity.class, player, "position", new Vec3(x, 75, 3.5));
            TestBaritone.set(Entity.class, player, "bb", new AABB(x - 0.3, 75, 3.2, x + 0.3, 76.8, 3.8));
            TestBaritone.set(Entity.class, player, "blockPosition", feet);
            TestBaritone.set(Entity.class, player, "onGround", true);
            lookingAt = lid;
            builder.build("lid", new StaticSchematic(new BlockState[][][]{{{shut.setValue(BlockStateProperties.OPEN, true)}}}), new Vec3i(10, 74, 3));
            for (int tick = 0; tick < 200; tick++) {
                builder.onTick(false, true);
                assertFalse("opens it from under him at " + over, baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_RIGHT));
            }
            builder.onLostControl();
        }
    }

    /**
     * The last plank of a tower's floor with the slope of the roof right above it. Nowhere beside it, and no room on top
     * of it: he said that the only way goes through what's right already, and left the rest of a castle undone
     */
    @Test
    public void fillsAHoleInAFloorFromTheFloor() {
        for (int x = 8; x <= 12; x++) {
            for (int z = 3; z <= 7; z++) {
                if (x != 10 || z != 5) {
                    put(x, 66, z, Blocks.STONE);
                }
            }
        }
        put(10, 65, 5, Blocks.STONE);
        put(10, 68, 5, Blocks.STONE);
        player.getInventory().setItem(0, new ItemStack(Items.OAK_PLANKS, 4));
        builder.build("plank", new StaticSchematic(new BlockState[][][]{{{Blocks.OAK_PLANKS.defaultBlockState()}}}), new Vec3i(10, 66, 5));
        standAt(8, 64, 9);
        PathingCommand command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, goesInto(command, 11, 67, 5) && goesInto(command, 10, 67, 4));
        assertFalse("goes to " + command.goal, goesInto(command, 11, 67, 6));
        put(11, 66, 5, Blocks.AIR);
        command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, goesInto(command, 11, 66, 5));
        assertFalse("goes to " + command.goal, goesInto(command, 10, 67, 4));
    }

    /**
     * Inside a ring of walls two high he needs a step to get out, and it stays in there. He went back in for it, and put
     * another one there to get out again, over and over
     */
    @Test
    public void takesTheLastStepOutOfARoomFromTheTopOfItsWall() {
        BlockState[][][] ring = new BlockState[5][5][2];
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 5; z++) {
                boolean wall = x == 0 || z == 0 || x == 4 || z == 4;
                Arrays.fill(ring[x][z], (wall ? Blocks.STONE : Blocks.AIR).defaultBlockState());
                for (int y = 64; wall && y < 66; y++) {
                    put(9 + x, y, 9 + z, Blocks.STONE);
                }
            }
        }
        player.getInventory().setItem(0, new ItemStack(Items.DIRT, 64));
        builder.build("ring", new StaticSchematic(ring), new Vec3i(9, 64, 9));
        put(10, 64, 10, Blocks.DIRT); // so that it isn't done in between
        standAt(15, 64, 8);
        for (int times = 1; times <= 3; times++) {
            put(12, 64, 11, Blocks.DIRT);
            ticks(3, i -> { });
            PathingCommand command = builder.onTick(false, true);
            if (times != 2) {
                assertEquals("the " + times + ". time from in there", times < 3, goesInto(command, 11, 64, 11));
                assertEquals("and from the wall: " + command.goal, times == 3, goesInto(command, 13, 66, 11));
            }
            if (times < 3) {
                put(12, 64, 11, Blocks.AIR);
                ticks(3, i -> { });
            }
        }
    }

    /**
     * With #sel replace a place is only a guess while it's out of sight. There was nothing to replace when it came into
     * sight, and the game went down
     */
    @Test
    public void whatWasOnlyAGuessIsNoHole() throws ReflectiveOperationException {
        ISchematic planks = new FillSchematic(2, 1, 1, new BlockOptionalMeta(Blocks.OAK_PLANKS));
        put(10, 64, 9, Blocks.DIRT);
        player.getInventory().setItem(0, new ItemStack(Items.OAK_PLANKS, 64));
        standAt(1, 64, 14);
        builder.build("replace", new ReplaceSchematic(planks, new BlockOptionalMetaLookup(new BlockOptionalMeta(Blocks.DIRT))), new Vec3i(10, 64, 9));
        CalculationContext way = ((PathingCommandContext) builder.onTick(false, true)).desiredCalcContext;
        // as if the second one had only now come into sight
        TestBaritone.set(BuilderProcess.class, builder, "incorrectPositions", new HashSet<>(Arrays.asList(new BetterBlockPos(10, 64, 9), new BetterBlockPos(11, 64, 9))));
        Method holes = BuilderProcess.class.getDeclaredMethod("holesOnTheWayIn", BuilderProcess.BuilderCalculationContext.class);
        holes.setAccessible(true);
        assertNull(holes.invoke(builder, way));
    }

    /**
     * Dirt in a closed room, and he's on its roof. Each time he had broken a hole to get in there, he closed it again right
     * away
     */
    @Test
    public void leavesTheHoleOpenUntilItHasTakenOutWhatIsInThere() {
        BlockState[][][] room = new BlockState[5][5][4];
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 5; z++) {
                for (int y = 0; y < 4; y++) {
                    room[x][z][y] = (x == 0 || z == 0 || y == 0 || x == 4 || z == 4 || y == 3 ? Blocks.COBBLESTONE : Blocks.AIR).defaultBlockState();
                }
            }
        }
        Vec3i at = new Vec3i(8, 64, 8);
        place(room, at);
        put(10, 65, 9, Blocks.DIRT);
        player.getInventory().setItem(0, new ItemStack(Items.COBBLESTONE, 64));
        standAt(10, 68, 10);
        TestBaritone.set(ClientLevel.class, player.level(), "players", Collections.singletonList(player));
        builder.build("room", new StaticSchematic(room), at);
        ticks(5, i -> { });
        put(11, 67, 9, Blocks.AIR);
        for (int i = 0; i < 10; i++) {
            PathingCommand command = builder.onTick(false, true);
            assertTrue("closes it again", command.goal != null && goesInto(command, 11, 65, 9));
        }
        put(10, 65, 9, Blocks.AIR);
        boolean closes = false;
        for (int i = 0; i < 10; i++) {
            closes |= builder.onTick(false, true).goal == null;
        }
        assertTrue("leaves it open", closes);
    }

    /**
     * What he climbed on to put the tip on a tower stands in a hole of the roof under it. Beside it there's only what is
     * right, so he can only take it out from above. He stood there and went down again to look for another way
     */
    @Test
    public void takesAStepOutOfAHoleInARoofFromAbove() {
        BlockState[][][] roof = new BlockState[3][3][2];
        for (int x = 0; x < 3; x++) {
            for (int z = 0; z < 3; z++) {
                Arrays.fill(roof[x][z], Blocks.STONE.defaultBlockState());
                put(10 + x, 64, 10 + z, Blocks.STONE);
                put(10 + x, 65, 10 + z, Blocks.STONE);
            }
        }
        roof[1][1][1] = Blocks.AIR.defaultBlockState();
        put(11, 65, 11, Blocks.DIRT);
        standAt(5, 64, 11);
        builder.build("roof", new StaticSchematic(roof), new Vec3i(10, 64, 10));
        PathingCommand command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, goesInto(command, 11, 66, 10));
        assertFalse("goes to " + command.goal, goesInto(command, 11, 66, 11));
        TestBaritone.set(ClientLevel.class, player.level(), "players", Collections.singletonList(player));
        standAt(11, 66, 10);
        ticks(5, i -> { });
        assertNull("does nothing about it", builder.onTick(false, true).goal);
        assertTrue("doesn't look down there", baritone.getInputOverrideHandler().isInputForcedDown(Input.SNEAK));
    }

    /**
     * Two steps were left up on a walkway. From on top of the next one he put back the first and took out the second, and
     * from there the other way round, 300 times
     */
    @Test
    public void takesOutAStepUpOnAWalkwayFromBesideIt() {
        BlockState[][][] block = new BlockState[8][3][2];
        for (int x = 0; x < 8; x++) {
            for (int z = 0; z < 3; z++) {
                boolean stone = z == 1 && (x == 2 || x == 5);
                Arrays.fill(block[x][z], Blocks.AIR.defaultBlockState());
                block[x][z][0] = (stone ? Blocks.STONE : Blocks.AIR).defaultBlockState();
                if (stone) {
                    put(8 + x, 70, 10 + z, Blocks.STONE);
                }
            }
        }
        put(11, 70, 11, Blocks.DIRT);
        put(12, 70, 11, Blocks.DIRT);
        standAt(1, 64, 11);
        TestBaritone.set(ClientLevel.class, player.level(), "players", Collections.singletonList(player));
        builder.build("block", new StaticSchematic(block), new Vec3i(8, 70, 10));
        PathingCommand command = builder.onTick(false, true);
        assertTrue("not only over the other one " + command.goal, goesInto(command, 11, 69, 11));
    }

    /**
     * The last thing to do was to take out a step in a hole. He went down there for it, had nothing left to get out over, and
     * what he had climbed on outside stayed there
     */
    @Test
    public void doesNotTakeOutHisWayOutOfAHoleFromDownThere() {
        BlockState[][][] block = new BlockState[4][3][2];
        for (int x = 0; x < 4; x++) {
            for (int z = 0; z < 3; z++) {
                boolean hole = z == 1 && (x == 1 || x == 2);
                Arrays.fill(block[x][z], (hole ? Blocks.AIR : Blocks.STONE).defaultBlockState());
                if (!hole) {
                    put(10 + x, 64, 10 + z, Blocks.STONE);
                    put(10 + x, 65, 10 + z, Blocks.STONE);
                }
            }
        }
        put(12, 64, 11, Blocks.DIRT);
        standAt(5, 64, 11);
        TestBaritone.set(ClientLevel.class, player.level(), "players", Collections.singletonList(player));
        builder.build("block", new StaticSchematic(block), new Vec3i(10, 64, 10));
        PathingCommand command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, goesInto(command, 12, 66, 10));
        assertFalse("goes to " + command.goal, goesInto(command, 11, 64, 11));
        for (int i = 0; i < 5; i++) {
            command = builder.onTick(true, true);
        }
        assertTrue("when there's no other way " + command.goal, goesInto(command, 11, 64, 11));
    }

    /**
     * He needs a step to get up to the last one there is to take down, and took that out again as soon as he saw it
     */
    @Test
    public void keepsTheStepToOneThatIsToGoHigherUp() {
        BlockState[][][] nothing = new BlockState[1][1][10];
        Arrays.fill(nothing[0][0], Blocks.AIR.defaultBlockState());
        put(10, 73, 10, Blocks.DIRT);
        standAt(5, 64, 10);
        builder.build("nothing", new StaticSchematic(nothing), new Vec3i(10, 64, 10));
        for (int times = 0; times <= 3; times++) {
            put(10, 64, 10, Blocks.DIRT);
            ticks(3, i -> { });
            PathingCommand command = builder.onTick(false, true);
            assertTrue("goes to " + command.goal, goesInto(command, 9, 73, 10));
            assertEquals("after " + times + " times", times < 3, goesInto(command, 9, 64, 10));
            if (times < 3) {
                put(10, 64, 10, Blocks.AIR);
                ticks(3, i -> { });
            }
        }
        for (int i = 0; i < 3; i++) {
            builder.onTick(true, true);
        }
        PathingCommand command = builder.onTick(false, true);
        assertTrue("does nothing without a way up there: " + command.goal, goesInto(command, 9, 64, 10));
    }

    /**
     * Eight high it's out of reach from the ground, and he left all of it standing
     */
    @Test
    public void climbsUpAgainToWhatItCanNotReachFromTheGround() {
        set(settings.allowPlace, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        standAt(5, 64, 3);
        BetterBlockPos low = new BetterBlockPos(11, 64, 3);
        doneWithFooting(IntStream.range(0, 8).mapToObj(up -> new BetterBlockPos(low.x, low.y + up, low.z)).toArray(BetterBlockPos[]::new));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        CalculationContext way = ((PathingCommandContext) builder.onTick(false, true)).desiredCalcContext;
        assertEquals("puts down more", ActionCosts.COST_INF, way.costOfPlacingAt(10, 64, 3, Blocks.AIR.defaultBlockState()), 0);
        PathingCommand command = builder.onTick(true, true);
        assertTrue("leaves it: " + chat, command instanceof PathingCommandContext);
        way = ((PathingCommandContext) command).desiredCalcContext;
        assertTrue("can't climb", way.costOfPlacingAt(10, 64, 3, Blocks.AIR.defaultBlockState()) < ActionCosts.COST_INF);
        put(10, 64, 3, Blocks.DIRT);
        BetterBlockPos step = new BetterBlockPos(10, 64, 3);
        builder.onFooting(step);
        put(low.x, low.y + 7, low.z, Blocks.AIR);
        command = builder.onTick(false, true);
        assertTrue("goes to " + command.goal, goesInto(command, 9, 70, 3));
        assertFalse("takes the new one first: " + command.goal, goesInto(command, 9, 64, 3));
        for (int up = 0; up < 7; up++) {
            put(low.x, low.y + up, low.z, Blocks.AIR);
        }
        command = builder.onTick(false, true);
        assertTrue("leaves the new one", goesInto(command, 9, 64, 3));
        put(10, 64, 3, Blocks.AIR);
        builder.onTick(false, true);
        assertSays("Done building");
    }

    /**
     * Round a castle there were ten of them. For each he left a new one standing, and gave up after 32 blocks of those
     */
    @Test
    public void comesDownFromWhatItClimbedOnBeforeTheNextOne() {
        gameType = GameType.CREATIVE; // in survival it leaves what stands on a pillar
        set(settings.allowPlace, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        standAt(7, 64, 7);
        for (int i = 0; i < 2; i++) {
            put(10, 83, 2 + 6 * i, Blocks.STONE);
        }
        doneWithFooting(IntStream.range(0, 2).mapToObj(i -> new BetterBlockPos(10, 84, 2 + 6 * i)).toArray(BetterBlockPos[]::new));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        builder.onTick(true, true);
        for (int i = 0; i < 2; i++) {
            for (int up = 0; up < 20; up++) {
                put(9, 64 + up, 2 + 6 * i, Blocks.DIRT);
                builder.onFooting(new BetterBlockPos(9, 64 + up, 2 + 6 * i));
                standAt(9, 65 + up, 2 + 6 * i);
                lookingAt = new BlockPos(9, 64 + up, 2 + 6 * i);
            }
            put(10, 84, 2 + 6 * i, Blocks.AIR);
            ticks(3, t -> { });
            assertTrue("goes up to the next one without taking down what it stands on: " + chat, clicks());
            put(9, 83, 2 + 6 * i, Blocks.AIR);
        }
    }

    // three layers: a stone each at the one end, and one over the other end in the last
    private BetterBlockPos climbsInLayers(GameType mode, BetterBlockPos step) {
        set(settings.buildInLayers, true);
        return climbsOn(mode, step);
    }

    private BetterBlockPos climbsOn(GameType mode, BetterBlockPos step) {
        gameType = mode;
        set(settings.allowPlace, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        BlockState[][][] plan = new BlockState[5][1][3];
        for (BlockState[][] slice : plan) {
            Arrays.fill(slice[0], Blocks.AIR.defaultBlockState());
        }
        Arrays.fill(plan[0][0], Blocks.STONE.defaultBlockState());
        plan[4][0][2] = Blocks.STONE.defaultBlockState();
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        put(10, 64, 5, Blocks.STONE);
        builder.build("layers", new StaticSchematic(plan), new Vec3i(10, 64, 5));
        standAt(12, 64, 7);
        put(step.x, step.y, step.z, Blocks.DIRT);
        builder.onFooting(step);
        return step;
    }

    /**
     * On a castle in layers of one he took down everything that he had climbed on before each new layer. He put up more to
     * get there, and those had to go as well, for minutes
     */
    @Test
    public void goesOnToTheNextLayerBeforeItTakesDownWhatItHasClimbedOn() {
        BetterBlockPos step = climbsInLayers(GameType.CREATIVE, new BetterBlockPos(12, 64, 5));
        lookingAt = step;
        ticks(3, i -> assertFalse("takes it down", clicks()));
        assertEquals(java.util.Optional.of(2), builder.getMinLayer());
        put(10, 65, 5, Blocks.STONE);
        put(10, 66, 5, Blocks.STONE);
        put(14, 66, 5, Blocks.STONE);
        ticks(3, i -> { });
        assertTrue("goes in the end", clicks());
        assertTrue(builder.isActive());
        put(step.x, step.y, step.z, Blocks.AIR);
        builder.onTick(false, true);
        assertSays("Done building");
    }

    /**
     * Around the roofs of a castle he took away the walkway behind him and put up another one to get to what was left of it.
     * With so many of those on the list he also closed a roof over some that were in there
     */
    @Test
    public void placesEverythingBeforeItTakesDownWhatItHasClimbedOn() {
        set(settings.buildInLayers, false);
        climbsOn(GameType.CREATIVE, new BetterBlockPos(12, 64, 5));
        lookingAt = new BlockPos(12, 64, 5);
        ticks(3, i -> assertFalse("takes it down", clicks()));
        put(10, 65, 5, Blocks.STONE);
        put(10, 66, 5, Blocks.STONE);
        put(14, 66, 5, Blocks.STONE);
        ticks(3, i -> { });
        assertTrue("goes in the end", clicks());
    }

    /**
     * On the way up to the last blocks under the eaves of a castle he took out the steps that he had put up for it, as they
     * were nearer, for 200 seconds
     */
    @Test
    public void leavesHisStepsWhenHePlacesNothingForALongTime() {
        set(settings.buildInLayers, false);
        lookingAt = climbsOn(GameType.CREATIVE, new BetterBlockPos(14, 64, 5));
        ticks(3, i -> { });
        assertTrue(clicks());
        ticks(600, i -> { });
        ticks(20, i -> { });
        assertFalse("still takes it out", clicks());
        ticks(600, i -> { });
        assertTrue("when that's no good either", clicks());
    }

    /**
     * The roof was whole, and the walkway below it was in the way of what stood outside. He gave up on both, then took down
     * the walkway like all that is wrong in the build, and had forgotten the columns outside by then
     */
    @Test
    public void comesBackForWhatStandsBesideTheBuild() {
        set(settings.buildInLayers, false);
        climbsOn(GameType.CREATIVE, new BetterBlockPos(12, 64, 5));
        standAt(2, 64, 13); // out of reach of both
        BetterBlockPos outside = new BetterBlockPos(15, 64, 3);
        put(outside.x, outside.y, outside.z, Blocks.DIRT);
        builder.onFooting(outside);
        put(10, 65, 5, Blocks.STONE);
        put(10, 66, 5, Blocks.STONE);
        put(14, 66, 5, Blocks.STONE);
        PathingCommand command = builder.onTick(false, true);
        for (int i = 0; i < 40 && !goalOf(command).contains("GoalBreak{x=12,y=64,z=5}"); i++) {
            command = builder.onTick(true, true);
        }
        assertTrue("goes to " + goalOf(command), goalOf(command).contains("GoalBreak{x=12,y=64,z=5}"));
        put(12, 64, 5, Blocks.AIR);
        for (int i = 0; i < 5; i++) {
            command = builder.onTick(false, true);
        }
        assertTrue("goes to " + goalOf(command), goalOf(command).contains("x=15,y=64,z=3"));
        assertEquals(Collections.emptyList(), chat);
    }

    /**
     * A hall was whole. He had left the last five steps in it for later, took down all that stood outside, and gave up on the
     * five without looking at them once more
     */
    @Test
    public void looksOnceMoreAtWhatHeLeftForLaterWhenTheStepsOutsideAreGone() {
        set(settings.buildInLayers, false);
        BetterBlockPos inside = climbsOn(GameType.CREATIVE, new BetterBlockPos(14, 64, 5));
        standAt(2, 64, 13);
        BetterBlockPos outside = new BetterBlockPos(15, 64, 3);
        put(outside.x, outside.y, outside.z, Blocks.DIRT);
        builder.onFooting(outside);
        put(10, 65, 5, Blocks.STONE);
        put(10, 66, 5, Blocks.STONE);
        put(14, 66, 5, Blocks.STONE);
        builder.onTick(false, true);
        @SuppressWarnings("unchecked") Set<BetterBlockPos> later = (Set<BetterBlockPos>) TestBaritone.get(BuilderProcess.class, builder, "leftForLater");
        later.add(inside);
        TestBaritone.set(BuilderProcess.class, builder, "whyClosesUp", "I keep going back and forth here");
        PathingCommand command = null;
        for (int i = 0; i < 5; i++) {
            command = builder.onTick(false, true);
        }
        assertTrue("goes to " + goalOf(command), goalOf(command).contains("x=15,y=64,z=3"));
        put(outside.x, outside.y, outside.z, Blocks.AIR);
        builder.forgetLostFooting(); // as in every tick
        for (int i = 0; i < 5; i++) {
            command = builder.onTick(false, true);
        }
        assertEquals(Collections.emptyList(), chat);
        assertTrue("goes to " + goalOf(command), goalOf(command).contains("x=14,y=64,z=5"));
    }

    private static String goalOf(PathingCommand command) {
        return command == null ? "nothing" : String.valueOf(command.goal);
    }

    /**
     * There's no way to that later on
     */
    @Test
    public void takesDownWhatWillHaveSomethingAboveItBeforeTheNextLayer() {
        lookingAt = climbsInLayers(GameType.CREATIVE, new BetterBlockPos(14, 64, 5));
        ticks(3, i -> { });
        assertTrue(clicks());
        assertEquals(java.util.Optional.of(1), builder.getMinLayer());
    }

    @Test
    public void takesDownWhatItHasClimbedOnBeforeTheNextLayerWhenItRunsLow() {
        lookingAt = climbsInLayers(GameType.SURVIVAL, new BetterBlockPos(12, 64, 5));
        ticks(3, i -> assertFalse("has enough of them", clicks()));
        assertEquals(java.util.Optional.of(2), builder.getMinLayer());
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 5));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 20));
        ticks(3, i -> { });
        assertTrue("needs those", clicks());
        assertEquals("not again right away", java.util.Optional.of(2), builder.getMinLayer());
    }

    /**
     * What a torch of the plan may hang on isn't taken down with the others, but it isn't to stay in there either
     */
    @Test
    public void leavesNoneOfThemInThePlan() {
        lookingAt = climbsInLayers(GameType.CREATIVE, new BetterBlockPos(11, 64, 5));
        put(11, 65, 5, Blocks.TORCH); // somebody's
        put(10, 65, 5, Blocks.STONE);
        put(10, 66, 5, Blocks.STONE);
        put(14, 66, 5, Blocks.STONE);
        ticks(3, i -> assertFalse(clicks()));
        put(11, 65, 5, Blocks.AIR);
        ticks(5, i -> { });
        assertTrue("goes on " + chat, builder.isActive());
        assertTrue(clicks());
    }

    /**
     * With no way to the next block, one of them may be what's in the way
     */
    @Test
    public void takesDownWhatItHasClimbedOnWhereThereIsNoOtherWay() {
        lookingAt = climbsInLayers(GameType.CREATIVE, new BetterBlockPos(12, 64, 5));
        ticks(3, i -> { });
        assertFalse(clicks());
        builder.onTick(true, true);
        builder.onTick(true, true);
        ticks(3, i -> { });
        assertTrue(clicks());
    }

    /**
     * At the other end of a long build, out of sight by the time the rest was done, what he had climbed on stayed for good
     */
    @Test
    public void goesBackToWhatItHasClimbedOnOutOfSight() {
        BetterBlockPos step = climbsOnOutOfSight();
        PathingCommand command = builder.onTick(false, true);
        assertTrue("says " + chat, builder.isActive());
        assertTrue("goes to " + command.goal, goesInto(command, step.x - 1, step.y, step.z));
    }

    /**
     * That had been wrong for a while, as there was no other way. From each end he then went to the other one to look at what
     * stays there, before each layer
     */
    @Test
    public void doesNotGoToLookAtWhatStaysForNow() {
        BetterBlockPos step = climbsOnOutOfSight();
        set(settings.buildInLayers, true);
        ((LongOpenHashSet) TestBaritone.get(BuilderProcess.class, builder, "observedCompleted")).remove(BetterBlockPos.longHash(step));
        put(10, 65, 5, Blocks.AIR);
        put(10, 66, 5, Blocks.AIR);
        PathingCommand command = builder.onTick(false, true);
        assertFalse("goes to look at it: " + command.goal, goesInto(command, step.x - 1, step.y, step.z));
        assertEquals(java.util.Optional.of(2), builder.getMinLayer());
    }

    // a stone post at the one end is done, the step at the other end is not in the only chunk
    private BetterBlockPos climbsOnOutOfSight() {
        gameType = GameType.CREATIVE;
        set(settings.buildInLayers, false);
        set(settings.allowPlace, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        BlockState[][][] plan = new BlockState[14][1][3];
        for (BlockState[][] slice : plan) {
            Arrays.fill(slice[0], Blocks.AIR.defaultBlockState());
        }
        Arrays.fill(plan[0][0], Blocks.STONE.defaultBlockState());
        player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        for (int y = 64; y < 67; y++) {
            put(10, y, 5, Blocks.STONE);
        }
        builder.build("long", new StaticSchematic(plan), new Vec3i(10, 64, 5));
        standAt(12, 64, 9);
        LongOpenHashSet seen = new LongOpenHashSet();
        for (int x = 10; x < 24; x++) {
            for (int y = 64; y < 67; y++) {
                seen.add(BetterBlockPos.longHash(x, y, 5));
            }
        }
        TestBaritone.set(BuilderProcess.class, builder, "observedCompleted", seen);
        BetterBlockPos step = new BetterBlockPos(20, 64, 5);
        @SuppressWarnings("unchecked")
        java.util.Map<BetterBlockPos, Block> footing = (java.util.Map<BetterBlockPos, net.minecraft.world.level.block.Block>) TestBaritone.get(BuilderProcess.class, builder, "footing");
        footing.put(step, Blocks.DIRT);
        return step;
    }

    /**
     * The search for a way up there may go on for a moment after cancel. It ended in the chat, with a pathing exception
     */
    @Test
    public void aSearchGoesOnWhenItIsCancelled() {
        climbsOn(GameType.CREATIVE, new BetterBlockPos(12, 66, 5));
        put(10, 65, 5, Blocks.STONE);
        put(10, 66, 5, Blocks.STONE);
        put(14, 66, 5, Blocks.STONE);
        standAt(5, 64, 12);
        builder.onTick(false, true);
        PathingCommand command = builder.onTick(true, true);
        CalculationContext way = ((PathingCommandContext) command).desiredCalcContext;
        assertTrue("can't climb in the plan", way.costOfPlacingAt(12, 65, 5, Blocks.AIR.defaultBlockState()) < ActionCosts.COST_INF);
        builder.onLostControl();
        assertTrue(way.costOfPlacingAt(13, 65, 5, Blocks.AIR.defaultBlockState()) < ActionCosts.COST_INF);
    }

    /**
     * He came down from a column that began on a ledge, up to the last one that he can't take away without a deep fall. There
     * he put up the next one for his way up again, and took it away again, six hundred times
     */
    @Test
    public void doesNotTakeAwayWhatItPutsUpToClimbOn() {
        set(settings.allowPlace, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        standAt(7, 64, 7);
        BetterBlockPos first = new BetterBlockPos(13, 65, 5);
        doneWithFooting(first, new BetterBlockPos(13, 65, 10));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        builder.onTick(true, true); // there's no way to them
        BetterBlockPos low = new BetterBlockPos(11, 70, 5);
        put(low.x, low.y, low.z, Blocks.DIRT);
        builder.onFooting(low);
        builder.onTick(false, true);
        put(first.x, first.y, first.z, Blocks.AIR);
        standAt(low.x, low.y + 1, low.z);
        PathingCommand command = builder.onTick(false, true);
        assertNotNull("takes it out from under him", command.goal);
        put(low.x, low.y + 1, low.z, Blocks.DIRT);
        builder.onFooting(low.above());
        standAt(low.x, low.y + 2, low.z);
        lookingAt = low.above();
        builder.onTick(false, true);
        assertFalse("takes it away again " + chat, clicks());
    }

    /**
     * To get at the last one he put up a new column on the other side of the wall, for that one another one where the first had been, and so on
     */
    @Test
    public void doesNotClimbToAndFroForEver() {
        gameType = GameType.CREATIVE;
        set(settings.allowPlace, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        standAt(7, 64, 7);
        BetterBlockPos last = new BetterBlockPos(11, 80, 4);
        doneWithFooting(last);
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        for (int times = 0; builder.isActive(); times++) {
            assertTrue("climbs up again and again: " + chat, times < 20);
            builder.onTick(true, true); // there's no way to it from below
            if (!builder.isActive()) {
                break;
            }
            BetterBlockPos next = new BetterBlockPos(11, 80, last.z == 4 ? 10 : 4);
            put(next.x, next.y, next.z, Blocks.DIRT);
            builder.onFooting(next);
            put(last.x, last.y, last.z, Blocks.AIR);
            builder.onTick(false, true);
            last = next;
        }
        assertSays("Left 1 blocks standing");
        assertSays("Done building");
    }

    /**
     * From the one end of a walkway round the corner of a tower he doesn't see the other end. He went from one to the other,
     * and left everything that he had climbed on
     */
    @Test
    public void takesARowDownRoundACorner() {
        gameType = GameType.CREATIVE;
        set(settings.allowPlace, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        for (int y = 64; y < 84; y++) {
            for (int x = 9; x < 13; x++) {
                for (int z = 6; z < 10; z++) {
                    put(x, y, z, Blocks.STONE);
                }
            }
        }
        BetterBlockPos end = new BetterBlockPos(10, 80, 5);
        BetterBlockPos other = new BetterBlockPos(8, 80, 6);
        standAt(end.x, 81, end.z);
        PathingCommand command = doneWithFooting(end, new BetterBlockPos(9, 80, 5), new BetterBlockPos(8, 80, 5), other);
        for (int times = 0; times < 2 && !clicks(); times++) {
            assertTrue("goes to " + command.goal, goesInto(command, 9, 81, 5) || goesInto(command, 8, 81, 5) || goesInto(command, 8, 81, 6));
            standAt(8, 81, goesInto(command, 8, 81, 5) ? 5 : 6);
            lookingAt = feet.z == 5 ? end : null;
            command = builder.onTick(false, true);
        }
        assertTrue("goes to and fro: " + command.goal, clicks());
    }

    /**
     * On the walkway round a balcony he took blocks out of the middle, and climbed up again from the ground for every two of the rest
     */
    @Test
    public void takesARowDownFromOnTopOfIt() {
        gameType = GameType.CREATIVE;
        set(settings.allowPlace, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        standAt(7, 64, 7);
        doneWithFooting(IntStream.range(2, 14).mapToObj(x -> new BetterBlockPos(x, 80, 5)).toArray(BetterBlockPos[]::new));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        PathingCommand command = builder.onTick(true, true); // there's no way up
        assertTrue("goes to " + command.goal, goesInto(command, 8, 81, 5));
        assertFalse("goes on from below: " + command.goal, goesInto(command, 8, 77, 5));
        standAt(8, 81, 5);
        lookingAt = new BlockPos(6, 80, 5);
        command = builder.onTick(false, true);
        assertFalse("cuts off the rest", clicks());
        assertTrue("goes to " + command.goal, goesInto(command, 4, 81, 5) && goesInto(command, 11, 81, 5));
        assertFalse(goesInto(command, 7, 81, 5));
        standAt(4, 81, 5);
        for (int x = 2; x < 4; x++) {
            lookingAt = new BlockPos(x, 80, 5);
            builder.onTick(false, true);
            assertTrue("leaves the end standing: " + chat, clicks());
            put(x, 80, 5, Blocks.AIR);
        }
        lookingAt = new BlockPos(4, 80, 5);
        command = builder.onTick(false, true);
        assertFalse("falls off it", clicks());
        assertTrue("goes to " + command.goal, goesInto(command, 7, 81, 5));
        assertFalse(goesInto(command, 5, 81, 5));
        standAt(5, 81, 5);
        command = builder.onTick(false, true);
        assertFalse("stops after each step", clicks());
        assertTrue("goes to " + command.goal, goesInto(command, 7, 81, 5));
        standAt(7, 81, 5);
        builder.onTick(false, true);
        assertTrue("leaves what it has gone back from", clicks());
    }

    /**
     * When there's no way up onto it he still takes what he gets at from below
     */
    @Test
    public void takesARowDownFromBelowIfThereIsNoOtherWay() {
        gameType = GameType.CREATIVE;
        set(settings.allowPlace, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        standAt(7, 64, 7);
        doneWithFooting(IntStream.range(2, 14).mapToObj(x -> new BetterBlockPos(x, 80, 5)).toArray(BetterBlockPos[]::new));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 64));
        builder.onTick(true, true);
        PathingCommand command = builder.onTick(true, true);
        assertTrue("goes to " + command.goal, goesInto(command, 8, 77, 5));
        builder.onTick(true, true);
        assertSays("Left 12 blocks standing");
    }

    /**
     * In creative no fall hurts, but over nothing he fell out of the world with the last block he had stood on
     */
    @Test
    public void leavesTheLastStepOverTheVoid() {
        gameType = GameType.CREATIVE;
        set(settings.allowPlace, true);
        for (int y = 63; y >= 60; y--) {
            for (int x = 9; x <= 11; x++) {
                put(x, y, 3, Blocks.AIR);
            }
        }
        BetterBlockPos step = new BetterBlockPos(10, 64, 3);
        standAt(10, 65, 3);
        lookingAt = step;
        doneWithFooting(step);
        for (int i = 0; i < 5 && builder.isActive(); i++) {
            builder.onTick(false, true);
            assertFalse("digs away what it stands on", clicks());
        }
        assertSays("Left 1 blocks standing");
    }

    @Test
    public void takesOutWhatStandsBesideALantern() {
        set(settings.allowPlace, true);
        BetterBlockPos step = new BetterBlockPos(11, 64, 3);
        put(11, 64, 4, Blocks.LANTERN.defaultBlockState());
        standAt(9, 64, 3);
        lookingAt = step;
        doneWithFooting(step);
        assertTrue(chat.toString(), ticksUntilItClicks());
    }

    @Test
    public void leavesWhatHoldsATorch() {
        set(settings.allowPlace, true);
        BetterBlockPos step = new BetterBlockPos(11, 64, 3);
        put(11, 64, 4, Blocks.WALL_TORCH.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.SOUTH));
        standAt(9, 64, 3);
        lookingAt = step;
        doneWithFooting(step);
        assertFalse(ticksUntilItClicks());
        assertSays("Left 1 blocks standing");
    }

    /**
     * What was left of a row along a wall hung up there with nothing below it, and stayed. It can go while he's not on it
     */
    @Test
    public void takesOutWhatHangsHighFromBesideIt() {
        set(settings.allowPlace, true);
        BetterBlockPos near = new BetterBlockPos(10, 70, 3);
        BetterBlockPos far = new BetterBlockPos(12, 70, 3);
        standAt(10, 71, 3);
        lookingAt = far;
        doneWithFooting(near, far);
        assertTrue(ticksUntilItClicks());
        put(far.x, far.y, far.z, Blocks.AIR);
        lookingAt = near;
        assertFalse("falls", ticksUntilItClicks());
        assertTrue(chat.toString(), chat.isEmpty() && builder.isActive());
        for (int y = 64; y < 70; y++) {
            put(9, y, 3, Blocks.STONE);
        }
        standAt(9, 70, 3);
        assertTrue("it could go from there", ticksUntilItClicks());
    }

    private boolean ticksUntilItClicks() {
        for (int i = 0; i < 5 && builder.isActive(); i++) {
            builder.onTick(false, true);
            if (clicks()) {
                return true;
            }
        }
        return false;
    }

    /**
     * On the way up to an old column he ran out of blocks, and left the new one standing as well
     */
    @Test
    public void takesDownAtLeastWhatItHasClimbedOnInVain() {
        set(settings.allowPlace, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        standAt(5, 64, 3);
        BetterBlockPos low = new BetterBlockPos(11, 64, 3);
        doneWithFooting(IntStream.range(0, 9).mapToObj(up -> new BetterBlockPos(low.x, low.y + up, low.z)).toArray(BetterBlockPos[]::new));
        player.getInventory().setItem(1, new ItemStack(Items.DIRT, 3));
        builder.onTick(false, true);
        builder.onTick(true, true);
        for (int up = 0; up < 3; up++) {
            put(8, 64 + up, 3, Blocks.DIRT);
            builder.onFooting(new BetterBlockPos(8, 64 + up, 3));
        }
        standAt(5, 64, 3);
        player.getInventory().setItem(1, ItemStack.EMPTY);
        builder.onTick(false, true);
        PathingCommand command = builder.onTick(true, true);
        assertTrue("gives up on all of it: " + chat, builder.isActive() && command.goal != null);
        assertTrue("goes to " + command.goal, goesInto(command, 7, 65, 3));
        assertFalse("goes to " + command.goal, goesInto(command, 11, 73, 3));
        for (int up = 2; up >= 0; up--) {
            put(8, 64 + up, 3, Blocks.AIR);
            builder.onTick(false, true);
        }
        assertSays("Left 9 blocks standing");
    }

    /**
     * A house without its roof and nothing but planks. He tried to get in to one block after the other for minutes, and never
     * said that something to climb on is what he lacks
     */
    @Test
    public void saysSoonThatItHasNothingToClimbOn() {
        BlockState planks = Blocks.OAK_PLANKS.defaultBlockState();
        set(settings.allowPlace, true);
        player.getInventory().setItem(0, new ItemStack(Items.OAK_PLANKS, 64));
        BlockState[][][] plan = new BlockState[5][5][6];
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 5; z++) {
                for (int y = 0; y < 6; y++) {
                    plan[x][z][y] = y == 5 || x == 0 || z == 0 || x == 4 || z == 4 ? planks : Blocks.AIR.defaultBlockState();
                }
            }
        }
        Vec3i at = new Vec3i(6, 64, 6);
        standAt(2, 64, 2);
        place(plan, at);
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 5; z++) {
                put(6 + x, 69, 6 + z, Blocks.AIR);
            }
        }
        builder.build("house", new StaticSchematic(plan), at);
        builder.onTick(false, true);
        int ticks = 0;
        while (ticks < 1000 && !builder.isPaused()) {
            builder.onTick(true, true);
            ticks++;
        }
        assertTrue("after " + ticks + " ticks " + chat, ticks < 600);
        assertSays("nothing on the hotbar to climb on");
    }

    /**
     * In layers he goes up over the same step again and again, and gets on each time. That's no reason to go another way
     */
    @Test
    public void mayUseTheSameStepAgainWhileItGetsOn() {
        set(settings.allowPlace, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        player.getInventory().setItem(0, new ItemStack(Items.DIRT, 64));
        player.getInventory().setItem(1, new ItemStack(Items.OAK_PLANKS, 64));
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState[][][] plan = new BlockState[1][3][12];
        Arrays.fill(plan[0][0], air);
        Arrays.fill(plan[0][1], air);
        Arrays.fill(plan[0][2], Blocks.OAK_PLANKS.defaultBlockState());
        standAt(7, 64, 10);
        builder.build("tower", new StaticSchematic(plan), new Vec3i(10, 64, 8));
        double before = -1;
        for (int layer = 0; layer < 6; layer++) {
            put(10, 64, 8, Blocks.DIRT);
            ticks(3, i -> { });
            put(10, 64 + layer, 10, Blocks.OAK_PLANKS); // one more is done
            ticks(3, i -> { });
            put(10, 64, 8, Blocks.AIR);
            ticks(3, i -> { });
            PathingCommand command = builder.onTick(false, true);
            for (int i = 0; i < 40 && !(command instanceof PathingCommandContext); i++) {
                command = builder.onTick(false, true);
            }
            assertTrue("after " + layer + " " + command + chat, command instanceof PathingCommandContext);
            double now = ((PathingCommandContext) command).desiredCalcContext.costOfPlacingAt(9, 64, 8, air);
            assertEquals("after " + layer, layer == 0 ? now : before, now, 0);
            before = now;
        }
    }

    /**
     * Neither is water that rises and falls
     */
    @Test
    public void waterIsNoStepThatComesBack() {
        set(settings.allowPlace, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        player.getInventory().setItem(0, new ItemStack(Items.DIRT, 64));
        player.getInventory().setItem(1, new ItemStack(Items.OAK_PLANKS, 64));
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState[][][] plan = new BlockState[1][1][10];
        Arrays.fill(plan[0][0], air);
        plan[0][0][9] = Blocks.OAK_PLANKS.defaultBlockState();
        standAt(6, 64, 10);
        builder.build("pool", new StaticSchematic(plan), new Vec3i(10, 64, 10));
        double before = ((PathingCommandContext) builder.onTick(false, true)).desiredCalcContext.costOfPlacingAt(9, 65, 10, air);
        for (int time = 0; time < 9; time++) {
            put(10, 64, 10, Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, time % 2));
            builder.onTick(false, true);
            PathingCommand command = builder.onTick(false, true);
            if (command instanceof PathingCommandContext) {
                assertEquals("after " + time, before, ((PathingCommandContext) command).desiredCalcContext.costOfPlacingAt(9, 65, 10, air), 0);
            }
        }
    }

    /**
     * Two steps to take down in different places, and to get from one to the other he put up each of them again, for ever
     */
    @Test
    public void looksForAnotherWayThanOverTheSameStepsAgain() {
        set(settings.allowPlace, true);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", TestBaritone.get(Behavior.class, baritone.getLookBehavior(), "ctx"));
        player.getInventory().setItem(0, new ItemStack(Items.DIRT, 64));
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState[][][] nothing = new BlockState[1][1][10];
        Arrays.fill(nothing[0][0], air);
        put(10, 73, 10, Blocks.DIRT);
        standAt(5, 64, 10);
        builder.build("nothing", new StaticSchematic(nothing), new Vec3i(10, 64, 10));
        double before = ((PathingCommandContext) builder.onTick(false, true)).desiredCalcContext.costOfPlacingAt(9, 64, 10, air);
        double last = before;
        for (int times = 1; times <= 5; times++) {
            put(10, 64, 10, Blocks.DIRT);
            ticks(3, i -> { });
            put(10, 64, 10, Blocks.AIR);
            ticks(3, i -> { });
            CalculationContext way = ((PathingCommandContext) builder.onTick(false, true)).desiredCalcContext;
            double now = way.costOfPlacingAt(9, 64, 10, air);
            assertEquals("after " + times + " times " + now, times > 2, now > last);
            assertEquals("for ever", times > 4, now >= ActionCosts.COST_INF);
            assertEquals("further away", before, way.costOfPlacingAt(6, 64, 10, air), 0);
            last = now;
        }
        builder.onTick(true, true);
        assertTrue("not even when there's no other way", ((PathingCommandContext) builder.onTick(false, true)).desiredCalcContext.costOfPlacingAt(9, 64, 10, air) < ActionCosts.COST_INF);
    }

    /**
     * With buildIgnoreExisting the ground stays, so it holds what goes on top of it
     */
    @Test
    public void whatStaysHoldsWhatGoesOnTop() {
        set(settings.allowPlace, true);
        for (Block thing : new Block[]{Blocks.TORCH, Blocks.CARPET.red()}) {
            put(11, 64, 9, Blocks.DIRT);
            player.getInventory().setItem(0, new ItemStack(thing, 64));
            set(settings.buildIgnoreExisting, true);
            builder.build("on top", new StaticSchematic(new BlockState[][][]{{{Blocks.AIR.defaultBlockState(), thing.defaultBlockState()}}}), new Vec3i(11, 64, 9));
            ticks(3, i -> { });
            assertFalse("says " + chat, builder.isPaused());
            assertFalse("says " + chat, chat.stream().anyMatch(line -> line.contains("Nobody can place")));
        }
    }
}
