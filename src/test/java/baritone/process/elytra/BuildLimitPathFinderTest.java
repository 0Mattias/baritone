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
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The way up above the build limit, under an open sky.
 */
public class BuildLimitPathFinderTest {

    private ElytraTestGame game;
    private NetherPathfinderContext terrain;
    private BuildLimitPathFinder finder;

    @Before
    public void setUp() {
        game = new ElytraTestGame(Level.OVERWORLD, BuiltinDimensionTypes.OVERWORLD);
        terrain = new NetherPathfinderContext(1, null, game.world());
        finder = new BuildLimitPathFinder(game, terrain) {
            @Override
            public boolean isSkyClear(ChunkPos pos, int y) {
                return true;
            }
        };
    }

    @After
    public void tearDown() {
        terrain.destroy();
        game.close();
    }

    private void staysBetween(BlockPos from, BlockPos to) throws Exception {
        List<BetterBlockPos> path = game.await(finder.pathFindAsync(from, to)).collect();
        for (BetterBlockPos node : path) {
            assertTrue(node + " is on no way from " + from + " to " + to,
                    Math.abs(node.x - from.getX()) < 32 + Math.abs(to.getX() - from.getX()) && Math.abs(node.z - from.getZ()) < 32 + Math.abs(to.getZ() - from.getZ()));
        }
        BetterBlockPos last = path.get(path.size() - 1);
        assertEquals(to.getX(), last.x);
        assertEquals(to.getZ(), last.z);
    }

    @Test
    public void straightUp() throws Exception {
        staysBetween(new BlockPos(100000, 70, -50000), new BlockPos(100000, 400, -50000));
        staysBetween(new BlockPos(-1000, 70, 1000), new BlockPos(-1000, 400, 1000));
    }

    @Test
    public void upAndAway() throws Exception {
        staysBetween(new BlockPos(100000, 70, -50000), new BlockPos(100001, 400, -50000));
        staysBetween(new BlockPos(100000, 70, -50000), new BlockPos(100300, 400, -50200));
    }

    // up there everything is open, so there is nothing to stop for
    @Test
    public void allTheWayToAGoalUpThere() throws Exception {
        staysBetween(new BlockPos(0, 70, 0), new BlockPos(3000, 400, 100));
    }

    // it stops at elytraLongDistanceThreshold from a goal down here, and what is left is another search
    @Test
    public void theFirstPieceOfALongWayIsNotAllOfIt() throws Exception {
        UnpackedSegment piece = game.await(finder.pathFindAsync(new BlockPos(590, 140, 0), new BlockPos(4, 64, 6)));
        assertFalse(piece.isFinished());
        List<BetterBlockPos> path = piece.collect();
        assertTrue("" + path, path.get(path.size() - 1).x > 400);
    }
}
