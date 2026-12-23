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

import baritone.api.utils.BetterBlockPos;
import it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap;
import net.minecraft.core.BlockPos;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.function.Predicate;

/**
 * Looks for a place to come down when there is no way on and no safe landing spot. A glide without fireworks circles
 * down round the end of its path and touches the ground within a block or two of it, so what counts is that there's no
 * lava there. The ground can be anything else, and there needn't be room for a proper landing.
 * <p>
 * This doesn't ask the elytra pathfinder for the way there: it was the one that found no way on, and in a cave most of
 * the room is in places that its cubes don't fit into.
 */
public final class DryGround {

    // how far around the spot has to be free of lava, best and at the very least
    static final int GOOD_RADIUS = 5;
    static final int MIN_RADIUS = 3;
    // how far above the ground the spot can be. circling down from further up can drift further
    static final int MAX_HEIGHT = 24;
    static final int MAX_DISTANCE = 96;
    // blocks to the side for each block down, along the way there and not as the crow flies. a glide makes more than
    // this even when it's slow and has to turn
    static final int GLIDE_RATIO = 3;

    /** The ways to look for it, in the order to try them */
    enum Pass {
        /** Block by block through anything 3 wide, which sees every nook of a cave, but only where a glide gets to */
        GLIDE(1, 3, true, 20_000),
        /** The same with fireworks */
        NEAR(1, 3, false, 20_000),
        /** With fireworks and further away, in the open */
        FAR(4, 4, false, 30_000);

        /** How far apart the points are that the way there goes through */
        final int step;
        /** How wide the space around each of them has to be. The spaces of two neighbours overlap or touch, so the
         *  straight line between them is free */
        final int room;
        final boolean glide;
        final int maxNodes;

        Pass(int step, int room, boolean glide, int maxNodes) {
            this.step = step;
            this.room = room;
            this.glide = glide;
            this.maxNodes = maxNodes;
        }
    }

    private final BlockPos from;
    private final int minY;
    private final Predicate<BlockPos> air;
    private final Predicate<BlockPos> hot;

    private int pass = -1;
    private final Queue<BetterBlockPos> queue = new ArrayDeque<>();
    private final Map<BetterBlockPos, BetterBlockPos> cameFrom = new HashMap<>();
    // blocks to the side from the start, for the pass that has to glide
    private final Map<BetterBlockPos, Integer> distance = new HashMap<>();
    // by the ground below a place, which is the same from every height above it
    private final Long2BooleanOpenHashMap enough = new Long2BooleanOpenHashMap();
    private final Long2BooleanOpenHashMap good = new Long2BooleanOpenHashMap();
    // by column, the last air we looked through and the ground below it: {top, ground}
    private final Map<Long, int[]> columns = new HashMap<>();
    private BetterBlockPos best;
    private List<BetterBlockPos> result;

    /**
     * @param from Where the player is
     * @param minY The bottom of the world
     * @param air  Whether a block is air. Not true where nothing is loaded
     * @param hot  Whether a block is lava or anything else that burns
     */
    public DryGround(BlockPos from, int minY, Predicate<BlockPos> air, Predicate<BlockPos> hot) {
        this.from = new BlockPos(from.getX(), from.getY(), from.getZ());
        this.minY = minY;
        this.air = air;
        this.hot = hot;
    }

    /**
     * Go on looking until there is a result or the time is up
     *
     * @return Whether there is a result
     */
    public boolean advance(long nanos) {
        final long start = System.nanoTime();
        int n = 0;
        while (this.result == null) {
            if ((++n & 15) == 0 && System.nanoTime() - start > nanos) {
                return false;
            }
            if (this.pass < 0 || this.queue.isEmpty() || this.cameFrom.size() >= Pass.values()[this.pass].maxNodes) {
                if (this.best != null) {
                    this.finish();
                } else if (this.pass + 1 == Pass.values().length) {
                    this.result = Collections.emptyList();
                } else {
                    this.start(Pass.values()[++this.pass]);
                }
                continue;
            }
            this.expand(Pass.values()[this.pass]);
        }
        return true;
    }

    /** The way to a spot in the air to circle down from, an empty list if there is none, or null before that is known */
    public List<BetterBlockPos> getPath() {
        return this.result;
    }

    private void start(Pass pass) {
        this.queue.clear();
        this.cameFrom.clear();
        this.distance.clear();
        // we may be right at a wall, where there isn't that much room around us. any space that we are in will do, but
        // not one next to us: there can be a wall in between
        final int low = pass.room / 2, high = pass.room - 1 - low;
        for (int r = 0; r <= low; r++) {
            for (int x = -high; x <= low; x++) {
                for (int y = -high; y <= low; y++) {
                    for (int z = -high; z <= low; z++) {
                        if (Math.max(Math.abs(x), Math.max(Math.abs(y), Math.abs(z))) != r) {
                            continue;
                        }
                        final BetterBlockPos pos = new BetterBlockPos(this.from.getX() + x, this.from.getY() + y, this.from.getZ() + z);
                        if (this.isAir(pos, pass.room)) {
                            this.cameFrom.put(pos, pos);
                            this.distance.put(pos, 0);
                            this.queue.add(pos);
                            if (pass.step > 1) {
                                return; // the others are on grids of their own, that's the same search all over again
                            }
                        }
                    }
                }
            }
        }
    }

    private void expand(Pass pass) {
        final BetterBlockPos pos = this.queue.poll();
        if (this.isEnough(pos)) {
            if (this.isGood(pos)) {
                this.best = pos;
                this.finish();
                return;
            }
            if (this.best == null) {
                this.best = pos;
            }
        }
        for (int i = 0; i < 6; i++) {
            final int d = (i & 1) == 0 ? pass.step : -pass.step;
            // down before up, that's where we're going
            final BetterBlockPos next = new BetterBlockPos(pos.x + (i / 2 == 0 ? d : 0), pos.y - (i / 2 == 1 ? d : 0), pos.z + (i / 2 == 2 ? d : 0));
            if (this.cameFrom.containsKey(next) || next.y <= this.minY
                    || Math.abs(next.x - this.from.getX()) > MAX_DISTANCE || Math.abs(next.z - this.from.getZ()) > MAX_DISTANCE) {
                continue;
            }
            final int side = this.distance.get(pos) + (i / 2 == 1 ? 0 : pass.step);
            if ((!pass.glide || isInGlide(this.from.getY(), next.y, side)) && this.isAir(next, pass.room)) {
                this.cameFrom.put(next, pos);
                this.distance.put(next, side);
                this.queue.add(next);
            }
        }
    }

    private void finish() {
        final List<BetterBlockPos> path = new ArrayList<>();
        for (BetterBlockPos pos = this.best; ; pos = this.cameFrom.get(pos)) {
            path.add(pos);
            if (this.cameFrom.get(pos).equals(pos)) {
                break;
            }
        }
        Collections.reverse(path);
        this.result = path;
    }

    // whether a glide that has gone this far to the side is still high enough. a block lower is no matter
    private static boolean isInGlide(int startY, int y, double side) {
        return y <= startY + 1 - side / GLIDE_RATIO;
    }

    /** Whether the player gets along the whole path without fireworks, so also over whatever is in between */
    public static boolean canGlide(BlockPos from, List<BetterBlockPos> path) {
        double side = 0;
        BetterBlockPos last = null;
        for (BetterBlockPos pos : path) {
            // the player is right next to the first one
            final double x = last == null ? 0 : pos.x - last.x, z = last == null ? 0 : pos.z - last.z;
            side += Math.sqrt(x * x + z * z);
            if (!isInGlide(from.getY(), pos.y, side)) {
                return false;
            }
            last = pos;
        }
        return true;
    }

    private boolean isEnough(BetterBlockPos pos) {
        final int ground = this.groundBelow(pos.x, pos.y, pos.z);
        if (pos.y - ground > MAX_HEIGHT || pos.y - ground < 2 || ground < this.minY) {
            return false;
        }
        final long key = BlockPos.asLong(pos.x, ground, pos.z);
        if (!this.enough.containsKey(key)) {
            this.enough.put(key, this.isDry(pos, MIN_RADIUS));
        }
        return this.enough.get(key);
    }

    private boolean isGood(BetterBlockPos pos) {
        final long key = BlockPos.asLong(pos.x, this.groundBelow(pos.x, pos.y, pos.z), pos.z);
        if (!this.good.containsKey(key)) {
            this.good.put(key, this.isDry(pos, GOOD_RADIUS));
        }
        return this.good.get(key);
    }

    /** Whether whoever comes down around here lands on something that doesn't burn */
    private boolean isDry(BlockPos spot, int radius) {
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                final int y = this.groundBelow(spot.getX() + x, spot.getY(), spot.getZ() + z);
                if (y < this.minY || spot.getY() - y > 2 * MAX_HEIGHT || this.hot.test(new BlockPos(spot.getX() + x, y, spot.getZ() + z))) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * The first block that isn't air from y down. If it's further down than we care about, or there is none, any block
     * that is further down than that
     */
    private int groundBelow(int x, int y, int z) {
        final long key = BlockPos.asLong(x, 0, z);
        final int[] known = this.columns.get(key);
        if (known != null && y <= known[0] && y > known[1]) {
            return known[1];
        }
        final int top = y;
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(x, y, z);
        while (y >= this.minY && top - y <= 2 * MAX_HEIGHT && this.air.test(pos)) {
            pos.setY(--y);
        }
        if (y < this.minY || top - y <= 2 * MAX_HEIGHT) {
            // the real ground, so it's the same for everything in between
            this.columns.put(key, new int[]{top, y});
        }
        return y;
    }

    private boolean isAir(BlockPos center, int width) {
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < width; y++) {
                for (int z = 0; z < width; z++) {
                    pos.set(center.getX() - width / 2 + x, center.getY() - width / 2 + y, center.getZ() - width / 2 + z);
                    if (!this.air.test(pos)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }
}
