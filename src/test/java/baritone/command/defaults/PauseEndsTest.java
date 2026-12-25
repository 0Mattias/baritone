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

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.Settings;
import baritone.api.event.events.TickEvent;
import baritone.api.event.events.type.EventState;
import baritone.api.pathing.goals.GoalXZ;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.IPlayerContext;
import baritone.behavior.Behavior;
import baritone.utils.Refused;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.function.Consumer;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * A pause that is forgotten holds up everything that is asked for later, and only #paused says so. So it ends together
 * with what it paused.
 */
public class PauseEndsTest {

    private Baritone baritone;
    private Consumer<Component> logger;

    @Before
    public void setUp() {
        Settings settings = TestSettings.get();
        // chat goes through Minecraft.execute, which does it right away on the thread of the game
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", Thread.currentThread());
        logger = settings.logger.value;
        settings.logger.value = message -> {};
        IPlayerContext ctx = TestBaritone.context((proxy, method, args) -> {
            if (method.getName().equals("playerFeet")) {
                return new BetterBlockPos(0, 64, 0);
            }
            throw new UnsupportedOperationException(method.getName());
        });
        baritone = TestBaritone.with(ctx);
        TestBaritone.set(Behavior.class, baritone.getPathingBehavior(), "ctx", ctx);
    }

    @After
    public void restore() {
        TestSettings.get().logger.value = logger;
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", null);
    }

    private void say(String command) {
        assertTrue(baritone.getCommandManager().execute(command));
    }

    // whether a job that is given now gets to do anything
    private boolean paused() {
        baritone.getCustomGoalProcess().setGoal(new GoalXZ(1000, 0));
        baritone.getPathingControlManager().preTick();
        return baritone.getPathingControlManager().mostRecentInControl().orElse(null) != baritone.getCustomGoalProcess();
    }

    @Test
    public void untilResume() {
        assertFalse(paused());
        say("pause");
        assertTrue(paused());
        assertTrue(paused());
        say("resume");
        assertFalse(paused());
    }

    @Test
    public void forceCancelEndsIt() {
        say("pause");
        assertTrue(paused());
        say("forcecancel");
        assertFalse(baritone.getCustomGoalProcess().isActive());
        assertFalse("cancel does", paused());
    }

    /**
     * Somebody has let us into the claim just now, so we stop and try again
     */
    @Test
    public void cancelForgetsWhatTheServerRefused() {
        Refused refused = baritone.getInputOverrideHandler().getRefused();
        BlockPos pos = new BlockPos(5, 64, 5);
        BlockState stone = Blocks.STONE.defaultBlockState();
        for (int i = 0; i < 10; i++) {
            refused.changed(pos, stone);
            for (int tick = 0; tick < 10; tick++) {
                refused.tick(at -> stone, (at, since) -> false);
            }
        }
        assertNotNull(refused.known());
        say("cancel");
        assertNull(refused.known());
    }

    @Test
    public void leavingTheWorldEndsIt() {
        say("pause");
        assertTrue(paused());
        baritone.getGameEventHandler().onTick(new TickEvent(EventState.PRE, TickEvent.Type.OUT, 0));
        assertFalse(baritone.getCustomGoalProcess().isActive());
        assertFalse("still paused on the next server", paused());
    }
}
