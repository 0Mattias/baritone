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

package baritone.process;

import baritone.Baritone;
import baritone.api.event.listener.AbstractGameEventListener;
import baritone.api.utils.IPlayerContext;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

import java.lang.ref.WeakReference;

/**
 * Notices when the player has died and woken up. That is at a bed or at the spawn, and what was carried lies somewhere
 * else. After a death in the nether it's in another dimension too, and the coordinates that a process was on its way to are
 * somewhere else there. Going through a portal is something else, people walk to the other side of one on purpose.
 */
final class Death implements AbstractGameEventListener {

    private final IPlayerContext ctx;
    private ResourceKey<Level> diedIn; // since the last look at where we woke up
    private WeakReference<Player> died = new WeakReference<>(null); // waking up makes a new player

    Death(Baritone baritone) {
        this.ctx = baritone.getPlayerContext();
        baritone.getGameEventHandler().registerEventListener(this);
    }

    @Override
    public void onPlayerDeath() {
        Level world = ctx.world();
        diedIn = world == null ? null : world.dimension();
        died = new WeakReference<>(ctx.player());
    }

    /**
     * What happened before this order has nothing to do with it
     */
    void forget() {
        diedIn = null;
    }

    /**
     * @return Whether we have died since the last order and are alive again. Says so once
     */
    boolean isBehindUs() {
        // the news of the death can come a tick before that of the health, so being alive says nothing yet
        if (diedIn == null || ctx.player() == died.get()) {
            return false;
        }
        diedIn = null;
        return true;
    }

    /**
     * @return Whether we have died since the last order and are in another dimension because of that. Says so once
     */
    boolean tookUsToAnotherDimension() {
        ResourceKey<Level> before = diedIn;
        return isBehindUs() && ctx.world().dimension() != before;
    }
}
