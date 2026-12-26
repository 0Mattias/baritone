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

package baritone.process.elytra;

import baritone.Baritone;
import baritone.api.event.events.BlockChangeEvent;
import baritone.api.utils.IPlayerContext;
import baritone.process.elytra.pathfinder.Chunk;
import baritone.process.elytra.pathfinder.FlightBounds;
import baritone.process.elytra.pathfinder.NetherPathfinder;
import baritone.process.elytra.pathfinder.PathSegment;
import baritone.process.elytra.pathfinder.Raytracer;
import baritone.utils.accessor.IPalettedContainer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.BitStorage;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.EmptyLevelChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.phys.Vec3;

import java.lang.ref.SoftReference;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * @author Brady
 */
public final class NetherPathfinderContext implements IElytraPathFinder {

    // of worlds of the nether's type with another name
    private static final Map<Level, Boolean> ROOFS = Collections.synchronizedMap(new WeakHashMap<>());

    // Chunk is not synchronized, and this lock is what keeps its writers and readers apart. Packing
    // fills a chunk after the table already holds it and a block update changes one that a search
    // may be reading, so both take the write lock, as culling and a search that generates terrain
    // do; every other search, and ElytraBehavior's tick and solver, take the read lock, which also
    // makes the last write visible to them. The table itself is concurrent: a chunk generated or read
    // from a region file goes in complete, and a culled one stays valid for whoever still holds it.
    // The one ray cast without the lock is the landing check in ElytraBehavior.setPath, on the game
    // thread, which can see a chunk that is being written and so a stale block, but nothing worse.
    public final ReentrantReadWriteLock rwl = new ReentrantReadWriteLock();
    public final ReentrantReadWriteLock.ReadLock readLock = rwl.readLock();
    public final ReentrantReadWriteLock.WriteLock writeLock = rwl.writeLock();
    private final int maxHeight;

    // Visible for access in BlockStateOctreeInterface
    final NetherPathfinder context;
    private final long seed;
    volatile Map<Long, long[]> lookPacked;
    // write locked operations
    private final ExecutorService writeExecutor = Executors.newSingleThreadExecutor();
    // operations that don't make changes to the chunk cache. could use multiple threads but i'm not sure if it would cause problems.
    private final ExecutorService readExecutor = Executors.newSingleThreadExecutor();
    private final ResourceKey<Level> dimension;
    private final WorldBorder worldBorder;
    final int minY;

    public NetherPathfinderContext(long seed, Path cache, Level world) {
        this.dimension = world.dimension();
        this.worldBorder = world.getWorldBorder();
        this.minY = world.dimensionType().minY();
        final NetherPathfinder.Dimension dim;
        if (isNether(world)) dim = NetherPathfinder.Dimension.NETHER;
        else if (this.dimension == Level.END) dim = NetherPathfinder.Dimension.END;
        else dim = NetherPathfinder.Dimension.OVERWORLD;
        int height = Math.min(world.dimensionType().height(), 384);
        if (!Baritone.settings().elytraAllowAboveRoof.value && dim == NetherPathfinder.Dimension.NETHER) height = Math.min(height, 128);
        this.maxHeight = height;
        // the chunks in the files are as high as the dimension is, and nothing in there says how high that was
        final boolean canRead = cache != null && world.dimensionType().height() == NetherPathfinder.savedHeight(dim);
        this.context = new NetherPathfinder(seed, canRead ? cache.toString() : null, dim, height);
        this.seed = seed;
    }

    /**
     * Whether a world is a nether, with its roof at 128. A server can have more than one, and each has a name of its own.
     * But one that was made for islands in the sky has no roof, and then there's nothing to stay under
     */
    public static boolean isNether(Level world) {
        if (world.dimension() == Level.NETHER) {
            return true;
        }
        final DimensionType type = world.dimensionType();
        return type.hasCeiling() && type.logicalHeight() == 128 && type.minY() == 0 && ROOFS.getOrDefault(world, true);
    }

    /**
     * Has a look at the roof over the player, for {@link #isNether}. Only once for a world, and not from somewhere on the
     * way: it must not change its mind during a flight, where there's a hole in the roof
     *
     * @return Whether there is none, and we only know it now
     */
    public static boolean lookForRoof(IPlayerContext ctx) {
        final Level world = ctx.player() == null ? null : ctx.player().level();
        if (world == null || world.dimension() == Level.NETHER || !world.dimensionType().hasCeiling() || ROOFS.containsKey(world)) {
            return false;
        }
        final ChunkAccess chunk = world.getChunk(ctx.playerFeet().x >> 4, ctx.playerFeet().z >> 4, ChunkStatus.FULL, false);
        if (chunk == null || chunk instanceof EmptyLevelChunk) {
            return false;
        }
        int bedrock = 0;
        for (int i = 0; i < 256; i++) {
            if (chunk.getBlockState(new BlockPos(i & 15, 127, i >> 4)).is(Blocks.BEDROCK)) {
                bedrock++;
            }
        }
        final boolean roof = bedrock >= 64; // the outermost layer is all bedrock, but it can be full of holes on an old server
        ROOFS.put(world, roof);
        return !roof;
    }

    /**
     * The world border as it is now. It can move
     */
    public FlightBounds getBounds() {
        return boundsOf(this.worldBorder);
    }

    public static FlightBounds boundsOf(WorldBorder border) {
        return new FlightBounds(border.getMinX(), border.getMinZ(), border.getMaxX(), border.getMaxZ());
    }

    public boolean hasChunk(ChunkPos pos) {
        return this.context.hasChunkFromCaller(pos.x, pos.z);
    }

    public void queueCacheCulling(int chunkX, int chunkZ, int maxDistanceBlocks) {
        this.writeExecutor.execute(() -> {
            writeLock.lock();
            try {
                this.context.cullFarChunks(chunkX, chunkZ, maxDistanceBlocks);
            } finally {
                writeLock.unlock();
            }
        });
    }

    public void queueForPacking(final LevelChunk chunkIn) {
        final SoftReference<LevelChunk> ref = new SoftReference<>(chunkIn);
        this.writeExecutor.execute(() -> {
            // TODO: Prioritize packing recent chunks and/or ones that the path goes through,
            //       and prune the oldest chunks per chunkPackerQueueMaxSize
            final LevelChunk chunk = ref.get();
            if (chunk != null) {
                // pack it before taking the lock, and hold the lock only to swap it in. the flight can't steer while
                // a writer has the lock, and packing under it cost one tick in every seven at flying speed
                final Chunk packed = new Chunk();
                writeChunkData(chunk, packed);
                writeLock.lock();
                try {
                    this.context.insertChunk(chunk.getPos().x, chunk.getPos().z, packed);
                    if (this.lookPacked != null) this.lookPacked.computeIfPresent(chunk.getPos().toLong(), (k, was) -> new long[]{was[0], System.nanoTime()});
                } finally {
                    writeLock.unlock();
                }
            }
        });
    }

    public void queueBlockUpdate(BlockChangeEvent event) {
        this.writeExecutor.execute(() -> {
            ChunkPos chunkPos = event.getChunkPos();
            // not inserting or deleting from the cache hashmap but it would still be bad for this function to race with itself
            writeLock.lock();
            try {
                final Chunk chunk = this.context.getChunk(chunkPos.x, chunkPos.z);
                if (chunk == null) return; // this shouldn't ever happen
                event.getBlocks().forEach(pair -> {
                    BlockPos pos = pair.first().below(minY);
                    if (pos.getY() < 0 || pos.getY() >= 384) return;
                    boolean isSolid = !pair.second().isAir();
                    chunk.setBlock(pos.getX() & 15, pos.getY(), pos.getZ() & 15, isSolid);
                    if (!pair.second().getFluidState().isEmpty()) {
                        fillBelowFluid(chunk, pos.getX() & 15, pos.getY(), pos.getZ() & 15);
                    }
                });
            } finally {
                writeLock.unlock();
            }
        });
    }

    public CompletableFuture<UnpackedSegment> pathFindAsync(final BlockPos src, final BlockPos dst) {
        final BlockPos adjustedSrc = src.below(minY);
        final BlockPos adjustedDst = dst.below(minY);
        boolean generate = Baritone.settings().elytraPredictTerrain.value && this.dimension == Level.NETHER;
        Lock l = generate ? writeLock : readLock;
        ExecutorService exec = generate ? writeExecutor : readExecutor;
        return CompletableFuture.supplyAsync(() -> {
            l.lock();
            try {
                this.context.setBounds(this.getBounds());
                final PathSegment segment = this.context.pathFind(
                        adjustedSrc.getX(), adjustedSrc.getY(), adjustedSrc.getZ(),
                        adjustedDst.getX(), adjustedDst.getY(), adjustedDst.getZ(),
                        !Baritone.settings().elytraAllowTightSpaces.value, // atleastX4
                        Baritone.settings().elytraFindWayOut.value, // wayOut
                        false, // refine
                        10000, // timeoutMs
                        !generate, // useAirIfChunkNotLoaded
                        // TODO: Determine appropriate cost value
                        8.0 // fakeChunkCost
                );
                if (segment == null) {
                    throw new PathCalculationException("Path calculation failed");
                }

                return new UnpackedSegment(UnpackedSegment.from(segment).collect().stream().map(pos -> pos.above(minY)), segment.finished);
            } finally {
                l.unlock();
            }
        }, exec);
    }

    /**
     * Performs a raytrace from the given start position to the given end position, returning {@code true} if there is
     * visibility between the two points.
     *
     * @param startX The start X coordinate
     * @param startY The start Y coordinate
     * @param startZ The start Z coordinate
     * @param endX   The end X coordinate
     * @param endY   The end Y coordinate
     * @param endZ   The end Z coordinate
     * @return {@code true} if there is visibility between the points
     */
    public boolean raytrace(final double startX, final double startY, final double startZ,
                            final double endX, final double endY, final double endZ) {
        return Raytracer.raytrace(this.context, startX, startY - this.minY, startZ, endX, endY - this.minY, endZ, NetherPathfinder.CacheMiss.SOLID) == null;
    }

    /**
     * Performs a raytrace from the given start position to the given end position, returning {@code true} if there is
     * visibility between the two points.
     *
     * @param start The starting point
     * @param end   The ending point
     * @return {@code true} if there is visibility between the points
     */
    public boolean raytrace(final Vec3 start, final Vec3 end) {
        return raytrace(start.x, start.y, start.z, end.x, end.y, end.z);
    }

    public boolean raytrace(final int count, final double[] src, final double[] dst, final int visibility) {
        if (src.length != count * 3 || dst.length != count * 3) {
            throw new IllegalArgumentException("Bad array lengths");
        }

        for(int i = 1; i < src.length; i+= 3) {
            src[i] -= this.minY;
            dst[i] -= this.minY;
        }

        switch (visibility) {
            case Visibility.ALL:
                for (int i = 0; i < count; i++) {
                    if (!clear(src, dst, i)) {
                        return false;
                    }
                }
                return true;
            case Visibility.NONE:
                for (int i = 0; i < count; i++) {
                    if (clear(src, dst, i)) {
                        return false;
                    }
                }
                return true;
            case Visibility.ANY:
                for (int i = 0; i < count; i++) {
                    if (clear(src, dst, i)) {
                        return true;
                    }
                }
                return false;
            default:
                throw new IllegalArgumentException("lol");
        }
    }

    /** Whether ray i of a batch already in the pathfinder's y range reaches its end. */
    private boolean clear(double[] src, double[] dst, int i) {
        final int o = i * 3;
        return Raytracer.raytrace(this.context, src[o], src[o + 1], src[o + 2], dst[o], dst[o + 1], dst[o + 2], NetherPathfinder.CacheMiss.SOLID) == null;
    }

    public void raytrace(final int count, final double[] src, final double[] dst, final boolean[] hitsOut, final double[] hitPosOut) {
        if (src.length != count * 3 || dst.length != count * 3) {
            throw new IllegalArgumentException("Bad array lengths");
        }

        for(int i = 1; i < src.length; i+= 3) {
            src[i] -= this.minY;
            dst[i] -= this.minY;
        }

        for (int i = 0; i < count; i++) {
            final int o = i * 3;
            final Vec3 hit = Raytracer.raytrace(this.context, src[o], src[o + 1], src[o + 2], dst[o], dst[o + 1], dst[o + 2], NetherPathfinder.CacheMiss.SOLID);
            hitsOut[i] = hit != null;
            if (hit != null && hitPosOut != null) {
                hitPosOut[o] = hit.x;
                hitPosOut[o + 1] = hit.y;
                hitPosOut[o + 2] = hit.z;
            }
        }
    }

    public BlockStateOctreeInterface getBoi() {
        // If we end up needing cache invalidation we can keep references in a
        // Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()))
        return new BlockStateOctreeInterface(this);
    }

    public void cancel() {
        this.context.cancel();
    }

    public void destroy() {
        this.cancel();
        // Ignore anything that was queued up, just shutdown the executor
        this.readExecutor.shutdownNow();
        this.writeExecutor.shutdownNow();

        try {
            while (!this.readExecutor.awaitTermination(Long.MAX_VALUE, TimeUnit.NANOSECONDS)) {}
            while (!this.writeExecutor.awaitTermination(Long.MAX_VALUE, TimeUnit.NANOSECONDS)) {}
        } catch (InterruptedException e) {
            e.printStackTrace();
        }

        this.context.close();
    }

    public long getSeed() {
        return this.seed;
    }

    public void acquireReadLock() {
        this.readLock.lock();
    }

    public boolean tryAcquireReadLock() {
        return this.readLock.tryLock();
    }

    public void releaseReadLock() {
        this.readLock.unlock();
    }

    public int getMaxHeight() {
        return this.maxHeight;
    }

    /**
     * Fluid with air under it is about to fall, a block every few ticks, and in a chunk that has only just started
     * ticking that is a lava fall coming down across the path while we fly it. Nothing can be flown through there for
     * long, so the air under the fluid counts as solid, down to the first block that already is
     */
    private static void fillBelowFluid(Chunk packed, int x, int y, int z) {
        for (int below = y - 1; below >= 0 && !packed.isSolid(x, below, z); below--) {
            packed.setBlock(x, below, z, true);
        }
    }

    private static void writeChunkData(LevelChunk chunk, Chunk packed) {
        try {
            LevelChunkSection[] chunkInternalStorageArray = chunk.getSections();
            final int maxSections = Math.min(chunkInternalStorageArray.length, 24); // pathfinder support stops at 384/16 sections
            for (int y0 = 0; y0 < maxSections; y0++) {
                final LevelChunkSection extendedblockstorage = chunkInternalStorageArray[y0];
                if (extendedblockstorage == null || extendedblockstorage.hasOnlyAir()) {
                    continue;
                }
                final PalettedContainer<BlockState> bsc = extendedblockstorage.getStates();
                var palette = ((IPalettedContainer<BlockState>) bsc).getPalette();
                // Mushrooms spawn on the roof and writing them as solid will cause pages to be unnecessarily allocated.
                // idFor can't be used because it may update the palette
                int airId = -1;
                int caveAirId = -1;
                int redMushroomId = -1;
                int brownMushroomId = -1;
                // the game goes on placing blocks while this reads them, and one of a kind that is new to the section gets
                // a number past the end of this. it comes as a block update right after
                boolean[] fluid = null;
                for (int i = 0; i < palette.getSize(); i++) {
                    BlockState bs = palette.valueFor(i);
                    if (!bs.getFluidState().isEmpty()) {
                        if (fluid == null) fluid = new boolean[palette.getSize()];
                        fluid[i] = true;
                    }
                    if (bs == Blocks.AIR.defaultBlockState()) airId = i;
                    else if (bs == Blocks.CAVE_AIR.defaultBlockState()) caveAirId = i;
                    else if (bs == Blocks.RED_MUSHROOM.defaultBlockState()) redMushroomId = i;
                    else if (bs == Blocks.BROWN_MUSHROOM.defaultBlockState()) brownMushroomId = i;
                }
                // pasted from FasterWorldScanner
                final BitStorage array = ((IPalettedContainer<BlockState>) bsc).getStorage();
                if (airId == -1 & caveAirId == -1) {
                    packed.fillSection(y0, true);
                    if (fluid != null && y0 > 0 && array != null) {
                        // nothing in this section has air under it except its bottom layer
                        for (int idx = 0; idx < 256; idx++) {
                            final int value = array.get(idx);
                            if (value < fluid.length && fluid[value]) {
                                fillBelowFluid(packed, idx & 15, y0 << 4, idx >> 4);
                            }
                        }
                    }
                    continue;
                }
                if (array == null) continue;
                final long[] longArray = array.getRaw();
                final int arraySize = array.getSize();
                int bitsPerEntry = array.getBits();
                long maxEntryValue = (1L << bitsPerEntry) - 1L;

                final int yReal = y0 << 4;
                for (int i = 0, idx = 0; i < longArray.length && idx < arraySize; ++i) {
                    long l = longArray[i];
                    for (int offset = 0; offset <= (64 - bitsPerEntry) && idx < arraySize; offset += bitsPerEntry, ++idx) {
                        int value = (int) ((l >> offset) & maxEntryValue);
                        int x = (idx & 15);
                        int y = yReal + (idx >> 8);
                        int z = ((idx >> 4) & 15);

                        // Avoid unnecessary writes that may trigger a page allocation
                        if (!(value == airId | value == caveAirId) & value != redMushroomId & value != brownMushroomId) {
                            packed.setBlock(x, y, z, true);
                            // the sections go bottom up, so everything under this block is already written
                            if (fluid != null && value < fluid.length && fluid[value]) {
                                fillBelowFluid(packed, x, y, z);
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
            throw new RuntimeException(e);
        }
    }

    public static final class Visibility {
        public static final int ALL = 0;
        public static final int NONE = 1;
        public static final int ANY = 2;
        private Visibility() {}
    }
}
