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

package baritone.pathing.calc;

import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.utils.BetterBlockPos;
import baritone.pathing.movement.CalculationContext;
import baritone.pathing.movement.MadeUpWorld;
import baritone.utils.pathing.Favoring;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.BeforeClass;
import org.junit.Test;

import static baritone.pathing.movement.MadeUpWorld.FLOOR;
import static org.junit.Assert.assertEquals;

/**
 * Up onto a wall to the east. Out of a cobweb there's no jumping, it has to be broken first, and that takes longer than
 * walking out of it on the level.
 */
public class StartInCobwebTest {

    @BeforeClass
    public static void setUp() {
        TestSettings.get(); // before anything of the game is touched
    }

    private static BetterBlockPos firstStep(Block in) {
        MadeUpWorld world = new MadeUpWorld().with(0, FLOOR + 1, 0, in).with(0, FLOOR + 2, 0, in);
        for (int x = 1; x <= 4; x++) {
            world.with(x, FLOOR + 1, 0, Blocks.STONE);
        }
        CalculationContext context = world.context(TestBaritone.with(TestBaritone.context((proxy, method, args) -> {
            throw new UnsupportedOperationException(method.getName());
        })));
        BetterBlockPos start = new BetterBlockPos(0, FLOOR + 1, 0);
        IPath path = new AStarPathFinder(start, start.x, start.y, start.z, new GoalBlock(4, FLOOR + 2, 0), new Favoring((IPath) null, context), context)
                .calculate(5_000, 5_000).getPath().get();
        return path.positions().get(1);
    }

    @Test
    public void walksOutBeforeItGoesUp() {
        assertEquals("nothing there", FLOOR + 2, firstStep(Blocks.AIR).y);
        assertEquals("a cobweb", FLOOR + 1, firstStep(Blocks.COBWEB).y);
    }
}
