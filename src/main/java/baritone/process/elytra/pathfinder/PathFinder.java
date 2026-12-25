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

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ForkJoinTask;

/**
 * A* over cubes of the chunk octrees, as the native PathFinder.cpp had it. A node is a cube of 2
 * to 16 blocks that is all air; a step to a neighbour grows the neighbour to the largest empty
 * cube it sits in, or shrinks it into the four smaller cubes on the shared face until they are
 * empty or too small.
 */
final class PathFinder {

    static final double MIN_DIST_PATH = 5; // might want to increase this
    private static final double MIN_IMPROVEMENT = 0.01;
    private static final int MAX_GAP_DISTANCE = 8; // how far findGap looks
    // The native PathFinder.cpp's order rather than Direction.values(), so the search expands
    // neighbours as it always has.
    private static final Direction[] ALL_FACES = {Direction.UP, Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};

    static final class Path {
        enum Type {
            SEGMENT,
            FINISHED
        }

        final Type type;
        final BlockPos start;
        final BlockPos goal; // where the path wants to go, not necessarily where it ends
        final List<BlockPos> blocks;

        Path(Type type, BlockPos start, BlockPos goal, List<BlockPos> blocks) {
            this.type = type;
            this.start = start;
            this.goal = goal;
            this.blocks = blocks;
        }

        BlockPos getEndPos() {
            // this should basically never be empty
            return !this.blocks.isEmpty() ? this.blocks.get(this.blocks.size() - 1) : this.start;
        }
    }

    private PathFinder() {}

    private static PathNode getNodeAtPosition(Map<NodePos, PathNode> map, NodePos pos, BlockPos goal) {
        PathNode node = map.get(pos);
        if (node == null) {
            node = new PathNode(pos, goal);
            map.put(pos, node);
        }
        return node;
    }

    private static Path createPath(PathNode end, BlockPos startPos, BlockPos goal, Path.Type type) {
        final List<BlockPos> blocks = new ArrayList<>();
        for (PathNode current = end; current != null; current = current.previous) {
            blocks.add(current.center != null ? current.center : current.pos.absolutePosCenter());
        }
        Collections.reverse(blocks);
        return new Path(type, startPos, goal, blocks);
    }

    static boolean isInBounds(int worldHeight, int y) {
        return y >= 0 && y < worldHeight;
    }

    private static boolean closeToGoal(NodePos node, BlockPos goal) {
        return node.centerDistSqr(goal) <= 16 * 16;
    }

    private static boolean inGoal(NodePos node, BlockPos goal) {
        if (!closeToGoal(node, goal)) return false;
        final int x = node.minX(), y = node.minY(), z = node.minZ();
        final int w = node.size.width();
        return goal.getX() >= x && goal.getX() <= x + w &&
                goal.getY() >= y && goal.getY() <= y + w &&
                goal.getZ() >= z && goal.getZ() <= z + w;
    }

    private static Path bestPathSoFar(PathNode end, BlockPos startPos, BlockPos goal) {
        final double distSq = end.pos.centerDistSqr(startPos);
        if (distSq > MIN_DIST_PATH * MIN_DIST_PATH) {
            return createPath(end, startPos, goal, Path.Type.SEGMENT);
        }
        // the path took too long and got nowhere
        return null;
    }

    /** Whether the cube of the given size that holds (x, z) is inside the bounds. No bounds hold everything. */
    private static boolean isInside(FlightBounds bounds, Size size, int x, int z) {
        if (bounds == null) {
            return true;
        }
        final int w = size.width();
        final int minX = x & -w, minZ = z & -w;
        return bounds.contains(minX, minZ, minX + w, minZ + w);
    }

    // ---- neighbour expansion ----

    private interface Callback {
        void accept(NodePos neighbor, Chunk chunk, boolean fromCaller);
    }

    /**
     * Called inside a big neighbour cube whose lowest corner is (x, y, z); iterates the 4 sub cubes
     * that are adjacent to the original cube: the corner of the layer that touches it, one step
     * along each of the layer's two axes, and both. The face is relative to the original cube, the
     * size is the sub cubes'.
     */
    private static void forEachSubCube(Chunk chunk, FlightBounds bounds, boolean fromCaller, int x, int y, int z, Direction face, Size sz, Size minSize, Callback callback) {
        final int w = sz.width();
        int ax = 0, ay = 0, az = 0, bx = 0, by = 0, bz = 0;
        switch (face) {
            case UP:
                ax = w; bz = w;
                break;
            case DOWN:
                y += w; ax = w; bz = w;
                break;
            case NORTH:
                z += w; ax = w; by = w;
                break;
            case SOUTH:
                ax = w; by = w;
                break;
            case EAST:
                az = w; by = w;
                break;
            default: // WEST
                x += w; az = w; by = w;
                break;
        }
        forEachNeighborInCube(chunk, bounds, fromCaller, new NodePos(sz, x, y, z), face, sz, false, minSize, callback);
        forEachNeighborInCube(chunk, bounds, fromCaller, new NodePos(sz, x + ax, y + ay, z + az), face, sz, false, minSize, callback);
        forEachNeighborInCube(chunk, bounds, fromCaller, new NodePos(sz, x + bx, y + by, z + bz), face, sz, false, minSize, callback);
        forEachNeighborInCube(chunk, bounds, fromCaller, new NodePos(sz, x + ax + bx, y + ay + by, z + az + bz), face, sz, false, minSize, callback);
    }

    private static void forEachNeighborInCube(Chunk chunk, FlightBounds bounds, boolean fromCaller, NodePos neighborNode, Direction face, Size size, boolean sizeChange, Size minSize, Callback callback) {
        if (sizeChange) {
            callback.accept(neighborNode, chunk, fromCaller);
            return;
        }
        final int x = neighborNode.minX(), y = neighborNode.minY(), z = neighborNode.minZ();
        if (chunk.isEmpty(size, x & 15, y, z & 15) && isInside(bounds, size, x, z)) {
            callback.accept(neighborNode, chunk, fromCaller);
            return;
        }
        if (size != Size.X1) {
            final Size nextSize = size.smaller();
            // Don't shrink cubes to X1 because they suck and make the path try to squeeze through small areas
            if (nextSize.ordinal() < minSize.ordinal()) return;
            forEachSubCube(chunk, bounds, fromCaller, x, y, z, face, nextSize, minSize, callback);
        }
    }

    /** Grows the neighbour to the largest empty cube it is in, then iterates what is on the face. */
    private static void growThenIterate(Chunk chunk, FlightBounds bounds, boolean fromCaller, NodePos pos, Direction face, Size minSize, Callback callback) {
        final Size originalSize = pos.size;
        final int x = pos.minX(), y = pos.minY(), z = pos.minZ();
        for (Size s = originalSize; ; s = s.larger()) {
            if (s == Size.X16 || !chunk.isEmpty(s.larger(), x & 15, y, z & 15) || !isInside(bounds, s.larger(), x, z)) {
                forEachNeighborInCube(chunk, bounds, fromCaller, new NodePos(s, x, y, z), face, s, originalSize != s, minSize, callback);
                return;
            }
        }
    }

    // ---- narrow places ----

    /**
     * The centre of a cube of {@code gap} blocks that is all air and holds the given cube of 2, or null if there is
     * none. The cube lies on no grid. The search's own cubes do, so a passage exactly 4 blocks high is 4 high for it
     * only if it happens to start at a multiple of 4; at any other height it is two halves that are 2 or less.
     * <p>
     * Of several, the one in the middle of the free space, which keeps the path off the walls. The centres of two
     * neighbouring cubes can always see each other: they are at most 4 apart on each axis, and halfway between them
     * is still inside both cubes.
     */
    static BlockPos centerOfGap(NetherPathfinder ctx, FlightBounds bounds, NodePos pos, int gap, NetherPathfinder.CacheMiss fakeChunkMode) {
        final int reach = gap - pos.size.width();
        int sumX = 0, sumY = 0, sumZ = 0, found = 0;
        final boolean[] free = new boolean[(reach + 1) * (reach + 1) * (reach + 1)];
        int i = 0;
        for (int dx = 0; dx <= reach; dx++) {
            for (int dy = 0; dy <= reach; dy++) {
                for (int dz = 0; dz <= reach; dz++, i++) {
                    if (isAir(ctx, bounds, pos.minX() - dx, pos.minY() - dy, pos.minZ() - dz, gap, fakeChunkMode)) {
                        free[i] = true;
                        sumX += dx;
                        sumY += dy;
                        sumZ += dz;
                        found++;
                    }
                }
            }
        }
        if (found == 0) {
            return null;
        }
        // the free one nearest to the average of all the free ones
        BlockPos best = null;
        long bestDistance = Long.MAX_VALUE;
        i = 0;
        for (int dx = 0; dx <= reach; dx++) {
            for (int dy = 0; dy <= reach; dy++) {
                for (int dz = 0; dz <= reach; dz++, i++) {
                    if (!free[i]) {
                        continue;
                    }
                    final long ex = (long) dx * found - sumX, ey = (long) dy * found - sumY, ez = (long) dz * found - sumZ;
                    final long distance = ex * ex + ey * ey + ez * ez;
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        best = new BlockPos(pos.minX() - dx + gap / 2, pos.minY() - dy + gap / 2, pos.minZ() - dz + gap / 2);
                    }
                }
            }
        }
        return best;
    }

    private static boolean isAir(NetherPathfinder ctx, FlightBounds bounds, int x0, int y0, int z0, int width, NetherPathfinder.CacheMiss fakeChunkMode) {
        if (y0 < 0 || y0 + width > ctx.maxHeight) {
            return false;
        }
        if (bounds != null && !bounds.contains(x0, z0, x0 + width, z0 + width)) {
            return false;
        }
        for (int x = x0; x < x0 + width; x++) {
            for (int z = z0; z < z0 + width; z++) {
                final Chunk chunk = fakeChunkMode == NetherPathfinder.CacheMiss.AIR
                        ? ctx.getChunkOrAir(x >> 4, z >> 4).chunk
                        : ctx.getOrGenChunk(x >> 4, z >> 4);
                for (int y = y0; y < y0 + width; y++) {
                    if (chunk.isSolid(x & 15, y, z & 15)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    // ---- the search ----

    private static final class Search implements Callback {
        final Map<NodePos, PathNode> map = new HashMap<>();
        final BinaryHeapOpenSet openSet = new BinaryHeapOpenSet();
        final BlockPos goalCenter;
        final BlockPos startCenter;
        final double fakeChunkCost;
        final NetherPathfinder ctx;
        final FlightBounds bounds;
        final int gap;
        final NetherPathfinder.CacheMiss fakeChunkMode;
        PathNode currentNode;
        PathNode bestSoFar;
        double bestHeuristicSoFar;
        boolean failing = true;

        Search(NetherPathfinder ctx, FlightBounds bounds, BlockPos goalCenter, BlockPos startCenter, double fakeChunkCost, int gap, NetherPathfinder.CacheMiss fakeChunkMode) {
            this.ctx = ctx;
            this.bounds = bounds;
            this.gap = gap;
            this.fakeChunkMode = fakeChunkMode;
            this.goalCenter = goalCenter;
            this.startCenter = startCenter;
            this.fakeChunkCost = fakeChunkCost;
        }

        @Override
        public void accept(NodePos neighborPos, Chunk chunk, boolean fromCaller) {
            final PathNode neighborNode = getNodeAtPosition(this.map, neighborPos, this.goalCenter);
            final double cost = fromCaller ? 1 : this.fakeChunkCost;
            if (this.gap != 0 && neighborPos.size == Size.X2) {
                if (!neighborNode.gapChecked) {
                    neighborNode.gapChecked = true;
                    neighborNode.center = centerOfGap(this.ctx, this.bounds, neighborPos, this.gap, this.fakeChunkMode);
                }
                if (neighborNode.center == null) {
                    return;
                }
            }
            final double tentativeCost = this.currentNode.cost + cost;
            if (neighborNode.cost - tentativeCost > MIN_IMPROVEMENT) {
                neighborNode.previous = this.currentNode;
                neighborNode.cost = tentativeCost;
                neighborNode.combinedCost = tentativeCost + neighborNode.estimatedCostToGoal;

                if (neighborNode.isOpen()) {
                    this.openSet.update(neighborNode);
                } else {
                    this.openSet.insert(neighborNode); // dont double count, dont insert into open set if it's already there
                }

                final double heuristic = neighborNode.combinedCost;
                if (this.bestHeuristicSoFar - heuristic > MIN_IMPROVEMENT) {
                    this.bestHeuristicSoFar = heuristic;
                    this.bestSoFar = neighborNode;
                    if (this.failing && neighborPos.centerDistSqr(this.startCenter) > MIN_DIST_PATH * MIN_DIST_PATH) {
                        this.failing = false;
                    }
                }
            }
        }
    }

    /**
     * One segment of a path from start towards goal. Returns a FINISHED path if it reached the
     * goal, a SEGMENT if it ran out of time but got somewhere, and null if it got nowhere or was
     * cancelled.
     */
    static Path findPathSegment(NetherPathfinder ctx, NodePos start, NodePos goal, boolean x4Min, int timeoutMs, boolean airIfFake, double fakeChunkCost) {
        return findPathSegment(ctx, null, start, goal, x4Min, 0, timeoutMs, airIfFake, fakeChunkCost).path;
    }

    /** What a search came to. */
    static final class Result {
        /** as findPathSegment has it, may be null */
        final Path path;
        /** the search ran out of places to go, so the start is in a closed space and the goal is outside it */
        final boolean enclosed;

        Result(Path path, boolean enclosed) {
            this.path = path;
            this.enclosed = enclosed;
        }
    }

    /**
     * @param bounds what the path has to stay inside of, or null
     * @param gap    if not 0, cubes of 2 are only used where a cube of this many blocks around them is all air, see {@link #centerOfGap}
     */
    static Result findPathSegment(NetherPathfinder ctx, FlightBounds bounds, NodePos start, NodePos goal, boolean x4Min, int gap, int timeoutMs, boolean airIfFake, double fakeChunkCost) {
        final NetherPathfinder.CacheMiss fakeChunkMode = airIfFake ? NetherPathfinder.CacheMiss.AIR : NetherPathfinder.CacheMiss.GENERATE;
        final Size minSize = x4Min ? Size.X4 : Size.X2;
        final BlockPos goalCenter = goal.absolutePosCenter();
        final BlockPos startCenter = start.absolutePosCenter();

        final Search s = new Search(ctx, bounds, goalCenter, startCenter, fakeChunkCost, gap, fakeChunkMode);
        final LongSet doneFull = new LongOpenHashSet();

        final PathNode startNode = getNodeAtPosition(s.map, start, new BlockPos(goal.minX(), goal.minY(), goal.minZ()));
        ctx.tryLoadRegion((start.minX() >> 4), (start.minZ() >> 4));
        // tryLoadRegion boxes a Long and adds it to a concurrent set, which locks the bin when the key is already there
        // (it always is). six times per node. the neighbours are nearly always in the region we just asked about
        long lastRegion = NetherPathfinder.key(start.minX() >> 9, start.minZ() >> 9);
        startNode.cost = 0;
        if (gap != 0 && start.size == Size.X2) {
            startNode.center = centerOfGap(ctx, bounds, start, gap, fakeChunkMode);
        }
        startNode.combinedCost = startNode.estimatedCostToGoal;
        s.openSet.insert(startNode);
        ctx.getRealChunkFromCacheOrFakeChunkMaybeGen((start.minX() >> 4), (start.minZ() >> 4), fakeChunkMode);

        s.bestSoFar = startNode;
        s.bestHeuristicSoFar = startNode.estimatedCostToGoal;

        final long startTime = System.currentTimeMillis();
        final long primaryTimeoutTime = startTime + 500L;
        final long timeout = timeoutMs != 0 ? timeoutMs : 30_000L;
        final long failureTimeout = startTime + timeout;
        long timeDoingIO = 0; // milliseconds spent reading region files, which the timeouts do not count

        int numNodes = 0;
        int fakeChunkVisits = 0; // if this gets too high we return
        while (!s.openSet.isEmpty()) {
            if ((numNodes & 63) == 0) { // only look at the clock once every 64 nodes
                if (ctx.isCancelled()) { // even if the time is up as well
                    return new Result(null, false);
                }
                final long now = System.currentTimeMillis() - timeDoingIO;
                if (now >= failureTimeout || (!s.failing && now >= primaryTimeoutTime)) {
                    return new Result(bestPathSoFar(s.bestSoFar, startCenter, goalCenter), false);
                }
            }
            numNodes++;

            final PathNode currentNode = s.openSet.removeLowest();
            s.currentNode = currentNode;
            if (inGoal(currentNode.pos, goalCenter)) {
                return new Result(createPath(currentNode, startCenter, goalCenter, Path.Type.FINISHED), false);
            }
            final NodePos pos = currentNode.pos;
            final Size size = pos.size;
            final int x = pos.minX(), y = pos.minY(), z = pos.minZ();
            final int w = size.width();
            final int cx = (x >> 4);
            final int cz = (z >> 4);
            final NetherPathfinder.Entry currentChunk = ctx.getChunkOrAir(cx, cz);
            if (!currentChunk.fromCaller) {
                fakeChunkVisits++;
            } else {
                fakeChunkVisits = 0;
            }
            if (fakeChunkVisits >= 100 && airIfFake) {
                return new Result(bestPathSoFar(s.bestSoFar, startCenter, goalCenter), false);
            }
            if (!airIfFake && doneFull.add(NetherPathfinder.key(cx, cz))) {
                timeDoingIO += generateMissingNeighbours(ctx, cx, cz);
            }

            for (Direction face : ALL_FACES) {
                final int nx = x + face.getStepX() * w;
                final int ny = y + face.getStepY() * w;
                final int nz = z + face.getStepZ() * w;
                if (face == Direction.UP || face == Direction.DOWN) {
                    if (!isInBounds(ctx.maxHeight, ny)) continue;
                }
                final int neighborCx = (nx >> 4);
                final int neighborCz = (nz >> 4);
                final long region = NetherPathfinder.key(neighborCx >> 5, neighborCz >> 5);
                if (region != lastRegion) {
                    timeDoingIO += ctx.tryLoadRegion(neighborCx, neighborCz);
                    lastRegion = region;
                }
                final NetherPathfinder.Entry entry = neighborCx == cx && neighborCz == cz ? currentChunk : ctx.getChunkOrAir(neighborCx, neighborCz);
                growThenIterate(entry.chunk, bounds, entry.fromCaller, new NodePos(size, nx, ny, nz), face, minSize, s);
            }
        }
        return new Result(bestPathSoFar(s.bestSoFar, startCenter, goalCenter), true);
    }

    private static final int[] NEIGHBOUR_OFFSETS = {0, -1, 0, 1, 1, 0, -1, 0}; // north, south, east, west

    /**
     * Generates those of the four chunks around (cx, cz) that the table does not have yet, all at
     * once: the first on this thread and the others on the common pool, as the native library did
     * on its worker threads. A chunk the table has costs one probe. The native library handed all
     * four to its threads whether they existed or not, and its threads were idle workers of its own;
     * a task on the common pool costs more than the probe, and a search over terrain that is all
     * there, which is what a flight over loaded chunks runs, would pay it for every chunk it enters.
     * <p>
     * Baritone's file of the region goes first: it knows what the seed doesn't, and wouldn't replace a chunk that is
     * already there. Returns the milliseconds spent on files.
     */
    private static long generateMissingNeighbours(NetherPathfinder ctx, int cx, int cz) {
        long timeDoingIO = 0;
        List<ForkJoinTask<?>> missing = null;
        for (int i = 0; i < NEIGHBOUR_OFFSETS.length; i += 2) {
            final int nx = cx + NEIGHBOUR_OFFSETS[i];
            final int nz = cz + NEIGHBOUR_OFFSETS[i + 1];
            if (ctx.hasChunk(nx, nz)) {
                continue;
            }
            timeDoingIO += ctx.tryLoadRegion(nx, nz);
            if (ctx.hasChunk(nx, nz)) {
                continue;
            }
            if (missing == null) {
                missing = new ArrayList<>(4);
            }
            missing.add(ForkJoinTask.adapt((Runnable) () -> ctx.getOrGenChunk(nx, nz)));
        }
        if (missing != null) {
            ForkJoinTask.invokeAll(missing); // runs the first here and forks the rest to the pool
        }
        return timeDoingIO;
    }

    /** Segment after segment until the goal, generating terrain. What the native main.cpp ran. */
    static Path findPathFull(NetherPathfinder ctx, NodePos start, NodePos goal, double fakeChunkCost) {
        if (!isInBounds(ctx.maxHeight, start.absolutePosCenter().getY())) {
            throw new IllegalArgumentException("start is out of bounds");
        }
        final List<Path> segments = new ArrayList<>();
        while (true) {
            final NodePos lastPathEnd;
            if (!segments.isEmpty()) {
                final BlockPos lastEnd = segments.get(segments.size() - 1).getEndPos();
                lastPathEnd = new NodePos(Size.X2, lastEnd.getX(), lastEnd.getY(), lastEnd.getZ());
            } else {
                lastPathEnd = start;
            }
            final Path path = findPathSegment(ctx, lastPathEnd, goal, true, 0, false, fakeChunkCost);
            if (path == null) {
                if (ctx.clearCancelled()) {
                    return null;
                }
                break;
            }
            final BlockPos end = path.getEndPos();
            ctx.cullFarChunks((end.getX() >> 4), (end.getZ() >> 4), 200);
            segments.add(path);
            if (path.type == Path.Type.FINISHED) break;
        }
        if (segments.isEmpty()) {
            return null;
        }
        final List<BlockPos> blocks = new ArrayList<>();
        for (Path segment : segments) {
            blocks.addAll(segment.blocks);
        }
        final Path first = segments.get(0);
        return new Path(segments.get(segments.size() - 1).type, first.start, first.goal, blocks);
    }

    /** The nearest cube of the given size around block (x, y, z) that is all air and inside the bounds, searching outwards. */
    static NodePos findAir(NetherPathfinder ctx, FlightBounds bounds, Size size, int x, int y, int z, boolean airIfFake) {
        if (!isInBounds(ctx.maxHeight, y)) {
            throw new IllegalArgumentException("position is out of bounds: " + x + ", " + y + ", " + z);
        }
        final NodePos start = new NodePos(size, x, y, z);
        final ArrayDeque<NodePos> queue = new ArrayDeque<>();
        final Set<NodePos> visited = new HashSet<>();
        queue.add(start);
        visited.add(start);
        final int w = size.width();
        while (!queue.isEmpty()) {
            final NodePos node = queue.poll();
            final int nx = node.minX(), ny = node.minY(), nz = node.minZ();
            if (isInBounds(ctx.maxHeight, ny)) {
                if (!airIfFake && !ctx.hasChunk(nx >> 4, nz >> 4)) {
                    ctx.tryLoadRegion(nx >> 4, nz >> 4); // as in generateMissingNeighbours
                }
                final Chunk chunk = airIfFake
                        ? ctx.getChunkOrAir((nx >> 4), (nz >> 4)).chunk
                        : ctx.getOrGenChunk((nx >> 4), (nz >> 4));
                if (chunk.isEmpty(size, nx & 15, ny, nz & 15) && isInside(bounds, size, nx, nz)) {
                    return node;
                }
                if (isInside(bounds, size, nx - w, nz)) push(queue, visited, new NodePos(size, nx - w, ny, nz)); // west
                if (isInside(bounds, size, nx + w, nz)) push(queue, visited, new NodePos(size, nx + w, ny, nz)); // east
                if (isInside(bounds, size, nx, nz - w)) push(queue, visited, new NodePos(size, nx, ny, nz - w)); // north
                if (isInside(bounds, size, nx, nz + w)) push(queue, visited, new NodePos(size, nx, ny, nz + w)); // south
                push(queue, visited, new NodePos(size, nx, ny + w, nz)); // above
                push(queue, visited, new NodePos(size, nx, ny - w, nz)); // below
            }
        }
        if (bounds != null) {
            return findAir(ctx, null, size, x, y, z, airIfFake); // none in there, so anywhere is better than nowhere
        }
        // shouldn't be possible to exit the while loop
        throw new IllegalStateException("no air anywhere around " + x + ", " + y + ", " + z);
    }

    /**
     * The cube of 2 nearest to block (x, y, z) that {@link #centerOfGap} has room around, or null if there is none
     * close by. Unlike findAir this only goes through air, so it never ends up on the other side of a wall. The block
     * itself may be anything, a player's feet can be in a plant. Nothing outside of the bounds counts as air.
     */
    static NodePos findGap(NetherPathfinder ctx, FlightBounds bounds, int x, int y, int z, int gap, boolean airIfFake) {
        final NetherPathfinder.CacheMiss fakeChunkMode = airIfFake ? NetherPathfinder.CacheMiss.AIR : NetherPathfinder.CacheMiss.GENERATE;
        final BlockPos start = new BlockPos(x, y, z);
        final ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        final Set<BlockPos> visited = new HashSet<>();
        queue.add(start);
        visited.add(start);
        while (!queue.isEmpty()) {
            final BlockPos pos = queue.poll();
            final NodePos node = new NodePos(Size.X2, pos.getX(), pos.getY(), pos.getZ());
            if (centerOfGap(ctx, bounds, node, gap, fakeChunkMode) != null) {
                return node;
            }
            for (Direction face : ALL_FACES) {
                final BlockPos next = pos.relative(face);
                if (next.distManhattan(start) <= MAX_GAP_DISTANCE && visited.add(next) && isAir(ctx, bounds, next.getX(), next.getY(), next.getZ(), 1, fakeChunkMode)) {
                    queue.add(next);
                }
            }
        }
        return null;
    }

    private static void push(ArrayDeque<NodePos> queue, Set<NodePos> visited, NodePos pos) {
        if (visited.add(pos)) queue.add(pos);
    }
}
