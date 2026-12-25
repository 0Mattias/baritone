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
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.junit.Test;

import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Items that lie on something lower than a whole block, whose own block position is the block under them. And items that
 * can't be picked up.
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
        assertTrue(pickup(Blocks.CARPET.white(), 0.0625).isInGoal(5, 64, 5));
    }

    private static final BlockPos FEET = new BlockPos(5, 64, 5);

    private static Inventory emptyInventory() {
        LocalPlayer player = TestBaritone.allocate(LocalPlayer.class);
        TestBaritone.giveInventory(player);
        return player.getInventory();
    }

    private static Inventory fullOf(ItemStack stack) {
        TestSettings.get();
        Inventory inventory = emptyInventory();
        for (int i = 0; i < 36; i++) {
            inventory.setItem(i, stack.copy());
        }
        return inventory;
    }

    @Test
    public void whatCannotBePickedUpIsLeftThere() {
        Inventory inventory = fullOf(ItemStack.EMPTY);
        DroppedItems drops = new DroppedItems();
        for (int i = 0; i < 100; i++) {
            assertFalse(drops.standsOnFull(1, FEET, FEET, inventory, new ItemStack(Items.DIAMOND)));
            drops.standsOnFull(2, FEET.north(), FEET, inventory, new ItemStack(Items.DIAMOND));
        }
        assertFalse("a server can take a while", drops.givenUp(1));
        for (int i = 0; i < 100; i++) {
            drops.standsOnFull(1, FEET, FEET, inventory, new ItemStack(Items.DIAMOND));
            drops.standsOnFull(2, FEET.north(), FEET, inventory, new ItemStack(Items.DIAMOND));
        }
        assertTrue("stands there for ever", drops.givenUp(1));
        assertFalse("never got there", drops.givenUp(2));
        drops.clear();
        assertFalse(drops.givenUp(1));
    }

    @Test
    public void overTheEdgeItStillLiesOnTheBlock() {
        TestWorld world = new TestWorld();
        world.set(5, 70, 5, Blocks.SOUL_SAND.defaultBlockState());
        double top = 70.875;
        BlockPos onIt = new BlockPos(5, 71, 5);
        for (double[] at : new double[][]{{5.5, 5.5}, {6.05, 5.5}, {4.95, 5.5}, {5.5, 6.1}, {5.5, 4.9}, {6.1, 6.1}}) {
            assertEquals("at " + at[0] + " " + at[1], onIt, DroppedItems.whereItLies(world.world(), new Vec3(at[0], top, at[1])));
        }
        assertEquals("falls past it", new BlockPos(6, 71, 5), DroppedItems.whereItLies(world.world(), new Vec3(6.125, top, 5.5)));
        assertEquals("in the air", new BlockPos(6, 72, 5), DroppedItems.whereItLies(world.world(), new Vec3(6.05, 72, 5.5)));
    }

    @Test
    public void aFullInventoryIsSaidOnceAndWaitedFor() {
        Inventory inventory = fullOf(new ItemStack(Items.COBBLESTONE, 64));
        DroppedItems drops = new DroppedItems();
        int said = 0;
        for (int i = 0; i < 1000; i++) {
            said += drops.standsOnFull(1, FEET, FEET, inventory, new ItemStack(Items.DIAMOND)) ? 1 : 0;
        }
        assertEquals(1, said);
        assertFalse("it'd go and break the next one for nothing", drops.givenUp(1));
    }

    @Test
    public void thereIsRoomOnAStackOfTheSame() {
        ItemStack diamond = new ItemStack(Items.DIAMOND);
        assertTrue(DroppedItems.hasRoomFor(fullOf(ItemStack.EMPTY), diamond));
        assertTrue(DroppedItems.hasRoomFor(fullOf(new ItemStack(Items.DIAMOND, 63)), diamond));
        assertFalse(DroppedItems.hasRoomFor(fullOf(new ItemStack(Items.DIAMOND, 64)), diamond));
        assertFalse(DroppedItems.hasRoomFor(fullOf(new ItemStack(Items.COBBLESTONE, 63)), diamond));
        Inventory inventory = fullOf(new ItemStack(Items.COBBLESTONE, 64));
        inventory.setItem(Inventory.SLOT_OFFHAND, new ItemStack(Items.DIAMOND, 63));
        assertTrue(DroppedItems.hasRoomFor(inventory, diamond));
        inventory.setItem(Inventory.SLOT_OFFHAND, ItemStack.EMPTY);
        assertFalse("nothing gets picked up into an empty off hand", DroppedItems.hasRoomFor(inventory, diamond));
    }
}
