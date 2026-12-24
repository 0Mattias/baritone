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

package baritone.process;

import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.TestWorld;
import baritone.api.pathing.goals.Goal;
import baritone.api.utils.IPlayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.junit.Test;

import java.util.stream.Stream;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Items that lie on something lower than a whole block. Their own block position is the block under them.
 */
public class DroppedItemsTest {

    /**
     * Never made with this constructor
     */
    private static final class Drop extends ItemEntity {

        private Drop() {
            super(null, null);
        }

        @Override
        public ItemStack getItem() {
            return new ItemStack(Items.DIAMOND);
        }
    }

    // where #pickup goes for a diamond that lies on the block at 5 64 5, which is this high
    private static Goal pickup(Block block, double height) {
        TestSettings.get();
        TestWorld world = new TestWorld();
        world.standAt(8.5, 64, 8.5);
        world.set(5, 64, 5, block.defaultBlockState());
        Drop drop = TestBaritone.allocate(Drop.class);
        drop.setId(5);
        TestBaritone.set(Entity.class, drop, "position", new Vec3(5.5, 64 + height, 5.5));
        TestBaritone.set(Entity.class, drop, "blockPosition", BlockPos.containing(5.5, 64 + height, 5.5));
        IPlayerContext ctx = TestBaritone.context((proxy, method, args) ->
                method.getName().equals("entitiesStream") ? Stream.of(drop) : method.invoke(world, args));
        FollowProcess process = new FollowProcess(TestBaritone.with(ctx));
        process.pickup(stack -> true);
        return process.onTick(false, true).goal;
    }

    private static void staysWhole(Block block, double height) {
        Goal goal = pickup(block, height);
        assertFalse("digs out the " + block, goal.isInGoal(5, 64, 5));
        assertTrue("doesn't stand on the " + block, goal.isInGoal(5, 65, 5));
    }

    @Test
    public void whatTheyLieOnIsNotDugOut() {
        staysWhole(Blocks.CHEST, 0.875);
        staysWhole(Blocks.SOUL_SAND, 0.875);
        staysWhole(Blocks.MUD, 0.875);
        staysWhole(Blocks.FARMLAND, 0.9375);
        staysWhole(Blocks.DIRT_PATH, 0.9375);
        staysWhole(Blocks.STONE_SLAB, 0.5);
        staysWhole(Blocks.STONE, 1);
    }

    @Test
    public void carpetsAreWalkedInto() {
        assertTrue(pickup(Blocks.WHITE_CARPET, 0.0625).isInGoal(5, 64, 5));
    }
}
