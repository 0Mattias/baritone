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

import baritone.api.BaritoneAPI;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;

/**
 * A game that nobody looks at doesn't have to draw the world. That is most of what a bot costs
 */
public final class NoPicture {

    public static final int FRAMES_PER_SECOND = 30; // a tick is 50 ms, and one can only come with a frame

    private NoPicture() {}

    public static boolean isOn() {
        if (BaritoneAPI.getSettings().renderWorld.value) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        // the screen that is there while we join goes away only once the land around us has been drawn
        return mc.level != null && mc.getOverlay() == null
                && (mc.screen == null || mc.screen instanceof ChatScreen || mc.screen instanceof AbstractContainerScreen);
    }
}
