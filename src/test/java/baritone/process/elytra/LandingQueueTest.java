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

import java.util.Comparator;
import java.util.PriorityQueue;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * It has to hand out everything in the same order as the queue of objects that the landing search had before, or it finds
 * another spot out of two that are equally near.
 */
public class LandingQueueTest {

    @Test
    public void sameOrderAsAPriorityQueue() {
        for (int seed = 0; seed < 200; seed++) {
            Random random = new Random(seed);
            int middleX = random.nextInt(1000) - 500;
            int middleZ = random.nextInt(1000) - 500;
            int spread = 1 + random.nextInt(30); // with few places there are many that are equally near
            PriorityQueue<BetterBlockPos> expected = new PriorityQueue<>(Comparator.<BetterBlockPos>comparingInt(pos -> (pos.x - middleX) * (pos.x - middleX) + (pos.z - middleZ) * (pos.z - middleZ)).thenComparingInt(pos -> -pos.y));
            LandingQueue queue = new LandingQueue(middleX, middleZ);
            for (int i = 0; i < 5000; i++) {
                if (random.nextInt(5) < 3) {
                    int x = middleX + random.nextInt(2 * spread) - spread;
                    int y = random.nextInt(384) - 64;
                    int z = middleZ + random.nextInt(2 * spread) - spread;
                    expected.add(new BetterBlockPos(x, y, z));
                    queue.add(x, y, z);
                } else if (!expected.isEmpty()) {
                    same(expected, queue);
                }
                assertEquals(expected.isEmpty(), queue.isEmpty());
            }
            while (!expected.isEmpty()) {
                same(expected, queue);
            }
            assertTrue(queue.isEmpty());
        }
    }

    private static void same(PriorityQueue<BetterBlockPos> expected, LandingQueue queue) {
        BetterBlockPos pos = expected.poll();
        assertEquals(BlockPos.asLong(pos.x, pos.y, pos.z), queue.poll());
    }
}
