package baritone.cache;

import baritone.HwBoot;
import baritone.pathing.movement.MovementHelper;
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
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import org.junit.Test;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// Benchmark, never part of a pull request. Packing overworld chunks for the cache: upstream's packer, copied here
// so it reads the chunk's sections instead of a LevelChunk (which can't be made without a level), against the
// packer of the tree this is compiled in, when that has one that takes sections.
public class PackHwBench {

    private static final int HEIGHT = 384;
    private static final int MIN_Y = -64;
    private static BlockState air;

    private static final class World implements BlockGetter {

        final ChunkPos pos;
        final LevelChunkSection[] sections = new LevelChunkSection[HEIGHT / 16];

        World(int cx, int cz) {
            this.pos = new ChunkPos(cx, cz);
            for (int i = 0; i < sections.length; i++) {
                sections[i] = new LevelChunkSection(new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, air, PalettedContainer.Strategy.SECTION_STATES), null);
            }
            BlockState stone = Blocks.STONE.defaultBlockState(), deepslate = Blocks.DEEPSLATE.defaultBlockState();
            BlockState dirt = Blocks.DIRT.defaultBlockState(), grass = Blocks.GRASS_BLOCK.defaultBlockState();
            BlockState water = Blocks.WATER.defaultBlockState(), sand = Blocks.SAND.defaultBlockState();
            BlockState[] ores = {Blocks.COAL_ORE.defaultBlockState(), Blocks.IRON_ORE.defaultBlockState(), Blocks.DIAMOND_ORE.defaultBlockState(), Blocks.GRAVEL.defaultBlockState(), Blocks.ANDESITE.defaultBlockState()};
            BlockState[] plants = {Blocks.SHORT_GRASS.defaultBlockState(), Blocks.DANDELION.defaultBlockState(), Blocks.TALL_GRASS.defaultBlockState()};
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int wx = (cx << 4) + x, wz = (cz << 4) + z;
                    int top = 126 + (int) Math.round(7 * Math.sin(wx / 19.0) + 6 * Math.cos(wz / 23.0) + 3 * Math.sin((wx + wz) / 9.0)); // index from the bottom, 126 is y 62
                    for (int y = 0; y <= top; y++) {
                        long h = hash(wx, y, wz);
                        BlockState state;
                        if (y == 0) {
                            state = Blocks.BEDROCK.defaultBlockState();
                        } else if ((h & 127) == 0 && y < top - 4) {
                            state = Blocks.CAVE_AIR.defaultBlockState(); // a bit of cave
                        } else if ((h & 63) == 1 && y < top - 4) {
                            state = ores[(int) ((h >>> 8) % ores.length)];
                        } else if ((h & 4095) == 2 && y < top - 4) {
                            state = Blocks.SPAWNER.defaultBlockState();
                        } else if (y < 64) {
                            state = deepslate;
                        } else if (y < top - 3) {
                            state = stone;
                        } else if (y < top) {
                            state = top < 126 ? sand : dirt;
                        } else {
                            state = top < 126 ? sand : grass;
                        }
                        set(x, y, z, state);
                    }
                    for (int y = top + 1; y <= 126; y++) {
                        set(x, y, z, water);
                    }
                    if (top >= 126 && (hash(wx, 999, wz) & 7) == 0) {
                        set(x, top + 1, z, plants[(int) ((hash(wx, 998, wz) >>> 4) % plants.length)]);
                    }
                }
            }
        }

        private static long hash(int x, int y, int z) {
            long h = x * 0x9E3779B97F4A7C15L ^ y * 0xC2B2AE3D27D4EB4FL ^ z * 0x165667B19E3779F9L;
            h = (h ^ (h >>> 29)) * 0xBF58476D1CE4E5B9L;
            return h >>> 20;
        }

        void set(int x, int y, int z, BlockState state) {
            sections[y >> 4].setBlockState(x, y & 15, z, state, false);
        }

        // as ChunkPacker.getFromChunk, y from the bottom of the world
        BlockState get(int x, int y, int z) {
            LevelChunkSection section = sections[y >> 4];
            if (section.hasOnlyAir()) {
                return air;
            }
            return section.getBlockState(x, y & 15, z);
        }

        @Override
        public BlockState getBlockState(BlockPos p) {
            int x = p.getX() - pos.getMinBlockX(), y = p.getY() - MIN_Y, z = p.getZ() - pos.getMinBlockZ();
            if (x < 0 || x > 15 || z < 0 || z > 15 || y < 0 || y >= HEIGHT) {
                return air;
            }
            return get(x, y, z);
        }

        @Override
        public FluidState getFluidState(BlockPos p) {
            return getBlockState(p).getFluidState();
        }

        @Override
        public BlockEntity getBlockEntity(BlockPos p) {
            return null;
        }

        @Override
        public int getHeight() {
            return HEIGHT;
        }

        @Override
        public int getMinY() {
            return MIN_Y;
        }
    }

    // upstream's ChunkPacker.pack at eb8894d6, reading the sections
    private static Object[] upstreamPack(World chunk) {
        Map<String, List<BlockPos>> specialBlocks = new HashMap<>();
        final int height = HEIGHT;
        BitSet bitSet = new BitSet(CachedChunk.size(height));
        final int minY = MIN_Y;
        LevelChunkSection[] chunkInternalStorageArray = chunk.sections;
        for (int y0 = 0; y0 < height / 16; y0++) {
            LevelChunkSection extendedblockstorage = chunkInternalStorageArray[y0];
            if (extendedblockstorage == null || extendedblockstorage.hasOnlyAir()) {
                continue;
            }
            PalettedContainer<BlockState> bsc = extendedblockstorage.getStates();
            int yReal = y0 << 4;
            for (int y1 = 0; y1 < 16; y1++) {
                int y = y1 | yReal;
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        int index = CachedChunk.getPositionIndex(x, y, z);
                        BlockState state = bsc.get(x, y1, z);
                        boolean[] bits = upstreamType(state, chunk, x, y + minY, z).getBits();
                        bitSet.set(index, bits[0]);
                        bitSet.set(index + 1, bits[1]);
                        Block block = state.getBlock();
                        if (CachedChunk.BLOCKS_TO_KEEP_TRACK_OF.contains(block)) {
                            String name = baritone.api.utils.BlockUtils.blockToString(block);
                            specialBlocks.computeIfAbsent(name, b -> new ArrayList<>()).add(new BlockPos(x, y + minY, z));
                        }
                    }
                }
            }
        }
        BlockState[] blocks = new BlockState[256];
        for (int z = 0; z < 16; z++) {
            https:
            for (int x = 0; x < 16; x++) {
                for (int y = height - 1; y >= 0; y--) {
                    int index = CachedChunk.getPositionIndex(x, y, z);
                    if (bitSet.get(index) || bitSet.get(index + 1)) {
                        blocks[z << 4 | x] = chunk.get(x, y, z);
                        continue https;
                    }
                }
                blocks[z << 4 | x] = Blocks.AIR.defaultBlockState();
            }
        }
        return new Object[]{bitSet, blocks, specialBlocks};
    }

    private static PathingBlockType upstreamType(BlockState state, World chunk, int x, int y, int z) {
        Block block = state.getBlock();
        if (MovementHelper.isWater(state)) {
            if (MovementHelper.possiblyFlowing(state)) {
                return PathingBlockType.AVOID;
            }
            int adjY = y - MIN_Y;
            if (
                    (x != 15 && MovementHelper.possiblyFlowing(chunk.get(x + 1, adjY, z)))
                            || (x != 0 && MovementHelper.possiblyFlowing(chunk.get(x - 1, adjY, z)))
                            || (z != 15 && MovementHelper.possiblyFlowing(chunk.get(x, adjY, z + 1)))
                            || (z != 0 && MovementHelper.possiblyFlowing(chunk.get(x, adjY, z - 1)))
            ) {
                return PathingBlockType.AVOID;
            }
            if (x == 0 || x == 15 || z == 0 || z == 15) {
                Vec3 flow = state.getFluidState().getFlow(chunk, new BlockPos(x + (chunk.pos.x << 4), y, z + (chunk.pos.z << 4)));
                if (flow.x != 0.0 || flow.z != 0.0) {
                    return PathingBlockType.WATER;
                }
                return PathingBlockType.AVOID;
            }
            return PathingBlockType.WATER;
        }
        if (MovementHelper.avoidWalkingInto(state) || MovementHelper.isBottomSlab(state)) {
            return PathingBlockType.AVOID;
        }
        if (block instanceof AirBlock || block instanceof TallGrassBlock || block instanceof DoublePlantBlock || block instanceof FlowerBlock) {
            return PathingBlockType.AIR;
        }
        return PathingBlockType.SOLID;
    }

    @Test
    public void bench() throws Exception {
        HwBoot.settings();
        air = Blocks.AIR.defaultBlockState();
        final World[] chunks = new World[64];
        for (int i = 0; i < chunks.length; i++) {
            chunks[i] = new World(i % 8 - 4, i / 8 - 4);
        }

        Method fast = null;
        for (Method m : ChunkPacker.class.getDeclaredMethods()) {
            if (m.getName().equals("pack") && m.getParameterCount() == 5) {
                fast = m;
                fast.setAccessible(true);
            }
        }

        long hash = 0;
        final double[] old = new double[9];
        for (int k = -6; k < old.length; k++) {
            long t = System.nanoTime();
            hash = 0;
            for (World chunk : chunks) {
                Object[] packed = upstreamPack(chunk);
                hash = hash * 31 + Arrays.hashCode(((BitSet) packed[0]).toByteArray());
            }
            if (k >= 0) {
                old[k] = (System.nanoTime() - t) / 1e3 / chunks.length;
            }
        }
        HwBoot.out("pack.upstream_copy", HwBoot.median(old), "us/chunk");
        HwBoot.note("pack.hash_upstream_copy", Long.toHexString(hash));

        if (fast == null) {
            HwBoot.note("pack.tree", "this tree packs a LevelChunk only");
            return;
        }
        final double[] ours = new double[9];
        for (int k = -6; k < ours.length; k++) {
            long t = System.nanoTime();
            hash = 0;
            for (World chunk : chunks) {
                CachedChunk packed = (CachedChunk) fast.invoke(null, chunk.sections, HEIGHT, MIN_Y, chunk.pos, chunk);
                hash = hash * 31 + Arrays.hashCode(packed.toByteArray());
            }
            if (k >= 0) {
                ours[k] = (System.nanoTime() - t) / 1e3 / chunks.length;
            }
        }
        HwBoot.out("pack.tree", HwBoot.median(ours), "us/chunk");
        HwBoot.note("pack.hash_tree", Long.toHexString(hash));
    }
}
