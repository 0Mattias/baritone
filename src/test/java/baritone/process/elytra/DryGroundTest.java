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
import org.junit.Test;

import java.util.List;
import java.util.function.Predicate;

import static org.junit.Assert.*;

public class DryGroundTest {

    // a closed room with its floor at y 60 and its ceiling at y 90
    private static Predicate<BlockPos> room(int minX, int maxX, int minZ, int maxZ) {
        return pos -> pos.getY() > 60 && pos.getY() < 90 && pos.getX() >= minX && pos.getX() <= maxX && pos.getZ() >= minZ && pos.getZ() <= maxZ;
    }

    private static List<BetterBlockPos> path(BlockPos from, Predicate<BlockPos> air, Predicate<BlockPos> hot) {
        final DryGround search = new DryGround(from, 0, air, hot);
        while (!search.advance(1_000_000)) {
            assertNull(search.getPath());
        }
        final List<BetterBlockPos> path = search.getPath();
        BlockPos last = from;
        for (BetterBlockPos pos : path) {
            // no more than 4 blocks at once, and all of the straight line there is air
            assertTrue("without a jump", pos.distSqr(last) <= 16);
            for (int i = 0; i <= 4; i++) {
                final int part = i;
                final BlockPos start = last;
                assertTrue("through air", air.test(new BlockPos(lerp(part, start.getX(), pos.x), lerp(part, start.getY(), pos.y), lerp(part, start.getZ(), pos.z))));
            }
            last = pos;
        }
        return path;
    }

    private static int lerp(int quarters, int from, int to) {
        return from + Math.floorDiv((to - from) * quarters, 4);
    }

    private static BetterBlockPos find(BlockPos from, Predicate<BlockPos> air, Predicate<BlockPos> hot) {
        final List<BetterBlockPos> path = path(from, air, hot);
        return path.isEmpty() ? null : path.get(path.size() - 1);
    }

    @Test
    public void staysAwayFromAPoolNextToIt() {
        // the cave of the recorded flights: a shaft with a pool right under the end of the path, and dry ground beside it
        final Predicate<BlockPos> hot = pos -> pos.getY() == 60 && pos.getZ() >= 0;
        final List<BetterBlockPos> path = path(new BlockPos(0, 80, 0), room(-4, 4, -20, 8), hot);
        assertFalse(path.isEmpty());
        final BetterBlockPos spot = path.get(path.size() - 1);
        assertTrue("" + spot, spot.z < -DryGround.MIN_RADIUS);
        assertTrue("without fireworks, or it's into the next wall", DryGround.canGlide(new BlockPos(0, 80, 0), path));
    }

    @Test
    public void comesDownRightHereIfItIsDry() {
        final BlockPos here = new BlockPos(0, 80, 0);
        final BetterBlockPos spot = find(here, room(-10, 10, -10, 10), pos -> false);
        assertNotNull(spot);
        assertTrue(spot.distSqr(here) <= 3);
    }

    @Test
    public void findsAnIslandInALavaSea() {
        // too far away for the search block by block
        final Predicate<BlockPos> island = pos -> pos.getX() >= 60 && pos.getX() <= 76 && Math.abs(pos.getZ()) <= 8;
        final BlockPos here = new BlockPos(0, 80, 0);
        final List<BetterBlockPos> path = path(here, room(-90, 90, -90, 90), pos -> pos.getY() == 60 && !island.test(pos));
        assertFalse(path.isEmpty());
        final BetterBlockPos spot = path.get(path.size() - 1);
        assertTrue(island.test(spot));
        assertFalse("that takes fireworks", DryGround.canGlide(here, path));
    }

    @Test
    public void thereIsNothingButLava() {
        assertNull(find(new BlockPos(0, 80, 0), room(-40, 40, -40, 40), pos -> pos.getY() == 60));
        // ground too small to be sure to hit it
        assertNull(find(new BlockPos(0, 80, 0), room(-40, 40, -40, 40), pos -> pos.getY() == 60 && (Math.abs(pos.getX()) > 2 || Math.abs(pos.getZ()) > 2)));
    }

    @Test
    public void theVoidIsNoGround() {
        assertNull(find(new BlockPos(0, 80, 0), pos -> pos.getY() < 90 && Math.abs(pos.getX()) < 10 && Math.abs(pos.getZ()) < 10, pos -> false));
    }

    @Test
    public void doesNotGoThroughWalls() {
        // dry ground next door, and lava here
        final Predicate<BlockPos> rooms = room(-8, 8, -8, 8).or(room(10, 30, -8, 8));
        assertNull(find(new BlockPos(0, 80, 0), rooms, pos -> pos.getY() == 60 && pos.getX() <= 9));
    }

    @Test
    public void doesNotGoThroughAThinWallRightNextToIt() {
        // the wall is one block thick and the player touches it, on each side in turn
        final Predicate<BlockPos> hot = pos -> pos.getY() == 60 && Math.abs(pos.getX()) <= 12 && Math.abs(pos.getZ()) <= 12;
        final Predicate<BlockPos> air = room(-12, 12, -12, 12).or(room(-40, 40, -40, 40).and(pos -> Math.abs(pos.getX()) > 13 || Math.abs(pos.getZ()) > 13));
        for (int i = -12; i <= 12; i += 6) {
            for (int y = 61; y < 90; y += 7) {
                assertNull(find(new BlockPos(12, y, i), air, hot));
                assertNull(find(new BlockPos(-12, y, i), air, hot));
                assertNull(find(new BlockPos(i, y, 12), air, hot));
                assertNull(find(new BlockPos(i, y, -12), air, hot));
            }
        }
    }

    @Test
    public void aGlideDoesNotClimbOverARidge() {
        // lava here, and dry ground behind a ridge that is only open right under the ceiling
        final Predicate<BlockPos> air = room(-20, 20, -10, 10).and(pos -> pos.getX() < 8 || pos.getX() > 9 || pos.getY() > 84);
        final Predicate<BlockPos> hot = pos -> pos.getY() == 60 && pos.getX() <= 9;
        final List<BetterBlockPos> path = path(new BlockPos(2, 74, 0), air, hot);
        assertFalse(path.isEmpty());
        assertTrue(path.get(path.size() - 1).x > 9);
        assertFalse(DryGround.canGlide(new BlockPos(2, 74, 0), path));
        assertTrue("past the ridge it can", DryGround.canGlide(path.get(path.size() - 1), path.subList(path.size() - 1, path.size())));
    }
}
