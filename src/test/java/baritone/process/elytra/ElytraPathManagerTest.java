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

package baritone.process.elytra;

import baritone.api.utils.BetterBlockPos;
import baritone.process.ElytraProcess;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.phys.Vec3;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.concurrent.CompletionException;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * The path of an elytra flight, in a nether of which the bottom is rock and the rest is air.
 */
public class ElytraPathManagerTest {

    private static final int GROUND = 67; // the lowest block of air

    private ElytraTestGame game;
    private ElytraProcess process;
    private NetherPathfinderContext terrain;
    private ElytraBehavior flight;

    @Before
    public void setUp() {
        game = new ElytraTestGame(Level.NETHER, BuiltinDimensionTypes.NETHER);
        process = (ElytraProcess) ElytraProcess.create(game.baritone);
        process.state = ElytraProcess.State.START_FLYING;
        terrain = new NetherPathfinderContext(1, null, game.world());
        flight = new ElytraBehavior(game.baritone, process, terrain, new BlockPos(100, 80, 8), false);
    }

    @After
    public void tearDown() {
        flight.destroy();
        terrain.destroy();
        game.close();
    }

    // every chunk from the player to the goal
    private void loadChunks() {
        for (int x = -4; x < 12; x++) {
            for (int z = -5; z < 6; z++) {
                terrain.context.insertChunk(x, z, ElytraTestGame.ground(GROUND));
            }
        }
    }

    private boolean nearestIsInRock() {
        BetterBlockPos nearest = flight.pathManager.getPath().get(flight.pathManager.getNear());
        return nearest.y < GROUND;
    }

    @Test
    public void aPathThatStartsInTheGroundIsMended() throws Exception {
        // #elytra asks for the path before the chunks around the player are packed, so it goes by air everywhere. it
        // starts at the middle of the cube of 4 blocks that the feet are in, which here is the block below the feet
        game.standAt(new Vec3(8.5, GROUND, 8.5));
        game.await(flight.pathManager.pathToDestination());
        loadChunks();
        flight.pathManager.updatePlayerNear();
        assertTrue("it has to start in the ground for this", nearestIsInRock());

        for (long end = System.nanoTime() + 10_000_000_000L; nearestIsInRock() && System.nanoTime() < end; Thread.sleep(5)) {
            flight.pathManager.tick();
            game.runQueue();
        }
        flight.pathManager.updatePlayerNear();
        assertFalse("still starts in the ground: " + flight.pathManager.getPath(), nearestIsInRock());
        assertTrue("still leads to the goal", flight.pathManager.getPath().getLast().x > 90);
    }

    @Test
    public void theWalkToTheJumpKeepsThePathFromTheJump() throws Exception {
        // that path starts halfway down the fall, and one from here would start behind the player when they get there
        game.standAt(new Vec3(8.5, GROUND, 8.5));
        game.await(flight.pathManager.pathToDestination());
        loadChunks();
        process.state = ElytraProcess.State.GET_TO_JUMP;
        NetherPath path = flight.pathManager.getPath();
        for (int i = 0; i < 20; i++) {
            flight.pathManager.tick();
            Thread.sleep(5);
            game.runQueue();
        }
        assertTrue(path == flight.pathManager.getPath());
    }

    @Test
    public void aFirstSearchThatFoundNothingIsRepeatedInFlight() throws Exception {
        game.standAt(new Vec3(9.5, 64, 9.5));
        ElytraTestGame.closeIn(terrain, new BlockPos(9, 64, 9));
        CompletionException failed = null;
        try {
            game.await(flight.pathManager.pathToDestination());
        } catch (CompletionException e) {
            failed = e;
        }
        assertNotNull("there is no way out", failed);
        assertTrue("" + failed, failed.getCause() instanceof PathCalculationException);

        // out in the open, and jumping off
        loadChunks();
        game.standAt(new Vec3(9.5, 90, 9.5));
        flight.onTick();
        assertTrue("nothing to do on the ground yet", flight.pathManager.getPath().isEmpty());
        game.player.gliding = true;
        for (long end = System.nanoTime() + 10_000_000_000L; flight.pathManager.getPath().isEmpty() && System.nanoTime() < end; Thread.sleep(5)) {
            flight.onTick();
            game.runQueue();
        }
        assertFalse("glides without a path", flight.pathManager.getPath().isEmpty());
    }
}
