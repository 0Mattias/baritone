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
import baritone.TestWorld;
import java.util.ArrayDeque;
import java.util.Deque;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class NoPictureTest {

    /**
     * Each chunk that comes puts its light into a queue, and nothing but the drawing of the world empties that
     */
    @Test
    public void lightOfNewChunksDoesNotPileUp() {
        ClientLevel level = (ClientLevel) new TestWorld().world();
        Deque<Runnable> waiting = new ArrayDeque<>();
        TestBaritone.set(ClientLevel.class, level, "lightUpdateQueue", waiting);
        TestBaritone.set(ClientChunkCache.class, level.getChunkSource(), "lightEngine", LevelLightEngine.EMPTY);
        Minecraft.getInstance().level = level;
        try {
            for (int frame = 0; frame < 3000; frame++) {
                level.queueLightUpdate(() -> {});
                try {
                    NoPicture.leaveOutTheWorld();
                } catch (IllegalStateException | LinkageError noGraphics) {
                    // there's no screen to clear in a test
                }
            }
            assertEquals(0, waiting.size());
        } finally {
            Minecraft.getInstance().level = null;
        }
    }
}
