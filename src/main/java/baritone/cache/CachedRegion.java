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
import baritone.api.cache.ICachedRegion;
import baritone.api.utils.BlockUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.dimension.DimensionType;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * @author Brady
 * @since 8/3/2018
 */
public final class CachedRegion implements ICachedRegion {

    private static final byte CHUNK_NOT_PRESENT = 0;
    private static final byte CHUNK_PRESENT = 1;

    /**
     * Magic value to detect invalid cache files, or incompatible cache files saved in an old version of Baritone
     */
    public static final int CACHED_REGION_MAGIC = 456022911;

    /**
     * All of the chunks in this region: A 32x32 array of them.
     */
    private final CachedChunk[][] chunks = new CachedChunk[32][32];

    /**
     * The region x coordinate
     */
    private final int x;

    /**
     * The region z coordinate
     */
    private final int z;

    private final DimensionType dimension;

    private final ResourceKey<Level> dimensionId;

    /**
     * Has this region been modified since its most recent load or save
     */
    private boolean hasUnsavedChanges;

    /**
     * The {@link CacheFiles#version} that was last loaded or saved here. Null if the last try to load it failed, and
     * nobody knows yet whether something is wrong with the file
     */
    private Optional<Object> fileVersion;

    CachedRegion(int x, int z, DimensionType dimension, ResourceKey<Level> dimensionId) {
        this.x = x;
        this.z = z;
        this.hasUnsavedChanges = false;
        this.dimension = dimension;
        this.dimensionId = dimensionId;
    }

    final boolean remembers(BlockPos pos) {
        CachedChunk chunk = chunks[(pos.getX() >> 4) & 31][(pos.getZ() >> 4) & 31];
        return chunk != null && chunk.remembers(pos.getX() & 15, pos.getY(), pos.getZ() & 15);
    }

    @Override
    public final BlockState getBlock(int x, int y, int z) {
        int adjY = y - dimension.minY();
        CachedChunk chunk = chunks[x >> 4][z >> 4];
        if (chunk != null) {
            return chunk.getBlock(x & 15, adjY, z & 15, dimension, dimensionId);
        }
        return null;
    }

    @Override
    public final boolean isCached(int x, int z) {
        return chunks[x >> 4][z >> 4] != null;
    }

    public final ArrayList<BlockPos> getLocationsOf(String block) {
        ArrayList<BlockPos> res = new ArrayList<>();
        for (int chunkX = 0; chunkX < 32; chunkX++) {
            for (int chunkZ = 0; chunkZ < 32; chunkZ++) {
                if (chunks[chunkX][chunkZ] == null) {
                    continue;
                }
                ArrayList<BlockPos> locs = chunks[chunkX][chunkZ].getAbsoluteBlocks(block);
                if (locs != null) {
                    res.addAll(locs);
                }
            }
        }
        return res;
    }

    public final synchronized void updateCachedChunk(int chunkX, int chunkZ, CachedChunk chunk) {
        if (chunk != null && chunk.height != dimension.height()) {
            // from another dimension. every chunk in the file is read with the height of this one, so a single chunk with
            // another height makes all of it unreadable
            return;
        }
        this.chunks[chunkX][chunkZ] = chunk;
        hasUnsavedChanges = true;
    }


    public final void save(String directory) {
        save(directory, false);
    }

    /**
     * @param locked Whether no other game can be saving to the directory now, see {@link CacheFiles#lock}
     */
    synchronized final void save(String directory, boolean locked) {
        if (!hasUnsavedChanges) {
            return;
        }
        removeExpired();
        try {
            Path path = Paths.get(directory);
            if (!Files.exists(path)) {
                Files.createDirectories(path);

            }
            System.out.println("Saving region " + x + "," + z + " to disk " + path);
            Path regionFile = getRegionFile(path, this.x, this.z);
            Optional<Object> version = CacheFiles.version(regionFile);
            if (version.isPresent() && !version.equals(fileVersion)) {
                // it couldn't be loaded, or another game that uses the same folder has saved it since
                takeFromFile(path, regionFile);
            }
            Path tempFile = locked ? regionFile.resolveSibling(regionFile.getFileName() + ".tmp") : CacheFiles.ownTempFile(regionFile);
            try (
                    FileOutputStream fileOut = new FileOutputStream(tempFile.toFile());
                    GZIPOutputStream gzipOut = new GZIPOutputStream(fileOut, 16384);
                    // the 16384 up there only buffers the compressed side. without this every writeUTF is its own
                    // trip through deflate, and there's 262k of them for the overview alone
                    DataOutputStream out = new DataOutputStream(new BufferedOutputStream(gzipOut, 65536))
            ) {
                out.writeInt(CACHED_REGION_MAGIC);
                for (int x = 0; x < 32; x++) {
                    for (int z = 0; z < 32; z++) {
                        CachedChunk chunk = this.chunks[x][z];
                        if (chunk == null) {
                            out.write(CHUNK_NOT_PRESENT);
                        } else {
                            out.write(CHUNK_PRESENT);
                            byte[] chunkBytes = chunk.toByteArray();
                            out.write(chunkBytes);
                            // Messy, but fills the empty 0s that should be trailing to fill up the space.
                            out.write(new byte[chunk.sizeInBytes - chunkBytes.length]);
                        }
                    }
                }
                for (int x = 0; x < 32; x++) {
                    for (int z = 0; z < 32; z++) {
                        if (chunks[x][z] != null) {
                            for (int i = 0; i < 256; i++) {
                                out.writeUTF(BlockUtils.blockToString(chunks[x][z].getOverview()[i].getBlock()));
                            }
                        }
                    }
                }
                for (int x = 0; x < 32; x++) {
                    for (int z = 0; z < 32; z++) {
                        if (chunks[x][z] != null) {
                            Map<String, List<BlockPos>> locs = chunks[x][z].getRelativeBlocks();
                            out.writeShort(locs.entrySet().size());
                            for (Map.Entry<String, List<BlockPos>> entry : locs.entrySet()) {
                                out.writeUTF(entry.getKey());
                                out.writeShort(entry.getValue().size());
                                for (BlockPos pos : entry.getValue()) {
                                    out.writeByte((byte) (pos.getZ() << 4 | pos.getX()));
                                    out.writeInt(pos.getY()-dimension.minY());
                                }
                            }
                        }
                    }
                }
                for (int x = 0; x < 32; x++) {
                    for (int z = 0; z < 32; z++) {
                        if (chunks[x][z] != null) {
                            out.writeLong(chunks[x][z].cacheTimestamp);
                        }
                    }
                }
            }
            version = CacheFiles.version(tempFile);
            CacheFiles.moveIntoPlace(tempFile, regionFile);
            hasUnsavedChanges = false;
            fileVersion = version;
            System.out.println("Saved region successfully");
        } catch (Exception ex) {
            ex.printStackTrace();
        }
    }

    /**
     * Adds the chunks that are in the file and not in here, or older in here, as the file is about to be replaced.
     *
     * @throws IOException if the file can't be read and can't be copied either. Then it must not be replaced
     */
    private void takeFromFile(Path path, Path regionFile) throws IOException {
        CachedRegion saved = new CachedRegion(this.x, this.z, dimension, dimensionId);
        saved.load(path.toString());
        if (saved.fileVersion == null) {
            CacheFiles.keepCopy(regionFile);
            return;
        }
        take(saved, Long.MAX_VALUE);
    }

    /**
     * @param other A region with the same position that nobody else has
     * @param until Leaves out what was seen later than that
     */
    synchronized final void take(CachedRegion other, long until) {
        for (int x = 0; x < 32; x++) {
            for (int z = 0; z < 32; z++) {
                CachedChunk theirs = other.chunks[x][z];
                if (theirs != null && theirs.cacheTimestamp <= until && (chunks[x][z] == null || chunks[x][z].cacheTimestamp < theirs.cacheTimestamp)) {
                    chunks[x][z] = theirs;
                    hasUnsavedChanges = true;
                }
            }
        }
    }

    /**
     * Whether the file isn't the one that was last loaded or saved here
     */
    final synchronized boolean isReplaced(String directory) {
        try {
            return fileVersion != null && !fileVersion.equals(CacheFiles.version(getRegionFile(Paths.get(directory), this.x, this.z)));
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Whether the last try to load it failed, and not because of what's in the file
     */
    final synchronized boolean couldNotBeRead(Path directory) {
        if (fileVersion != null) {
            return false;
        }
        try {
            Files.readAllBytes(getRegionFile(directory, this.x, this.z));
            return false;
        } catch (IOException e) {
            return true;
        }
    }

    final synchronized boolean hasUnsavedChanges() {
        return hasUnsavedChanges;
    }

    public synchronized void load(String directory) {
        fileVersion = null; // until it's done
        try {
            Path path = Paths.get(directory);
            if (!Files.exists(path)) {
                Files.createDirectories(path);
            }

            Path regionFile = getRegionFile(path, this.x, this.z);
            Optional<Object> version = CacheFiles.version(regionFile);
            if (!version.isPresent()) {
                fileVersion = version;
                return;
            }

            System.out.println("Loading region " + x + "," + z + " from disk " + path);
            long start = System.nanoTime() / 1000000L;

            try (
                    FileInputStream fileIn = new FileInputStream(regionFile.toFile());
                    GZIPInputStream gzipIn = new GZIPInputStream(fileIn, 32768);
                    // same as save, readUTF does two single byte reads for the length and each one was a whole inflate call
                    DataInputStream in = new DataInputStream(new BufferedInputStream(gzipIn, 65536))
            ) {
                int magic = in.readInt();
                if (magic != CACHED_REGION_MAGIC) {
                    // in the future, if we change the format on disk
                    // we can keep converters for the old format
                    // by switching on the magic value, and either loading it normally, or loading through a converter.
                    throw new IOException("Bad magic value " + magic);
                }
                boolean[][] present = new boolean[32][32];
                BitSet[][] bitSets = new BitSet[32][32];
                Map<String, List<BlockPos>>[][] location = new Map[32][32];
                BlockState[][][] overview = new BlockState[32][32][];
                long[][] cacheTimestamp = new long[32][32];
                for (int x = 0; x < 32; x++) {
                    for (int z = 0; z < 32; z++) {
                        int isChunkPresent = in.read();
                        switch (isChunkPresent) {
                            case CHUNK_PRESENT:
                                byte[] bytes = new byte[CachedChunk.sizeInBytes(CachedChunk.size(dimension.height()))];
                                in.readFully(bytes);
                                bitSets[x][z] = BitSet.valueOf(bytes);
                                location[x][z] = new HashMap<>();
                                //this is top block in columns
                                overview[x][z] = new BlockState[256];
                                present[x][z] = true;
                                break;
                            case CHUNK_NOT_PRESENT:
                                break;
                            default:
                                throw new IOException("Malformed stream");
                        }
                    }
                }
                for (int x = 0; x < 32; x++) {
                    for (int z = 0; z < 32; z++) {
                        if (present[x][z]) {
                            for (int i = 0; i < 256; i++) {
                                // null if this game doesn't have it: a mod that was removed, or a newer version of the game
                                // that has the same folder. the file gets replaced the next time the region is saved, so giving
                                // up on it here would lose all of its chunks. it's only the top block of one column
                                Block block = BlockUtils.stringToBlockNullable(in.readUTF());
                                overview[x][z][i] = (block == null ? Blocks.STONE : block).defaultBlockState();
                            }
                        }
                    }
                }
                for (int x = 0; x < 32; x++) {
                    for (int z = 0; z < 32; z++) {
                        if (present[x][z]) {
                            // 16 * 16 * 256 = 65536 so a short is enough
                            // ^ haha jokes on leijurv, java doesn't have unsigned types so that isn't correct
                            //   also why would you have more than 32767 special blocks in a chunk
                            // haha double jokes on you now it works for 65535 not just 32767
                            int numSpecialBlockTypes = in.readShort() & 0xffff;
                            for (int i = 0; i < numSpecialBlockTypes; i++) {
                                String blockName = in.readUTF();
                                List<BlockPos> locs = new ArrayList<>();
                                if (BlockUtils.stringToBlockNullable(blockName) != null) {
                                    location[x][z].put(blockName, locs);
                                } // else still read past its locations
                                int numLocations = in.readShort() & 0xffff;
                                if (numLocations == 0) {
                                    // an entire chunk full of air can happen in the end
                                    numLocations = 65536;
                                }
                                for (int j = 0; j < numLocations; j++) {
                                    byte xz = in.readByte();
                                    int X = xz & 0x0f;
                                    int Z = (xz >>> 4) & 0x0f;
                                    int Y = in.readInt();
                                    locs.add(new BlockPos(X, Y+dimension.minY(), Z));
                                }
                            }
                        }
                    }
                }
                for (int x = 0; x < 32; x++) {
                    for (int z = 0; z < 32; z++) {
                        if (present[x][z]) {
                            cacheTimestamp[x][z] = in.readLong();
                        }
                    }
                }
                // the checksum of the file is only looked at once it has been read to its end
                if (in.read() != -1) {
                    throw new IOException("Malformed stream");
                }
                // only if the entire file was uncorrupted do we actually set the chunks
                for (int x = 0; x < 32; x++) {
                    for (int z = 0; z < 32; z++) {
                        if (present[x][z]) {
                            int regionX = this.x;
                            int regionZ = this.z;
                            int chunkX = x + 32 * regionX;
                            int chunkZ = z + 32 * regionZ;
                            this.chunks[x][z] = new CachedChunk(chunkX, chunkZ, dimension.height(), bitSets[x][z], overview[x][z], location[x][z], cacheTimestamp[x][z]);
                        }
                    }
                }
            }
            removeExpired();
            hasUnsavedChanges = false;
            fileVersion = version;
            long end = System.nanoTime() / 1000000L;
            System.out.println("Loaded region successfully in " + (end - start) + "ms");
        } catch (Exception ex) { // corrupted files can cause NullPointerExceptions as well as IOExceptions
            ex.printStackTrace();
        }
    }

    public synchronized final void removeExpired() {
        long expiry = Baritone.settings().cachedChunksExpirySeconds.value;
        if (expiry < 0) {
            return;
        }
        long now = System.currentTimeMillis();
        long oldestAcceptableAge = now - expiry * 1000L;
        for (int x = 0; x < 32; x++) {
            for (int z = 0; z < 32; z++) {
                if (this.chunks[x][z] != null && this.chunks[x][z].cacheTimestamp < oldestAcceptableAge) {
                    System.out.println("Removing chunk " + (x + 32 * this.x) + "," + (z + 32 * this.z) + " because it was cached " + (now - this.chunks[x][z].cacheTimestamp) / 1000L + " seconds ago, and max age is " + expiry);
                    this.chunks[x][z] = null;
                }
            }
        }
    }

    public synchronized final CachedChunk mostRecentlyModified() {
        CachedChunk recent = null;
        for (int x = 0; x < 32; x++) {
            for (int z = 0; z < 32; z++) {
                if (this.chunks[x][z] == null) {
                    continue;
                }
                if (recent == null || this.chunks[x][z].cacheTimestamp > recent.cacheTimestamp) {
                    recent = this.chunks[x][z];
                }
            }
        }
        return recent;
    }

    /**
     * @return The region x coordinate
     */
    @Override
    public final int getX() {
        return this.x;
    }

    /**
     * @return The region z coordinate
     */
    @Override
    public final int getZ() {
        return this.z;
    }

    private static Path getRegionFile(Path cacheDir, int regionX, int regionZ) {
        return Paths.get(cacheDir.toString(), "r." + regionX + "." + regionZ + ".bcr");
    }
}
