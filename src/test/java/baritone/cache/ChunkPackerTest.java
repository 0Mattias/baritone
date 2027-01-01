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

import baritone.TestSettings;
import baritone.api.Settings;
import baritone.api.utils.BlockUtils;
import baritone.pathing.movement.MovementHelper;
import baritone.utils.accessor.IPalettedContainer;
import baritone.utils.pathing.PathingBlockType;
import net.minecraft.core.BlockPos;
import net.minecraft.util.BitStorage;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.AirBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.FlowerBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.TallGrassBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.Strategy;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import org.junit.BeforeClass;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.IntFunction;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class ChunkPackerTest {

    private static BlockState air;
    private static BlockState water;
    private static BlockState[] ground;
    private static BlockState[] wet;
    private static BlockState[] everything;

    @BeforeClass
    public static void bootstrap() {
        // the packer asks the settings about magma
        TestSettings.get();

        air = Blocks.AIR.defaultBlockState();
        water = Blocks.WATER.defaultBlockState();
        BlockState slab = Blocks.OAK_SLAB.defaultBlockState();
        ground = new BlockState[]{
                Blocks.STONE.defaultBlockState(),
                Blocks.DEEPSLATE.defaultBlockState(),
                Blocks.DIRT.defaultBlockState()
        };
        // everything that is water to the packer, and what makes a difference to the water next to it
        wet = new BlockState[]{
                water,
                water.setValue(BlockStateProperties.LEVEL, 1),
                water.setValue(BlockStateProperties.LEVEL, 3),
                water.setValue(BlockStateProperties.LEVEL, 7),
                water.setValue(BlockStateProperties.LEVEL, 8), // falling
                slab.setValue(BlockStateProperties.WATERLOGGED, true),
                slab.setValue(SlabBlock.TYPE, SlabType.TOP).setValue(BlockStateProperties.WATERLOGGED, true),
                Blocks.CHEST.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true),
                Blocks.OAK_FENCE.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true),
                Blocks.KELP.defaultBlockState(),
                Blocks.SEAGRASS.defaultBlockState(),
                Blocks.BUBBLE_COLUMN.defaultBlockState(),
                Blocks.LAVA.defaultBlockState(),
                Blocks.LAVA.defaultBlockState().setValue(BlockStateProperties.LEVEL, 2),
                Blocks.ICE.defaultBlockState(),
                air
        };
        BlockState[] dry = {
                Blocks.CAVE_AIR.defaultBlockState(),
                Blocks.MAGMA_BLOCK.defaultBlockState(),
                slab,
                slab.setValue(SlabBlock.TYPE, SlabType.TOP),
                Blocks.COBWEB.defaultBlockState(),
                Blocks.CACTUS.defaultBlockState(),
                Blocks.FIRE.defaultBlockState(),
                Blocks.SWEET_BERRY_BUSH.defaultBlockState(),
                Blocks.END_PORTAL.defaultBlockState(),
                Blocks.SHORT_GRASS.defaultBlockState(),
                Blocks.TALL_GRASS.defaultBlockState(),
                Blocks.POPPY.defaultBlockState(),
                Blocks.LEAF_LITTER.defaultBlockState(),
                Blocks.CHEST.defaultBlockState(),
                Blocks.ENDER_CHEST.defaultBlockState(),
                Blocks.FURNACE.defaultBlockState(),
                Blocks.SPAWNER.defaultBlockState(),
                Blocks.LADDER.defaultBlockState(),
                Blocks.OAK_FENCE.defaultBlockState(),
                Blocks.TORCH.defaultBlockState(),
                Blocks.GLASS.defaultBlockState()
        };
        List<BlockState> all = new ArrayList<>();
        all.addAll(Arrays.asList(ground));
        all.addAll(Arrays.asList(wet));
        all.addAll(Arrays.asList(dry));
        everything = all.toArray(new BlockState[0]);
    }

    /**
     * A chunk and the chunks around it, which the water at its edge might be flowing into
     */
    private static class World implements BlockGetter {

        final ChunkPos middle;
        final int height;
        final int minY;
        final BlockState[] blocks;

        World(ChunkPos middle, int height, int minY) {
            this.middle = middle;
            this.height = height;
            this.minY = minY;
            this.blocks = new BlockState[48 * 48 * height];
            Arrays.fill(blocks, air);
        }

        // x and z are relative to the middle chunk, so from -16 to 31, and y is from the bottom of the world
        BlockState get(int x, int y, int z) {
            if (x < -16 || x >= 32 || z < -16 || z >= 32 || y < 0 || y >= height) {
                return air;
            }
            return blocks[(y * 48 + z + 16) * 48 + x + 16];
        }

        void set(int x, int y, int z, BlockState state) {
            blocks[(y * 48 + z + 16) * 48 + x + 16] = state;
        }

        LevelChunkSection[] middleSections() {
            LevelChunkSection[] sections = new LevelChunkSection[height / 16];
            for (int i = 0; i < sections.length; i++) {
                sections[i] = new LevelChunkSection(new PalettedContainer<>(air, Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY)), null);
            }
            for (int y = 0; y < height; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        if (get(x, y, z) != air) {
                            sections[y >> 4].setBlockState(x, y & 15, z, get(x, y, z), false);
                        }
                    }
                }
            }
            return sections;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            return get(pos.getX() - middle.getMinBlockX(), pos.getY() - minY, pos.getZ() - middle.getMinBlockZ());
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return getBlockState(pos).getFluidState();
        }

        @Override
        public BlockEntity getBlockEntity(BlockPos pos) {
            return null;
        }

        @Override
        public int getHeight() {
            return height;
        }

        @Override
        public int getMinY() {
            return minY;
        }
    }

    // what a section has in the game. here nothing gives out what it keeps its blocks in
    private static IntFunction<BlockState> numbers(PalettedContainer<BlockState> blocks, int[] ids) {
        List<BlockState> palette = new ArrayList<>();
        for (int i = 0; i < 4096; i++) {
            BlockState state = blocks.get(i & 15, i >> 8, i >> 4 & 15);
            if (!palette.contains(state)) {
                palette.add(state);
            }
            ids[i] = palette.indexOf(state);
        }
        return palette::get;
    }

    // works out every block on its own, as the reference
    private static PathingBlockType slowType(World world, int x, int y, int z) {
        BlockState state = world.get(x, y, z);
        Block block = state.getBlock();
        if (MovementHelper.isWater(state)) {
            if (MovementHelper.possiblyFlowing(state)) {
                return PathingBlockType.AVOID;
            }
            if (
                    (x != 15 && MovementHelper.possiblyFlowing(world.get(x + 1, y, z)))
                            || (x != 0 && MovementHelper.possiblyFlowing(world.get(x - 1, y, z)))
                            || (z != 15 && MovementHelper.possiblyFlowing(world.get(x, y, z + 1)))
                            || (z != 0 && MovementHelper.possiblyFlowing(world.get(x, y, z - 1)))
            ) {
                return PathingBlockType.AVOID;
            }
            if (x == 0 || x == 15 || z == 0 || z == 15) {
                Vec3 flow = state.getFluidState().getFlow(world, new BlockPos(x + (world.middle.x() << 4), y + world.minY, z + (world.middle.z() << 4)));
                if (flow.x == 0.0 && flow.z == 0.0) {
                    return PathingBlockType.WATER;
                }
                return PathingBlockType.AVOID;
            }
            return PathingBlockType.WATER;
        }

        if (MovementHelper.avoidWalkingInto(state) || MovementHelper.isBottomSlab(state)) {
            return PathingBlockType.AVOID;
        }
        if (block instanceof AirBlock || block instanceof TallGrassBlock || block instanceof DoublePlantBlock || block instanceof FlowerBlock || newPlants().contains(block)) {
            return PathingBlockType.AIR;
        }

        return PathingBlockType.SOLID;
    }

    private static void check(World world) {
        int height = world.height;
        BitSet data = new BitSet(CachedChunk.size(height));
        Map<String, List<BlockPos>> special = new HashMap<>();
        int[] types = new int[4];
        for (int y = 0; y < height; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int index = CachedChunk.getPositionIndex(x, y, z);
                    PathingBlockType type = slowType(world, x, y, z);
                    types[type.ordinal()]++;
                    boolean[] bits = type.getBits();
                    data.set(index, bits[0]);
                    data.set(index + 1, bits[1]);
                    Block block = world.get(x, y, z).getBlock();
                    if (CachedChunk.BLOCKS_TO_KEEP_TRACK_OF.contains(block)) {
                        special.computeIfAbsent(BlockUtils.blockToString(block), b -> new ArrayList<>()).add(new BlockPos(x, y + world.minY, z));
                    }
                }
            }
        }
        BlockState[] overview = new BlockState[256];
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                overview[z << 4 | x] = air;
                for (int y = height - 1; y >= 0; y--) {
                    int index = CachedChunk.getPositionIndex(x, y, z);
                    if (data.get(index) || data.get(index + 1)) {
                        overview[z << 4 | x] = world.get(x, y, z);
                        break;
                    }
                }
            }
        }
        // or else the worlds below aren't testing what they are meant to
        for (PathingBlockType type : PathingBlockType.values()) {
            if (types[type.ordinal()] == 0) {
                throw new IllegalStateException("no " + type + " in this chunk");
            }
        }

        CachedChunk packed = ChunkPacker.pack(world.middleSections(), height, world.minY, world.middle, world, ChunkPackerTest::numbers);
        assertEquals(world.middle.x(), packed.x);
        assertEquals(world.middle.z(), packed.z);
        assertEquals(height, packed.height);
        assertArrayEquals(data.toByteArray(), packed.toByteArray());
        assertArrayEquals(overview, packed.getOverview());
        assertEquals(special, packed.getRelativeBlocks());
    }

    // the ones of 1.21.5
    private static List<Block> newPlants() {
        return Arrays.asList(Blocks.LEAF_LITTER, Blocks.WILDFLOWERS, Blocks.BUSH, Blocks.FIREFLY_BUSH, Blocks.SHORT_DRY_GRASS, Blocks.TALL_DRY_GRASS, Blocks.CACTUS_FLOWER);
    }

    @Test
    public void theFloorOfAForestIsAsLowAsItIs() {
        Block[] plants = newPlants().toArray(new Block[0]);
        World world = new World(new ChunkPos(3, -5), 256, 0);
        for (int x = 0; x < plants.length; x++) {
            world.set(x, 10, 5, Blocks.DIRT.defaultBlockState());
            world.set(x, 11, 5, plants[x].defaultBlockState());
            world.set(x, 15, 5, Blocks.OAK_LEAVES.defaultBlockState()); // or else we'd remember the very block
        }
        CachedChunk packed = ChunkPacker.pack(world.middleSections(), 256, 0, world.middle, world, ChunkPackerTest::numbers);
        for (int x = 0; x < plants.length; x++) {
            assertEquals(plants[x].toString(), PathingBlockType.AIR, typeAt(packed, x, 11, 5));
        }
    }

    private static BlockState any(Random rand, BlockState[] of) {
        return of[rand.nextInt(of.length)];
    }

    private static PathingBlockType typeAt(CachedChunk packed, int x, int y, int z) {
        return typeAt(BitSet.valueOf(packed.toByteArray()), x, y, z);
    }

    private static PathingBlockType typeAt(BitSet data, int x, int y, int z) {
        int index = CachedChunk.getPositionIndex(x, y, z);
        return PathingBlockType.fromBits(data.get(index), data.get(index + 1));
    }

    /**
     * The client thread reads a chunk that it already has into the same sections again: first how many blocks a
     * section has, then what they are. So the packer can come across a section whose count is zero while its old
     * blocks are still in it. Water has always asked about the blocks next to it through getFromChunk, which says air
     * for a section like that without looking at its blocks, and it has to keep asking the same way.
     */
    @Test
    public void waterSeesAirNextToItOnceItsSectionCountsNoBlocks() {
        BlockState flowing = water.setValue(BlockStateProperties.LEVEL, 3);
        LevelChunkSection[] sections = new LevelChunkSection[16];
        for (int i = 0; i < sections.length; i++) {
            sections[i] = new LevelChunkSection(new PalettedContainer<>(air, Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY)), null);
        }
        LevelChunkSection section = sections[0];
        // these go straight into the blocks, behind the count's back, so the count is only the stone below
        PalettedContainer<BlockState> blocks = section.getStates();
        // still water with flowing water all round it, packed before the count goes to zero, and the same packed after
        for (int y = 0; y < 2; y++) {
            blocks.set(5, y, 5, water);
            blocks.set(6, y, 5, flowing);
            blocks.set(4, y, 5, flowing);
            blocks.set(5, y, 6, flowing);
            blocks.set(5, y, 4, flowing);
        }
        // still water at the edge of the chunk, which is when the packer first asks the level something
        blocks.set(0, 1, 5, water);
        section.setBlockState(15, 15, 15, Blocks.STONE.defaultBlockState(), false);
        assertFalse(section.hasOnlyAir());
        ChunkPos pos = new ChunkPos(3, -2);
        World level = new World(pos, 256, 0) {
            @Override
            public BlockState getBlockState(BlockPos at) {
                // the count goes to zero while the blocks are still the old ones
                section.setBlockState(15, 15, 15, air, false);
                return super.getBlockState(at);
            }
        };

        CachedChunk packed = ChunkPacker.pack(sections, 256, 0, pos, level, ChunkPackerTest::numbers);

        assertTrue(section.hasOnlyAir());
        assertEquals(PathingBlockType.AVOID, typeAt(packed, 5, 0, 5));
        assertEquals(PathingBlockType.WATER, typeAt(packed, 5, 1, 5));
        assertEquals(PathingBlockType.AVOID, typeAt(packed, 6, 1, 5));
    }

    @Test
    public void matchesTheSlowWay() {
        Random rand = new Random(5502);
        for (int[] dimension : new int[][]{{384, -64}, {256, 0}}) {
            int height = dimension[0];
            int minY = dimension[1];
            for (int trial = 0; trial < 12; trial++) {
                World world = new World(new ChunkPos(rand.nextInt(200) - 100, rand.nextInt(200) - 100), height, minY);
                for (int x = -16; x < 32; x++) {
                    for (int z = -16; z < 32; z++) {
                        switch (trial % 3) {
                            case 0: {
                                // an ocean over some ground, with a few other things in both
                                int floor = 20 + rand.nextInt(6);
                                for (int y = 0; y < 40; y++) {
                                    if (rand.nextInt(40) == 0) {
                                        world.set(x, y, z, any(rand, everything));
                                    } else if (y > floor) {
                                        world.set(x, y, z, rand.nextInt(20) == 0 ? any(rand, wet) : water);
                                    } else {
                                        world.set(x, y, z, ground[y * 3 / 26]);
                                    }
                                }
                                break;
                            }
                            case 1: {
                                // every block something else, right from the bottom to the top of the world
                                for (int y = 0; y < 24; y++) {
                                    world.set(x, y, z, any(rand, everything));
                                }
                                for (int y = height - 3; y < height; y++) {
                                    world.set(x, y, z, any(rand, everything));
                                }
                                break;
                            }
                            default: {
                                // next to nothing, and most columns have nothing at all
                                if (rand.nextInt(4) == 0) {
                                    world.set(x, rand.nextInt(4) == 0 ? 0 : rand.nextInt(height), z, any(rand, everything));
                                }
                                break;
                            }
                        }
                    }
                }
                check(world);
            }
        }
    }

    /**
     * Magma's type depends on allowWalkOnMagmaBlocks, and chunks aren't packed on the client thread, where settings
     * change. Each magma block has always been packed by what the setting was when that block was packed, and still is.
     */
    @Test
    public void magmaIsPackedByWhatTheSettingIsAtThatBlock() {
        Settings settings = TestSettings.get();
        BlockState magma = Blocks.MAGMA_BLOCK.defaultBlockState();
        PalettedContainer<BlockState> states = new PalettedContainer<>(air, Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY));
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    states.set(x, y, z, magma);
                }
            }
        }
        LevelChunkSection[] sections = new LevelChunkSection[16];
        sections[0] = new LevelChunkSection(states, null);
        for (int i = 1; i < sections.length; i++) {
            sections[i] = new LevelChunkSection(new PalettedContainer<>(air, Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY)), null);
        }
        ChunkPos pos = new ChunkPos(-4, 9);
        Boolean before = settings.allowWalkOnMagmaBlocks.value;
        settings.allowWalkOnMagmaBlocks.value = false;
        try {
            // the block in the middle has a number of its own, and the setting changes when the packer asks what that is. so
            // the change comes in the middle of a lot of magma, and the packer has to ask about it again at the blocks after it
            CachedChunk packed = ChunkPacker.pack(sections, 256, 0, pos, new World(pos, 256, 0), (blocks, ids) -> {
                Arrays.fill(ids, 0);
                ids[8 << 8 | 8 << 4 | 8] = 1;
                return id -> {
                    if (id == 1) {
                        settings.allowWalkOnMagmaBlocks.value = true;
                    }
                    return magma;
                };
            });
            assertTrue("the block in the middle was never read, so the setting didn't change", settings.allowWalkOnMagmaBlocks.value);
            BitSet data = BitSet.valueOf(packed.toByteArray());
            int change = CachedChunk.getPositionIndex(8, 8, 8) >> 1;
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        boolean after = (CachedChunk.getPositionIndex(x, y, z) >> 1) >= change;
                        assertEquals("magma at " + x + " " + y + " " + z + ", packed " + (after ? "after" : "before") + " the change",
                                after ? PathingBlockType.SOLID : PathingBlockType.AVOID, typeAt(data, x, y, z));
                    }
                }
            }
        } finally {
            settings.allowWalkOnMagmaBlocks.value = before;
        }
    }

    /**
     * What the packer reads in the game, where a mixin gives out the numbers and the palette
     */
    private static final class Kept extends PalettedContainer<BlockState> implements IPalettedContainer<BlockState> {

        private final BitStorage storage = new SimpleBitStorage(4, 4096);
        private BlockState[] palette = {water, Blocks.STONE.defaultBlockState()};

        private Kept() {
            super(air, Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY));
        }

        @Override
        @SuppressWarnings("unchecked")
        public Palette<BlockState> getPalette() {
            return (Palette<BlockState>) Proxy.newProxyInstance(ChunkPackerTest.class.getClassLoader(), new Class[]{Palette.class}, (proxy, method, args) -> {
                switch (method.getName()) {
                    case "getSize":
                        return palette.length;
                    case "valueFor":
                        return palette[(Integer) args[0]];
                    default:
                        throw new UnsupportedOperationException(method.getName());
                }
            });
        }

        @Override
        public BitStorage getStorage() {
            return storage;
        }
    }

    /**
     * The game puts a chunk that is sent again into the same palettes. The packer can be in the middle of one of them then,
     * and what it has is only right with the blocks from before
     */
    @Test
    public void aPaletteThatGetsOtherBlocksWhileItPacksChangesNothing() {
        Kept kept = new Kept();
        for (int i = 0; i < 4096; i++) {
            kept.storage.set(i, i < 256 ? 0 : 1);
        }
        LevelChunkSection[] sections = new LevelChunkSection[16];
        for (int i = 0; i < sections.length; i++) {
            sections[i] = new LevelChunkSection(i == 0 ? kept : new PalettedContainer<>(air, Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY)), null) {
                @Override
                public boolean hasOnlyAir() {
                    return getStates() != kept;
                }
            };
        }
        ChunkPos pos = new ChunkPos(3, -2);
        World level = new World(pos, 256, 0) {
            @Override
            public BlockState getBlockState(BlockPos at) { // which the water at the edge asks for, long before the first stone
                kept.palette = new BlockState[]{air};
                return super.getBlockState(at);
            }
        };
        CachedChunk packed = ChunkPacker.pack(sections, 256, 0, pos, level);
        assertEquals("the level was never asked", 1, kept.palette.length);
        assertEquals(PathingBlockType.WATER, typeAt(packed, 5, 0, 5));
        assertEquals(PathingBlockType.SOLID, typeAt(packed, 5, 1, 5));
        assertEquals(PathingBlockType.SOLID, typeAt(packed, 15, 15, 15));
    }

    @Test
    public void matchesTheSlowWayWithMoreStatesThanThePackerHasRoomFor() {
        // the packer works each state out once and keeps it in a table of 256 places, where a state takes the place of
        // whichever one was there. so here is a chunk with a lot more states than that
        List<BlockState> all = new ArrayList<>();
        for (BlockState state : Block.BLOCK_STATE_REGISTRY) {
            all.add(state);
        }
        Random rand = new Random(4096);
        BlockState[] many = new BlockState[1000];
        for (int i = 0; i < many.length; i++) {
            many[i] = all.get(rand.nextInt(all.size()));
        }
        World world = new World(new ChunkPos(7, -3), 384, -64);
        Set<BlockState> inTheChunk = new HashSet<>();
        for (int x = -16; x < 32; x++) {
            for (int z = -16; z < 32; z++) {
                // ground, water over it, and all sorts over that
                for (int y = 0; y < 30; y++) {
                    BlockState state = y < 10 ? ground[y % ground.length] : y < 20 ? water : any(rand, many);
                    world.set(x, y, z, state);
                    if (x >= 0 && x < 16 && z >= 0 && z < 16) {
                        inTheChunk.add(state);
                    }
                }
            }
        }
        assertTrue(inTheChunk.size() + " states in the chunk", inTheChunk.size() > 512);
        check(world);
    }
}
