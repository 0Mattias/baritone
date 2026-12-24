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

package baritone.command.defaults;

import baritone.TestBaritone;
import baritone.TestSettings;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import org.junit.Test;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class FollowCommandTest {

    private static Entity player(int id, UUID uuid) {
        LocalPlayer player = TestBaritone.allocate(LocalPlayer.class);
        player.setId(id);
        player.setUUID(uuid);
        return player;
    }

    @Test
    public void followsAfterLoggingInAgain() {
        TestSettings.get(); // before anything of the game is touched
        UUID bob = new UUID(1, 2);
        List<Entity> wanted = Collections.singletonList(player(7, bob));
        assertTrue(FollowCommand.isOneOf(wanted, player(7, bob)));
        assertTrue("the same player with a new id", FollowCommand.isOneOf(wanted, player(8, bob)));
        assertFalse("somebody else who got the old id", FollowCommand.isOneOf(wanted, player(7, new UUID(3, 4))));
    }
}
