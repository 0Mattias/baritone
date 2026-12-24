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

import net.minecraft.core.BlockPos;
import org.junit.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class PathFindTest {

    private static final NetherPathfinder.Dimension NETHER = NetherPathfinder.Dimension.NETHER;

    @Test
    public void straightThroughAirWhenNothingIsKnown() {
        final NetherPathfinder ctx = new NetherPathfinder(1, null, NETHER, 128);
        final PathSegment segment = ctx.pathFind(0, 60, 0, 500, 60, 0, true, false, 10000, true, 8.0);
        assertNotNull(segment);
        assertTrue(segment.finished);
        assertTrue(segment.blocks.size() >= 2);
        int lastX = Integer.MIN_VALUE;
        for (BlockPos packed : segment.blocks) {
            final int x = packed.getX();
            assertTrue("x goes forward", x > lastX);
            lastX = x;
            assertEquals(0, packed.getZ(), 16);
            assertEquals(60, packed.getY(), 16);
        }
        assertEquals(500, lastX, 16);
    }

    @Test
    public void refiningAStraightPathLeavesItsEnds() {
        // refining raytraces in generate mode, so the chunks have to be known and empty for the rays to pass
        final NetherPathfinder ctx = new NetherPathfinder(1, null, NETHER, 128);
        for (int x = -1; x <= 32; x++) for (int z = -1; z <= 1; z++) ctx.allocateAndInsertChunk(x, z);
        final PathSegment segment = ctx.pathFind(0, 60, 0, 500, 60, 0, true, true, 10000, true, 8.0);
        assertNotNull(segment);
        assertTrue(segment.finished);
        assertTrue("refined to " + segment.blocks.size() + " points", segment.blocks.size() <= 3);
    }

    @Test
    public void givesUpAfterAHundredUnknownChunks() {
        final NetherPathfinder ctx = new NetherPathfinder(1, null, NETHER, 128);
        final PathSegment segment = ctx.pathFind(0, 60, 0, 20000, 60, 0, true, false, 10000, true, 8.0);
        assertNotNull(segment);
        assertFalse(segment.finished);
        assertTrue(segment.blocks.get(segment.blocks.size() - 1).getX() > 100);
    }

    @Test
    public void reachesTheGoalOverRealTerrain() {
        final NetherPathfinder ctx = Oracle.generatedWorld(24);
        final PathSegment segment = ctx.pathFind(20, 60, 20, 340, 60, 200, true, false, 10000, true, 8.0);
        assertNotNull(segment);
        assertTrue(segment.finished);
        // every point of the path is in air
        for (BlockPos packed : segment.blocks) {
            final int x = packed.getX(), y = packed.getY(), z = packed.getZ();
            assertFalse("path goes through a block at " + x + "," + y + "," + z, ctx.getChunkOrDefault(x >> 4, z >> 4, true).isSolid(x & 15, y, z & 15));
        }
    }

    @Test
    public void generatesTerrainWhenAskedTo() {
        final NetherPathfinder ctx = new NetherPathfinder(Oracle.SEED, null, NETHER, 128);
        final PathSegment segment = ctx.pathFind(20, 60, 20, 300, 60, 20, true, false, 60000, false, 1.0);
        assertNotNull(segment);
        assertTrue(segment.finished);
        assertTrue("generated chunks along the way", ctx.chunkCount() > 20);
        assertFalse(ctx.hasChunkFromCaller(1, 1));
    }

    @Test
    public void cancelStopsARunningSearch() throws Exception {
        final NetherPathfinder ctx = new NetherPathfinder(Oracle.SEED, null, NETHER, 128);
        final AtomicReference<PathSegment> result = new AtomicReference<>();
        final long[] elapsed = new long[1];
        final Thread searcher = new Thread(() -> {
            final long t0 = System.nanoTime();
            result.set(ctx.pathFind(0, 50, 0, 100000, 50, 0, true, false, 0, false, 1.0));
            elapsed[0] = (System.nanoTime() - t0) / 1_000_000;
        });
        searcher.start();
        Thread.sleep(150);
        assertFalse("not cancelled before", ctx.cancel());
        searcher.join(10000);
        assertFalse(searcher.isAlive());
        assertNull(result.get());
        assertTrue("returned " + elapsed[0] + " ms after the start", elapsed[0] < 1000);
        // The search that was stopped clears the flag as it returns, so this cancel is the first
        // one again. It used to be cleared at the start of the next search instead, which dropped a
        // cancel that arrived while that search was still queued -- see CancelTest.
        assertFalse("the cancelled search cleared the flag on its way out", ctx.cancel());
    }

    @Test
    public void aSearchThatCannotFinishReturnsWhatItHasAfterHalfASecond() {
        final NetherPathfinder ctx = new NetherPathfinder(Oracle.SEED, null, NETHER, 128);
        final long t0 = System.nanoTime();
        final PathSegment segment = ctx.pathFind(0, 50, 0, 100000, 50, 0, true, false, 0, false, 1.0);
        final long ms = (System.nanoTime() - t0) / 1_000_000;
        assertNotNull(segment);
        assertFalse(segment.finished);
        // the search goes by a clock of whole milliseconds, so on this one half a second can come out as 499
        assertTrue("took " + ms + " ms", ms >= 498 && ms < 5000);
        assertTrue(segment.blocks.get(segment.blocks.size() - 1).getX() > 50);
    }

    /** solid rock with a room in it, x and z 16 to 47, y 48 to 79, and a tunnel out of it to the open at x 96 */
    private static NetherPathfinder room(int tunnelY, int tunnelZ, int tunnelWidth) {
        final NetherPathfinder ctx = new NetherPathfinder(1, null, NETHER, 128);
        for (int cx = -1; cx <= 12; cx++) {
            for (int cz = -2; cz <= 5; cz++) {
                final Chunk chunk = ctx.allocateAndInsertChunk(cx, cz);
                if (cx >= 6) {
                    continue;
                }
                for (int section = 0; section < 8; section++) {
                    chunk.fillSection(section, true);
                }
            }
        }
        clear(ctx, 16, 48, 16, 32, 32, 32);
        if (tunnelWidth > 0) {
            clear(ctx, 48, tunnelY, tunnelZ, 48, tunnelWidth, tunnelWidth);
        }
        return ctx;
    }

    private static void clear(NetherPathfinder ctx, int x0, int y0, int z0, int dx, int dy, int dz) {
        for (int x = x0; x < x0 + dx; x++) {
            for (int y = y0; y < y0 + dy; y++) {
                for (int z = z0; z < z0 + dz; z++) {
                    ctx.getChunk(x >> 4, z >> 4).setBlock(x & 15, y, z & 15, false);
                }
            }
        }
    }

    private static PathSegment fromRoom(NetherPathfinder ctx, boolean wayOut) {
        return ctx.pathFind(30, 64, 30, 180, 64, 30, true, wayOut, false, 10000, true, 8.0);
    }

    private static void assertFlyable(NetherPathfinder ctx, PathSegment segment, int room) {
        BlockPos last = null;
        for (BlockPos pos : segment.blocks) {
            for (int dx = -(room / 2); dx < room - room / 2; dx++) {
                for (int dy = -(room / 2); dy < room - room / 2; dy++) {
                    for (int dz = -(room / 2); dz < room - room / 2; dz++) {
                        final int x = pos.getX() + dx, y = pos.getY() + dy, z = pos.getZ() + dz;
                        assertFalse("no room at " + pos, ctx.getChunk(x >> 4, z >> 4).isSolid(x & 15, y, z & 15));
                    }
                }
            }
            if (last != null) {
                assertNull("can't see " + pos + " from " + last, Raytracer.raytrace(ctx, last.getX(), last.getY(), last.getZ(), pos.getX(), pos.getY(), pos.getZ(), NetherPathfinder.CacheMiss.SOLID));
            }
            last = pos;
        }
    }

    @Test
    public void aTunnelOffTheGridIsAWallToTheUsualSearch() {
        for (int off = 1; off < 4; off++) {
            final NetherPathfinder ctx = room(60 + off, 28, 4);
            assertFalse(fromRoom(ctx, false).finished);
            final PathSegment out = fromRoom(ctx, true);
            assertTrue("4 wide, " + off + " off the grid", out.finished);
            assertFlyable(ctx, out, 4);
        }
        // and one on the grid is no wall
        assertTrue(fromRoom(room(60, 28, 4), false).finished);
    }

    @Test
    public void theWayOutCanBe3WideButNot2() {
        for (int off = 0; off < 4; off++) {
            final NetherPathfinder ctx = room(60 + off, 29, 3);
            assertFalse(fromRoom(ctx, false).finished);
            final PathSegment out = fromRoom(ctx, true);
            assertTrue("3 wide, " + off + " off the grid", out.finished);
            assertFlyable(ctx, out, 3);
        }
        final NetherPathfinder narrow = room(60, 28, 2);
        assertEquals(fromRoom(narrow, false).blocks, fromRoom(narrow, true).blocks);
        assertFalse(fromRoom(narrow, true).finished);
    }

    @Test
    public void withNoWayOutThePathIsTheUsualOne() {
        final NetherPathfinder ctx = room(0, 0, 0);
        assertEquals(fromRoom(ctx, false).blocks, fromRoom(ctx, true).blocks);
        assertFalse(fromRoom(ctx, true).finished);
    }

    /**
     * rock with a tunnel through it to the open at x 96, 4 wide but off the grid on y and z, and a closed hole of 4 on
     * the grid with 5 blocks of rock in between. The hole is the nearest free cube of 4 to everything in the tunnel
     */
    private static NetherPathfinder tunnelBesideAHole(int off) {
        final NetherPathfinder ctx = room(0, 0, 0);
        clear(ctx, 20, 60 + off, 67, 76, 4, 4);
        clear(ctx, 40, 60, 76, 4, 4, 4);
        return ctx;
    }

    @Test
    public void theWayOutStartsWhereThePlayerIs() {
        for (int off = 1; off < 4; off++) {
            final NetherPathfinder ctx = tunnelBesideAHole(off);
            for (int y = 60 + off; y < 64 + off; y++) {
                for (int z = 67; z < 71; z++) {
                    final String from = "from 40," + y + "," + z;
                    assertNull(from, ctx.pathFind(40, y, z, 180, 64, 30, true, false, false, 10000, true, 8.0));
                    final PathSegment out = ctx.pathFind(40, y, z, 180, 64, 30, true, true, false, 10000, true, 8.0);
                    assertNotNull(from, out);
                    assertTrue(from, out.finished);
                    assertFlyable(ctx, out, 4);
                    final BlockPos first = out.blocks.get(0);
                    assertNull("can't see " + first + " " + from, Raytracer.raytrace(ctx, 40.5, y + 0.5, z + 0.5, first.getX(), first.getY(), first.getZ(), NetherPathfinder.CacheMiss.SOLID));
                }
            }
        }
    }

    @Test
    public void aWayOutBehindAWallIsNoWayOut() {
        final NetherPathfinder ctx = tunnelBesideAHole(1);
        // a pocket too small to fly in, one block of rock below the tunnel
        clear(ctx, 40, 58, 68, 2, 2, 2);
        assertNull(ctx.pathFind(40, 58, 68, 180, 64, 30, true, true, false, 10000, true, 8.0));
        // and one in the open rock around it, where there is nothing at all
        clear(ctx, 40, 100, 4, 1, 1, 1);
        assertEquals(blocks(ctx.pathFind(40, 100, 4, 180, 64, 30, true, false, false, 10000, true, 8.0)),
                blocks(ctx.pathFind(40, 100, 4, 180, 64, 30, true, true, false, 10000, true, 8.0)));
    }

    private static List<BlockPos> blocks(PathSegment segment) {
        return segment == null ? null : segment.blocks;
    }

    @Test
    public void lookingForAWayOutChangesNothingInTheOpen() {
        final NetherPathfinder ctx = Oracle.generatedWorld(24);
        for (int z = 20; z <= 340; z += 40) {
            final PathSegment usual = ctx.pathFind(20, 60, 20, 340, 60, z, true, false, 10000, true, 8.0);
            final PathSegment same = ctx.pathFind(20, 60, 20, 340, 60, z, true, true, false, 10000, true, 8.0);
            assertTrue(usual.finished);
            assertEquals(usual.blocks, same.blocks);
        }
    }

    @Test
    public void neighbouringGapCentersSeeEachOther() {
        final NetherPathfinder ctx = Oracle.generatedWorld(6);
        int pairs = 0;
        for (final int gap : new int[]{3, 4}) {
            for (int x = 16; x < 80; x += 2) {
                for (int y = 34; y < 120; y += 2) {
                    for (int z = 16; z < 80; z += 2) {
                        final BlockPos center = PathFinder.centerOfGap(ctx, null, new NodePos(Size.X2, x, y, z), gap, NetherPathfinder.CacheMiss.AIR);
                        if (center == null) {
                            continue;
                        }
                        for (final int[] d : new int[][]{{2, 0, 0}, {0, 2, 0}, {0, 0, 2}}) {
                            final BlockPos next = PathFinder.centerOfGap(ctx, null, new NodePos(Size.X2, x + d[0], y + d[1], z + d[2]), gap, NetherPathfinder.CacheMiss.AIR);
                            if (next == null || next.equals(center)) {
                                continue;
                            }
                            pairs++;
                            assertNull(center + " and " + next, Raytracer.raytrace(ctx, center.getX(), center.getY(), center.getZ(), next.getX(), next.getY(), next.getZ(), NetherPathfinder.CacheMiss.SOLID));
                        }
                    }
                }
            }
        }
        assertTrue("only " + pairs + " pairs", pairs > 10000);
    }

    @Test
    public void rejectsBadArguments() {
        final NetherPathfinder ctx = new NetherPathfinder(1, null, NETHER, 128);
        try {
            ctx.pathFind(0, -1, 0, 10, 60, 0, true, false, 0, true, 1.0);
            throw new AssertionError("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // good
        }
        try {
            new NetherPathfinder(1, null, NETHER, 500);
            throw new AssertionError("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // good
        }
        try {
            new NetherPathfinder(1, null, null, 128);
            throw new AssertionError("expected NullPointerException");
        } catch (NullPointerException expected) {
            // good: the dimension is an enum, so the only bad one is a missing one
        }
    }

    // open air with a wall across it at x 160. the way round it is at z 40 and up, and there is a hole in it at z -48
    private static NetherPathfinder walled() {
        final NetherPathfinder ctx = new NetherPathfinder(1, null, NETHER, 128);
        for (int cx = -1; cx <= 20; cx++) {
            for (int cz = -5; cz <= 6; cz++) {
                final Chunk chunk = ctx.allocateAndInsertChunk(cx, cz);
                for (int z = cz * 16; cx == 10 && z < cz * 16 + 16 && z < 40; z++) {
                    for (int y = 0; y < 128; y++) {
                        chunk.setBlock(0, y, z & 15, z < -48 || z >= -40 || y < 56 || y >= 64);
                    }
                }
            }
        }
        return ctx;
    }

    private static int highestZ(PathSegment segment) {
        return segment.blocks.stream().mapToInt(BlockPos::getZ).max().getAsInt();
    }

    @Test
    public void staysInsideTheWorldBorder() {
        final NetherPathfinder ctx = walled();
        final PathSegment around = ctx.pathFind(20, 60, 20, 300, 60, 20, true, false, 10000, true, 8.0);
        assertTrue(around.finished);
        assertTrue("the short way", highestZ(around) >= 40);

        ctx.setBounds(new FlightBounds(-1000.5, -1000.5, 1000.5, 34.5));
        final PathSegment inside = ctx.pathFind(20, 60, 20, 300, 60, 20, true, false, 10000, true, 8.0);
        assertTrue(inside.finished);
        assertTrue("through the hole", highestZ(inside) < 34);
    }

    @Test
    public void reachesAGoalRightAtTheWorldBorder() {
        final NetherPathfinder ctx = walled();
        ctx.setBounds(new FlightBounds(-1000.5, -1000.5, 1000.5, 34.5));
        final PathSegment segment = ctx.pathFind(20, 60, 33, 140, 60, 33, true, false, 10000, true, 8.0);
        assertTrue(segment.finished);
        assertTrue(highestZ(segment) < 34);
    }

    @Test
    public void theWorldBorderIsNoneFromOutside() {
        final NetherPathfinder ctx = walled();
        ctx.setBounds(new FlightBounds(-1000, -1000, 1000, 10));
        final PathSegment segment = ctx.pathFind(20, 60, 60, 140, 60, 0, true, false, 10000, true, 8.0);
        assertTrue(segment.finished);
        assertEquals(140, segment.blocks.get(segment.blocks.size() - 1).getX(), 8);
    }

    @Test(timeout = 20000)
    public void aWorldBorderWithNoRoomInItDoesNotHangTheSearch() {
        final NetherPathfinder ctx = walled();
        ctx.setBounds(new FlightBounds(19, 19, 22, 22));
        assertNull(ctx.pathFind(20, 60, 20, 21, 80, 21, true, false, 10000, true, 8.0));
    }
}
