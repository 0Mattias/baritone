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

package baritone.cache;

import baritone.api.utils.BlockUtils;
import baritone.pathing.movement.MovementHelper;
import baritone.utils.accessor.IPalettedContainer;
import baritone.utils.accessor.IPalettedContainer.IData;
import baritone.utils.pathing.PathingBlockType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.AirBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.FlowerBlock;
import net.minecraft.world.level.block.TallGrassBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.GlobalPalette;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.function.IntFunction;

import static baritone.utils.BlockStateInterface.getFromChunk;

/**
 * @author Brady
 * @since 8/3/2018
 */
public final class ChunkPacker {

    private ChunkPacker() {}

    public static CachedChunk pack(LevelChunk chunk) {
        // getMinY goes through the level and a Holder every time, and we used to ask for it twice per block
        return pack(chunk.getSections(), chunk.getLevel().dimensionType().height(), chunk.getMinY(), chunk.getPos(), chunk.getLevel());
    }

    /**
     * @param level The level that the chunk is in, which is only asked about water at the edge of the chunk
     */
    static CachedChunk pack(LevelChunkSection[] chunkInternalStorageArray, int height, int minY, ChunkPos pos, BlockGetter level) {
        return pack(chunkInternalStorageArray, height, minY, pos, level, ChunkPacker::numbers);
    }

    static CachedChunk pack(LevelChunkSection[] chunkInternalStorageArray, int height, int minY, ChunkPos pos, BlockGetter level, Numbers numbers) {
        //long start = System.nanoTime() / 1000000L;

        Map<String, List<BlockPos>> specialBlocks = new HashMap<>();
        // the words of the BitSet. two BitSet.set per block took about as long as getting the blocks out of the chunk
        long[] words = new long[CachedChunk.size(height) >> 6];
        // everything we want to know about a block only depends on its state, except for water which looks at
        // what's next to it, and magma which looks at a setting. so work it out once per state, not again for every
        // one of the ~37k blocks of a chunk
        // blocks also come in runs of one state (stone, deepslate, the air of a cave), so most of them don't
        // even need looking up
        Packed[] seen = new Packed[256];
        Packed last = null;
        int[] ids = new int[4096];
        try {
            for (int y0 = 0; y0 < height / 16; y0++) {
                LevelChunkSection extendedblockstorage = chunkInternalStorageArray[y0];
                if (extendedblockstorage == null || extendedblockstorage.hasOnlyAir()) {
                    // any 16x16x16 area that's all air can be skipped entirely
                    // for example, in an ocean biome, with air from y=64 to y=320
                    // the first few sections are full and everything above is air

                    // since the index into the bitset is calculated from the x y and z
                    // and doesn't function as an append, we can entirely skip the scanning
                    // since a bitset is initialized to all zero, and air is saved as zeros

                    // this used to only check for null, which is what an empty section was back in 1.12
                    // they haven't been null since 1.18, so we were walking all 4096 air blocks of the
                    // ~14 empty sections in a normal overworld chunk, twice per chunk (load and unload)
                    continue;
                }
                // getting the blocks out one at a time was most of the work, though all that a section has is a number for
                // each, and they lie in the order that we want them in: y << 8 | z << 4 | x, like in the words
                IntFunction<BlockState> states = numbers.get(extendedblockstorage.getStates(), ids);
                int lastId = -1; // the next section has its own numbers
                for (int i = 0; i < 4096; i += 32) {
                    long word = 0;
                    for (int j = 0; j < 32; j++) {
                        int id = ids[i | j];
                        if (id != lastId) {
                            last = packed(states.apply(id), seen);
                            lastId = id;
                        }
                        long bits = last.bits;
                        if (bits < 0 || last.name != null) {
                            int x = j & 15;
                            int y = y0 << 4 | i >> 8;
                            int z = (i | j) >> 4 & 15;
                            if (bits == Packed.WATER) {
                                bits = bits(getWaterType(last, extendedblockstorage, ids, i | j, states, seen, x, z, level, pos, y + minY));
                            } else if (bits == Packed.SETTING) {
                                bits = bits(getPathingBlockType(last.state));
                            }
                            if (last.name != null) {
                                specialBlocks.computeIfAbsent(last.name, b -> new ArrayList<>()).add(new BlockPos(x, y + minY, z));
                            }
                        }
                        word |= bits << (j << 1);
                    }
                    words[(y0 << 12 | i) >> 5] = word; // two bits for each, see CachedChunk.getPositionIndex
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        //long end = System.nanoTime() / 1000000L;
        //System.out.println("Chunk packing took " + (end - start) + "ms for " + chunk.x + "," + chunk.z);
        BitSet bitSet = BitSet.valueOf(words);
        BlockState[] blocks = new BlockState[256];

        // get top block in columns
        // this used to walk down every column two BitSet.get at a time, which from the top of the overworld is
        // ~130k of them before reaching a surface at y=64. the height map finds the same blocks a layer at a time
        int[] heightMap = new int[256];
        CachedChunk.calculateHeightMap(bitSet, height, heightMap);
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int y = heightMap[z << 4 | x];
                // a height of 0 is either a top block at the very bottom, or a column with nothing in it
                int index = CachedChunk.getPositionIndex(x, y, z);
                if (bitSet.get(index) || bitSet.get(index + 1)) {
                    blocks[z << 4 | x] = getFromChunk(chunkInternalStorageArray, x, y, z);
                } else {
                    blocks[z << 4 | x] = Blocks.AIR.defaultBlockState();
                }
            }
        }
        return new CachedChunk(pos.x, pos.z, height, bitSet, blocks, specialBlocks, System.currentTimeMillis());
    }

    /**
     * What a section has in place of its blocks. Tests have their own, as what the game keeps them in is out of reach there
     */
    interface Numbers {

        /**
         * @param ids Where the number of each block goes
         * @return What the numbers stand for
         */
        IntFunction<BlockState> get(PalettedContainer<BlockState> blocks, int[] ids);
    }

    @SuppressWarnings("unchecked")
    private static IntFunction<BlockState> numbers(PalettedContainer<BlockState> blocks, int[] ids) {
        IData<BlockState> data = ((IPalettedContainer<BlockState>) blocks).getData();
        data.getStorage().unpack(ids);
        Palette<BlockState> palette = data.getPalette();
        if (palette instanceof GlobalPalette) {
            return palette::valueFor; // that's all the states there are, and they stay the same
        }
        // the game's thread can read the section again at any time, and then the same palette soon has other blocks in it
        BlockState[] states = new BlockState[palette.getSize()];
        for (int i = 0; i < states.length; i++) {
            states[i] = palette.valueFor(i);
        }
        return id -> states[id];
    }

    /**
     * What packing needs to know about a block state
     */
    private static final class Packed {

        /**
         * In place of the bits of water, whose type depends on what is next to it
         */
        static final long WATER = -1;

        /**
         * In place of the bits of magma, whose type depends on a setting. That can change while a chunk is being packed,
         * so it gets asked at every block, as it always was
         */
        static final long SETTING = -2;

        final BlockState state;

        /**
         * The two bits of its type, the way they go into the data of a {@link CachedChunk}
         */
        final long bits;

        /**
         * The name it is kept track of by, or null if it isn't
         */
        final String name;

        final boolean flows;

        Packed(BlockState state) {
            this.state = state;
            this.flows = MovementHelper.possiblyFlowing(state);
            this.bits = MovementHelper.isWater(state) ? WATER : state.getBlock() == Blocks.MAGMA_BLOCK ? SETTING : bits(getPathingBlockType(state));
            Block block = state.getBlock();
            this.name = CachedChunk.BLOCKS_TO_KEEP_TRACK_OF.contains(block) ? BlockUtils.blockToString(block) : null;
        }
    }

    private static Packed packed(BlockState state, Packed[] seen) {
        int slot = System.identityHashCode(state) & (seen.length - 1);
        Packed packed = seen[slot];
        if (packed == null || packed.state != state) {
            packed = seen[slot] = new Packed(state);
        }
        return packed;
    }

    private static long bits(PathingBlockType type) {
        boolean[] bits = type.getBits();
        return (bits[0] ? 1L : 0L) | (bits[1] ? 2L : 0L);
    }

    /**
     * The type of water, which depends on what is next to it
     *
     * @param section The section that the water is in
     * @param ids     The numbers of all of its blocks
     * @param at      Where the water's is in there
     * @param x       The x position of the water in the chunk
     * @param z       The z position of the water in the chunk
     * @param levelY  The y position of the water in the level
     */
    private static PathingBlockType getWaterType(Packed water, LevelChunkSection section, int[] ids, int at, IntFunction<BlockState> states, Packed[] seen, int x, int z, BlockGetter level, ChunkPos pos, int levelY) {
        // only water source blocks are plausibly usable, flowing water should be avoid
        // FLOWING_WATER is a waterfall, it doesn't really matter and caching it as AVOID just makes it look wrong
        if (water.flows) {
            return PathingBlockType.AVOID;
        }
        // in a lake or an ocean it is mostly the same still water again
        boolean inWater = (x == 15 || ids[at + 1] == ids[at]) && (x == 0 || ids[at - 1] == ids[at]) && (z == 15 || ids[at + 16] == ids[at]) && (z == 0 || ids[at - 16] == ids[at]);
        // the client thread can be half way through reading a section again while we pack it. one whose count of blocks is
        // zero has always been air here, whatever it still holds
        if (!inWater && !section.hasOnlyAir()
                && (x != 15 && packed(states.apply(ids[at + 1]), seen).flows
                        || x != 0 && packed(states.apply(ids[at - 1]), seen).flows
                        || z != 15 && packed(states.apply(ids[at + 16]), seen).flows
                        || z != 0 && packed(states.apply(ids[at - 16]), seen).flows)) {
            return PathingBlockType.AVOID;
        }
        if (x == 0 || x == 15 || z == 0 || z == 15) {
            int levelX = x + (pos.x << 4);
            int levelZ = z + (pos.z << 4);
            // among nothing but the same water it doesn't flow anywhere
            if (inWater && (x != 0 || isSame(level, levelX - 1, levelY, levelZ, water)) && (x != 15 || isSame(level, levelX + 1, levelY, levelZ, water))
                    && (z != 0 || isSame(level, levelX, levelY, levelZ - 1, water)) && (z != 15 || isSame(level, levelX, levelY, levelZ + 1, water))) {
                return PathingBlockType.WATER;
            }
            Vec3 flow = water.state.getFluidState().getFlow(level, new BlockPos(levelX, levelY, levelZ));
            if (flow.x == 0.0 && flow.z == 0.0) {
                return PathingBlockType.WATER;
            }
            return PathingBlockType.AVOID;
        }
        return PathingBlockType.WATER;
    }

    private static boolean isSame(BlockGetter level, int x, int y, int z, Packed water) {
        return level.getBlockState(new BlockPos(x, y, z)) == water.state;
    }

    /**
     * The type of anything but water, which only depends on the state
     */
    private static PathingBlockType getPathingBlockType(BlockState state) {
        Block block = state.getBlock();
        if (MovementHelper.avoidWalkingInto(state) || MovementHelper.isBottomSlab(state)) {
            return PathingBlockType.AVOID;
        }
        // We used to do an AABB check here
        // however, this failed in the nether when you were near a nether fortress
        // because fences check their adjacent blocks in the world for their fence connection status to determine AABB shape
        // this caused a nullpointerexception when we saved chunks on unload, because they were unable to check their neighbors
        if (block instanceof AirBlock || block instanceof TallGrassBlock || block instanceof DoublePlantBlock || block instanceof FlowerBlock) {
            return PathingBlockType.AIR;
        }
        // what lies and grows on the ground since 1.21.5, a lot of it under trees
        if (block == Blocks.LEAF_LITTER || block == Blocks.WILDFLOWERS || block == Blocks.BUSH || block == Blocks.FIREFLY_BUSH || block == Blocks.SHORT_DRY_GRASS || block == Blocks.TALL_DRY_GRASS) {
            return PathingBlockType.AIR;
        }

        return PathingBlockType.SOLID;
    }

    public static BlockState pathingTypeToBlock(PathingBlockType type, DimensionType dimension) {
        switch (type) {
            case AIR:
                return Blocks.AIR.defaultBlockState();
            case WATER:
                return Blocks.WATER.defaultBlockState();
            case AVOID:
                return Blocks.LAVA.defaultBlockState();
            case SOLID:
                // Dimension solid types
                if (dimension.natural()) {
                    return Blocks.STONE.defaultBlockState();
                }
                if (dimension.ultraWarm()) {
                    return Blocks.NETHERRACK.defaultBlockState();
                }
                if (dimension.effectsLocation().equals(BuiltinDimensionTypes.END_EFFECTS)) {
                    return Blocks.END_STONE.defaultBlockState();
                }
                // a dimension of a mod or a data pack. null would be taken for air
                return Blocks.STONE.defaultBlockState();
            default:
                return null;
        }
    }
}
