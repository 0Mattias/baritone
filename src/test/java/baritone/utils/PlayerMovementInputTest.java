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
import baritone.api.utils.input.Input;
import net.minecraft.world.phys.Vec2;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class PlayerMovementInputTest {

    private static Vec2 move(Input... keys) {
        InputOverrideHandler handler = TestBaritone.with(new TestWorld()).getInputOverrideHandler();
        for (Input key : keys) {
            handler.setInputForceState(key, true);
        }
        PlayerMovementInput input = new PlayerMovementInput(handler);
        input.tick();
        return input.getMoveVector();
    }

    private static void assertMoves(double left, double forward, Input... keys) {
        Vec2 move = move(keys);
        assertEquals(left, move.x, 1e-6);
        assertEquals(forward, move.y, 1e-6);
    }

    @Test
    public void twoKeysAreAsFarAsOne() {
        double diagonal = Math.sqrt(0.5);
        assertMoves(0, 0);
        assertMoves(0, 0, Input.MOVE_FORWARD, Input.MOVE_BACK);
        assertMoves(0, 1, Input.MOVE_FORWARD, Input.SNEAK);
        assertMoves(-1, 0, Input.MOVE_RIGHT);
        assertMoves(diagonal, diagonal, Input.MOVE_FORWARD, Input.MOVE_LEFT, Input.SNEAK);
        assertMoves(-diagonal, -diagonal, Input.MOVE_BACK, Input.MOVE_RIGHT);
    }
}
