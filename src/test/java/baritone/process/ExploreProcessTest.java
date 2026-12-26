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
import baritone.api.process.PathingCommand;
import baritone.api.utils.BetterBlockPos;
import baritone.behavior.PathingBehavior;
import baritone.cache.CachedChunk;
import baritone.cache.CachedWorld;
import baritone.cache.WorldData;
import baritone.cache.WorldProvider;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ExploreProcessTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private Settings settings;
    private Consumer<Component> logger;
    private CachedWorld cache;
    private Baritone baritone;
    private ExploreProcess explore;

    @Before
    public void setUp() throws Exception {
        settings = TestSettings.get();
        logger = settings.logger.value;
        settings.logger.value = message -> {};
        settings.notificationOnExploreFinished.value = false;
        Constructor<CachedWorld> constructor = CachedWorld.class.getDeclaredConstructor(Path.class, DimensionType.class, ResourceKey.class);
        constructor.setAccessible(true);
        cache = constructor.newInstance(folder.getRoot().toPath().resolve("cache"), VanillaRegistries.createLookup().lookupOrThrow(Registries.DIMENSION_TYPE).getOrThrow(BuiltinDimensionTypes.OVERWORLD).value(), Level.OVERWORLD);
        WorldData data = TestBaritone.allocate(WorldData.class);
        TestBaritone.set(WorldData.class, data, "cache", cache);
        baritone = TestBaritone.with(TestBaritone.context((proxy, method, args) -> {
            switch (method.getName()) {
                case "playerFeet":
                    return new BetterBlockPos(0, 64, 0);
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        }));
        TestBaritone.set(WorldProvider.class, baritone.getWorldProvider(), "currentWorld", data);
        explore = new ExploreProcess(baritone);
    }

    @After
    public void restore() throws Exception {
        Method close = CachedWorld.class.getDeclaredMethod("close");
        close.setAccessible(true);
        close.invoke(cache);
        settings.logger.value = logger;
        settings.notificationOnExploreFinished.reset();
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", null);
    }

    private void onlyThese(String json) throws Exception {
        // chat goes through Minecraft.execute, which does it right away on the thread of the game. with a timeout every test has its own
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", Thread.currentThread());
        Path file = folder.newFile().toPath();
        Files.writeString(file, json);
        explore.applyJsonFilter(file, true);
    }

    private void explored(int x, int z) throws Exception {
        BlockState[] overview = new BlockState[256];
        Arrays.fill(overview, Blocks.STONE.defaultBlockState());
        Constructor<CachedChunk> constructor = CachedChunk.class.getDeclaredConstructor(int.class, int.class, int.class, BitSet.class, BlockState[].class, Map.class, long.class);
        constructor.setAccessible(true);
        CachedChunk chunk = constructor.newInstance(x, z, 384, new BitSet(), overview, new HashMap<>(), System.currentTimeMillis());
        Method update = CachedWorld.class.getDeclaredMethod("updateCachedChunk", CachedChunk.class);
        update.setAccessible(true);
        update.invoke(cache, chunk);
    }

    // the regions are read by another thread
    private Goal whereTo() throws InterruptedException {
        for (int i = 0; i < 1000; i++) {
            PathingCommand command = explore.onTick(false, true);
            assertNotNull("it's over", command);
            if (command.goal != null) {
                return command.goal;
            }
            Thread.sleep(5);
        }
        throw new AssertionError("goes nowhere");
    }

    @Test(timeout = 60_000)
    public void aChunkThatIsOnTheListTwice() throws Exception {
        onlyThese("[{\"x\":3,\"z\":2},{\"x\":3,\"z\":2}]");
        explore.explore(0, 0);
        assertTrue(whereTo().isInGoal(3 * 16 + 8, 64, 2 * 16 + 8));
        explored(3, 2);
        assertNull(explore.onTick(false, true));
        assertFalse(explore.isActive());
    }

    @Test(timeout = 60_000)
    public void aChunkFarAway() throws Exception {
        onlyThese("[{\"x\":-1800000,\"z\":1700000}]");
        explore.explore(0, 0);
        assertTrue(whereTo().isInGoal(-1800000 * 16 + 8, 64, 1700000 * 16 + 8));
    }

    /**
     * The map forgets chunks, and lost regions are read once more
     */
    @Test(timeout = 60_000)
    public void aChunkThatHasToBeExploredAgain() throws Exception {
        onlyThese("[{\"x\":0,\"z\":0},{\"x\":5,\"z\":0}]");
        explored(0, 0);
        explore.explore(0, 0);
        Goal goal = whereTo();
        assertTrue(goal.isInGoal(5 * 16 + 8, 64, 8));
        assertFalse(goal.isInGoal(8, 64, 8));
        explored(5, 0);
        TestBaritone.set(CachedWorld.class, cache, "cachedRegions", new Long2ObjectOpenHashMap<>());
        goal = whereTo();
        assertTrue(goal.isInGoal(5 * 16 + 8, 64, 8));
        assertFalse("it doesn't go through all of the list in every tick", goal.isInGoal(8, 64, 8));
        explored(5, 0);
        assertTrue("but comes back to it", whereTo().isInGoal(8, 64, 8));
    }

    @Test(timeout = 60_000)
    public void theClosestFirst() throws Exception {
        StringBuilder json = new StringBuilder("[");
        for (int x = 40; x > 0; x--) {
            json.append("{\"x\":").append(x).append(",\"z\":0},");
        }
        onlyThese(json.append("{\"x\":-41,\"z\":0}]").toString());
        explore.explore(0, 0);
        Goal goal = whereTo();
        for (int x = 1; x <= 40; x++) {
            assertTrue(x + "", goal.isInGoal(x * 16 + 8, 64, 8) == x <= settings.exploreChunkSetMinimumSize.value);
        }
    }

    @Test(timeout = 60_000)
    public void whatStandsInTheWayCanBeGoneLater() throws Exception {
        onlyThese("[{\"x\":3,\"z\":2}]");
        explore.explore(0, 0);
        assertTrue(whereTo().isInGoal(3 * 16 + 8, 64, 2 * 16 + 8));
        TestBaritone.set(PathingBehavior.class, baritone.getPathingBehavior(), "calcFailedLastTick", true);
        TestBaritone.set(PathingBehavior.class, baritone.getPathingBehavior(), "calcFailedAtAStep", true);
        assertNull(explore.onTick(true, true).goal);
        for (int i = 1; i < 600; i++) {
            assertNull("walks into it again right away", explore.onTick(false, true).goal);
        }
        assertNotNull("never tries again", explore.onTick(false, true).goal);
        TestBaritone.set(PathingBehavior.class, baritone.getPathingBehavior(), "calcFailedAtAStep", false);
        assertNull("there is no way at all", explore.onTick(true, true));
        assertFalse(explore.isActive());
    }
}
