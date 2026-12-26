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
import baritone.api.cache.IWorldProvider;
import baritone.api.utils.IPlayerContext;
import baritone.utils.accessor.IBiomeManager;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.resources.Identifier;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.Connection;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Tuple;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;
import org.apache.commons.lang3.SystemUtils;

import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * @author Brady
 * @since 8/4/2018
 */
public class WorldProvider implements IWorldProvider {

    /**
     * A bot that travels through a network, or a town of bots, would keep the map of every world in memory
     */
    private static final int MOST_OPEN = 8;

    private static final Map<Path, WorldData> worldCache = new LinkedHashMap<>(16, 0.75F, true); // the one we've been to last comes last

    static {
        // closing the window ends the game at once, and with it the thread that would save the world we were in
        Runtime.getRuntime().addShutdownHook(new Thread(WorldProvider::saveEverything, "Baritone last save"));
    }

    private final Baritone baritone;
    private final IPlayerContext ctx;
    private volatile WorldData currentWorld;
    private WeakReference<Connection> connection = new WeakReference<>(null); // that we were last on
    private WeakReference<ClientPacketListener> server = new WeakReference<>(null); // a network moves us to another one on the same connection
    private final Map<Path, Long> seeds = new HashMap<>(); // of each dimension that we've been to there

    /**
     * This lets us detect a broken load/unload hook.
     * @see #detectAndHandleBrokenLoading()
     */
    private Level mcWorld;

    public WorldProvider(Baritone baritone) {
        this.baritone = baritone;
        this.ctx = baritone.getPlayerContext();
    }

    @Override
    public final WorldData getCurrentWorld() {
        // CachedWorld asks from its own thread while it saves a world that was left. if that thread opens the next one, the
        // game can already be on its way to the one after that, and then the wrong one stays open
        if (ctx.minecraft().isSameThread()) {
            this.detectAndHandleBrokenLoading();
        }
        return this.currentWorld;
    }

    /**
     * Called when a new world is initialized to discover the
     *
     * @param world The new world
     */
    public final void initWorld(Level world) {
        this.getSaveDirectories(world).ifPresent(dirs -> {
            final Path worldDir = dirs.getA();
            final Path readmeDir = dirs.getB();

            try {
                // lol wtf is this baritone folder in my minecraft save?
                // good thing we have a readme
                Files.createDirectories(readmeDir);
                Files.write(
                        readmeDir.resolve("readme.txt"),
                        "https://github.com/cabaletta/baritone\n".getBytes(StandardCharsets.US_ASCII)
                );
            } catch (IOException ignored) {}

            // We will actually store the world data in a subfolder: "DIM<id>"
            final Path worldDataDir = this.getWorldDataDirectory(worldDir, world);
            try {
                Files.createDirectories(worldDataDir);
            } catch (IOException ignored) {}

            System.out.println("Baritone world data dir: " + worldDataDir);
            if (ctx.minecraft().hasSingleplayerServer()) {
                forgetIfReplaced(worldDataDir);
            }
            WorldData left = this.currentWorld;
            this.currentWorld = open(worldDataDir, world.dimensionType(), world.dimension());
            this.currentWorld.onOpen();
            if (!ServerWorlds.rest(worldDataDir).isEmpty()) {
                Baritone.getExecutor().execute(this.currentWorld.cache::bringTheRest);
            }
            if (left != null) {
                left.onClose();
            }
            this.mcWorld = ctx.world();
        });
    }

    /**
     * @return The data that is saved in the directory, the same object as long as it's the same world
     */
    static WorldData open(Path directory, DimensionType dimension, ResourceKey<Level> dimensionId) {
        synchronized (worldCache) {
            WorldData known = worldCache.get(directory);
            if (known != null && Files.notExists(directory.resolve("cache"))) {
                // it made that directory, so that world was deleted, and this is a new one with the same name
                known.cache.close();
                worldCache.remove(directory);
            }
            WorldData world = worldCache.computeIfAbsent(directory, d -> new WorldData(d, dimension, dimensionId));
            closeTheOldest();
            return world;
        }
    }

    /**
     * Only this game saves there while it plays the world. So if the files aren't the ones that we know, somebody has put a
     * backup in the place of the world, and what's in memory is of a time that hasn't been yet
     */
    static void forgetIfReplaced(Path directory) {
        synchronized (worldCache) {
            WorldData known = worldCache.get(directory);
            if (known != null && known.isLeft() && known.isReplaced()) {
                known.cache.close();
                worldCache.remove(directory);
            }
        }
    }

    // they were saved when we left them
    private static void closeTheOldest() {
        Iterator<WorldData> oldest = worldCache.values().iterator();
        while (worldCache.size() > MOST_OPEN && oldest.hasNext()) {
            WorldData world = oldest.next();
            if (!oldest.hasNext()) {
                return; // that's the one we want
            }
            if (world.isLeft()) {
                world.cache.close();
                oldest.remove();
            }
        }
    }

    /**
     * @return What the world that is saved in the directory has in memory, or null
     */
    static WaypointCollection openWaypoints(Path directory) {
        synchronized (worldCache) {
            WorldData world = worldCache.get(directory);
            return world == null ? null : (WaypointCollection) world.getWaypoints();
        }
    }

    /**
     * Waits for the last chunks, but not for long. The game gives itself 15 seconds to end
     */
    static void saveEverything() {
        List<WorldData> worlds;
        synchronized (worldCache) {
            worlds = new ArrayList<>(worldCache.values());
        }
        try {
            int waited = 0;
            do {
                Thread.sleep(50); // also for the one that isn't in the queue anymore
            } while (++waited < 40 && worlds.stream().anyMatch(world -> world.cache.isPacking()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        worlds.forEach(world -> world.cache.saveBeforeExit());
    }

    public final void closeWorld() {
        WorldData world = this.currentWorld;
        this.currentWorld = null;
        this.mcWorld = null;
        if (world == null) {
            return;
        }
        world.onClose();
    }

    private Path getWorldDataDirectory(Path parent, Level world) {
        Identifier dimId = world.dimension().identifier();
        int height = world.dimensionType().logicalHeight();
        Path directory = parent.resolve(dimId.getNamespace()).resolve(dimId.getPath() + "_" + height);
        ServerData server = ctx.minecraft().getCurrentServer();
        if (ctx.minecraft().hasSingleplayerServer() || !tellsWorldsApart(server) || !(world.getBiomeManager() instanceof IBiomeManager)) {
            return directory;
        }
        // a network moves us from one server to the next over the same connection
        LocalPlayer player = ctx.minecraft().player;
        Connection connection = player == null ? null : player.connection.getConnection();
        boolean joined = connection != null && connection != this.connection.get();
        if (joined) {
            this.connection = new WeakReference<>(connection);
        }
        if (player != null && player.connection != this.server.get()) {
            this.server = new WeakReference<>(player.connection);
            this.seeds.clear();
        }
        if (server.isRealm()) {
            return ServerWorlds.realm(directory, ((IBiomeManager) world.getBiomeManager()).getBiomeZoomSeed());
        }
        return this.folderFor(parent, directory, world.dimension(), ((IBiomeManager) world.getBiomeManager()).getBiomeZoomSeed(), joined);
    }

    final Path folderFor(Path parent, Path directory, ResourceKey<Level> dimension, long seed, boolean joined) {
        boolean portal = !joined && !this.seeds.isEmpty();
        Long before = this.seeds.put(directory, seed);
        // an arena or a resource world can be made anew while we're there. those three aren't
        boolean stays = dimension == Level.OVERWORLD || dimension == Level.NETHER || dimension == Level.END;
        if (before != null && before != seed && stays && !ServerWorlds.isRandom(parent)) {
            ServerWorlds.foundRandom(parent);
        }
        return ServerWorlds.isRandom(parent) ? ServerWorlds.together(directory) : ServerWorlds.directory(directory, seed, joined, portal);
    }

    /**
     * The game opens a world to the LAN on another port each time, and the address of a friend's computer can change as
     * well. What it's called in the list has their name and that of the world in it
     */
    static String folderFor(ServerData server) {
        if (server.isRealm()) {
            return "realms";
        }
        String name = server.isLan() && server.name != null ? server.name.replaceAll("[^\\p{L}\\p{N} _-]", "_").trim() : "";
        return name.isEmpty() ? server.ip : "LAN " + name;
    }

    /**
     * A network has many worlds behind one address, and all realms share the one folder
     */
    static boolean tellsWorldsApart(ServerData server) {
        return server != null;
    }

    private static String fileName(String folder) {
        return SystemUtils.IS_OS_WINDOWS ? folder.replace(":", "_") : folder;
    }

    /**
     * @param world The world
     * @return An {@link Optional} containing the world's baritone dir and readme dir, or {@link Optional#empty()} if
     *         the world isn't valid for caching.
     */
    private Optional<Tuple<Path, Path>> getSaveDirectories(Level world) {
        Path worldDir;
        Path readmeDir;

        // If there is an integrated server running (Aka Singleplayer) then do magic to find the world save file
        if (ctx.minecraft().hasSingleplayerServer()) {
            worldDir = ctx.minecraft().getSingleplayerServer().getWorldPath(LevelResource.ROOT);

            // Gets the "depth" of this directory relative to the game's run directory, 2 is the location of the world
            if (worldDir.relativize(ctx.minecraft().gameDirectory.toPath()).getNameCount() != 2) {
                // subdirectory of the main save directory for this world
                worldDir = worldDir.getParent();
            }

            worldDir = worldDir.resolve("baritone");
            readmeDir = worldDir;
        } else { // Otherwise, the server must be remote...
            String folderName;
            final ServerData serverData = ctx.minecraft().getCurrentServer();
            if (serverData != null) {
                folderName = folderFor(serverData);
                if (serverData.isLan() && Files.exists(baritone.getDirectory().resolve(fileName(serverData.ip)))) {
                    folderName = serverData.ip; // always on the same port, so there is a map already
                }
            } else {
                //replaymod causes null currentServer and false singleplayer.
                System.out.println("World seems to be a replay. Not loading Baritone cache.");
                currentWorld = null;
                mcWorld = ctx.world();
                return Optional.empty();
            }
            folderName = fileName(folderName);
            // TODO: This should probably be in "baritone/servers"
            worldDir = baritone.getDirectory().resolve(folderName);
            // Just write the readme to the baritone directory instead of each server save in it
            readmeDir = baritone.getDirectory();
        }

        return Optional.of(new Tuple<>(worldDir, readmeDir));
    }

    /**
     * Why does this exist instead of fixing the event? Some mods break the event. Lol.
     */
    private void detectAndHandleBrokenLoading() {
        if (this.mcWorld != ctx.world()) {
            if (this.currentWorld != null) {
                System.out.println("mc.world unloaded unnoticed! Unloading Baritone cache now.");
                closeWorld();
            }
            if (ctx.world() != null) {
                System.out.println("mc.world loaded unnoticed! Loading Baritone cache now.");
                initWorld(ctx.world());
            }
        } else if (this.currentWorld == null && ctx.world() != null && (ctx.minecraft().hasSingleplayerServer() || ctx.minecraft().getCurrentServer() != null)) {
            System.out.println("Retrying to load Baritone cache");
            initWorld(ctx.world());
        }
    }
}
