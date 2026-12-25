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
 * How many ticks our own game does while the server does one. That's one, unless the server can't keep up or something
 * makes our game run faster. Whatever the server has to do its part of takes that many times as many of our ticks: it
 * breaks a block when its own ticks are enough for it, a firework burns for its ticks, and its answers take as long as ever.
 * <p>
 * The server says what time it is on every twentieth of its ticks, and we count ours in between
 */
public final class ServerPaceBehavior extends Behavior {

    /**
     * Ticks come unevenly over a network, and nothing goes wrong this close to one. So it counts as one
     */
    static final double CLOSE_ENOUGH = 1.25;
    /**
     * Further behind than that it isn't slow but gone for a moment
     */
    static final double MOST = 20;
    private static final int LONGEST_GAP = 100; // server ticks. it says so every 20, more is another clock

    private boolean heard;
    private long serverTime;
    private int ownTicks;

    private long lastServerTicks;
    private int lastOwnTicks;

    private volatile double pace = 1;

    public ServerPaceBehavior(Baritone baritone) {
        super(baritone);
    }

    /**
     * @return Our ticks for one of the server's, never less than 1, and exactly 1 when both are about as fast
     */
    public double ticksPerServerTick() {
        return pace;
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
            ctx.minecraft().execute(() -> serverSays(time));
        }
    }

    void serverSays(long time) {
        long serverTicks = time - serverTime;
        if (!heard || serverTicks < 0 || serverTicks > LONGEST_GAP) {
            forget();
        } else if (serverTicks < 10) {
            return; // someone has set the time, and it says so out of turn. go on counting
        } else {
            // the smaller of two of them, since one packet can come late, or the server hang for a moment
            double now = Math.min((double) ownTicks / serverTicks, lastServerTicks == 0 ? 1 : (double) lastOwnTicks / lastServerTicks);
            pace = now < CLOSE_ENOUGH ? 1 : Math.min(now, MOST);
            lastServerTicks = serverTicks;
            lastOwnTicks = ownTicks;
        }
        heard = true;
        serverTime = time;
        ownTicks = 0;
    }

    private void forget() {
        heard = false;
        ownTicks = 0;
        lastServerTicks = 0;
        lastOwnTicks = 0;
        pace = 1;
    }
}
