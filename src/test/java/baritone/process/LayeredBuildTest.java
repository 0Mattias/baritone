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
import baritone.api.Settings;
import baritone.api.process.PathingCommand;
import baritone.api.schematic.CompositeSchematic;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.IPlayerController;
import baritone.behavior.Behavior;
import baritone.utils.BaritoneProcessHelper;
import baritone.utils.accessor.IChunkArray;
import baritone.utils.accessor.IClientChunkProvider;
import baritone.utils.accessor.ILoadedChunks;
import baritone.utils.schematic.StaticSchematic;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Vec3i;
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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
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

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * buildInLayers, when some or all of the layers are there already.
 */
public class LayeredBuildTest {

    // a tower of stone at 0, 64, 0
    private static final int WIDTH = 8;
    private static final int HEIGHT = 40;

    /**
     * Never made with this constructor
     */
    private static final class TestPlayer extends LocalPlayer {

        private TestPlayer() {
            super(null, null, null, null, null, false, false);
        }

        @Override
        public float getHealth() {
            return 20;
        }

        @Override
        public boolean onGround() {
            return true;
        }

        @Override
        public boolean onClimbable() {
            return false;
        }

        @Override
        public ItemStack getItemBySlot(EquipmentSlot slot) {
            return ItemStack.EMPTY;
        }
    }

    /**
     * Never made with this constructor. One chunk is loaded
     */
    private static final class TestChunks extends ClientChunkCache implements IClientChunkProvider {

        private LevelChunk chunk;
        private int asked;
        private int searched;

        private TestChunks() {
            super(null, 0);
        }

        @Override
        public LevelChunk getChunk(int x, int z, ChunkStatus status, boolean load) {
            searched++; // for every block that isn't in the chunk
            return x == 0 && z == 0 ? chunk : null;
        }

        @Override
        public boolean hasChunk(int x, int z) {
            asked++; // which the builder does for every block it goes over
            return x == 0 && z == 0;
        }

        @Override
        public ILoadedChunks createThreadSafeCopy() {
            return new ILoadedChunks() {
                @Override
                public LevelChunk getChunk(int x, int z) {
                    return TestChunks.this.getChunk(x, z, ChunkStatus.FULL, false);
                }

                @Override
                public boolean hasChunk(int x, int z) {
                    return TestChunks.this.hasChunk(x, z);
                }
            };
        }

        @Override
        public IChunkArray extractReferenceArray() {
            throw new UnsupportedOperationException();
        }
    }

    private final List<Runnable> restore = new ArrayList<>();
    private final List<String> chat = new ArrayList<>();
    private Settings settings;
    private TestChunks chunks;
    private BetterBlockPos feet;
    private BuilderProcess builder;
    private Baritone baritone;
    private TestPlayer player;

    private <T> void set(Settings.Setting<T> setting, T value) {
        T before = setting.value;
        restore.add(() -> setting.value = before);
        setting.value = value;
    }

    @Before
    public void setUp() {
        settings = TestSettings.get();
        // what these are about isn't there: things in the inventory, food, effects, other programs
        set(settings.allowPlace, false);
        set(settings.allowWaterBucketFall, false);
        set(settings.allowSprint, false);
        set(settings.considerPotionEffects, false);
        set(settings.doDeathWaypoints, false);
        set(settings.distanceTrim, false); // the player has no position, only feet
        set(settings.notificationOnBuildFinished, false);
        set(settings.logger, message -> chat.add(message.getString()));
        set(settings.buildInLayers, true);
        // chat goes through Minecraft.execute, which does it right away on the thread of the game
        Minecraft mc = Minecraft.getInstance();
        TestBaritone.set(Minecraft.class, mc, "gameThread", Thread.currentThread());
        restore.add(() -> TestBaritone.set(Minecraft.class, mc, "gameThread", null));

        LevelChunkSection[] sections = new LevelChunkSection[24];
        for (int i = 0; i < sections.length; i++) {
            sections[i] = new LevelChunkSection(new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES), null);
        }
        LevelChunk chunk = TestBaritone.allocate(LevelChunk.class);
        TestBaritone.set(ChunkAccess.class, chunk, "sections", sections);
        TestBaritone.set(ChunkAccess.class, chunk, "chunkPos", new ChunkPos(0, 0));
        chunks = TestBaritone.allocate(TestChunks.class);
        chunks.chunk = chunk;
        ClientLevel world = TestBaritone.allocate(ClientLevel.class);
        TestBaritone.set(ClientLevel.class, world, "chunkSource", chunks);
        TestBaritone.set(Level.class, world, "worldBorder", new WorldBorder());
        TestBaritone.set(Level.class, world, "dimensionTypeRegistration", VanillaRegistries.createLookup().lookupOrThrow(Registries.DIMENSION_TYPE).getOrThrow(BuiltinDimensionTypes.OVERWORLD));
        wakeUp();
        IPlayerController controller = (IPlayerController) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IPlayerController.class}, (proxy, method, args) -> {
            if (method.getName().equals("getGameType")) {
                return GameType.SURVIVAL;
            }
            throw new UnsupportedOperationException(method.getName());
        });

        // on the ground, and too far away to reach any of it
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                put(x, 63, z, Blocks.STONE);
            }
        }
        feet = new BetterBlockPos(15, 64, 15);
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
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        baritone = TestBaritone.with(ctx);
        TestBaritone.set(Behavior.class, baritone.getPathingBehavior(), "ctx", ctx);
        builder = new BuilderProcess(baritone);
    }

    @After
    public void restore() {
        Collections.reverse(restore); // what was set twice has its first value back last
        restore.forEach(Runnable::run);
    }

    private void put(int x, int y, int z, Block block) {
        chunks.chunk.getSections()[(y + 64) >> 4].setBlockState(x, y & 15, z, block.defaultBlockState(), false);
    }

    private void tower(int fromZ) {
        for (int x = 0; x < WIDTH; x++) {
            for (int y = 0; y < HEIGHT; y++) {
                for (int z = 0; z < WIDTH; z++) {
                    put(x, 64 + y, fromZ + z, Blocks.STONE);
                }
            }
        }
    }

    private PathingCommand start() {
        BlockState[][][] stone = new BlockState[WIDTH][WIDTH][HEIGHT];
        for (BlockState[][] slice : stone) {
            for (BlockState[] column : slice) {
                Arrays.fill(column, Blocks.STONE.defaultBlockState());
            }
        }
        builder.build("tower", new StaticSchematic(stone), new Vec3i(0, 64, 0));
        return builder.onTick(false, true);
    }

    private void assertGoesTo(int x, int y, int z, PathingCommand command) {
        assertNotNull("is done", command);
        assertTrue("goes to " + command.goal, command.goal.isInGoal(x + 1, y, z) && !command.goal.isInGoal(x + 3, y, z));
        assertFalse(builder.isPaused());
    }

    private void goesOverAFinishedBuildOnce() {
        tower(0);
        set(settings.builderTickScanRadius, 0); // that's done for every layer, and isn't much
        chunks.asked = 0;
        assertNull("there is nothing to do", start());
        assertFalse(builder.isActive());
        assertTrue(chat.get(chat.size() - 1).endsWith("Done building"));
        int volume = WIDTH * HEIGHT * WIDTH;
        assertTrue("looked at a block too few", chunks.asked >= volume);
        assertTrue("asked " + chunks.asked + " times in one tick for " + volume + " blocks", chunks.asked < 5 * volume);
    }

    @Test
    public void goesOverAFinishedBuildOnce_bottomToTop() {
        goesOverAFinishedBuildOnce();
    }

    @Test
    public void goesOverAFinishedBuildOnce_topToBottom() {
        set(settings.layerOrder, true);
        goesOverAFinishedBuildOnce();
    }

    @Test
    public void goesOverAFinishedBuildOnce_threeAtATime() {
        set(settings.layerHeight, 3); // and a last one of one
        goesOverAFinishedBuildOnce();
    }

    @Test
    public void startsWithTheLowestLayer() {
        tower(0);
        put(2, 64 + 10, 3, Blocks.DIRT);
        put(2, 64 + 30, 3, Blocks.DIRT);
        assertGoesTo(2, 64 + 10, 3, start());
        assertEquals(Optional.of(11), builder.getMinLayer()); // 0 is nothing yet
    }

    @Test
    public void aLayerHeightOfNothingIsOne() {
        set(settings.layerHeight, 0);
        startsWithTheLowestLayer();
    }

    @Test
    public void startsWithTheHighestLayer() {
        set(settings.layerOrder, true);
        tower(0);
        put(2, 64 + 10, 3, Blocks.DIRT);
        put(2, 64 + 30, 3, Blocks.DIRT);
        assertGoesTo(2, 64 + 30, 3, start());
        assertEquals(Optional.of(HEIGHT - 30), builder.getMinLayer());
    }

    private void goTo(ResourceKey<Level> dimension) {
        Level world = ((IPlayerContext) TestBaritone.get(BaritoneProcessHelper.class, builder, "ctx")).world();
        TestBaritone.set(Level.class, world, "dimension", dimension);
    }

    /**
     * After a death or a portal the same coordinates are somewhere else, and what stands there isn't ours to break
     */
    @Test
    public void waitsWhileInAnotherDimension() {
        goTo(Level.NETHER);
        tower(0);
        put(2, 64 + 10, 3, Blocks.DIRT);
        assertGoesTo(2, 64 + 10, 3, start());

        goTo(Level.OVERWORLD);
        assertNull("goes on in the overworld", builder.onTick(false, true).goal);
        assertTrue(builder.isPaused());
        int said = chat.size();
        assertNull(builder.onTick(false, true).goal);
        assertEquals("says it more than once", said, chat.size());
        builder.resume();
        assertNull("resumed in the wrong one", builder.onTick(false, true).goal);
        assertTrue(builder.isPaused());

        goTo(Level.NETHER);
        assertNull("goes on without being told", builder.onTick(false, true).goal);
        builder.resume();
        assertGoesTo(2, 64 + 10, 3, builder.onTick(false, true));

        // and one that's started in the other dimension belongs there
        goTo(Level.OVERWORLD);
        assertGoesTo(2, 64 + 10, 3, start());
    }

    // the game makes a new player for that
    private void wakeUp() {
        player = TestBaritone.allocate(TestPlayer.class);
        TestBaritone.set(Player.class, player, "inventory", new Inventory(player));
    }

    /**
     * It would go on from the bed without its blocks and tools, and tear down with its hands what it can't put back
     */
    @Test
    public void pausesAfterADeath() {
        goTo(Level.OVERWORLD);
        tower(0);
        put(2, 64 + 10, 3, Blocks.DIRT);
        assertGoesTo(2, 64 + 10, 3, start());
        baritone.getGameEventHandler().onPlayerDeath();
        assertGoesTo(2, 64 + 10, 3, builder.onTick(false, true)); // until it's clear where that is
        wakeUp();
        int said = chat.size();
        for (int i = 0; i < 5; i++) {
            assertNull("goes on from the bed", builder.onTick(false, true).goal);
            assertTrue(builder.isPaused());
        }
        assertEquals(said + 1, chat.size());
        assertTrue(chat.get(said).contains("I died, so I paused the build. resume to go on"));
        builder.resume();
        assertGoesTo(2, 64 + 10, 3, builder.onTick(false, true));

        // when it's resumed before it had a chance to say so, that's known
        baritone.getGameEventHandler().onPlayerDeath();
        wakeUp();
        builder.resume();
        assertGoesTo(2, 64 + 10, 3, builder.onTick(false, true));
        // and so it is with one that's started after it
        baritone.getGameEventHandler().onPlayerDeath();
        wakeUp();
        assertGoesTo(2, 64 + 10, 3, start());
    }

    /**
     * The swarm's planner knows of the death and says what comes next. A paused part is one that was given up
     */
    @Test
    public void aPartOfASwarmIsNotOursToPause() {
        goTo(Level.OVERWORLD);
        put(2, 64, 3, Blocks.DIRT);
        builder.buildPart("part", new StaticSchematic(new BlockState[][][]{{{Blocks.STONE.defaultBlockState()}}}), new Vec3i(2, 64, 3));
        assertNotNull(builder.onTick(false, true));
        baritone.getGameEventHandler().onPlayerDeath();
        wakeUp();
        builder.onTick(false, true);
        assertFalse(builder.isPaused());
        assertTrue(chat.toString(), chat.stream().noneMatch(line -> line.contains("I died")));
    }

    @Test
    public void findsWhatIsWrongInAnEarlierLayerLater() {
        tower(0);
        put(2, 64 + 10, 3, Blocks.DIRT);
        assertGoesTo(2, 64 + 10, 3, start());
        put(2, 64 + 10, 3, Blocks.STONE);
        put(2, 64 + 3, 3, Blocks.DIRT);
        feet = new BetterBlockPos(5, 64 + 11, 3); // sees that this one is done, and doesn't see the other
        assertGoesTo(2, 64 + 3, 3, builder.onTick(false, true));
    }

    @Test
    public void buildsTheRestWithoutLayersWhenTheyAreTurnedOff() {
        tower(0);
        put(2, 64 + 10, 3, Blocks.DIRT);
        put(2, 64 + 30, 3, Blocks.DIRT);
        assertGoesTo(2, 64 + 10, 3, start());
        put(2, 64 + 10, 3, Blocks.STONE);
        feet = new BetterBlockPos(5, 64 + 11, 3);
        set(settings.buildInLayers, false);
        assertGoesTo(2, 64 + 30, 3, builder.onTick(false, true));
        put(2, 64 + 30, 3, Blocks.STONE);
        feet = new BetterBlockPos(5, 64 + 31, 3);
        assertNull("now it is done", builder.onTick(false, true));
    }

    /**
     * Two selections, one of them forgotten far away
     */
    @Test
    public void doesNotGoOverEverythingBetweenTwoParts() {
        BlockState[][][] air = {{{Blocks.AIR.defaultBlockState()}}};
        for (boolean layers : new boolean[]{true, false}) {
            set(settings.buildInLayers, layers);
            CompositeSchematic both = new CompositeSchematic(0, 0, 0);
            both.put(new StaticSchematic(air), 0, 0, 0);
            both.put(new StaticSchematic(air), 2000, 0, 2000);
            chunks.searched = 0;
            builder.buildInPlace("two", both, new Vec3i(0, 64, 0));
            assertGoesTo(2000, 64, 2000, builder.onTick(false, true));
            assertTrue("read " + chunks.searched + " blocks", chunks.searched < 100_000);
        }
    }

    @Test
    public void goesOverEveryCopyOfARepeatedBuild() {
        set(settings.buildRepeat, new Vec3i(0, 0, WIDTH));
        set(settings.buildRepeatCount, 2);
        tower(0);
        tower(WIDTH);
        put(2, 64 + 1, WIDTH + 1, Blocks.DIRT);
        assertGoesTo(2, 64 + 1, WIDTH + 1, start());
    }
}
