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

package baritone.utils.schematic.format.defaults;

import baritone.utils.schematic.StaticSchematic;
import com.mojang.serialization.Dynamic;
import net.minecraft.SharedConstants;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.datafix.fixes.BlockStateData;
import net.minecraft.util.datafix.fixes.ItemIdFix;
import net.minecraft.util.datafix.fixes.References;
import net.minecraft.world.level.block.AirBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.SnowyDirtBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.StairsShape;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * @author Brady
 * @since 12/27/2019
 */
public final class MCEditSchematic extends StaticSchematic {

    /**
     * The data version of the snapshot that got rid of block ids, and that the names in {@link BlockStateData} are from
     */
    private static final int FLATTENING = 1451;

    public MCEditSchematic(CompoundTag schematic) {
        String type = schematic.getString("Materials").orElseThrow();
        if (!type.equals("Alpha")) {
            throw new IllegalStateException("bad schematic " + type);
        }
        this.x = schematic.getInt("Width").orElse(0);
        this.y = schematic.getInt("Height").orElse(0);
        this.z = schematic.getInt("Length").orElse(0);
        byte[] blocks = schematic.getByteArray("Blocks").orElseThrow();
        byte[] metadata = schematic.getByteArray("Data").orElse(new byte[0]);

        byte[] additional = null;
        if (schematic.contains("AddBlocks")) {
            byte[] addBlocks = schematic.getByteArray("AddBlocks").orElseThrow();
            additional = new byte[addBlocks.length * 2];
            for (int i = 0; i < addBlocks.length; i++) {
                additional[i * 2 + 0] = (byte) ((addBlocks[i] >> 4) & 0xF); // lower nibble
                additional[i * 2 + 1] = (byte) ((addBlocks[i] >> 0) & 0xF); // upper nibble
            }
        }
        this.states = new BlockState[this.x][this.z][this.y];
        Map<Integer, Optional<BlockState>> upgraded = new HashMap<>();
        Map<String, Integer> unknown = new TreeMap<>();
        for (int y = 0; y < this.y; y++) {
            for (int z = 0; z < this.z; z++) {
                for (int x = 0; x < this.x; x++) {
                    int blockInd = (y * this.z + z) * this.x + x;

                    int blockID = blocks[blockInd] & 0xFF;
                    if (additional != null) {
                        // additional is 0 through 15 inclusive since it's & 0xF above
                        blockID |= additional[blockInd] << 8;
                    }
                    int meta = blockInd < metadata.length ? metadata[blockInd] & 0xF : 0;
                    Optional<BlockState> state = upgraded.computeIfAbsent(blockID << 4 | meta, key -> upgrade(key >> 4, key & 0xF));
                    this.states[x][z][y] = state.orElse(null);
                    if (!state.isPresent()) {
                        unknown.merge(oldName(blockID), 1, Integer::sum);
                    }
                }
            }
        }
        logUnknown(unknown);
        for (int x = 0; x < this.x; x++) {
            for (int z = 0; z < this.z; z++) {
                for (int y = 0; y < this.y; y++) {
                    fitToNeighbours(x, y, z);
                }
            }
        }
    }

    /**
     * What the game makes of a block in a world as old as the file, or nothing if it doesn't know either
     */
    private static Optional<BlockState> upgrade(int id, int meta) {
        if (id > 0xFF) {
            return Optional.empty(); // from a mod
        }
        Dynamic<?> state = DataFixers.getDataFixer().update(References.BLOCK_STATE, BlockStateData.getTag(id << 4 | meta),
                FLATTENING, SharedConstants.getCurrentVersion().getDataVersion().getVersion());
        // it answers with air for an id that never was, and with a name that isn't one for skulls and banners, where
        // the id alone doesn't say which kind it is
        ResourceLocation name = ResourceLocation.tryParse(state.get("Name").asString(""));
        if (name == null || !BuiltInRegistries.BLOCK.get(name).isPresent()) {
            return Optional.empty();
        }
        BlockState upgraded = NbtUtils.readBlockState(BuiltInRegistries.BLOCK, (CompoundTag) state.convert(NbtOps.INSTANCE).getValue());
        return id != 0 && upgraded.getBlock() instanceof AirBlock ? Optional.empty() : Optional.of(upgraded);
    }

    private static String oldName(int id) {
        String name = id > 0xFF ? "minecraft:air" : ItemIdFix.getItem(id);
        return name.equals("minecraft:air") ? "block id " + id : name;
    }

    /**
     * Some of a block's state isn't in its id and data, as it follows from the blocks next to it. Without it the builder
     * would want a state that the block never has once it is placed, and break it again
     */
    private void fitToNeighbours(int x, int y, int z) {
        BlockState state = this.states[x][z][y];
        if (state == null) {
            return;
        }
        BlockState above = at(x, y + 1, z);
        BlockState below = at(x, y - 1, z);
        if (state.getBlock() instanceof DoorBlock) {
            // each half has one half of it
            BlockState other = state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER ? above : below;
            if (other.getBlock() == state.getBlock() && other.getValue(DoorBlock.HALF) != state.getValue(DoorBlock.HALF)) {
                BlockState lower = other == below ? below : state;
                BlockState upper = other == below ? state : above;
                state = state.setValue(DoorBlock.FACING, lower.getValue(DoorBlock.FACING))
                        .setValue(DoorBlock.OPEN, lower.getValue(DoorBlock.OPEN))
                        .setValue(DoorBlock.HINGE, upper.getValue(DoorBlock.HINGE))
                        .setValue(DoorBlock.POWERED, upper.getValue(DoorBlock.POWERED));
            }
        } else if (state.getBlock() instanceof DoublePlantBlock) {
            // the upper half doesn't know which plant it is
            if (state.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.UPPER && below.getBlock() instanceof DoublePlantBlock) {
                state = below.setValue(DoublePlantBlock.HALF, DoubleBlockHalf.UPPER);
            }
        } else if (state.getBlock() instanceof StairBlock) {
            state = state.setValue(StairBlock.SHAPE, stairsShape(state, x, y, z));
        } else if (state.getBlock() instanceof SnowyDirtBlock) {
            state = state.setValue(SnowyDirtBlock.SNOWY, above.getBlock() == Blocks.SNOW || above.getBlock() == Blocks.SNOW_BLOCK);
        }
        this.states[x][z][y] = state;
    }

    /**
     * Same as in {@link StairBlock}, which only does it for a world
     */
    private StairsShape stairsShape(BlockState stairs, int x, int y, int z) {
        Direction facing = stairs.getValue(StairBlock.FACING);
        BlockState behind = at(x + facing.getStepX(), y, z + facing.getStepZ());
        if (areCorner(stairs, behind) && !continues(stairs, behind.getValue(StairBlock.FACING).getOpposite(), x, y, z)) {
            return behind.getValue(StairBlock.FACING) == facing.getCounterClockWise() ? StairsShape.OUTER_LEFT : StairsShape.OUTER_RIGHT;
        }
        BlockState inFront = at(x - facing.getStepX(), y, z - facing.getStepZ());
        if (areCorner(stairs, inFront) && !continues(stairs, inFront.getValue(StairBlock.FACING), x, y, z)) {
            return inFront.getValue(StairBlock.FACING) == facing.getCounterClockWise() ? StairsShape.INNER_LEFT : StairsShape.INNER_RIGHT;
        }
        return StairsShape.STRAIGHT;
    }

    private static boolean areCorner(BlockState stairs, BlockState other) {
        return other.getBlock() instanceof StairBlock
                && other.getValue(StairBlock.HALF) == stairs.getValue(StairBlock.HALF)
                && other.getValue(StairBlock.FACING).getAxis() != stairs.getValue(StairBlock.FACING).getAxis();
    }

    private boolean continues(BlockState stairs, Direction side, int x, int y, int z) {
        BlockState next = at(x + side.getStepX(), y, z + side.getStepZ());
        return next.getBlock() instanceof StairBlock
                && next.getValue(StairBlock.HALF) == stairs.getValue(StairBlock.HALF)
                && next.getValue(StairBlock.FACING) == stairs.getValue(StairBlock.FACING);
    }

    private BlockState at(int x, int y, int z) {
        return this.inSchematic(x, y, z, null) ? this.states[x][z][y] : Blocks.AIR.defaultBlockState();
    }
}
