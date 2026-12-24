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

import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.event.events.PlayerUpdateEvent;
import baritone.api.event.events.type.EventState;
import baritone.api.utils.Rotation;
import net.minecraft.client.player.LocalPlayer;
import org.junit.Test;

import static org.junit.Assert.assertNull;

public class LookBehaviorTest {

    /**
     * Never made with this constructor
     */
    private static final class TestPlayer extends LocalPlayer {

        private TestPlayer() {
            super(null, null, null, null, null, net.minecraft.world.entity.player.Input.EMPTY, false, null);
        }

        @Override
        public boolean isFallFlying() {
            return false;
        }

        @Override
        public boolean isSwimming() {
            return false;
        }
    }

    @Test
    public void anyNumberOfSmoothLookTicks() {
        TestPlayer player = TestBaritone.allocate(TestPlayer.class);
        LookBehavior look = new LookBehavior(TestBaritone.with(TestBaritone.context((proxy, method, args) -> {
            if (method.getName().equals("player")) {
                return player;
            }
            throw new UnsupportedOperationException(method.getName());
        })));
        try {
            for (int ticks : new int[]{5, 0, -1}) {
                TestSettings.get().smoothLookTicks.value = ticks;
                for (int i = 0; i < 10; i++) {
                    look.updateTarget(new Rotation(i, 10), false);
                    TestBaritone.set(LookBehavior.class, look, "prevRotation", new Rotation(90, 0)); // it did look there
                    look.onPlayerUpdate(new PlayerUpdateEvent(EventState.POST));
                }
                assertNull("still looking there", TestBaritone.get(LookBehavior.class, look, "target"));
            }
        } finally {
            TestSettings.get().smoothLookTicks.reset();
        }
    }
}
