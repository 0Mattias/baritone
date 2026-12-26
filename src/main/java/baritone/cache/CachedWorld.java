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
import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.cache.ICachedWorld;
import baritone.api.cache.IWorldData;
import baritone.api.utils.Helper;
import com.google.common.cache.CacheBuilder;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.EmptyLevelChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.dimension.DimensionType;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * @author Brady
 * @since 8/4/2018
 */
public final class CachedWorld implements ICachedWorld, Helper {

    /**
     * The maximum number of regions in any direction from (0,0)
     */
    private static final int REGION_MAX = 30_000_000 / 512 + 1;

    /**
     * How many regions far from the player are kept because they couldn't be saved. A full one takes about 25 MB
     */
    private static final int MAX_UNSAVED_REGIONS = 16;

    private static final Pattern REGION_FILE = Pattern.compile("r\\.(-?\\d{1,6})\\.(-?\\d{1,6})\\.bcr");

    /**
     * A map of all of the cached regions.
     */
    private Long2ObjectMap<CachedRegion> cachedRegions = new Long2ObjectOpenHashMap<>();

    /**
     * Held while a region is read from disk, so two threads don't load the same one. Not the lock on this.
     */
    private final Object diskLock = new Object();

    /**
     * Held while saving. The timer, leaving the world and #saveall can all save at the same time
     */
    private final Object saveLock = new Object();

    /**
     * Held while the rest of the map is brought here, which can be asked for again before it's done
     */
    private final Object restLock = new Object();

    /**
     * Regions with a background load already on the way, see tryLoadFromDiskAsync
     */
    private final LongSet pendingLoads = LongSets.synchronize(new LongOpenHashSet());

    /**
     * The directory that the cached region files are saved to
     */
    private final String directory;

    /**
     * Queue of positions to pack. Refers to the toPackMap, in that every element of this queue will be a
     * key in that map.
     */
    private final LinkedBlockingQueue<ChunkPos> toPackQueue = new LinkedBlockingQueue<>();

    /**
     * How many are in the queue, and the one that has been taken out and isn't done yet
     */
    private final AtomicInteger notPacked = new AtomicInteger();

    /**
     * All chunk positions pending packing. This map will be updated in-place if a new update to the chunk occurs
     * while waiting in the queue for the packer thread to get to it.
     */
    private final Map<ChunkPos, LevelChunk> toPackMap = CacheBuilder.newBuilder().softValues().<ChunkPos, LevelChunk>build().asMap();

    private final DimensionType dimension;

    /**
     * Whether this world was deleted, see {@link #close}
     */
    private volatile boolean closed;

    private final ResourceKey<Level> dimensionId;

    CachedWorld(Path directory, DimensionType dimension, ResourceKey<Level> dimensionId) {
        if (!Files.exists(directory)) {
            try {
                Files.createDirectories(directory);
            } catch (IOException ignored) {
            }
        }
        this.directory = directory.toString();
        this.dimension = dimension;
        this.dimensionId = dimensionId;
        System.out.println("Cached world directory: " + directory);
        Baritone.getExecutor().execute(new PackerThread());
        Baritone.getExecutor().execute(() -> {
            try {
                Thread.sleep(30000);
                while (!closed) {
                    // since a region only saves if it's been modified since its last save
                    // saving every 10 minutes means that once it's time to exit
                    // we'll only have a couple regions to save
                    autosave();
                    Thread.sleep(600000);
                }
            } catch (InterruptedException e) {
                e.printStackTrace();
            }
        });
    }

    /**
     * Stops saving for good, as the directory belongs to another world now. Also ends the threads, the one that saves when
     * it wakes up the next time.
     */
    final void close() {
        closed = true;
        toPackQueue.add(new ChunkPos(0, 0)); // wakes up the packer
    }

    /**
     * One save that goes wrong, whatever the reason, must not be the last one
     */
    final void autosave() {
        try {
            save();
        } catch (Throwable th) {
            th.printStackTrace();
        }
    }

    /**
     * The last chunks can still be waiting to be packed when the world is left. Saves at once, as the game can be closed
     * any time now, and again when they are done
     */
    final void saveAfterLeaving() {
        save();
        try {
            for (int i = 0; i < 100 && !closed; i++) {
                Thread.sleep(100);
                if (!isPacking()) {
                    break;
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        save();
    }

    final boolean isReplaced() {
        return allRegions().stream().anyMatch(region -> region.isReplaced(directory));
    }

    final boolean isPacking() {
        return !closed && notPacked.get() > 0;
    }

    /**
     * For when the game ends, which nothing may get in the way of
     */
    final void saveBeforeExit() {
        if (Baritone.settings().chunkCaching.value && allRegions().stream().anyMatch(CachedRegion::hasUnsavedChanges)) {
            autosave();
        }
    }

    @Override
    public final void queueForPacking(LevelChunk chunk) {
        if (chunk instanceof EmptyLevelChunk) {
            return; // the game's answer for a chunk that isn't loaded. it's always the same one, and says that it's at 0, 0
        }
        if (toPackMap.put(chunk.getPos(), chunk) == null) {
            notPacked.incrementAndGet();
            toPackQueue.add(chunk.getPos());
        }
    }

    /**
     * Whether one of {@link CachedChunk#BLOCKS_TO_KEEP_TRACK_OF} was at this position when its chunk was last packed
     */
    public final boolean remembers(BlockPos pos) {
        CachedRegion region = getRegion(pos.getX() >> 9, pos.getZ() >> 9);
        return region != null && region.remembers(pos);
    }

    @Override
    public final boolean isCached(int blockX, int blockZ) {
        CachedRegion region = getRegion(blockX >> 9, blockZ >> 9);
        if (region == null) {
            return false;
        }
        return region.isCached(blockX & 511, blockZ & 511);
    }

    public final boolean regionLoaded(int blockX, int blockZ) {
        return getRegion(blockX >> 9, blockZ >> 9) != null;
    }

    @Override
    public final ArrayList<BlockPos> getLocationsOf(String block, int maximum, int centerX, int centerZ, int maxRegionDistanceSq) {
        ArrayList<BlockPos> res = new ArrayList<>();
        int centerRegionX = centerX >> 9;
        int centerRegionZ = centerZ >> 9;

        int searchRadius = 0;
        while (searchRadius <= maxRegionDistanceSq) {
            for (int xoff = -searchRadius; xoff <= searchRadius; xoff++) {
                for (int zoff = -searchRadius; zoff <= searchRadius; zoff++) {
                    int distance = xoff * xoff + zoff * zoff;
                    if (distance != searchRadius) {
                        continue;
                    }
                    int regionX = xoff + centerRegionX;
                    int regionZ = zoff + centerRegionZ;
                    CachedRegion region = getOrCreateRegion(regionX, regionZ);
                    if (region != null) {
                        // TODO: 100% verify if this or addAll is faster.
                        res.addAll(region.getLocationsOf(block));
                    }
                }
            }
            if (res.size() >= maximum) {
                return res;
            }
            searchRadius++;
        }
        return res;
    }

    private void updateCachedChunk(CachedChunk chunk) {
        CachedRegion region = getOrCreateRegion(chunk.x >> 5, chunk.z >> 5);
        region.updateCachedChunk(chunk.x & 31, chunk.z & 31, chunk);
    }

    @Override
    public final void save() {
        if (closed) {
            return;
        }
        if (!Baritone.settings().chunkCaching.value) {
            System.out.println("Not saving to disk; chunk caching is disabled.");
            allRegions().forEach(region -> {
                if (region != null) {
                    region.removeExpired();
                }
            }); // even if we aren't saving to disk, still delete expired old chunks from RAM
            prune();
            return;
        }
        long start = System.nanoTime() / 1000000L;
        synchronized (saveLock) {
            List<CachedRegion> regions = allRegions();
            // each region adds what another game has saved before it replaces a file, so they have to take turns
            FileChannel lock = regions.stream().anyMatch(CachedRegion::hasUnsavedChanges) ? CacheFiles.lock(Paths.get(this.directory)) : null;
            try {
                regions.parallelStream().forEach(region -> region.save(this.directory, lock != null));
            } finally {
                CacheFiles.unlock(lock);
            }
        }
        long now = System.nanoTime() / 1000000L;
        System.out.println("World save took " + (now - start) + "ms");
        prune();
    }

    /**
     * Whatever of the map was too much to copy when this folder was made, see {@link ServerWorlds.Rest}. It takes about a
     * second for each region, so not on the game's thread
     */
    final void bringTheRest() {
        if (!Baritone.settings().chunkCaching.value) {
            return;
        }
        synchronized (restLock) {
            for (ServerWorlds.Rest rest : ServerWorlds.rest(Paths.get(this.directory).getParent())) {
                Path from = rest.from.resolve("cache");
                List<Path> files = Collections.emptyList();
                try {
                    if (!Files.notExists(from)) {
                        try (Stream<Path> list = Files.list(from)) { // not to be taken for empty when it can't be read
                            files = list.collect(Collectors.toList());
                        }
                    }
                    long size = 0;
                    for (Path file : files) {
                        size += Files.size(file);
                    }
                    if (size > Files.getFileStore(Paths.get(this.directory)).getUsableSpace() / 10) {
                        continue; // each server gets one, that must not fill the disk
                    }
                    boolean all = true;
                    for (Path file : files) {
                        Matcher name = REGION_FILE.matcher(file.getFileName().toString());
                        if (closed) {
                            return; // it goes on the next time
                        }
                        if (name.matches()) {
                            all &= bring(from, Integer.parseInt(name.group(1)), Integer.parseInt(name.group(2)), rest.until);
                        }
                    }
                    if (all) {
                        rest.isDone();
                    }
                } catch (IOException e) {
                    e.printStackTrace();
                }
            }
        }
    }

    /**
     * @return Whether all of it is saved here
     */
    private boolean bring(Path from, int x, int z, long until) {
        CachedRegion theirs = new CachedRegion(x, z, dimension, dimensionId);
        theirs.load(from.toString());
        if (theirs.couldNotBeRead(from)) {
            return false; // again the next time
        }
        CachedRegion open = getRegion(x, z);
        CachedRegion region = open;
        if (region == null) { // only for this, the whole map doesn't fit into memory
            region = new CachedRegion(x, z, dimension, dimensionId);
            region.load(this.directory);
        }
        region.take(theirs, until);
        if (region.hasUnsavedChanges()) {
            synchronized (saveLock) {
                FileChannel lock = CacheFiles.lock(Paths.get(this.directory));
                try {
                    region.save(this.directory, lock != null);
                } finally {
                    CacheFiles.unlock(lock);
                }
            }
        }
        open = getRegion(x, z);
        if (open != null && open != region) {
            open.take(theirs, until); // it was loaded in the meantime
        }
        return !region.hasUnsavedChanges();
    }

    /**
     * Delete regions that are too far from the player
     */
    private synchronized void prune() {
        if (!Baritone.settings().pruneRegionsFromRAM.value) {
            return;
        }
        BlockPos pruneCenter = guessPosition();
        Map<CachedRegion, Double> unsaved = new HashMap<>();
        for (CachedRegion region : allRegions()) {
            if (region == null) {
                continue;
            }
            // doubles, not ints: past ~46k blocks away distX * distX overflowed, so far away regions could stay in ram forever
            double distX = ((region.getX() << 9) + 256) - pruneCenter.getX();
            double distZ = ((region.getZ() << 9) + 256) - pruneCenter.getZ();
            double dist = Math.sqrt(distX * distX + distZ * distZ);
            if (dist <= 1024) {
                continue;
            }
            if (Baritone.settings().chunkCaching.value && region.hasUnsavedChanges()) {
                unsaved.put(region, dist); // a save that didn't work is tried again, unless saving is off
            } else {
                forget(region);
            }
        }
        // but on a full disk none of them ever works, and we'd run out of memory in the end
        unsaved.entrySet().stream()
                .sorted(Map.Entry.comparingByValue())
                .skip(MAX_UNSAVED_REGIONS)
                .forEach(entry -> forget(entry.getKey()));
    }

    private void forget(CachedRegion region) {
        logDebug("Deleting cached region from ram");
        cachedRegions.remove(getRegionID(region.getX(), region.getZ()));
    }

    /**
     * If we are still in this world and dimension, return player feet, otherwise return most recently modified chunk
     */
    private BlockPos guessPosition() {
        for (IBaritone ibaritone : BaritoneAPI.getProvider().getAllBaritones()) {
            IWorldData data = ibaritone.getWorldProvider().getCurrentWorld();
            if (data != null && data.getCachedWorld() == this && ibaritone.getPlayerContext().player() != null) {
                return ibaritone.getPlayerContext().playerFeet();
            }
        }
        CachedChunk mostRecentlyModified = null;
        for (CachedRegion region : allRegions()) {
            if (region == null) {
                continue;
            }
            CachedChunk ch = region.mostRecentlyModified();
            if (ch == null) {
                continue;
            }
            if (mostRecentlyModified == null || mostRecentlyModified.cacheTimestamp < ch.cacheTimestamp) {
                mostRecentlyModified = ch;
            }
        }
        if (mostRecentlyModified == null) {
            return new BlockPos(0, 0, 0);
        }
        return new BlockPos((mostRecentlyModified.x << 4) + 8, 0, (mostRecentlyModified.z << 4) + 8);
    }

    private synchronized List<CachedRegion> allRegions() {
        return new ArrayList<>(this.cachedRegions.values());
    }

    @Override
    public final void reloadAllFromDisk() {
        long start = System.nanoTime() / 1000000L;
        allRegions().forEach(region -> {
            if (region != null) {
                region.load(this.directory);
            }
        });
        long now = System.nanoTime() / 1000000L;
        System.out.println("World load took " + (now - start) + "ms");
    }

    @Override
    public final synchronized CachedRegion getRegion(int regionX, int regionZ) {
        return cachedRegions.get(getRegionID(regionX, regionZ));
    }

    /**
     * Returns the region at the specified region coordinates. If a
     * region is not found, then a new one is created.
     *
     * @param regionX The region X coordinate
     * @param regionZ The region Z coordinate
     * @return The region located at the specified coordinates
     */
    private CachedRegion getOrCreateRegion(int regionX, int regionZ) {
        CachedRegion region = getRegion(regionX, regionZ);
        if (region != null) {
            return region;
        }
        // this used to load the file while holding the lock on the whole world, so the pathing thread asking
        // isLoaded / getRegion for any region at all sat there until the gzip was done. same for the main thread
        // in ExploreProcess. now the disk gets its own lock and the world lock is only held for the put
        synchronized (diskLock) {
            region = getRegion(regionX, regionZ); // somebody else could have loaded it while we waited
            if (region != null) {
                return region;
            }
            CachedRegion newRegion = new CachedRegion(regionX, regionZ, dimension, dimensionId);
            newRegion.load(this.directory);
            synchronized (this) {
                cachedRegions.put(getRegionID(regionX, regionZ), newRegion);
            }
            return newRegion;
        }
    }

    public void tryLoadFromDisk(int regionX, int regionZ) {
        getOrCreateRegion(regionX, regionZ);
    }

    // ExploreProcess asks about every chunk it's considering every tick, and each one in a region that isn't loaded
    // yet used to get its own executor task (and its own thread, the executor doesn't queue). one per region is plenty
    public void tryLoadFromDiskAsync(int regionX, int regionZ) {
        long id = getRegionID(regionX, regionZ);
        if (!pendingLoads.add(id)) {
            return;
        }
        Baritone.getExecutor().execute(() -> {
            try {
                getOrCreateRegion(regionX, regionZ);
            } finally {
                pendingLoads.remove(id);
            }
        });
    }

    /**
     * Returns the region ID based on the region coordinates. 0 will be
     * returned if the specified region coordinates are out of bounds.
     *
     * @param regionX The region X coordinate
     * @param regionZ The region Z coordinate
     * @return The region ID
     */
    private long getRegionID(int regionX, int regionZ) {
        if (!isRegionInWorld(regionX, regionZ)) {
            return 0;
        }

        return (long) regionX & 0xFFFFFFFFL | ((long) regionZ & 0xFFFFFFFFL) << 32;
    }

    /**
     * Returns whether or not the specified region coordinates is within the world bounds.
     *
     * @param regionX The region X coordinate
     * @param regionZ The region Z coordinate
     * @return Whether or not the region is in world bounds
     */
    private boolean isRegionInWorld(int regionX, int regionZ) {
        return regionX <= REGION_MAX && regionX >= -REGION_MAX && regionZ <= REGION_MAX && regionZ >= -REGION_MAX;
    }

    private class PackerThread implements Runnable {

        public void run() {
            while (!closed) {
                try {
                    ChunkPos pos = toPackQueue.take();
                    try {
                        pack(pos);
                    } finally {
                        notPacked.decrementAndGet();
                    }
                } catch (InterruptedException e) {
                    e.printStackTrace();
                    break;
                } catch (Throwable th) {
                    // in the case of an exception, keep consuming from the queue so as not to leak memory
                    th.printStackTrace();
                }
            }
        }

        private void pack(ChunkPos pos) {
            LevelChunk chunk = toPackMap.remove(pos);
            if (chunk == null) {
                // toPackMap has soft values, so the chunk can be collected while it waits in the queue
                // and then queueForPacking queues its position a second time
                return;
            }
            if (toPackQueue.size() > Baritone.settings().chunkPackerQueueMaxSize.value) {
                return;
            }
            CachedChunk cached = ChunkPacker.pack(chunk);
            CachedWorld.this.updateCachedChunk(cached);
            //System.out.println("Processed chunk at " + chunk.x + "," + chunk.z);
        }
    }
}
