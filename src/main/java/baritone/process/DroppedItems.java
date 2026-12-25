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

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Items on the ground, for what goes and picks them up. Standing on one ends in nothing at all when it can't be picked up,
 * as the way there has been found and walked
 */
final class DroppedItems {

    // in ticks. what a player threw can't be picked up for two seconds, and a server can lag
    private static final int GIVE_UP_AFTER = 200;
    // the inventory and the item don't have to change in the same tick
    private static final int FULL_AFTER = 20;
    // an item is a quarter of a block wide. a little less than half of that, or it would lie on a wall that it leans against
    private static final List<Vec3> EDGES = Stream.of(-1, 0, 1).flatMap(x -> Stream.of(-1, 0, 1).map(z -> new Vec3(x * 0.12, 0, z * 0.12))).sorted(Comparator.comparingDouble(Vec3::lengthSqr)).toList();

    // how long we've been standing on it, by entity id. scans on other threads read it too
    private final Map<Integer, Integer> stoodOn = new ConcurrentHashMap<>();
    private int ticksFull;

    void clear() {
        stoodOn.clear();
        ticksFull = 0;
    }

    /**
     * Whether it's one that nobody can pick up, such as what a shop has on display
     */
    boolean givenUp(int id) {
        return stoodOn.getOrDefault(id, 0) >= GIVE_UP_AFTER;
    }

    void giveUp(int id) {
        stoodOn.put(id, GIVE_UP_AFTER);
    }

    /**
     * To be called in every tick, for an item that we want
     *
     * @param id    The item's entity id
     * @param lies  {@link #whereItLies}
     * @param feet  The player's feet
     * @param stack The item
     * @return Whether to say that the inventory is full, which happens once until there is room
     */
    boolean standsOnFull(int id, BlockPos lies, BlockPos feet, Inventory inventory, ItemStack stack) {
        int below = lies.getY() - feet.getY();
        if (lies.getX() != feet.getX() || lies.getZ() != feet.getZ() || below < 0 || below > 2) {
            return false;
        }
        if (hasRoomFor(inventory, stack)) {
            ticksFull = 0;
            stoodOn.merge(id, 1, Integer::sum);
            return false;
        }
        // without room every drop would be lost, so it isn't given up, and nothing else gets broken in the meantime
        return ++ticksFull == FULL_AFTER;
    }

    static boolean hasRoomFor(Inventory inventory, ItemStack stack) {
        return inventory.getNonEquipmentItems().stream().anyMatch(slot -> slot.isEmpty() || fits(slot, stack)) || fits(inventory.getItem(Inventory.SLOT_OFFHAND), stack);
    }

    private static boolean fits(ItemStack slot, ItemStack stack) {
        return slot.getCount() < slot.getMaxStackSize() && ItemStack.isSameItemSameComponents(slot, stack);
    }

    /**
     * Where the feet of a player are who stands where the item lies. The item's own block position isn't that: on a chest,
     * soul sand, farmland, a path or a slab it is the block that the item lies on, and the way into that is to break it.
     * And one that hangs over the edge of what it lies on is in the air beside that, where nobody can stand
     *
     * @param position The item's position
     * @return What {@link baritone.api.utils.IPlayerContext#playerFeet} says for a player at the same position
     */
    static BlockPos whereItLies(BlockGetter world, Vec3 position) {
        Vec3 middle = liesOn(world, position) ? position : EDGES.stream().map(position::add).filter(edge -> liesOn(world, edge)).findFirst().orElse(position);
        BlockPos pos = BlockPos.containing(middle.x, middle.y + 0.1251, middle.z);
        return world.getBlockState(pos).getBlock() instanceof SlabBlock ? pos.above() : pos;
    }

    private static boolean liesOn(BlockGetter world, Vec3 position) {
        BlockPos below = BlockPos.containing(position.x, position.y - 0.01, position.z);
        return !world.getBlockState(below).getCollisionShape(world, below).isEmpty();
    }
}
