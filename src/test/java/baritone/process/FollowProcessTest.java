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

import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.Settings;
import baritone.api.utils.IPlayerContext;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class FollowProcessTest {

    private Settings settings;
    private TestPlayer me;
    private TestPlayer bob;
    private FollowProcess process;

    /**
     * Never made with this constructor
     */
    private static final class TestPlayer extends LocalPlayer {

        private TestPlayer() {
            super(null, null, null, null, null, false, false);
        }

        private static TestPlayer at(int id, double x) {
            TestPlayer player = TestBaritone.allocate(TestPlayer.class);
            player.setId(id);
            TestBaritone.set(Entity.class, player, "position", new Vec3(x, 64, 0));
            return player;
        }

        @Override
        public boolean isAlive() {
            return true;
        }

        @Override
        public Component getName() {
            return Component.literal("Bob");
        }
    }

    @Before
    public void setUp() {
        settings = TestSettings.get();
        me = TestPlayer.at(1, 0);
        bob = TestPlayer.at(2, 1234);
        IPlayerContext ctx = TestBaritone.context((proxy, method, args) -> {
            switch (method.getName()) {
                case "player":
                    return me;
                case "entitiesStream":
                    return Stream.of(me, bob);
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        process = new FollowProcess(TestBaritone.with(ctx));
    }

    @After
    public void restore() {
        settings.censorCoordinates.reset();
        settings.followTargetMaxDistance.reset();
    }

    @Test
    public void whereTheyAreIsCensored() {
        process.follow(entity -> true);
        settings.censorCoordinates.value = true;
        assertEquals("Following [Bob]", process.displayName());
    }

    @Test
    public void aBigDistanceIsNotNone() {
        process.follow(entity -> true);
        settings.followTargetMaxDistance.value = 1000;
        assertFalse(process.isActive());
        settings.followTargetMaxDistance.value = 50_000; // times itself is more than an int holds
        assertTrue(process.isActive());
    }
}
