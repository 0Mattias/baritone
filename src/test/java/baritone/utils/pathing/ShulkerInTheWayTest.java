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

package baritone.utils.pathing;

import baritone.TestBaritone;
import baritone.TestWorld;
import baritone.api.utils.BetterBlockPos;
import baritone.pathing.movement.MadeUpWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Shulker;
import net.minecraft.world.entity.monster.zombie.Zombie;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * A closed shulker is as solid as a block. We can't walk through it, and pushing doesn't help.
 */
public class ShulkerInTheWayTest {

    private static Favoring favoring(Class<? extends Entity> type) {
        TestWorld world = new TestWorld();
        Entity entity = TestBaritone.allocate(type);
        TestBaritone.set(Entity.class, entity, "blockPosition", new BlockPos(5, 61, 5));
        world.add(entity);
        return new Favoring(world, null, new MadeUpWorld().context());
    }

    private static double at(Favoring favoring, int x, int y, int z) {
        return favoring.calculate(BetterBlockPos.longHash(x, y, z));
    }

    @Test
    public void goesRoundIt() {
        Favoring favoring = favoring(Shulker.class);
        assertTrue(at(favoring, 5, 61, 5) > 10);
        assertTrue("with the head", at(favoring, 5, 60, 5) > 10);
        // over it, and past it
        assertEquals(1, at(favoring, 5, 62, 5), 0);
        assertEquals(1, at(favoring, 5, 61, 4), 0);
        assertEquals(1, at(favoring, 6, 61, 5), 0);
    }

    @Test
    public void othersGetPushedAside() {
        assertTrue(favoring(Zombie.class).isEmpty());
    }
}
