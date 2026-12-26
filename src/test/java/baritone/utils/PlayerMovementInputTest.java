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
import baritone.api.utils.input.Input;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Options;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.world.phys.Vec2;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class PlayerMovementInputTest {

    private static final String[] KEYS = {"keyUp", "keyDown", "keyLeft", "keyRight", "keyJump", "keyShift", "keySprint"};
    private static final Input[] INPUTS = {Input.MOVE_FORWARD, Input.MOVE_BACK, Input.MOVE_LEFT, Input.MOVE_RIGHT, Input.JUMP, Input.SNEAK, Input.SPRINT};

    /**
     * Whatever we press has to move the player just like the same keys on the keyboard do
     */
    @Test
    public void movesLikeTheKeyboard() {
        InputOverrideHandler handler = new InputOverrideHandler(TestBaritone.with(TestBaritone.context((proxy, method, args) -> {
            throw new UnsupportedOperationException(method.getName());
        })));
        Options options = TestBaritone.allocate(Options.class);
        KeyMapping[] keys = new KeyMapping[KEYS.length];
        for (int i = 0; i < keys.length; i++) {
            keys[i] = TestBaritone.allocate(KeyMapping.class);
            TestBaritone.set(Options.class, options, KEYS[i], keys[i]);
        }
        KeyboardInput keyboard = new KeyboardInput(options);
        PlayerMovementInput ours = new PlayerMovementInput(handler);
        for (int pressed = 0; pressed < 1 << keys.length; pressed++) {
            for (int i = 0; i < keys.length; i++) {
                boolean down = (pressed >> i & 1) != 0;
                TestBaritone.set(KeyMapping.class, keys[i], "isDown", down);
                handler.setInputForceState(INPUTS[i], down);
            }
            keyboard.tick();
            ours.tick();
            Vec2 theirs = keyboard.getMoveVector();
            assertEquals(keyboard.keyPresses, ours.keyPresses);
            assertEquals(keyboard.keyPresses.toString(), theirs.x, ours.getMoveVector().x, 1e-6);
            assertEquals(keyboard.keyPresses.toString(), theirs.y, ours.getMoveVector().y, 1e-6);
        }
    }
}
