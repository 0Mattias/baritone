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
import baritone.api.utils.BetterBlockPos;
import baritone.process.elytra.ElytraBehavior;
import baritone.process.elytra.ElytraTestGame;
import baritone.process.elytra.NetherPathfinderContext;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.phys.Vec3;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * elytraAutoJump looks for the path to fly before it walks off the edge, and waits for it.
 */
public class ElytraTakeoffTest {

    /**
     * Never made with this constructor. None is loaded
     */
    private static final class NoChunks extends ClientChunkCache {

        private NoChunks() {
            super(null, 0);
        }

        @Override
        public LevelChunk getChunk(int x, int z, ChunkStatus status, boolean load) {
            return null;
        }
    }

    private ElytraTestGame game;
    private ElytraProcess process;

    @Before
    public void setUp() {
        game = new ElytraTestGame(Level.OVERWORLD, BuiltinDimensionTypes.OVERWORLD);
        game.standAt(new Vec3(8.5, 100, 8.5));
        process = (ElytraProcess) ElytraProcess.create(game.baritone);
    }

    @After
    public void tearDown() {
        process.onLostControl();
        game.close();
    }

    private ElytraBehavior flyTo(int x, int y, int z) {
        NetherPathfinderContext terrain = terrain();
        if (terrain == null) {
            terrain = new NetherPathfinderContext(1, null, game.world());
            TestBaritone.set(ElytraProcess.class, process, "npfContext", terrain);
        }
        ElytraBehavior flight = new ElytraBehavior(game.baritone, process, terrain, new BlockPos(x, y, z), false);
        TestBaritone.set(ElytraProcess.class, process, "behavior", flight);
        return flight;
    }

    private NetherPathfinderContext terrain() {
        return (NetherPathfinderContext) TestBaritone.get(ElytraProcess.class, process, "npfContext");
    }

    // rock all around the jump, so there is no way to the goal
    private void closeIn() {
        ElytraTestGame.closeIn(terrain(), new BlockPos(8, 90, 8));
    }

    // the search needs the lock, so it can't be over before this returns
    private void waitForTakeoffPath() {
        terrain().writeLock.lock();
        try {
            process.waitForTakeoffPath(new BetterBlockPos(8, 90, 8));
            assertEquals(ElytraProcess.State.PAUSE, process.state);
        } finally {
            terrain().writeLock.unlock();
        }
    }

    private void waitForTheSearch() throws InterruptedException {
        for (long end = System.nanoTime() + 30_000_000_000L; !game.hasQueued() && process.isActive(); Thread.sleep(1)) {
            assertTrue("the search never ended", System.nanoTime() < end);
        }
        Thread.sleep(50); // and time for it to do something it shouldn't
    }

    @Test
    public void aPathThatIsThereAtOnce() {
        // far away and up above the build limit there is nothing to search, it's a straight line
        flyTo(3000, 64, 8);
        process.waitForTakeoffPath(new BetterBlockPos(8, 330, 8));
        assertFalse(process.getPath().isEmpty());
        assertEquals(ElytraProcess.State.GET_TO_JUMP, process.state);
    }

    @Test
    public void aPathThatTakesASearch() throws Exception {
        flyTo(200, 80, 8);
        waitForTakeoffPath();
        waitForTheSearch();
        game.runQueue();
        assertFalse(process.getPath().isEmpty());
        assertEquals(ElytraProcess.State.GET_TO_JUMP, process.state);
    }

    @Test
    public void thePathIsFoundInTheAir() throws Exception {
        flyTo(200, 80, 8);
        waitForTakeoffPath();
        waitForTheSearch();
        process.state = ElytraProcess.State.FLYING; // jumped by hand meanwhile
        game.runQueue();
        assertFalse(process.getPath().isEmpty());
        assertEquals(ElytraProcess.State.FLYING, process.state);
    }

    @Test
    public void aFailedSearchEndsItOnTheThreadOfTheGame() throws Exception {
        flyTo(200, 80, 8);
        closeIn();
        waitForTakeoffPath();
        waitForTheSearch();
        assertTrue("another thread took the flight away in the middle of a tick", process.isActive());
        game.runQueue();
        assertFalse(process.isActive());
    }

    @Test
    public void theSearchOfAnOlderFlight() throws Exception {
        flyTo(200, 80, 8);
        closeIn();
        waitForTakeoffPath();
        ElytraBehavior second = flyTo(200, 80, 8); // another #elytra before it's done
        waitForTheSearch();
        process.state = ElytraProcess.State.LOCATE_JUMP;
        game.runQueue();
        assertSame("the first one's failure ended the second", second, TestBaritone.get(ElytraProcess.class, process, "behavior"));
        assertEquals(ElytraProcess.State.LOCATE_JUMP, process.state);
    }

    /**
     * It doesn't look for another way out of the water, and ends on dry ground. A new #elytra wants to fly from there
     */
    @Test
    public void aNewFlightLooksForAJumpAgain() {
        TestBaritone.set(Entity.class, game.player, "level", game.world());
        TestBaritone.set(ClientLevel.class, game.world(), "chunkSource", TestBaritone.allocate(NoChunks.class));
        flyTo(200, 80, 8);
        TestBaritone.set(ElytraProcess.class, process, "noJumpFromWater", true);
        process.pathTo(new BlockPos(-200, 80, 8));
        assertTrue(process.isActive());
        assertEquals("it would end as soon as it's out of the water", false, TestBaritone.get(ElytraProcess.class, process, "noJumpFromWater"));
    }
}
