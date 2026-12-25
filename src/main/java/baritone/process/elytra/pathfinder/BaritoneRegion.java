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

package baritone.process.elytra.pathfinder;

import baritone.cache.CachedRegion;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.zip.GZIPInputStream;

/** Reads the chunks of one of Baritone's cached region files ({@code r.X.Z.bcr}). */
final class BaritoneRegion {

    /** What the reader hands each chunk it finds. */
    interface ChunkSink {
        void accept(int chunkX, int chunkZ, Chunk chunk);
    }

    private BaritoneRegion() {}

    /**
     * The dimension of a Baritone cache directory such as {@code .../the_nether_128/cache},
     * or null if the directory is not one. Each further world behind the address of a server has
     * its seed after that, or "other" (ServerWorlds).
     */
    static NetherPathfinder.Dimension dimensionOf(String dir) {
        final Path parent = Paths.get(dir).getParent();
        final String name = parent == null || parent.getFileName() == null ? "" : parent.getFileName().toString();
        switch (name.replaceFirst("_([0-9a-f]{16}|other)$", "")) {
            case "the_nether_128": return NetherPathfinder.Dimension.NETHER;
            case "overworld_384": return NetherPathfinder.Dimension.OVERWORLD;
            case "the_end_256": return NetherPathfinder.Dimension.END;
            default: return null;
        }
    }

    static Path regionFile(String dir, int regionX, int regionZ) {
        return Paths.get(dir, "r." + regionX + "." + regionZ + ".bcr");
    }

    /** Reads the region file for (regionX, regionZ) under dir, if there is one. Returns whether a file was read. */
    static boolean load(String dir, int regionX, int regionZ, ChunkSink sink) {
        final NetherPathfinder.Dimension dim = dimensionOf(dir);
        if (dim == null) {
            return false;
        }
        final Path file = regionFile(dir, regionX, regionZ);
        if (!Files.isRegularFile(file)) {
            return false;
        }
        try (InputStream in = new GZIPInputStream(Files.newInputStream(file), 1 << 16)) {
            parse(in, regionX, regionZ, dim, sink);
        } catch (IOException | RuntimeException e) {
            System.err.println("[nether-pathfinder] exception thrown parsing region " + regionX + "," + regionZ + ": " + e);
        }
        return true;
    }

    /** Parses an already decompressed region stream. */
    static void parse(InputStream raw, int regionX, int regionZ, NetherPathfinder.Dimension dimension, ChunkSink sink) throws IOException {
        final DataInputStream in = new DataInputStream(raw);
        final int magic = in.readInt();
        if (magic != CachedRegion.CACHED_REGION_MAGIC) {
            System.err.println("[nether-pathfinder] bad magic for baritone region " + regionX + "," + regionZ);
            return;
        }
        final int height = dimension == NetherPathfinder.Dimension.OVERWORLD ? 384 : 256;
        final byte[] data = new byte[(2 * 16 * 16 * height) / 8];
        for (int x = 0; x < 32; x++) {
            for (int z = 0; z < 32; z++) {
                final int present = in.readByte();
                if (present == 1) {
                    in.readFully(data);
                    // the chunk goes into a local first: the release build's ProGuard inlines parseChunk here, and
                    // inside the argument list its loops would run with sink, x and z on the operand stack, where
                    // HotSpot cannot compile a loop while it runs (OSR), so every parse would be interpreted until
                    // this method had been called often enough, once per region file, to be compiled whole
                    final Chunk chunk = parseChunk(height, data);
                    sink.accept(x + 32 * regionX, z + 32 * regionZ, chunk);
                }
            }
        }
    }

    private static int positionIndex(int x, int y, int z) {
        return (x << 1) | (z << 5) | (y << 9);
    }

    /**
     * A byte of the file is four blocks in a row along x, two bits each, anything but 0 being a block
     * the search cannot fly through; the bits are laid out as {@code BitSet.toByteArray()} has them,
     * bit n in byte n / 8 at position n % 8, so the block with the lowest x is in the lowest two.
     * (The native reader took a byte's bits from the top down, which mirrored every aligned run of
     * four blocks along x.) This is, for each value of such a byte, the bits those of its blocks that
     * are solid have in the long of their x4 cube, were the row at the cube's lowest y and z.
     */
    private static final long[] FOUR_ALONG_X = new long[256];

    static {
        for (int four = 0; four < 256; four++) {
            for (int x = 0; x < 4; x++) {
                if (((four >> (x << 1)) & 0b11) != 0) {
                    FOUR_ALONG_X[four] |= 1L << Chunk.x4Bit(x, 0, 0);
                }
            }
        }
    }

    /**
     * A file's x4 cube is sixteen of its bytes, one for each row along x, and the chunk's is one
     * long: so a chunk is put together cube by cube out of the table above, instead of asking the
     * file for each of its 65536 or 98304 blocks and the chunk to set each that is solid.
     */
    private static Chunk parseChunk(int height, byte[] data) {
        final Chunk chunk = new Chunk();
        for (int y = 0; y < height; y += 4) {
            for (int z = 0; z < 16; z += 4) {
                for (int x = 0; x < 16; x += 4) {
                    long cube = 0L;
                    for (int dy = 0; dy < 4; dy++) {
                        for (int dz = 0; dz < 4; dz++) {
                            final int four = data[positionIndex(x, y + dy, z + dz) >> 3] & 0xFF;
                            cube |= FOUR_ALONG_X[four] << Chunk.x4Bit(0, dy, dz);
                        }
                    }
                    chunk.setX4(x, y, z, cube);
                }
            }
        }
        return chunk;
    }
}
