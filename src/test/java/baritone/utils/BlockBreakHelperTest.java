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

import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.IPlayerController;
import net.minecraft.client.player.LocalPlayer;
import org.junit.Test;

import java.lang.reflect.Proxy;

import static org.junit.Assert.assertEquals;

/**
 * The game only tells the server that we stopped breaking a block when it thinks that we're at it. Between two ticks it
 * thinks that we aren't, so that it doesn't stop by itself.
 */
public class BlockBreakHelperTest {

    private boolean hitting;
    private int stopped;

    private BlockBreakHelper helper(boolean wasHitting) {
        TestSettings.get();
        LocalPlayer player = TestBaritone.allocate(LocalPlayer.class);
        IPlayerController controller = (IPlayerController) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IPlayerController.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "setHittingBlock":
                    hitting = (Boolean) args[0];
                    return null;
                case "resetBlockRemoving": // as the game does it
                    if (hitting) {
                        stopped++;
                        hitting = false;
                    }
                    return null;
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        IPlayerContext ctx = TestBaritone.context((proxy, method, args) -> {
            switch (method.getName()) {
                case "player":
                    return player;
                case "playerController":
                    return controller;
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        BlockBreakHelper helper = new BlockBreakHelper(ctx);
        TestBaritone.set(BlockBreakHelper.class, helper, "wasHitting", wasHitting);
        return helper;
    }

    @Test
    public void theServerHearsThatWeStoppedBreaking() {
        BlockBreakHelper helper = helper(true);
        helper.stopBreakingBlock();
        assertEquals(1, stopped);
        helper.stopBreakingBlock();
        assertEquals("only once", 1, stopped);
    }

    @Test
    public void notWhenThereWasNothingToStop() {
        helper(false).stopBreakingBlock();
        assertEquals(0, stopped);
    }
}
