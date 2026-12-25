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
import baritone.TestWorld;
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.IPlayerController;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import org.junit.Test;

import java.lang.reflect.Proxy;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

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

    /**
     * With an empty hand while floating, which is 750 ticks for stone. It never breaks
     */
    private static BlockBreakHelper digs(TestWorld world) {
        world.digAt(0.2F);
        IPlayerController controller = (IPlayerController) Proxy.newProxyInstance(BlockBreakHelperTest.class.getClassLoader(), new Class[]{IPlayerController.class}, (proxy, method, args) ->
                method.getReturnType() == boolean.class ? false : null);
        return new BlockBreakHelper(TestBaritone.context((proxy, method, args) ->
                method.getName().equals("playerController") ? controller : method.invoke(world, args)));
    }

    /**
     * Everything takes five times as long to break while we float. That's no reason to start over, being at it for longer
     * than it can take is
     */
    @Test
    public void slowIsNotStuck() {
        TestWorld world = new TestWorld();
        BlockPos stone = new BlockPos(6, 61, 5);
        world.set(6, 61, 5, Blocks.STONE.defaultBlockState());
        world.standAt(5.5, 61, 5.5);
        BlockBreakHelper helper = digs(world);
        assertFalse("nothing is broken yet", helper.isGettingThrough());
        world.lookAt(stone);
        for (int tick = 1; tick <= 740; tick++) {
            helper.tick(true);
            assertEquals("after " + tick, tick >= 5, helper.isGettingThrough());
        }
        for (int tick = 1; tick <= 400; tick++) {
            helper.tick(true);
        }
        assertFalse("this one doesn't break", helper.isGettingThrough());
    }

    @Test
    public void fromOneToTheOtherIsStuck() {
        TestWorld world = new TestWorld();
        world.set(6, 61, 5, Blocks.STONE.defaultBlockState());
        world.set(6, 62, 5, Blocks.STONE.defaultBlockState());
        world.standAt(5.5, 61, 5.5);
        BlockBreakHelper helper = digs(world);
        for (int tick = 0; tick < 100; tick++) {
            world.lookAt(new BlockPos(6, 61 + tick / 3 % 2, 5));
            helper.tick(true);
            assertFalse(helper.isGettingThrough());
        }
    }

    /**
     * Three of our ticks for one of the server's: digging as often as we can would be done in a third of the time that the
     * server needs, and it would put the block back
     */
    @Test
    public void onlyAsOftenAsTheServerDoes() {
        int[] dug = {0, 0};
        for (int pace : new int[]{1, 3}) {
            TestWorld world = new TestWorld();
            world.digAt(0.2F);
            world.set(6, 61, 5, Blocks.STONE.defaultBlockState());
            world.standAt(5.5, 61, 5.5);
            world.lookAt(new BlockPos(6, 61, 5));
            IPlayerController controller = (IPlayerController) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IPlayerController.class}, (proxy, method, args) -> {
                if (method.getName().equals("onPlayerDamageBlock")) {
                    dug[pace / 2]++;
                }
                return method.getReturnType() == boolean.class ? false : null;
            });
            BlockBreakHelper helper = new BlockBreakHelper(TestBaritone.context((proxy, method, args) ->
                    method.getName().equals("playerController") ? controller : method.invoke(world, args)), () -> pace);
            for (int tick = 0; tick < 300; tick++) {
                helper.tick(true);
            }
        }
        assertEquals("every tick", 300, dug[0]);
        assertEquals("every third", 100, dug[1], 2);
    }

    @Test
    public void notWhenThereWasNothingToStop() {
        helper(false).stopBreakingBlock();
        assertEquals(0, stopped);
    }
}
