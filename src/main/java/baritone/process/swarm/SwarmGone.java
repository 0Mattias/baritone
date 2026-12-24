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

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * Tells what became of a player who was in sight and isn't any more. The server takes one who logs out off its list of players,
 * and nobody else: one who has died, or is far away, or in another dimension stays on it.
 */
final class SwarmGone {

    enum How {
        /**
         * Isn't on the server any more
         */
        LEFT,
        DIED,
        /**
         * Out of sight
         */
        FAR,
        /**
         * Was close by a moment ago, and still is on the server: teleported, or in another dimension
         */
        JUMPED
    }

    interface Out {
        void gone(String name, How how, SwarmFix last, boolean gliding);

        void back(String name);
    }

    // a server that says nothing for this long stands still. what it has taken away, and what not, shows afterwards
    private static final int SILENT_TICKS = 20;
    // nobody gets from here out of sight in a few ticks
    private static final double CLOSE_BLOCKS = 48;
    // whoever was seen this long ago and leaves then didn't do that here
    private static final long KEPT_TICKS = 6000;

    private static final class Seen {
        private SwarmFix last;
        private boolean gliding;
        private double far;
        private boolean said;
    }

    private final Map<String, Seen> seen = new HashMap<>();
    private final Set<String> left = new HashSet<>();
    private Set<String> before = new HashSet<>();

    /**
     * In another world nobody seen before is around, and that says nothing about them
     */
    void forget() {
        this.seen.clear();
        this.left.clear();
        this.before.clear();
    }

    /**
     * To be called on every tick, after the places of the others have been looked at
     */
    void tick(final SwarmBot.Body body, final String me, final Map<String, SwarmSight> sights, final long now, final Out out) {
        final Set<String> here = new HashSet<>();
        final Set<String> dying = body.dying();
        for (final SwarmBot.Other other : body.others()) {
            here.add(other.name);
            if (dying.contains(other.name)) {
                continue; // still lies there for a second
            }
            final SwarmSight sight = sights.get(other.name);
            final SwarmFix fix = sight == null ? null : sight.fix();
            if (fix == null) {
                continue;
            }
            final Seen s = this.seen.computeIfAbsent(other.name, x -> new Seen());
            s.last = fix;
            s.gliding = other.gliding;
            s.far = other.at.distanceTo(body.position());
            s.said = false;
        }
        for (final String name : dying) {
            final Seen s = this.seen.get(name);
            if (s != null) {
                this.seen.remove(name); // where it was says nothing any more. it comes back at its bed
                if (!s.said) {
                    out.gone(name, How.DIED, s.last, s.gliding);
                }
            }
        }

        final Set<String> listed = body.listed();
        if (listed == null || body.silence() > SILENT_TICKS) {
            return;
        }
        final Set<String> others = new HashSet<>(listed);
        others.remove(me);
        final long vanished = this.before.stream().filter(n -> !others.contains(n)).count();
        this.before = others;
        if (vanished > 1 && others.isEmpty()) {
            this.forget(); // everybody at once: that's us, sent on to another server, or the server going down
            return;
        }
        for (final Iterator<Map.Entry<String, Seen>> it = this.seen.entrySet().iterator(); it.hasNext(); ) {
            final Map.Entry<String, Seen> e = it.next();
            final Seen s = e.getValue();
            if (!listed.contains(e.getKey())) {
                it.remove();
                this.left.add(e.getKey());
                out.gone(e.getKey(), How.LEFT, s.last, s.gliding);
            } else if (!here.contains(e.getKey())) {
                if (!s.said) {
                    s.said = true;
                    out.gone(e.getKey(), s.far < CLOSE_BLOCKS ? How.JUMPED : How.FAR, s.last, s.gliding);
                } else if (now - s.last.time > KEPT_TICKS) {
                    it.remove();
                }
            }
        }
        for (final Iterator<String> it = this.left.iterator(); it.hasNext(); ) {
            final String name = it.next();
            if (listed.contains(name)) {
                it.remove();
                out.back(name);
            }
        }
    }
}
