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
import baritone.api.pathing.goals.Goal;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.IPlayerController;
import baritone.api.utils.Rotation;
import baritone.behavior.PathingBehavior;
import baritone.api.utils.input.Input;
import baritone.utils.BaritoneProcessHelper;
import baritone.utils.Refused;
import baritone.utils.accessor.IPalettedContainer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.util.BitStorage;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.Strategy;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.phys.Vec3;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * #farm on a field that is bigger than farmMaxScanSize, three chunks in a row with the player in the first.
 * The farmland is at y 69 and the crops are at y 70.
 */
public class FarmProcessTest {

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();

    /**
     * What the scanner reads. In the game it's a mixin that gives it the palette and the storage
     */
    private static final class States extends PalettedContainer<BlockState> implements IPalettedContainer<BlockState> {

        private final List<BlockState> known = new ArrayList<>();
        private final BitStorage indices = new SimpleBitStorage(4, 4096);

        private States() {
            super(AIR, Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY));
            known.add(AIR);
        }

        private void put(int index, BlockState state) {
            if (!known.contains(state)) {
                known.add(state);
            }
            indices.set(index, known.indexOf(state));
        }

        @Override
        public BlockState get(int x, int y, int z) {
            return known.get(indices.get(y << 8 | z << 4 | x));
        }

        @Override
        @SuppressWarnings("unchecked")
        public Palette<BlockState> getPalette() {
            return (Palette<BlockState>) Proxy.newProxyInstance(FarmProcessTest.class.getClassLoader(), new Class[]{Palette.class}, (proxy, method, args) -> {
                switch (method.getName()) {
                    case "getSize":
                        return known.size();
                    case "valueFor":
                        return known.get((Integer) args[0]);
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
    private static final class Chunk extends LevelChunk {

        private Chunk() {
            super(null, null);
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            return getSections()[(pos.getY() + 64) >> 4].getStates().get(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15);
        }
    }

    /**
     * Never made with this constructor
     */
    private static final class Chunks extends ClientChunkCache {

        private Chunk[] row;

        private Chunks() {
            super(null, 0);
        }

        @Override
        public LevelChunk getChunk(int x, int z, ChunkStatus status, boolean load) {
            return z == 0 && x >= 0 && x < row.length ? row[x] : null;
        }
    }

    /**
     * Never made with this constructor
     */
    private static final class TestPlayer extends LocalPlayer {

        private TestPlayer() {
            super(null, null, null, null, null, net.minecraft.world.entity.player.Input.EMPTY, false, null);
        }

        @Override
        public boolean isFallFlying() {
            return false;
        }

        @Override
        public boolean isSwimming() {
            return false;
        }

        @Override
        public boolean isShiftKeyDown() {
            return false;
        }
    }

    /**
     * Never made with this constructor
     */
    private static final class Drop extends ItemEntity {

        private Drop() {
            super(null, null);
        }

        @Override
        public ItemStack getItem() {
            return new ItemStack(Items.WHEAT);
        }

        @Override
        public boolean onGround() {
            return true;
        }
    }

    private Settings settings;
    private Consumer<Component> logger;
    private boolean waitForGrowth;
    private ClientLevel world;
    private Chunk[] row;
    private TestPlayer player;
    private Baritone baritone;
    private FarmProcess farm;
    private BetterBlockPos feet = new BetterBlockPos(8, 75, 8); // too high up to reach anything
    private final List<Entity> entities = new ArrayList<>();
    private volatile CountDownLatch scansWait; // if there is one, every scan waits for it
    private final AtomicInteger waiting = new AtomicInteger();

    @Before
    public void setUp() {
        settings = TestSettings.get();
        waitForGrowth = settings.farmWaitForGrowth.value;
        logger = settings.logger.value;
        settings.logger.value = message -> {};
        // chat goes through Minecraft.execute, which does it right away on the thread of the game
        Thread game = Thread.currentThread();
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", game);

        row = new Chunk[3];
        for (int i = 0; i < row.length; i++) {
            LevelChunkSection[] sections = new LevelChunkSection[24];
            for (int j = 0; j < sections.length; j++) {
                sections[j] = new Section();
            }
            row[i] = TestBaritone.allocate(Chunk.class);
            TestBaritone.set(ChunkAccess.class, row[i], "sections", sections);
            TestBaritone.set(ChunkAccess.class, row[i], "levelHeightAccessor", LevelHeightAccessor.create(-64, 384));
        }
        Chunks chunks = TestBaritone.allocate(Chunks.class);
        chunks.row = row;
        world = TestBaritone.allocate(ClientLevel.class);
        TestBaritone.set(ClientLevel.class, world, "chunkSource", chunks);
        TestBaritone.set(Level.class, world, "dimensionTypeRegistration", VanillaRegistries.createLookup().lookupOrThrow(Registries.DIMENSION_TYPE).getOrThrow(BuiltinDimensionTypes.OVERWORLD));

        player = TestBaritone.allocate(TestPlayer.class);
        TestBaritone.giveInventory(player);
        IPlayerController controller = (IPlayerController) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IPlayerController.class}, (proxy, method, args) -> {
            if (method.getName().equals("getBlockReachDistance")) {
                return 4.5;
            }
            throw new UnsupportedOperationException(method.getName());
        });
        IPlayerContext ctx = TestBaritone.context((proxy, method, args) -> {
            switch (method.getName()) {
                case "world":
                    CountDownLatch latch = scansWait;
                    if (latch != null && Thread.currentThread() != game) {
                        waiting.incrementAndGet();
                        latch.await();
                    }
                    return world;
                case "player":
                    return player;
                case "playerFeet":
                    return feet;
                case "playerController":
                    return controller;
                case "entities":
                    return entities;
                case "isLookingAt":
                    return true;
                case "playerRotations":
                    return new Rotation(0, 0);
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        baritone = TestBaritone.with(ctx);
        farm = new FarmProcess(baritone);
        Minecraft.getInstance().player = player; // for everything else that this Baritone has
    }

    @After
    public void restore() {
        settings.logger.value = logger;
        settings.farmWaitForGrowth.value = waitForGrowth;
        settings.farmUsingSelection.value = false;
        Minecraft.getInstance().player = null;
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "options", null);
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", null);
    }

    private void put(int x, int y, int z, BlockState state) {
        ((States) row[x >> 4].getSections()[(y + 64) >> 4].getStates()).put((y & 15) << 8 | z << 4 | x & 15, state);
    }

    private void wheat(int x, int z, int age) {
        put(x, 70, z, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, age));
    }

    // farmland all over the chunk, with wheat on it unless the age is -1
    private void field(int chunk, int age) {
        for (int x = chunk * 16; x < chunk * 16 + 16; x++) {
            for (int z = 0; z < 16; z++) {
                put(x, 69, z, Blocks.FARMLAND.defaultBlockState());
                if (age >= 0) {
                    wheat(x, z, age);
                }
            }
        }
    }

    private Goal tick() throws InterruptedException {
        Goal goal = farm.onTick(false, true).goal;
        Thread.sleep(2); // the scan is on another thread
        return goal;
    }

    // where it wants to go first. the time is for the first scan of all, which has the drops of every crop to look up
    private Goal whereTo() throws InterruptedException {
        long end = System.currentTimeMillis() + 60000;
        while (farm.isActive() && System.currentTimeMillis() < end) {
            Goal goal = tick();
            if (goal != null) {
                return goal;
            }
        }
        fail(farm.isActive() ? "never goes anywhere" : "farm failed");
        return null;
    }

    private void staysAndWaits() throws InterruptedException {
        long end = System.currentTimeMillis() + 60000;
        while (TestBaritone.get(FarmProcess.class, farm, "locations") == null && System.currentTimeMillis() < end) {
            tick();
        }
        for (int i = 0; i < 50; i++) {
            assertNull("went off", tick());
            assertTrue("farm failed", farm.isActive());
        }
    }

    @Test
    public void theFieldGoesOnAfterTheFirstChunk() throws Exception {
        field(0, 2);
        field(1, 2);
        field(2, 2);
        wheat(40, 8, 7);
        farm.farm();
        assertTrue(whereTo().isInGoal(40, 70, 8));
    }

    @Test
    public void bareFarmlandWithoutSeedsIsNotAllThereIs() throws Exception {
        field(0, -1);
        field(1, -1);
        field(2, 2);
        wheat(40, 8, 7);
        farm.farm();
        assertTrue(whereTo().isInGoal(40, 70, 8));
    }

    // cocoa goes on jungle logs. without seeds there's nothing to do on the farmland
    private void jungleLogWithCocoaBeansInTheHotbar(int x) throws InterruptedException {
        logWithCocoaBeansInTheHotbar(x, Blocks.JUNGLE_LOG);
    }

    private void logWithCocoaBeansInTheHotbar(int x, Block log) throws InterruptedException {
        put(x, 70, 8, log.defaultBlockState());
        player.getInventory().setItem(0, new ItemStack(Items.COCOA_BEANS, 64));
        farm.farm();
        Goal goal = whereTo();
        assertTrue(goal.isInGoal(x - 1, 70, 8));
        assertTrue(goal.isInGoal(x + 1, 70, 8));
    }

    @Test
    public void bareFarmlandDoesNotKeepTheCocoaBeansFromTheLogs() throws Exception {
        field(1, -1);
        field(2, -1);
        jungleLogWithCocoaBeansInTheHotbar(4);
    }

    @Test
    public void norFromLogsFurtherOff() throws Exception {
        field(0, -1);
        field(1, -1);
        jungleLogWithCocoaBeansInTheHotbar(40);
    }

    @Test
    public void cocoaGrowsOnStrippedLogsAndWoodToo() throws Exception {
        put(40, 73, 9, Blocks.COCOA.defaultBlockState());
        for (Block log : new Block[]{Blocks.STRIPPED_JUNGLE_LOG, Blocks.JUNGLE_WOOD, Blocks.STRIPPED_JUNGLE_WOOD}) {
            logWithCocoaBeansInTheHotbar(40, log);
        }
        put(40, 73, 9, Blocks.AIR.defaultBlockState()); // the last pod has been harvested
        for (int i = 0; i < 50; i++) {
            Goal goal = tick();
            assertTrue("no longer a farm", goal != null && goal.isInGoal(39, 70, 8));
        }
        farm.farm(10, new BlockPos(40, 70, 8));
        assertTrue("not even where it's told to", whereTo().isInGoal(39, 70, 8));
    }

    @Test
    public void aHouseOfJungleWoodIsNoCocoaFarm() throws Exception {
        settings.farmWaitForGrowth.value = true;
        field(0, 2);
        put(4, 69, 8, Blocks.COCOA.defaultBlockState()); // that one is somewhere else
        for (int x = 36; x < 44; x++) {
            for (int y = 70; y < 73; y++) {
                put(x, y, 4, Blocks.STRIPPED_JUNGLE_LOG.defaultBlockState());
                put(x, y, 10, (y == 71 ? Blocks.JUNGLE_WOOD : Blocks.STRIPPED_JUNGLE_WOOD).defaultBlockState());
            }
        }
        player.getInventory().setItem(0, new ItemStack(Items.COCOA_BEANS, 64));
        farm.farm();
        staysAndWaits();
    }

    // logs with unripe pods all around, more than farmMaxScanSize of them
    private void fullCocoaFarm(int chunk) {
        for (int x = chunk * 16 + 1; x < chunk * 16 + 15; x++) {
            for (int z = 1; z < 15; z++) {
                boolean edge = (x & 15) == 1 || (x & 15) == 14 || z == 1 || z == 14;
                for (int y = 65; y < 70; y++) {
                    put(x, y, z, ((x + z) % 2 == 0 && !edge ? Blocks.JUNGLE_LOG : Blocks.COCOA).defaultBlockState());
                }
            }
        }
    }

    @Test
    public void norDoLogsThatAreFull() throws Exception {
        fullCocoaFarm(1);
        jungleLogWithCocoaBeansInTheHotbar(40);
    }

    @Test
    public void bareFarmlandDoesNotKeepTheBoneMealFromTheCrops() throws Exception {
        for (int x = 2; x < 6; x++) {
            for (int z = 2; z < 6; z++) {
                put(x, 69, z, Blocks.FARMLAND.defaultBlockState());
                wheat(x, z, 2);
            }
        }
        field(1, -1);
        field(2, -1);
        player.getInventory().setItem(0, new ItemStack(Items.BONE_MEAL, 64));
        farm.farm();
        Goal goal = whereTo();
        for (int x = 2; x < 6; x++) {
            for (int z = 2; z < 6; z++) {
                assertTrue("not the one at " + x + " " + z, goal.isInGoal(x, 70, z));
            }
        }
    }

    @Test
    public void whatIsOutOfRangeDoesNotCount() throws Exception {
        field(0, 7);
        field(1, 2);
        field(2, 2);
        wheat(40, 8, 7);
        farm.farm(10, new BlockPos(40, 70, 8));
        assertTrue(whereTo().isInGoal(40, 70, 8));
    }

    @Test
    public void whatIsNotSelectedDoesNotCount() throws Exception {
        field(0, 7);
        field(1, 2);
        field(2, 2);
        wheat(40, 8, 7);
        settings.farmUsingSelection.value = true;
        baritone.getSelectionManager().addSelection(new BetterBlockPos(35, 69, 3), new BetterBlockPos(45, 71, 13));
        farm.farm();
        Goal goal = whereTo();
        assertTrue(goal.isInGoal(40, 70, 8));
        assertFalse("one in the chunk that isn't selected", goal.isInGoal(8, 70, 8));
    }

    @Test
    public void waitsForCropsInAnotherChunk() throws Exception {
        settings.farmWaitForGrowth.value = true;
        field(0, -1);
        field(1, -1);
        field(2, 2);
        farm.farm();
        staysAndWaits();
    }

    /**
     * In somebody else's claim, or in the protected area around the spawn
     */
    @Test
    public void whatTheServerPutsBackIsLeftAlone() throws Exception {
        wheat(8, 8, 7);
        wheat(3, 3, 7);
        farm.farm();
        Goal goal = whereTo();
        assertTrue(goal.isInGoal(8, 70, 8) && goal.isInGoal(3, 70, 3));
        Refused refused = ((Baritone) TestBaritone.get(BaritoneProcessHelper.class, farm, "baritone")).getInputOverrideHandler().getRefused();
        BlockState ripe = world.getBlockState(new BlockPos(8, 70, 8));
        for (int i = 0; i < 6; i++) {
            refused.changed(new BlockPos(8, 70, 8), ripe);
            for (int j = 0; j < 10; j++) {
                refused.tick(pos -> ripe, (pos, ticks) -> false);
            }
        }
        goal = tick();
        assertTrue(goal.isInGoal(3, 70, 3));
        assertFalse(goal.isInGoal(8, 70, 8));
    }

    @Test
    public void oneScanAtATime() throws Exception {
        field(0, 2);
        wheat(1, 1, 7);
        CountDownLatch latch = new CountDownLatch(1);
        scansWait = latch;
        try {
            farm.farm();
            long end = System.currentTimeMillis() + 60000;
            while (waiting.get() == 0 && System.currentTimeMillis() < end) {
                tick();
            }
            for (int i = 0; i < 50; i++) {
                tick();
            }
            Thread.sleep(200);
            assertEquals("scans at the same time", 1, waiting.get());
        } finally {
            scansWait = null;
            latch.countDown();
        }
        assertTrue(whereTo().isInGoal(1, 70, 1));
    }

    // 0 is for no rescans, but there has to be a first scan
    @Test
    public void scansOnceWithoutRescans() throws Exception {
        field(0, 2);
        wheat(1, 1, 7);
        settings.mineGoalUpdateInterval.value = 0;
        try {
            farm.farm();
            assertTrue(whereTo().isInGoal(1, 70, 1));
        } finally {
            settings.mineGoalUpdateInterval.reset();
        }
    }

    private void drop(double x, double z) {
        Drop drop = TestBaritone.allocate(Drop.class);
        drop.setId(entities.size() + 1);
        TestBaritone.set(Entity.class, drop, "position", new Vec3(x, 70, z));
        TestBaritone.set(Entity.class, drop, "blockPosition", BlockPos.containing(x, 70, z));
        entities.add(drop);
    }

    @Test
    public void whatLiesOutOfRangeIsLeftThere() throws Exception {
        settings.farmWaitForGrowth.value = true;
        field(0, 2);
        drop(40.5, 8.5);
        farm.farm(10);
        staysAndWaits();
        // but not what fell off a crop at the edge
        drop(19.5, 8.5);
        assertTrue(whereTo().isInGoal(19, 70, 8));
    }

    @Test
    public void withoutARangeEverythingIsPickedUp() throws Exception {
        field(0, 2);
        drop(40.5, 8.5);
        farm.farm();
        assertTrue(whereTo().isInGoal(40, 70, 8));
    }

    @Test
    public void soulSandIsNotDugOutForWhatLiesOnIt() throws Exception {
        field(0, 2);
        put(40, 69, 8, Blocks.SOUL_SAND.defaultBlockState());
        drop(40.5, 8.5);
        TestBaritone.set(Entity.class, entities.get(0), "position", new Vec3(40.5, 69.875, 8.5)); // it's lower than a whole block
        farm.farm();
        assertTrue(whereTo().isInGoal(40, 70, 8));
    }

    /**
     * Every harvest shows that something does grow there, or a field would lose one spot after the other over the hours
     */
    @Test
    public void whatDidGrowIsPlantedAgainAndAgain() throws Exception {
        standThere();
        put(10, 69, 8, Blocks.FARMLAND.defaultBlockState());
        farm.farm();
        TestBaritone.set(FarmProcess.class, farm, "locations", Arrays.asList(new BlockPos(10, 69, 8), new BlockPos(10, 70, 8)));
        int interval = settings.mineGoalUpdateInterval.value;
        boolean autoTool = settings.autoTool.value;
        boolean considerPotionEffects = settings.considerPotionEffects.value;
        settings.mineGoalUpdateInterval.value = 0; // so there are no scans, and these are what there is to do
        settings.autoTool.value = false;
        settings.considerPotionEffects.value = false; // the player has none
        try {
            for (int i = 0; i < 100; i++) {
                put(10, 70, 8, Blocks.AIR.defaultBlockState());
                assertClicks("planting " + i, Input.CLICK_RIGHT);
                wheat(10, 8, 7);
                assertClicks("harvest " + i, Input.CLICK_LEFT);
            }
        } finally {
            settings.mineGoalUpdateInterval.value = interval;
            settings.autoTool.value = autoTool;
            settings.considerPotionEffects.value = considerPotionEffects;
        }
    }

    private void assertClicks(String when, Input click) {
        assertNull(when, farm.onTick(false, true).goal);
        assertTrue(when, ((Baritone) TestBaritone.get(BaritoneProcessHelper.class, farm, "baritone")).getInputOverrideHandler().isInputForcedDown(click));
    }

    @Test
    public void whatCannotBePickedUpIsLeftThere() throws Exception {
        field(0, 2);
        wheat(40, 8, 7);
        drop(8.5, 8.5);
        TestBaritone.set(Entity.class, entities.get(0), "position", new Vec3(8.5, 75, 8.5)); // where the player is
        farm.farm();
        assertTrue(whereTo().isInGoal(8, 75, 8));
        long end = System.currentTimeMillis() + 60000;
        while (System.currentTimeMillis() < end) {
            Goal goal = tick();
            if (goal != null && !goal.isInGoal(8, 75, 8)) {
                assertTrue(goal.isInGoal(40, 70, 8));
                return;
            }
        }
        fail("stands on it for ever");
    }

    // the only thing left to do while the rest grows
    @Test
    public void whatFellOverTheEdgeIsNotTheEndOfTheFarm() throws Exception {
        settings.farmWaitForGrowth.value = true;
        field(0, 2);
        drop(20.5, 8.5);
        drop(40.5, 8.5);
        entities.get(0).setId(1);
        entities.get(1).setId(2);
        farm.farm();
        Goal goal = whereTo();
        assertTrue(goal.isInGoal(20, 70, 8) && goal.isInGoal(40, 70, 8));
        goal = farm.onTick(true, true).goal; // no way to either
        assertTrue("farm failed", farm.isActive());
        assertFalse("the closest one first", goal.isInGoal(20, 70, 8));
        assertTrue(goal.isInGoal(40, 70, 8));
        assertNull(farm.onTick(true, true).goal);
        staysAndWaits();
        wheat(8, 8, 7);
        assertTrue(whereTo().isInGoal(8, 70, 8));
    }

    // a search can take two seconds to fail, and what lies next to us by then wasn't there when it started
    @Test
    public void whatFellMeanwhileWasNotInThatSearch() throws Exception {
        settings.farmWaitForGrowth.value = true;
        field(0, 2);
        drop(40.5, 8.5);
        entities.get(0).setId(1);
        farm.farm();
        assertTrue(whereTo().isInGoal(40, 70, 8));
        drop(12.5, 8.5);
        entities.get(1).setId(2);
        Goal goal = farm.onTick(true, true).goal;
        assertTrue("gave up the one that just fell", goal.isInGoal(12, 70, 8));
        assertFalse(goal.isInGoal(40, 70, 8));
        assertNull("now it was in there", farm.onTick(true, true).goal);
    }

    @Test
    public void withoutAWayToTheCropsItIsTheEnd() throws Exception {
        settings.notificationOnFarmFail.value = false;
        try {
            field(0, 2);
            wheat(8, 8, 7);
            farm.farm();
            assertTrue(whereTo().isInGoal(8, 70, 8));
            assertNull(farm.onTick(true, true).goal);
            assertFalse(farm.isActive());
        } finally {
            settings.notificationOnFarmFail.reset();
        }
    }

    // walking has ended at the same step over and over, or a search has found no way
    private void failed(boolean atAStep) {
        PathingBehavior pathing = ((Baritone) TestBaritone.get(BaritoneProcessHelper.class, farm, "baritone")).getPathingBehavior();
        TestBaritone.set(PathingBehavior.class, pathing, "calcFailedLastTick", true);
        TestBaritone.set(PathingBehavior.class, pathing, "calcFailedAtAStep", atAStep);
    }

    @Test
    public void whatStandsInTheWayCanBeGoneLater() throws Exception {
        settings.notificationOnFarmFail.value = false;
        try {
            field(0, 2);
            wheat(8, 8, 7);
            farm.farm();
            assertTrue(whereTo().isInGoal(8, 70, 8));
            int tries = 0;
            while (tries < 100) {
                failed(true);
                farm.onTick(true, true);
                if (!farm.isActive()) {
                    break;
                }
                tries++;
                for (int i = 1; i < 600; i++) {
                    assertNull("walks into it again right away", farm.onTick(false, true).goal);
                }
                assertTrue("never tries again", farm.onTick(false, true).goal.isInGoal(8, 70, 8));
            }
            assertEquals("some time it has to end", 20, tries);
            farm.farm();
            assertTrue(whereTo().isInGoal(8, 70, 8));
            failed(false);
            farm.onTick(true, true);
            assertFalse("there is no way at all", farm.isActive());
        } finally {
            settings.notificationOnFarmFail.reset();
        }
    }

    // the player looks around for real here
    private void standThere() {
        feet = new BetterBlockPos(8, 70, 8);
        TestBaritone.set(Entity.class, player, "level", world);
        TestBaritone.set(Entity.class, player, "position", new Vec3(8.5, 70, 8.5));
        player.xo = 8.5;
        player.yo = 70;
        player.zo = 8.5;
        TestBaritone.set(Entity.class, player, "eyeHeight", 1.62F);
        OptionInstance<?> sensitivity = TestBaritone.allocate(OptionInstance.class);
        TestBaritone.set(OptionInstance.class, sensitivity, "value", 0.5);
        Options options = TestBaritone.allocate(Options.class);
        TestBaritone.set(Options.class, options, "sensitivity", sensitivity);
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "options", options);
        player.getInventory().setItem(0, new ItemStack(Items.WHEAT_SEEDS, 64));
    }

    /**
     * A cactus with a flower on it doesn't grow, and at one block high there's nothing else to harvest from it
     */
    @Test
    public void theFlowerIsTakenOffACactus() throws Exception {
        put(40, 69, 8, Blocks.SAND.defaultBlockState());
        put(40, 70, 8, Blocks.CACTUS.defaultBlockState());
        put(40, 71, 8, Blocks.CACTUS_FLOWER.defaultBlockState());
        put(44, 69, 8, Blocks.GRASS_BLOCK.defaultBlockState()); // somebody's garden
        put(44, 70, 8, Blocks.CACTUS_FLOWER.defaultBlockState());
        farm.farm();
        Goal goal = whereTo();
        assertTrue(goal.isInGoal(41, 71, 8));
        assertFalse(goal.isInGoal(45, 70, 8));
    }

    @Test
    public void aFlowerInAGardenIsNoCropToWaitFor() throws Exception {
        settings.farmWaitForGrowth.value = true;
        put(44, 69, 8, Blocks.GRASS_BLOCK.defaultBlockState());
        put(44, 70, 8, Blocks.CACTUS_FLOWER.defaultBlockState());
        farm.farm();
        long end = System.currentTimeMillis() + 60000;
        while (TestBaritone.get(FarmProcess.class, farm, "locations") == null && System.currentTimeMillis() < end) {
            tick();
        }
        assertFalse("waits for nothing", farm.isActive());
    }

    // it never gets anywhere in here, as nothing ever gets planted
    private int clicksUntilItGoesTo(int x, int y, int z) throws Exception {
        int clicks = 0;
        long end = System.currentTimeMillis() + 60000;
        while (System.currentTimeMillis() < end) {
            Goal goal = tick();
            assertTrue("farm failed", farm.isActive());
            if (goal != null) {
                assertTrue(goal.isInGoal(x, y, z));
                return clicks;
            }
            if (TestBaritone.get(FarmProcess.class, farm, "locations") != null && ++clicks > 500) {
                break;
            }
        }
        fail("stands there and clicks for ever");
        return clicks;
    }

    @Test
    public void whatNothingGrowsOnIsLeftAlone() throws Exception {
        standThere();
        put(10, 69, 8, Blocks.FARMLAND.defaultBlockState());
        put(40, 69, 8, Blocks.FARMLAND.defaultBlockState());
        wheat(40, 8, 7);
        farm.farm();
        int clicks = clicksUntilItGoesTo(40, 70, 8);
        assertTrue("did it try at all? " + clicks, clicks >= 20);
        // and it isn't tried again, unless it's told to #farm again
        for (int i = 0; i < 50; i++) {
            assertTrue(tick() != null);
        }
        farm.farm();
        assertTrue(clicksUntilItGoesTo(40, 70, 8) >= 20);
    }

    /**
     * One item in a hole isn't worth 20 waits while the field is ripe
     */
    @Test
    public void theCropsDoNotWaitForADropBehindSomething() throws Exception {
        put(20, 69, 8, Blocks.STONE.defaultBlockState());
        wheat(40, 8, 7);
        drop(20.5, 8.5);
        entities.get(0).setId(1);
        farm.farm();
        assertTrue(whereTo().isInGoal(20, 70, 8));
        PathingBehavior pathing = ((Baritone) TestBaritone.get(BaritoneProcessHelper.class, farm, "baritone")).getPathingBehavior();
        TestBaritone.set(PathingBehavior.class, pathing, "calcFailedAtAStep", true);
        TestBaritone.set(PathingBehavior.class, pathing, "calcFailedLastTick", true);
        assertFalse(farm.onTick(true, true).goal.isInGoal(20, 70, 8));
        assertTrue(farm.isActive());
    }
}
