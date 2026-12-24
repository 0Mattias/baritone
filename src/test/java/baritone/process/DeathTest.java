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
import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.Settings;
import baritone.api.pathing.goals.GoalXZ;
import baritone.api.process.IBaritoneProcess;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.BlockOptionalMeta;
import baritone.api.utils.IPlayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Whoever dies in the nether wakes up in the overworld, and the place that #goto was on the way to is somewhere else there
 */
public class DeathTest {

    /**
     * Never made with this constructor
     */
    private static final class TestPlayer extends LocalPlayer {

        private boolean dead;

        private TestPlayer() {
            super(null, null, null, null, null, false, false);
        }

        @Override
        public boolean isDeadOrDying() {
            return dead;
        }
    }

    private Settings settings;
    private Consumer<Component> logger;
    private int said;
    private ClientLevel world;
    private TestPlayer player;
    private Baritone baritone;

    @Before
    public void setUp() {
        settings = TestSettings.get();
        logger = settings.logger.value;
        settings.logger.value = message -> said++;
        settings.mineGoalUpdateInterval.value = 0;
        settings.doDeathWaypoints.value = false;
        // chat goes through Minecraft.execute, which does it right away on the thread of the game
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", Thread.currentThread());
        player = TestBaritone.allocate(TestPlayer.class);
        world = in(Level.NETHER);
        IPlayerContext ctx = TestBaritone.context((proxy, method, args) -> {
            switch (method.getName()) {
                case "player":
                    return player;
                case "world":
                    return world;
                case "playerFeet":
                    return new BetterBlockPos(0, 64, 0);
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        baritone = TestBaritone.with(ctx);
    }

    @After
    public void restore() {
        settings.logger.value = logger;
        settings.mineGoalUpdateInterval.reset();
        settings.doDeathWaypoints.reset();
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", null);
    }

    private static ClientLevel in(ResourceKey<Level> dimension) {
        ClientLevel world = TestBaritone.allocate(ClientLevel.class);
        TestBaritone.set(Level.class, world, "dimension", dimension);
        return world;
    }

    private void die() {
        player.dead = true;
        baritone.getGameEventHandler().onPlayerDeath();
    }

    private void wakeUp(ResourceKey<Level> dimension) {
        player.dead = false;
        world = in(dimension);
    }

    private CustomGoalProcess walking() {
        CustomGoalProcess process = new CustomGoalProcess(baritone);
        process.setGoalAndPath(new GoalXZ(1000, 0));
        process.onTick(false, true);
        assertTrue(process.isActive());
        return process;
    }

    private GetToBlockProcess lookingForAChest() {
        GetToBlockProcess process = new GetToBlockProcess(baritone);
        TestBaritone.set(GetToBlockProcess.class, process, "gettingTo", new BlockOptionalMeta(Blocks.CHEST));
        TestBaritone.set(GetToBlockProcess.class, process, "knownLocations", new ArrayList<BlockPos>());
        TestBaritone.set(GetToBlockProcess.class, process, "blacklist", new ArrayList<BlockPos>());
        TestBaritone.set(GetToBlockProcess.class, process, "start", new BetterBlockPos(0, 64, 0));
        TestBaritone.set(GetToBlockProcess.class, process, "dimension", Level.NETHER);
        return process;
    }

    private ExploreProcess exploring() {
        ExploreProcess process = new ExploreProcess(baritone);
        process.explore(0, 0);
        return process;
    }

    @Test
    public void endsWhatWasOnTheWaySomewhere() {
        for (IBaritoneProcess process : new IBaritoneProcess[]{walking(), lookingForAChest(), exploring()}) {
            world = in(Level.NETHER);
            die();
            wakeUp(Level.OVERWORLD);
            said = 0;
            process.onTick(false, true);
            assertFalse(process.getClass().getSimpleName(), process.isActive());
            assertEquals(1, said);
        }
    }

    @Test
    public void onTheDeathScreenNothingIsDecided() {
        CustomGoalProcess process = walking();
        die();
        for (int i = 0; i < 50; i++) {
            process.onTick(false, true);
            assertTrue(process.isActive());
        }
        wakeUp(Level.OVERWORLD);
        process.onTick(false, true);
        assertFalse(process.isActive());
    }

    @Test
    public void aBedInTheSameDimensionChangesNothing() {
        world = in(Level.OVERWORLD);
        CustomGoalProcess process = walking();
        die();
        process.onTick(false, true);
        wakeUp(Level.OVERWORLD);
        process.onTick(false, true);
        assertTrue(process.isActive());
        // and a portal long after that has nothing to do with the death
        world = in(Level.NETHER);
        process.onTick(false, true);
        assertTrue(process.isActive());
    }

    @Test
    public void portalsAreGoneThroughOnPurpose() {
        CustomGoalProcess process = walking();
        world = in(Level.OVERWORLD);
        process.onTick(false, true);
        assertTrue(process.isActive());
    }

    @Test
    public void whatIsAskedForAfterwardsBelongsHere() {
        CustomGoalProcess process = walking();
        die();
        wakeUp(Level.OVERWORLD);
        process.setGoalAndPath(new GoalXZ(50, 0));
        process.onTick(false, true);
        assertTrue(process.isActive());
    }
}
