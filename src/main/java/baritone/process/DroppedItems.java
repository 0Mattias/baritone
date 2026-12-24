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
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.phys.Vec3;

/**
 * Items on the ground, for what goes and picks them up
 */
final class DroppedItems {

    /**
     * Where the feet of a player are who stands where the item lies. The item's own block position isn't that: on a chest,
     * soul sand, farmland, a path or a slab it is the block that the item lies on, and the way into that is to break it
     *
     * @param position The item's position
     * @return What {@link baritone.api.utils.IPlayerContext#playerFeet} says for a player at the same position
     */
    static BlockPos whereItLies(BlockGetter world, Vec3 position) {
        BlockPos pos = BlockPos.containing(position.x, position.y + 0.1251, position.z);
        return world.getBlockState(pos).getBlock() instanceof SlabBlock ? pos.above() : pos;
    }
}
