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
import baritone.TestBaritone;
import baritone.api.event.events.PlayerUpdateEvent;
import baritone.api.event.events.type.EventState;
import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.movement.IMovement;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.IPlayerContext;
import baritone.pathing.path.PathExecutor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import org.junit.Before;
import org.junit.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;

/**
 * The game's Auto-Jump is off while the player is moved along a path, and has to be back on afterwards. The path comes
 * from another thread at any time.
 */
public class AutoJumpTest {

    private Minecraft minecraft;
    private OptionInstance<Boolean> autoJump;
    private PathingBehavior pathing;

    @Before
    public void setUp() {
        IPlayerContext ctx = TestBaritone.context((proxy, method, args) -> {
            if (method.getName().equals("minecraft")) {
                return minecraft;
            }
            throw new UnsupportedOperationException(method.getName());
        });
        Baritone baritone = TestBaritone.with(ctx);
        autoJump = OptionInstance.createBoolean("options.autoJump", false);
        autoJump.set(true);
        Options options = TestBaritone.allocate(Options.class);
        TestBaritone.set(Options.class, options, "autoJump", autoJump);
        minecraft = TestBaritone.allocate(Minecraft.class);
        TestBaritone.set(Minecraft.class, minecraft, "options", options);
        pathing = baritone.getPathingBehavior();
        TestBaritone.set(Behavior.class, pathing, "ctx", ctx);
    }

    private void setPath(boolean path) {
        TestBaritone.set(PathingBehavior.class, pathing, "current", !path ? null : new PathExecutor(pathing, new IPath() {
            @Override
            public List<IMovement> movements() {
                return Collections.emptyList();
            }

            @Override
            public List<BetterBlockPos> positions() {
                return Collections.singletonList(new BetterBlockPos(0, 64, 0));
            }

            @Override
            public Goal getGoal() {
                return null;
            }

            @Override
            public int getNumNodesConsidered() {
                return 0;
            }
        }));
    }

    private void update(EventState state, boolean expected) {
        pathing.onPlayerUpdate(new PlayerUpdateEvent(state));
        assertEquals(expected, autoJump.get());
    }

    @Test
    public void isOnlyOffWhileThePlayerMovesAlongAPath() {
        update(EventState.PRE, true);
        update(EventState.POST, true);
        setPath(true);
        update(EventState.PRE, false);
        update(EventState.POST, true);
    }

    @Test
    public void staysOnWhenThePathIsFoundInTheMeantime() {
        update(EventState.PRE, true);
        setPath(true);
        update(EventState.POST, true);
        update(EventState.PRE, false);
        update(EventState.POST, true);
    }

    @Test
    public void comesBackWhenThePathIsGone() {
        setPath(true);
        update(EventState.PRE, false);
        setPath(false);
        update(EventState.POST, true);
    }

    @Test
    public void comesBackAfterATickThatWasCutShort() {
        setPath(true);
        update(EventState.PRE, false); // and left the server before the other one
        update(EventState.PRE, false);
        update(EventState.POST, true);
    }

    @Test
    public void whatThePlayerSetsStays() {
        setPath(true);
        update(EventState.PRE, false);
        update(EventState.POST, true);
        autoJump.set(false);
        setPath(false);
        update(EventState.PRE, false);
        update(EventState.POST, false);
    }
}
