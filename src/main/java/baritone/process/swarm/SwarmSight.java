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

package baritone.process.swarm;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;

/**
 * What this client has seen of one other player: the places the server sent, not the ones drawn, which trail behind them
 * while the client smooths the movement out.
 * <p>
 * They don't come evenly, and the server sets the clock right once a second. Taken as it comes, a place that is a tick late
 * makes the player look a third slower than it is, and a bot that aims by that flies past it. The planner's own
 * {@code Sight} does the same, for its simulation.
 */
public final class SwarmSight {

    // the server sends nothing for a player that stands still, and one that is still there is still worth a word
    private static final int REPEAT_TICKS = 10;
    private static final int GAP_TICKS = 20;
    // from one place that the server sends to the next. looking back further is late for every turn, and most of all for a dive
    private static final int MOVE_TICKS = 2;
    // so many late ones in a row aren't late: they come at another beat now
    private static final int LATE_IN_A_ROW = 4;
    private static final int KEPT = 24;

    private final Deque<SwarmFix> seen = new ArrayDeque<>();
    // how many ticks old a place is when it shows up here
    private final int delay;
    private int late;

    public SwarmSight(final int delay) {
        this.delay = delay;
    }

    /**
     * To be called on every tick on which the player is there
     *
     * @return whether that is news
     */
    public boolean see(final Vec3 at, final long now) {
        long time = now - this.delay;
        final SwarmFix last = this.seen.peekLast();
        if (last != null) {
            if (time <= last.time) {
                return false;
            }
            if (last.at.equals(at) && time - last.time < REPEAT_TICKS) {
                return false;
            }
            if (time - last.time > GAP_TICKS) {
                // out of sight for a while. how it moved before says nothing about now
                this.seen.clear();
                this.late = 0;
            } else if ((time - last.time) % MOVE_TICKS == 0) {
                this.late = 0;
            } else if (time - last.time > 1 && this.late < LATE_IN_A_ROW) {
                this.late++;
                time--;
            } else {
                this.late = 0;
                if (time - last.time == 1) {
                    // this one is on the beat, so the one before was a tick late
                    this.seen.removeLast();
                    this.seen.addLast(new SwarmFix(last.at, Vec3.ZERO, last.time - 1));
                }
            }
        }
        this.seen.addLast(new SwarmFix(at, Vec3.ZERO, time));
        if (this.seen.size() > KEPT) {
            this.seen.removeFirst();
        }
        return true;
    }

    /**
     * The last place, with the movement since the one before it. {@code null} if there is none
     */
    public SwarmFix fix() {
        final SwarmFix last = this.seen.peekLast();
        if (last == null) {
            return null;
        }
        SwarmFix before = this.seen.peekFirst();
        for (final Iterator<SwarmFix> it = this.seen.descendingIterator(); it.hasNext(); ) {
            final SwarmFix f = it.next();
            if (last.time - f.time >= MOVE_TICKS) {
                before = f;
                break;
            }
        }
        final long ticks = last.time - before.time;
        return new SwarmFix(last.at, ticks > 0 ? last.at.subtract(before.at).scale(1.0 / ticks) : Vec3.ZERO, last.time);
    }
}
