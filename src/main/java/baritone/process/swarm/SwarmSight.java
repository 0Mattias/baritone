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
 */
public final class SwarmSight {

    // the server sends nothing for a player that stands still, and one that is still there is still worth a word
    private static final int REPEAT_TICKS = 10;
    private static final int GAP_TICKS = 20;
    // from one place to the next. looking back further is late for every turn, and most of all for a dive
    private static final int MOVE_TICKS = 2;
    // how fast it flies comes from further back. over a network places come unevenly, and one tick more or less between the
    // last two makes a player look half as fast or twice as fast
    private static final int SPEED_TICKS = 8;
    private static final int STEADY_TICKS = 30;
    private static final int KEPT = 24;

    private final Deque<SwarmFix> seen = new ArrayDeque<>();
    // how many ticks old a place is when it shows up here
    private final int delay;

    public SwarmSight(final int delay) {
        this.delay = delay;
    }

    /**
     * To be called on every tick on which the player is there
     *
     * @return whether that is news
     */
    public boolean see(final Vec3 at, final long now) {
        final long time = now - this.delay;
        final SwarmFix last = this.seen.peekLast();
        if (last != null && time < last.time - GAP_TICKS) {
            // the clock starts somewhere else. those places have no time any more
            this.seen.clear();
        } else if (last != null) {
            if (time <= last.time) {
                return false;
            }
            if (last.at.equals(at) && time - last.time < REPEAT_TICKS) {
                return false;
            }
            if (time - last.time > GAP_TICKS) {
                // out of sight for a while. how it moved before says nothing about now
                this.seen.clear();
            }
        }
        this.seen.addLast(new SwarmFix(at, Vec3.ZERO, time));
        if (this.seen.size() > KEPT) {
            this.seen.removeFirst();
        }
        return true;
    }

    /**
     * The last place, the way it went from the one before it, and how fast it has been lately. {@code null} if there is none
     */
    public SwarmFix fix() {
        final SwarmFix last = this.seen.peekLast();
        if (last == null) {
            return null;
        }
        final Vec3 way = last.at.subtract(this.before(last).at);
        double path = 0;
        SwarmFix oldest = last;
        for (final Iterator<SwarmFix> it = this.seen.descendingIterator(); it.hasNext(); ) {
            final SwarmFix f = it.next();
            if (last.time - f.time > SPEED_TICKS) {
                break;
            }
            path += oldest.at.distanceTo(f.at);
            oldest = f;
        }
        final long ticks = last.time - oldest.time;
        final double length = way.length();
        return new SwarmFix(last.at, ticks > 0 && length > 1e-6 ? way.scale(path / ticks / length) : Vec3.ZERO, last.time);
    }

    /**
     * The last place, and the movement up to it judged over a second and a half. For somebody far off, where a late turn does
     * no harm and a wrong speed does
     */
    public SwarmFix steady() {
        final SwarmFix last = this.seen.peekLast();
        if (last == null) {
            return null;
        }
        for (final SwarmFix f : this.seen) {
            if (last.time - f.time <= STEADY_TICKS) {
                final long ticks = last.time - f.time;
                return new SwarmFix(last.at, ticks > 0 ? last.at.subtract(f.at).scale(1.0 / ticks) : Vec3.ZERO, last.time);
            }
        }
        return null;
    }

    private SwarmFix before(final SwarmFix last) {
        for (final Iterator<SwarmFix> it = this.seen.descendingIterator(); it.hasNext(); ) {
            final SwarmFix f = it.next();
            if (last.time - f.time >= MOVE_TICKS) {
                return f;
            }
        }
        return this.seen.peekFirst();
    }
}
