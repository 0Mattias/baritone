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

package baritone.utils;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;
import java.util.function.Function;

/**
 * Remembers the blocks that the server doesn't let us change, as in the spawn protection or in somebody else's claim.
 * <p>
 * The game shows what we break or place right away, and puts the old block back if the server doesn't do the same. If
 * the server does, it says so: everybody who can see the block gets told what is there now. So a block that is back
 * without a word from the server was refused, however long that took. One that fell in there, that grew again, that came
 * out of a generator or that another player put there is not, because the server has told us of the hole before.
 * <p>
 * All of this is for the game's thread, except for {@link #known()}
 */
public final class Refused {

    static final int TIMES = 2;
    // a server that can't keep up puts a block back too, a few times, and breaks it itself a moment later. and some take a click
    // back now and then. so before we leave anything alone, that many have to fail with nothing that works in between
    static final int IN_A_ROW = 6;
    // that many different ones in a chunk where nothing else worked, and it's not about the block but about the place
    static final int BLOCKS_IN_CHUNK = 4;
    // the claim can end, or its owner can let us in
    static final int TICKS_REMEMBERED = 5 * 60 * 20;
    static final int TICKS_TO_ANSWER = 200;
    // what the server has to say of the block can come a little later than its answer
    static final int TICKS_TO_EXPLAIN = 3;

    /**
     * What a search reads. It never changes, so any thread can have it
     */
    public static final class Known {

        private final LongOpenHashSet blocks;
        private final LongOpenHashSet chunks;

        private Known(LongOpenHashSet blocks, LongOpenHashSet chunks) {
            this.blocks = blocks;
            this.chunks = chunks;
        }

        public boolean contains(int x, int y, int z) {
            return chunks.contains(ChunkPos.asLong(x >> 4, z >> 4)) || blocks.contains(BlockPos.asLong(x, y, z));
        }
    }

    /**
     * Something we did that the server hasn't answered yet
     */
    private static final class Change {

        private final long pos;
        private final BlockState before;
        private final long since;
        private long backSince = -1;

        private Change(long pos, BlockState before, long since) {
            this.pos = pos;
            this.before = before;
            this.since = since;
        }
    }

    private static final class Refusal {

        private BlockState before;
        private int times;
        private boolean leftAlone;
        private long until;
    }

    private final List<Change> changes = new ArrayList<>();
    private final Map<Long, Refusal> refusals = new HashMap<>();
    private final Map<Long, Long> closedChunks = new HashMap<>(); // until when
    private final Map<Long, Long> openChunks = new HashMap<>(); // something we did in there has worked. until when that counts
    private int inARow;
    private long now;
    private long sayAgain;
    private volatile Known known;

    /**
     * @return Null when there is nothing, which is nearly always
     */
    public Known known() {
        return known;
    }

    /**
     * We have just broken or placed something here, as far as the game can tell
     */
    public void changed(BlockPos pos, BlockState before) {
        long key = pos.asLong();
        // the answer to the change before this one can't be told from the answer to this one
        changes.removeIf(change -> change.pos == key && change.backSince < 0);
        changes.add(new Change(key, before, now));
    }

    boolean isWaiting() {
        return !changes.isEmpty();
    }

    /**
     * The server says what is here now
     */
    public void serverSays(BlockPos pos, BlockState state) {
        if (changes.isEmpty() && refusals.isEmpty()) {
            return;
        }
        long key = pos.asLong();
        if (changes.removeIf(change -> change.pos == key && change.before != state)) {
            inARow = 0;
            long chunk = chunkOf(key);
            openChunks.put(chunk, now + TICKS_REMEMBERED);
            if (closedChunks.remove(chunk) != null) {
                publish();
            }
        }
        Refusal refusal = refusals.get(key);
        if (refusal != null && refusal.before != state) {
            inARow = 0;
            refusals.remove(key); // so it can be changed after all, if maybe not by us
            publish();
        }
    }

    /**
     * @param world   What is where now
     * @param dropped Whether something was dropped at a block in the last so many ticks. Some servers put the next block
     *                into the place of a broken one before we get to see the hole
     * @return Whether this is the first block that we have to leave alone, after there was none, and it wasn't said lately
     */
    public boolean tick(Function<BlockPos, BlockState> world, BiPredicate<BlockPos, Long> dropped) {
        now++;
        boolean any = known != null;
        for (Iterator<Change> iterator = changes.iterator(); iterator.hasNext(); ) {
            Change change = iterator.next();
            BlockPos pos = BlockPos.of(change.pos);
            if (change.backSince < 0) {
                if (world.apply(pos) == change.before) {
                    change.backSince = now;
                } else if (now - change.since > TICKS_TO_ANSWER) {
                    iterator.remove();
                }
            } else if (now - change.backSince >= TICKS_TO_EXPLAIN) {
                iterator.remove();
                if (!dropped.test(pos, now - change.since)) {
                    refused(change);
                }
            }
        }
        if (now % 100 == 0) {
            openChunks.values().removeIf(until -> until < now);
            // not ||, all of them have to go
            if (closedChunks.values().removeIf(until -> until < now) | refusals.values().removeIf(refusal -> refusal.until < now)) {
                publish();
            }
        }
        if (any || known == null || now < sayAgain) {
            return false;
        }
        sayAgain = now + TICKS_REMEMBERED;
        return true;
    }

    private void refused(Change change) {
        Refusal refusal = refusals.computeIfAbsent(change.pos, pos -> new Refusal());
        if (refusal.before != change.before) {
            refusal.times = 0;
            refusal.leftAlone = false;
        }
        refusal.times++;
        inARow++;
        refusal.before = change.before;
        refusal.until = now + TICKS_REMEMBERED;
        if (!refusal.leftAlone && refusal.times >= TIMES && inARow >= IN_A_ROW) {
            refusal.leftAlone = true;
            long chunk = chunkOf(change.pos);
            if (!openChunks.containsKey(chunk) && refusals.entrySet().stream().filter(entry -> entry.getValue().leftAlone && chunkOf(entry.getKey()) == chunk).count() >= BLOCKS_IN_CHUNK) {
                closedChunks.put(chunk, now + TICKS_REMEMBERED);
            }
            publish();
        }
    }

    private void publish() {
        LongOpenHashSet blocks = new LongOpenHashSet();
        refusals.forEach((pos, refusal) -> {
            if (refusal.leftAlone) {
                blocks.add(pos.longValue());
            }
        });
        known = blocks.isEmpty() && closedChunks.isEmpty() ? null : new Known(blocks, new LongOpenHashSet(closedChunks.keySet()));
    }

    private static long chunkOf(long pos) {
        return ChunkPos.asLong(BlockPos.getX(pos) >> 4, BlockPos.getZ(pos) >> 4);
    }

    /**
     * Another world, or another server
     */
    public void clear() {
        changes.clear();
        refusals.clear();
        closedChunks.clear();
        openChunks.clear();
        inARow = 0;
        sayAgain = 0;
        known = null;
    }
}
