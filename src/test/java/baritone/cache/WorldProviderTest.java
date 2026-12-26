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

package baritone.cache;

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.TestWorld;
import baritone.api.Settings;
import baritone.api.cache.IWaypoint;
import baritone.api.cache.Waypoint;
import baritone.api.event.events.BlockChangeEvent;
import baritone.api.event.events.ChunkEvent;
import baritone.api.event.events.TickEvent;
import baritone.api.event.events.type.EventState;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.Pair;
import baritone.event.GameEventHandler;
import net.minecraft.world.level.Level;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.BlockPos;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class WorldProviderTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private ClientLevel level; // the one that the game is in
    private Supplier<ClientLevel> asked; // in place of it, if not null
    private Minecraft minecraft;
    private WorldProvider provider;
    private Baritone baritone;

    @Before
    public void setUp() {
        IPlayerContext ctx = TestBaritone.context((proxy, method, args) -> {
            switch (method.getName()) {
                case "world":
                    return asked == null ? level : asked.get();
                case "minecraft":
                    return minecraft;
                case "player":
                    return null;
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        baritone = TestBaritone.with(ctx);
        minecraft = TestBaritone.allocate(Minecraft.class);
        TestBaritone.set(Minecraft.class, minecraft, "gameThread", Thread.currentThread());
        provider = new WorldProvider(baritone);
        TestBaritone.set(Baritone.class, baritone, "worldProvider", provider);
    }

    static DimensionType dimension() {
        return VanillaRegistries.createLookup().lookupOrThrow(Registries.DIMENSION_TYPE).getOrThrow(BuiltinDimensionTypes.OVERWORLD).value();
    }

    // what initWorld does, which wants a server
    private WorldData join() {
        level = TestBaritone.allocate(ClientLevel.class);
        WorldData data = new WorldData(folder.getRoot().toPath(), dimension(), Level.OVERWORLD);
        TestBaritone.set(WorldProvider.class, provider, "currentWorld", data);
        TestBaritone.set(WorldProvider.class, provider, "mcWorld", level);
        return data;
    }

    /**
     * The same dimension on the same server has another number each time we come back
     */
    @Test
    public void aServerThatHidesItsSeedHasOneMap() {
        Path server = folder.getRoot().toPath().resolve("example.com");
        Path overworld = server.resolve("overworld_384");
        Path nether = server.resolve("the_nether_128");
        assertEquals(overworld, provider.folderFor(server, overworld, Level.OVERWORLD, 1, true));
        assertEquals(nether, provider.folderFor(server, nether, Level.NETHER, 2, false));
        for (int trip = 3; trip < 50; trip += 2) {
            assertEquals(overworld, provider.folderFor(server, overworld, Level.OVERWORLD, trip, false));
            assertEquals(nether, provider.folderFor(server, nether, Level.NETHER, trip + 1, false));
        }
        // and from then on
        assertEquals(overworld, new WorldProvider(baritone).folderFor(server, overworld, Level.OVERWORLD, 99, true));
    }

    @Test
    public void anArenaThatIsMadeAnewSaysNothing() {
        Path server = folder.getRoot().toPath().resolve("example.com");
        Path arena = server.resolve("arena_384");
        ResourceKey<Level> dimension = ResourceKey.create(Registries.DIMENSION, Identifier.withDefaultNamespace("arena"));
        for (int round = 1; round < 5; round++) {
            provider.folderFor(server, arena, dimension, round, false);
        }
        assertFalse(ServerWorlds.isRandom(server));
    }

    @Test
    public void onlyAFewWorldsStayInMemory() throws InterruptedException {
        List<WorldData> worlds = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            WorldData world = WorldProvider.open(folder.getRoot().toPath().resolve("world" + i), dimension(), Level.OVERWORLD);
            world.onOpen();
            worlds.add(world);
            if (i > 0) { // someone else stays in the first
                world.onClose();
            }
            for (int wait = 0; wait < 100 && i > 0 && !world.isLeft(); wait++) {
                Thread.sleep(50);
            }
        }
        assertSame(worlds.get(0), WorldProvider.open(worlds.get(0).directory, dimension(), Level.OVERWORLD));
        assertSame(worlds.get(11), WorldProvider.open(worlds.get(11).directory, dimension(), Level.OVERWORLD));
        assertNotSame(worlds.get(1), WorldProvider.open(worlds.get(1).directory, dimension(), Level.OVERWORLD));
    }

    @Test
    public void leavingForTheTitleScreenClosesTheWorld() {
        assertNotNull(join());
        level = null; // Minecraft.disconnect sets the field, there is no world event

        new GameEventHandler(baritone).onTick(TickEvent.createNextProvider().apply(EventState.PRE, TickEvent.Type.OUT));

        // closing it is what saves it
        assertNull(TestBaritone.get(WorldProvider.class, provider, "currentWorld"));
    }

    @Test
    public void aChunkOfTheOldDimensionStaysOutOfTheNewOne() throws InterruptedException {
        ClientLevel nether = (ClientLevel) new TestWorld().world(); // has the chunk 0, 0
        CachedWorld overworld = join().cache;
        // the unload is on the network thread, which has asked for the world when the game's thread goes on to the next
        TestBaritone.set(Minecraft.class, minecraft, "gameThread", new Thread());
        ClientLevel next = level;
        level = null;
        asked = () -> {
            asked = null;
            level = next;
            return nether;
        };

        new GameEventHandler(baritone).onChunkEvent(new ChunkEvent(EventState.PRE, ChunkEvent.Type.UNLOAD, 0, 0));

        // they are packed in order, so when this one is done that one would be too
        overworld.queueForPacking(chunk(nether, 5, 5));
        for (int i = 0; i < 500 && !overworld.isCached(80, 80); i++) {
            Thread.sleep(20);
        }
        assertTrue(overworld.isCached(80, 80));
        assertFalse(overworld.isCached(0, 0));
    }

    // a chunk with the blocks of the one at 0, 0
    private static LevelChunk chunk(ClientLevel level, int x, int z) {
        LevelChunk chunk = TestBaritone.allocate(LevelChunk.class);
        TestBaritone.set(ChunkAccess.class, chunk, "chunkPos", new ChunkPos(x, z));
        TestBaritone.set(ChunkAccess.class, chunk, "sections", level.getChunk(0, 0).getSections());
        TestBaritone.set(ChunkAccess.class, chunk, "levelHeightAccessor", LevelHeightAccessor.create(-64, 384));
        TestBaritone.set(LevelChunk.class, chunk, "level", level);
        return chunk;
    }

    @Test
    public void leavingSavesTheChunksThatWaitToBePacked() throws InterruptedException {
        TestWorld blocks = new TestWorld();
        for (int y = -64; y < 64; y++) {
            for (int xz = 0; xz < 256; xz++) {
                blocks.set(xz & 15, y, xz >> 4, Blocks.STONE.defaultBlockState());
            }
        }
        WorldData data = join();
        for (int i = 0; i < 1024; i++) {
            data.cache.queueForPacking(chunk((ClientLevel) blocks.world(), i >> 5, i & 31));
        }
        data.onClose();

        CachedRegion saved = null;
        for (int i = 0; i < 100 && (saved == null || !saved.isCached(511, 511)); i++) {
            Thread.sleep(100);
            saved = new CachedRegion(0, 0, dimension(), Level.OVERWORLD);
            saved.load(folder.getRoot().toPath().resolve("cache").toString());
        }
        assertTrue(saved.isCached(511, 511));
    }

    @Test
    public void leavingWaitsForTheChunkThatIsBeingPacked() {
        LevelChunk chunk = chunk((ClientLevel) new TestWorld().world(), 5, 5);
        TestBaritone.set(ChunkAccess.class, chunk, "levelHeightAccessor", new LevelHeightAccessor() {
            @Override
            public int getHeight() {
                return 384;
            }

            @Override
            public int getMinY() { // the packer asks for it once
                try {
                    Thread.sleep(400);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return -64;
            }
        });
        CachedWorld cache = join().cache;
        cache.queueForPacking(chunk);

        cache.saveAfterLeaving();

        CachedRegion saved = new CachedRegion(0, 0, dimension(), Level.OVERWORLD);
        saved.load(folder.getRoot().toPath().resolve("cache").toString());
        assertTrue(saved.isCached(80, 80));
    }

    /**
     * Closing the window ends the game, and the threads that would have saved the map with it
     */
    @Test
    public void closingTheWindowSavesTheMap() throws InterruptedException {
        Path directory = folder.getRoot().toPath().resolve("open");
        WorldData open = WorldProvider.open(directory, dimension(), Level.OVERWORLD);
        ClientLevel blocks = (ClientLevel) new TestWorld().world();
        open.cache.queueForPacking(chunk(blocks, 5, 5));

        WorldProvider.saveEverything(); // what the game does last

        CachedRegion saved = new CachedRegion(0, 0, dimension(), Level.OVERWORLD);
        saved.load(directory.resolve("cache").toString());
        assertTrue(saved.isCached(80, 80));
    }

    @Test
    public void eachRealmHasItsOwnMap() {
        ServerData realm = new ServerData("Our realm", "", ServerData.Type.REALM);
        assertEquals("the folder of all of them, where the maps from before are", "realms", WorldProvider.folderFor(realm));
        assertTrue(WorldProvider.tellsWorldsApart(realm));
        assertTrue(WorldProvider.tellsWorldsApart(new ServerData("My server", "example.com", ServerData.Type.OTHER)));
        assertFalse("a replay", WorldProvider.tellsWorldsApart(null));
    }

    @Test
    public void onlyTheGamesThreadChangesTheWorld() throws InterruptedException {
        WorldData data = join();
        ClientLevel before = level;
        level = TestBaritone.allocate(ClientLevel.class); // the game is on its way to the next one

        WorldData[] seen = new WorldData[1];
        Thread saver = new Thread(() -> seen[0] = provider.getCurrentWorld());
        saver.start();
        saver.join();

        assertSame(data, seen[0]);
        assertSame(before, TestBaritone.get(WorldProvider.class, provider, "mcWorld"));
    }

    @Test
    public void aNewWorldWithTheNameOfADeletedOneStartsEmpty() throws IOException {
        Path save = folder.getRoot().toPath().resolve("New World");
        WorldData first = WorldProvider.open(save, dimension(), Level.OVERWORLD);
        first.getWaypoints().addWaypoint(new Waypoint("house", IWaypoint.Tag.HOME, new BetterBlockPos(100, 64, 8)));
        assertSame(first, WorldProvider.open(save, dimension(), Level.OVERWORLD));

        delete(save);
        Files.createDirectories(save);
        WorldData second = WorldProvider.open(save, dimension(), Level.OVERWORLD);

        assertNotSame(first, second);
        assertTrue(second.getWaypoints().getAllWaypoints().isEmpty());
        // and nothing of the first one is saved there later
        first.cache.tryLoadFromDisk(0, 0);
        first.cache.getRegion(0, 0).updateCachedChunk(0, 0, new CachedChunk(0, 0, 384, new BitSet(), overview(), new HashMap<>(), 1000));
        first.cache.save();
        second.cache.tryLoadFromDisk(0, 0);
        assertFalse(second.cache.isCached(0, 0));
    }

    private static WorldData visit(Path save, int chunk, long time) throws InterruptedException {
        WorldProvider.forgetIfReplaced(save);
        WorldData world = WorldProvider.open(save, dimension(), Level.OVERWORLD);
        world.onOpen();
        world.cache.tryLoadFromDisk(0, 0);
        world.cache.getRegion(0, 0).updateCachedChunk(chunk, 0, TestMaps.chunk(chunk, time));
        world.onClose();
        for (int wait = 0; wait < 100 && !world.isLeft(); wait++) {
            Thread.sleep(50);
        }
        assertTrue(world.isLeft());
        return world;
    }

    private static void copy(Path from, Path to) throws IOException {
        List<Path> files;
        try (Stream<Path> all = Files.walk(from)) {
            files = all.collect(Collectors.toList());
        }
        for (Path file : files) {
            Files.copy(file, to.resolve(from.relativize(file).toString()), StandardCopyOption.COPY_ATTRIBUTES, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    @Test
    public void aBackupInThePlaceOfAWorldHasTheMapOfThatTime() throws IOException, InterruptedException {
        long now = System.currentTimeMillis();
        for (boolean overIt : new boolean[]{false, true}) { // instead of deleting the folder before
            Path save = folder.getRoot().toPath().resolve("New World " + overIt);
            Path backup = folder.getRoot().toPath().resolve("backup " + overIt);
            WorldData first = visit(save, 1, now - 2000);
            Files.createDirectories(backup);
            copy(save, backup.resolve("saved"));
            assertSame("nobody has touched it", first, visit(save, 2, now - 1000));
            first.getWaypoints().addWaypoint(new Waypoint("house", IWaypoint.Tag.HOME, new BetterBlockPos(100, 64, 8)));

            if (overIt) {
                Files.delete(save.resolve("waypoints").resolve("home.mp4"));
                Files.list(save.resolve("cache")).forEach(file -> file.toFile().delete());
                for (Path file : CacheFiles.files(backup.resolve("saved").resolve("cache"))) {
                    Files.copy(file, save.resolve("cache").resolve(file.getFileName()), StandardCopyOption.COPY_ATTRIBUTES);
                }
            } else {
                delete(save);
                copy(backup.resolve("saved"), save);
            }
            WorldData second = visit(save, 3, now);

            assertNotSame(first, second);
            assertTrue(second.cache.isCached(1 << 4, 0));
            assertFalse("that was after the backup", second.cache.isCached(2 << 4, 0));
            assertTrue(second.getWaypoints().getAllWaypoints().isEmpty());
            assertFalse(TestMaps.has(save, 0, 2));
            assertTrue(TestMaps.has(save, 0, 1));
            assertTrue(TestMaps.has(save, 0, 3));
        }
    }

    @Test
    public void whatCouldNotBeSavedStaysInMemory() throws IOException, InterruptedException {
        Path save = folder.getRoot().toPath().resolve("New World");
        WorldData world = visit(save, 1, 1000);
        Path cache = save.resolve("cache");
        Files.createDirectory(cache.resolve("r.0.0.bcr.tmp")); // so it can't write there
        assertSame(world, visit(save, 2, 2000));
        assertFalse(TestMaps.has(save, 0, 2));
        Files.delete(cache.resolve("r.0.0.bcr.tmp"));
        assertSame(world, visit(save, 3, 3000));
        assertTrue(TestMaps.has(save, 0, 2));
    }

    @Test
    public void aWorldThatSomebodyIsInIsNotForgotten() throws IOException {
        Path save = folder.getRoot().toPath().resolve("New World");
        WorldData world = WorldProvider.open(save, dimension(), Level.OVERWORLD);
        world.onOpen();
        TestMaps.see(save, 0, 1, 1000);
        world.cache.tryLoadFromDisk(0, 0);
        TestMaps.see(save, 0, 2, 2000);
        WorldProvider.forgetIfReplaced(save);
        assertSame(world, WorldProvider.open(save, dimension(), Level.OVERWORLD));
    }

    @Test
    public void aSaveThatGoesWrongDoesNotEndTheAutosave() {
        CachedWorld cache = join().cache;
        Settings.Setting<Boolean> chunkCaching = TestSettings.get().chunkCaching;
        chunkCaching.value = null; // asking for it throws a NullPointerException, like asking for a player who just left
        try {
            cache.autosave();
        } finally {
            chunkCaching.value = true;
        }
    }

    private static BlockState[] overview() {
        BlockState[] overview = new BlockState[256];
        Arrays.fill(overview, Blocks.AIR.defaultBlockState());
        return overview;
    }

    private static void delete(Path directory) throws IOException {
        List<Path> files;
        try (Stream<Path> all = Files.walk(directory)) {
            files = all.sorted(Comparator.reverseOrder()).collect(Collectors.toList());
        }
        for (Path file : files) {
            Files.delete(file);
        }
    }

    @Test
    public void aChestThatIsGoneIsForgotten() throws InterruptedException {
        BlockPos chest = new BlockPos(5, -20, 9);
        CachedWorld cache = join().cache;
        level = (ClientLevel) new TestWorld().world(); // with nothing in it
        TestBaritone.set(WorldProvider.class, provider, "mcWorld", level);
        cache.tryLoadFromDisk(0, 0);
        cache.getRegion(0, 0).updateCachedChunk(0, 0, new CachedChunk(0, 0, 384, new BitSet(), overview(), new HashMap<>(Collections.singletonMap("chest", Collections.singletonList(chest))), 1000));
        assertTrue(cache.remembers(chest));

        new GameEventHandler(baritone).onBlockChange(new BlockChangeEvent(new ChunkPos(0, 0), Collections.singletonList(new Pair<>(chest, Blocks.AIR.defaultBlockState()))));

        for (int i = 0; i < 250 && cache.remembers(chest); i++) {
            Thread.sleep(20);
        }
        assertFalse(cache.remembers(chest));
    }

    @Test
    public void aWorldOnTheLanKeepsItsFolder() {
        String first = WorldProvider.folderFor(new ServerData("Bob - Our world: 2", "192.168.1.7:51423", ServerData.Type.LAN));
        assertEquals(first, WorldProvider.folderFor(new ServerData("Bob - Our world: 2", "192.168.1.9:62001", ServerData.Type.LAN)));
        assertEquals("LAN Bob - Our world_ 2", first);
        assertEquals("example.com:25566", WorldProvider.folderFor(new ServerData("My server", "example.com:25566", ServerData.Type.OTHER)));
    }
}
