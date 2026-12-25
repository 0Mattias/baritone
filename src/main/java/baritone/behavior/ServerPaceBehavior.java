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

package baritone.behavior;

import baritone.Baritone;
import baritone.api.event.events.PacketEvent;
import baritone.api.event.events.TickEvent;
import baritone.api.event.events.type.EventState;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;

/**
 * How many ticks our own game does while the server does one. That's one, unless something makes our game run faster than
 * twenty a second. Whatever the server has to do its part of takes that many times as many of our ticks: it
 * breaks a block when its own ticks are enough for it, a firework burns for its ticks, and its answers take as long as ever.
 * <p>
 * The server says what time it is on every twentieth of its ticks, and we count ours in between. A server that can't keep up
 * doesn't count: many of them go by the clock then, and everything here is about our own speed
 */
public final class ServerPaceBehavior extends Behavior {

    /**
     * Ticks come unevenly over a network, and nothing goes wrong this close to one. So it counts as one
     */
    static final double CLOSE_ENOUGH = 1.25;
    /**
     * Nobody's game is faster than that
     */
    static final double MOST = 20;
    /**
     * The server lets go of a block after 0.7 of the time it takes. A little more, since we don't know its pace exactly
     */
    private static final double DUG_ENOUGH = 0.8;
    private static final int LONGEST_GAP = 100; // server ticks. it says so every 20, more is another clock
    private static final double NANOS_PER_TICK = 50_000_000;

    private boolean heard;
    private long serverTime;
    private long saidAt; // nanoseconds
    private int ownTicks;

    private double last = 1; // of the time before, not made any smaller or larger

    private volatile double pace = 1;

    public ServerPaceBehavior(Baritone baritone) {
        super(baritone);
    }

    /**
     * @return Our ticks for one of the server's, never less than 1, and exactly 1 when we do about twenty a second
     */
    public double ticksPerServerTick() {
        return pace;
    }

    /**
     * @return How many of our ticks one tick of digging has to take, so that the server is done with a block when we are
     */
    public double ticksPerDig() {
        return Math.max(1, DUG_ENOUGH * pace);
    }

    @Override
    public void onTick(TickEvent event) {
        if (event.getType() == TickEvent.Type.OUT) {
            forget();
        } else {
            ownTicks++;
        }
    }

    @Override
    public void onReceivePacket(PacketEvent event) {
        // after the game has queued it for its own thread, so in between the same ticks
        if (event.getState() == EventState.POST && event.getPacket() instanceof ClientboundSetTimePacket) {
            long time = ((ClientboundSetTimePacket) event.getPacket()).gameTime();
            ctx.minecraft().execute(() -> serverSays(time, System.nanoTime()));
        }
    }

    void serverSays(long time, long nanos) {
        long serverTicks = time - serverTime;
        if (!heard || serverTicks < 0 || serverTicks > LONGEST_GAP) {
            forget();
        } else if (serverTicks < 10) {
            return; // someone has set the time, and it says so out of turn. go on counting
        } else {
            double now = ownTicks / Math.max(serverTicks, (nanos - saidAt) / NANOS_PER_TICK);
            // the smaller of two of them, since our own game can hang for a moment and catch up
            double slower = Math.min(now, last);
            pace = slower < CLOSE_ENOUGH ? 1 : Math.min(slower, MOST);
            last = now;
        }
        heard = true;
        serverTime = time;
        saidAt = nanos;
        ownTicks = 0;
    }

    private void forget() {
        heard = false;
        ownTicks = 0;
        last = 1;
        pace = 1;
    }
}
