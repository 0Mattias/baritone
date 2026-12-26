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
import baritone.api.process.PathingCommandType;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.BlockOptionalMetaLookup;
import baritone.api.utils.IPlayerContext;
import baritone.pathing.movement.CalculationContext;
import baritone.utils.BlockStateInterface;
import baritone.utils.accessor.IChunkArray;
import baritone.utils.accessor.IClientChunkProvider;
import baritone.utils.accessor.ILoadedChunks;
import baritone.utils.accessor.IPalettedContainer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.util.BitStorage;
import net.minecraft.util.SimpleBitStorage;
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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.Palette;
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
import java.util.HashMap;
import java.util.List;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * What #mine finds when there are more than mineMaxOreLocationsCount ores near the player that it may not mine.
 * They're all in the player's section, which is stone, in the only chunk that there is. The rest of it is air.
 */
public class MineScanTest {

    private static final BlockState[] PALETTE;

    static {
        TestSettings.get(); // before anything of the game is touched
        PALETTE = new BlockState[]{Blocks.AIR.defaultBlockState(), Blocks.STONE.defaultBlockState(), Blocks.COAL_ORE.defaultBlockState()};
    }

    /**
     * What the scanner reads. In the game it's a mixin that gives it the palette and the storage
     */
    private static final class States extends PalettedContainer<BlockState> implements IPalettedContainer<BlockState> {

        private final BitStorage indices = new SimpleBitStorage(4, 4096);

        private States() {
            super(Block.BLOCK_STATE_REGISTRY, PALETTE[0], PalettedContainer.Strategy.SECTION_STATES);
        }

        @Override
        public BlockState get(int x, int y, int z) {
            return PALETTE[indices.get(y << 8 | z << 4 | x)];
        }

        @Override
        @SuppressWarnings("unchecked")
        public Palette<BlockState> getPalette() {
            return (Palette<BlockState>) Proxy.newProxyInstance(MineScanTest.class.getClassLoader(), new Class[]{Palette.class}, (proxy, method, args) -> {
                switch (method.getName()) {
                    case "getSize":
                        return PALETTE.length;
                    case "valueFor":
                        return PALETTE[(Integer) args[0]];
                    default:
                        throw new UnsupportedOperationException(method.getName());
                }
            });
        }

        @Override
        public BitStorage getStorage() {
            return indices;
        }
    }

    private static final class Section extends LevelChunkSection {

        private Section() {
            super(new States(), null);
        }

        @Override
        public boolean hasOnlyAir() {
            return false;
        }
    }

    /**
     * Never made with this constructor
     */
    private static final class Chunks extends ClientChunkCache implements IClientChunkProvider {

        private LevelChunk chunk;

        private Chunks() {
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
            return (x, z) -> getChunk(x, z, ChunkStatus.FULL, false); // nothing changes in here
        }

        @Override
        public IChunkArray extractReferenceArray() {
            throw new UnsupportedOperationException();
        }
    }

    /**
     * Never made with this constructor
     */
    private static final class TestPlayer extends LocalPlayer {

        private TestPlayer() {
            super(null, null, null, null, null, false, false);
        }

        @Override
        public BlockPos blockPosition() {
            return new BlockPos(8, 40, 8);
        }

        @Override
        public ItemStack getItemBySlot(EquipmentSlot slot) {
            return ItemStack.EMPTY;
        }
    }

    private final List<Runnable> restore = new ArrayList<>();
    private final LevelChunkSection[] sections = new LevelChunkSection[24];
    private Settings settings;

    private <T> void set(Settings.Setting<T> setting, T value) {
        T before = setting.value;
        restore.add(() -> setting.value = before);
        setting.value = value;
    }

    private void put(int x, int y, int z, int state) {
        ((States) sections[(y + 64) >> 4].getStates()).indices.set((y & 15) << 8 | z << 4 | x, state);
    }

    @Before
    public void setUp() {
        settings = TestSettings.get();
        // what these are about isn't there: things in the inventory, food and effects
        set(settings.allowPlace, false);
        set(settings.allowWaterBucketFall, false);
        set(settings.allowSprint, false);
        set(settings.considerPotionEffects, false);
        for (int i = 0; i < sections.length; i++) {
            sections[i] = new Section();
        }
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = 32; y < 48; y++) {
                    boolean inside = x > 1 && x < 14 && y > 33 && y < 46 && z > 1 && z < 14;
                    put(x, y, z, inside && (x + y + z) % 5 == 0 ? 2 : 1);
                }
            }
        }
    }

    @After
    public void restore() {
        Collections.reverse(restore); // what was set twice has its first value back last
        restore.forEach(Runnable::run);
    }

    private List<BlockPos> search() {
        return search(Collections.emptyList());
    }

    private List<BlockPos> search(List<BlockPos> blacklist) {
        return MineProcess.searchWorld(new CalculationContext(baritone()), new BlockOptionalMetaLookup(Blocks.COAL_ORE),
                settings.mineMaxOreLocationsCount.value, Collections.emptyList(), blacklist, Collections.emptyList());
    }

    private List<BlockPos> search(boolean onGameThread, List<BlockPos> known, LongScan longScan) {
        return MineProcess.searchWorld(new CalculationContext(baritone(), !onGameThread), new BlockOptionalMetaLookup(Blocks.COAL_ORE),
                settings.mineMaxOreLocationsCount.value, known, Collections.emptyList(), Collections.emptyList(), longScan);
    }

    private Baritone baritone() {
        LevelChunk chunk = TestBaritone.allocate(LevelChunk.class);
        TestBaritone.set(ChunkAccess.class, chunk, "sections", sections);
        TestBaritone.set(ChunkAccess.class, chunk, "chunkPos", new ChunkPos(0, 0));
        TestBaritone.set(ChunkAccess.class, chunk, "levelHeightAccessor", LevelHeightAccessor.create(-64, 384));
        Chunks chunks = TestBaritone.allocate(Chunks.class);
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
                    return TestBaritone.controller(GameType.SURVIVAL);
                case "entities":
                    return Collections.emptyList();
                case "player":
                    return player;
                case "world":
                    return world;
                case "worldData":
                    return null;
                case "playerFeet":
                    return new BetterBlockPos(8, 40, 8);
                case "getSelectedBlock":
                    return Optional.empty();
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        Baritone baritone = TestBaritone.with(ctx);
        baritone.bsi = new BlockStateInterface(ctx);
        return baritone;
    }

    @Test
    public void buriedOresDoNotHideTheExposedOne() {
        set(settings.allowOnlyExposedOres, true);
        assertEquals("they're all buried", Collections.emptyList(), search());
        put(8, 100, 8, 2);
        assertEquals(Collections.singletonList(new BlockPos(8, 100, 8)), search());
    }

    @Test
    public void oresAboveMaxYDoNotHideTheOnesBelowIt() {
        set(settings.maxYLevelWhileMining, 10);
        put(8, 5, 8, 2);
        put(8, 0, 8, 2);
        assertEquals(Arrays.asList(new BlockPos(8, 5, 8), new BlockPos(8, 0, 8)), search());
    }

    @Test
    public void theLimitStillHolds() {
        assertEquals((int) settings.mineMaxOreLocationsCount.value, search().size());
    }

    // each of them would be a failed search, one after another. exploring is what finds one that can be reached
    @Test
    public void whenThereIsNoWayToTheNearestItIsNotTheNextOnesTurn() {
        List<BlockPos> nearest = search();
        assertEquals((int) settings.mineMaxOreLocationsCount.value, nearest.size());
        assertEquals(Collections.emptyList(), search(nearest));
    }

    @Test
    public void theGameDoesNotWaitForALongScan() {
        set(settings.allowOnlyExposedOres, true);
        put(8, 100, 8, 2);
        LongScan longScan = new LongScan();
        assertEquals(Collections.emptyList(), search(true, Collections.emptyList(), longScan));
        assertTrue("nobody looks any further", longScan.isDue());
        assertEquals(Collections.singletonList(new BlockPos(8, 100, 8)), search(false, Collections.emptyList(), longScan));
    }

    @Test
    public void oneLongScanDoesNotFollowOnTheOther() {
        set(settings.allowOnlyExposedOres, true);
        put(8, 100, 8, 2);
        LongScan longScan = new LongScan();
        List<BlockPos> found = search(false, Collections.emptyList(), longScan);
        assertEquals(Collections.singletonList(new BlockPos(8, 100, 8)), found);
        put(8, 90, 8, 2);
        assertEquals("looked at everything again, or forgot what it knew", found, search(false, found, longScan));
    }

    /**
     * What's nearest is looked at right away, and the rest on another thread. Until that is done, nothing says that there
     * are none, so it neither ends nor goes exploring
     */
    @Test
    public void waitsForTheFirstLongScan() throws Exception {
        set(settings.allowOnlyExposedOres, true);
        set(settings.mineScanDroppedItems, false);
        set(settings.legitMine, false);
        set(settings.exploreForBlocks, false);
        set(settings.mineGoalUpdateInterval, 0);
        set(settings.assumeExternalAutoTool, true); // there is none
        put(8, 100, 8, 2);
        MineProcess process = new MineProcess(baritone());
        process.mine(0, new BlockOptionalMetaLookup(Blocks.COAL_ORE));
        assertTrue("ended", process.isActive());
        for (int tick = 0; tick < 1000; tick++) {
            PathingCommand command = process.onTick(false, true);
            assertNotNull("ended", command);
            if (command.goal != null) {
                assertTrue(command.goal.toString(), command.goal.isInGoal(8, 100, 8));
                return;
            }
            assertEquals(PathingCommandType.REQUEST_PAUSE, command.commandType);
            Thread.sleep(10);
        }
        fail("never looked any further");
    }

    // it digs the ones that it goes to, and picks nothing up
    private void digsBoth(MineProcess process, int first, int second) throws Exception {
        int now = first;
        for (int tick = 0; tick < 1000; tick++) {
            PathingCommand command = process.onTick(false, true);
            assertNotNull("ended", command);
            if (command.goal != null && command.goal.isInGoal(8, now, 8)) {
                if (now == second) {
                    return;
                }
                put(8, first, 8, 1);
                put(8, second, 8, 2); // it was too far down on the list, or only came to light now
                now = second;
            }
            Thread.sleep(10);
        }
        fail("never goes to the one at " + now);
    }

    /**
     * Within a few seconds of a long scan there's no other, and then nothing says that this was the last one
     */
    @Test
    public void theLastOneItKnowsOfIsNotTheLastThereIs() throws Exception {
        set(settings.allowOnlyExposedOres, true);
        set(settings.mineScanDroppedItems, false);
        set(settings.legitMine, false);
        set(settings.exploreForBlocks, false);
        set(settings.mineGoalUpdateInterval, 5);
        set(settings.notificationOnMineFail, false);
        set(settings.logger, message -> {});
        set(settings.assumeExternalAutoTool, true); // there is none
        put(8, 100, 8, 2);
        MineProcess process = new MineProcess(baritone());
        process.mine(0, new BlockOptionalMetaLookup(Blocks.COAL_ORE));
        digsBoth(process, 100, 120);
        put(8, 120, 8, 1);
        for (int tick = 0; tick < 1000; tick++) {
            if (process.onTick(false, true) == null) {
                assertFalse(process.isActive());
                return;
            }
            Thread.sleep(10);
        }
        fail("never ends");
    }

    /**
     * One that lies lower than it may go. It isn't gone to, so waiting for it would be for ever
     */
    @Test
    public void doesNotWaitForADropThatItCannotFetch() throws Exception {
        set(settings.mineScanDroppedItems, true);
        set(settings.legitMine, false);
        set(settings.exploreForBlocks, false);
        set(settings.mineGoalUpdateInterval, 5);
        set(settings.maxYLevelWhileMining, 60);
        set(settings.notificationOnMineFail, false);
        set(settings.logger, message -> {});
        set(settings.assumeExternalAutoTool, true); // there is none
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = 32; y < 48; y++) {
                    put(x, y, z, 1); // instead of the buried ores
                }
            }
        }
        put(8, 60, 8, 2);
        MineProcess process = new MineProcess(baritone());
        process.mine(0, new BlockOptionalMetaLookup(Blocks.COAL_ORE));
        // stands for the item. what's in one is only known with the mixins
        TestBaritone.set(MineProcess.class, process, "anticipatedDrops", new HashMap<>(Collections.singletonMap(new BlockPos(3, 62, 3), Long.MAX_VALUE)));
        assertNotNull(process.onTick(false, true).goal);
        put(8, 60, 8, 0);
        for (int tick = 0; tick < 1000; tick++) {
            if (process.onTick(false, true) == null) {
                return;
            }
            Thread.sleep(2);
        }
        fail("never ends");
    }
}
