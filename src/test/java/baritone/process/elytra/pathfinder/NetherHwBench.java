package baritone.process.elytra.pathfinder;

import baritone.HwBoot;
import org.junit.Test;

import java.io.DataOutputStream;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.BitSet;
import java.util.zip.GZIPOutputStream;

// Benchmark, never part of a pull request. The Java nether pathfinder without the game: reading cached regions,
// generating chunks, rays and searches.
public class NetherHwBench {

    private static final long SEED = 146008555100680L;

    @Test
    public void bench() throws Exception {
        final ChunkGeneratorHell generator = ChunkGeneratorHell.fromSeed(SEED);

        // 2x2 regions in Baritone's cache format
        final String dataDir = System.getenv("HWBENCH_DATA");
        final Path dir = (dataDir != null ? java.nio.file.Paths.get(dataDir) : Files.createTempDirectory("hwbench")).resolve("the_nether_128").resolve("cache");
        Files.createDirectories(dir);
        long hash = 1125899906842597L;
        for (int rx = -1; rx < 1; rx++) {
            for (int rz = -1; rz < 1; rz++) {
                try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(new FileOutputStream(dir.resolve("r." + rx + "." + rz + ".bcr").toFile())))) {
                    out.writeInt(456022911);
                    for (int x = 0; x < 32; x++) {
                        for (int z = 0; z < 32; z++) {
                            out.writeByte(1);
                            final Chunk chunk = generator.generateChunk(x + 32 * rx, z + 32 * rz);
                            final BitSet bits = new BitSet(2 * 16 * 16 * 256);
                            for (int y = 0; y < 128; y++) {
                                for (int bz = 0; bz < 16; bz++) {
                                    for (int bx = 0; bx < 16; bx++) {
                                        if (chunk.isSolid(bx, y, bz)) {
                                            final int i = (bx << 1) | (bz << 5) | (y << 9);
                                            bits.set(i);
                                            bits.set(i + 1);
                                            hash = 31 * hash + i;
                                        }
                                    }
                                }
                            }
                            final byte[] data = new byte[2 * 16 * 16 * 256 / 8];
                            final byte[] w = bits.toByteArray();
                            System.arraycopy(w, 0, data, 0, w.length);
                            out.write(data);
                        }
                    }
                }
            }
        }
        HwBoot.note("nether.terrain_hash", Long.toHexString(hash));

        final String cache = dir.toString();
        final long[] solid = {0};
        final int[] chunks = {0};
        final BaritoneRegion.ChunkSink sink = (x, z, chunk) -> {
            chunks[0]++;
            if (chunk.isSolid(x & 15, 40, z & 15)) {
                solid[0]++;
            }
        };
        long t0 = System.nanoTime();
        BaritoneRegion.load(cache, -1, -1, sink);
        HwBoot.out("nether.region_load_first", (System.nanoTime() - t0) / 1e6, "ms");
        final double[] warm = new double[9];
        for (int k = -3; k < warm.length; k++) {
            t0 = System.nanoTime();
            for (int rx = -1; rx < 1; rx++) {
                for (int rz = -1; rz < 1; rz++) {
                    BaritoneRegion.load(cache, rx, rz, sink);
                }
            }
            if (k >= 0) {
                warm[k] = (System.nanoTime() - t0) / 1e6 / 4;
            }
        }
        HwBoot.out("nether.region_load_warm", HwBoot.median(warm), "ms/region");
        HwBoot.note("nether.region_chunks", chunks[0] + " " + solid[0]);

        // generating
        for (int i = 0; i < 3000; i++) {
            generator.generateChunk(i % 50, 1000 + i / 50);
        }
        final double[] gen = new double[9];
        for (int k = 0; k < gen.length; k++) {
            t0 = System.nanoTime();
            for (int i = 0; i < 2000; i++) {
                generator.generateChunk(100 + i % 40, k * 100 + i / 40);
            }
            gen[k] = (System.nanoTime() - t0) / 1e3 / 2000;
        }
        HwBoot.out("nether.generate_chunk", HwBoot.median(gen), "us/chunk");

        // rays and searches over generated terrain, as in Bench
        final int side = 48;
        final NetherPathfinder ctx = Oracle.generatedWorld(side);
        final long[] rng = {42};
        final double lim = side * 16.0;
        final int rays = 100000;
        final double[] from = new double[rays * 3], to = new double[rays * 3];
        for (int i = 0; i < rays; ) {
            final double fx = between(rng, 8.0, lim - 8.0), fy = between(rng, 32.0, 120.0), fz = between(rng, 8.0, lim - 8.0);
            if (ctx.getChunkOrDefault((int) fx >> 4, (int) fz >> 4, true).isSolid((int) fx & 15, (int) fy, (int) fz & 15)) {
                continue;
            }
            final double a = between(rng, 0, 6.283185307179586), l = between(rng, 30.0, 150.0);
            from[i * 3] = fx;
            from[i * 3 + 1] = fy;
            from[i * 3 + 2] = fz;
            to[i * 3] = Math.max(1.0, Math.min(lim - 1.0, fx + Math.cos(a) * l));
            to[i * 3 + 1] = Math.max(1.0, Math.min(126.0, fy + between(rng, -30.0, 30.0)));
            to[i * 3 + 2] = Math.max(1.0, Math.min(lim - 1.0, fz + Math.sin(a) * l));
            i++;
        }
        final double[] ray = new double[7];
        int hit = 0;
        for (int k = -2; k < ray.length; k++) {
            hit = 0;
            t0 = System.nanoTime();
            for (int i = 0; i < rays; i++) {
                if (Raytracer.raytrace(ctx, from[i * 3], from[i * 3 + 1], from[i * 3 + 2], to[i * 3], to[i * 3 + 1], to[i * 3 + 2], NetherPathfinder.CacheMiss.SOLID) != null) {
                    hit++;
                }
            }
            if (k >= 0) {
                ray[k] = (System.nanoTime() - t0) / 1e3 / rays;
            }
        }
        HwBoot.out("nether.raytrace", HwBoot.median(ray), "us/ray");
        HwBoot.note("nether.ray_hits", String.valueOf(hit));

        final long searchSeed = rng[0];
        final double[] search = new double[5];
        long blocks = 0;
        for (int k = -2; k < search.length; k++) {
            rng[0] = searchSeed;
            blocks = 0;
            t0 = System.nanoTime();
            for (int r = 0; r < 20; r++) {
                final int sx = (int) between(rng, 16.0, lim - 16.0 - 300), sz = (int) between(rng, 16.0, lim - 16.0);
                final PathSegment p = ctx.pathFind(sx, 60, sz, sx + 300, 60, sz, true, false, 10000, true, 8.0);
                if (p != null) {
                    blocks = blocks * 31 + p.blocks.size();
                }
            }
            if (k >= 0) {
                search[k] = (System.nanoTime() - t0) / 1e6 / 20;
            }
        }
        HwBoot.out("nether.pathfind_300", HwBoot.median(search), "ms/search");
        HwBoot.note("nether.pathfind_hash", Long.toHexString(blocks));

        // a 4000 block search that generates the terrain as it goes
        final NetherPathfinder fresh = new NetherPathfinder(SEED, null, NetherPathfinder.Dimension.NETHER, 128);
        t0 = System.nanoTime();
        final NodePos start = PathFinder.findAir(fresh, Size.X4, 0, 50, 0, false);
        final NodePos goal = PathFinder.findAir(fresh, Size.X4, 4000, 50, 0, false);
        final PathFinder.Path path = PathFinder.findPathFull(fresh, start, goal, 1);
        HwBoot.out("nether.search_4k_generating", (System.nanoTime() - t0) / 1e6, "ms");
        HwBoot.note("nether.search_4k", path.blocks.size() + " blocks, " + fresh.chunkCount() + " chunks");
    }

    private static long splitmix(long[] s) {
        long z = (s[0] += 0x9E3779B97F4A7C15L);
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    private static double between(long[] s, double lo, double hi) {
        return lo + (splitmix(s) >>> 11) * 0x1.0p-53 * (hi - lo);
    }
}
