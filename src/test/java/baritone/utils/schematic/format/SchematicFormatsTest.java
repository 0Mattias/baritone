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

package baritone.utils.schematic.format;

import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.Settings;
import baritone.api.schematic.IStaticSchematic;
import baritone.process.BuilderProcess;
import baritone.utils.schematic.MapArtSchematic;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.SnowyDirtBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.block.state.properties.StairsShape;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * What the blocks in a schematic file become. The game's own registry has the last word on the old ones.
 */
public class SchematicFormatsTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private Settings settings;
    private Consumer<Component> logger;
    private Field gameThread;
    private final List<String> chat = new ArrayList<>();

    @Before
    public void setUp() throws Exception {
        settings = TestSettings.get();
        // chat goes through Minecraft.execute, which does it right away on the thread of the game
        gameThread = Minecraft.class.getDeclaredField("gameThread");
        gameThread.setAccessible(true);
        gameThread.set(Minecraft.getInstance(), Thread.currentThread());
        logger = settings.logger.value;
        settings.logger.value = message -> chat.add(message.getString());
    }

    @After
    public void restore() throws Exception {
        settings.logger.value = logger;
        gameThread.set(Minecraft.getInstance(), null);
    }

    private static IStaticSchematic read(DefaultSchematicFormats format, CompoundTag file) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        NbtIo.writeCompressed(file, out);
        return format.parse(new ByteArrayInputStream(out.toByteArray()));
    }

    private static CompoundTag size(int x, int y, int z) {
        CompoundTag file = new CompoundTag();
        file.putShort("Width", (short) x);
        file.putShort("Height", (short) y);
        file.putShort("Length", (short) z);
        return file;
    }

    /**
     * Each block is its id * 16 + its data. In the order of the file, which is x, then z, then y
     */
    private static CompoundTag old(int x, int y, int z, int... idAndData) {
        CompoundTag file = size(x, y, z);
        byte[] blocks = new byte[idAndData.length];
        byte[] data = new byte[idAndData.length];
        for (int i = 0; i < idAndData.length; i++) {
            blocks[i] = (byte) (idAndData[i] >> 4);
            data[i] = (byte) (idAndData[i] & 0xF);
        }
        file.putString("Materials", "Alpha");
        file.putByteArray("Blocks", blocks);
        file.putByteArray("Data", data);
        return file;
    }

    private static BlockState old(int id, int data) throws IOException {
        return read(DefaultSchematicFormats.MCEDIT, old(1, 1, 1, id << 4 | data)).getDirect(0, 0, 0);
    }

    @Test
    public void oldBlocksKeepTheirKindAndColour() throws IOException {
        assertEquals(Blocks.AIR.defaultBlockState(), old(0, 0));
        assertEquals(Blocks.STONE.defaultBlockState(), old(1, 0));
        assertEquals(Blocks.DIORITE.defaultBlockState(), old(1, 3));
        assertEquals(Blocks.WHITE_WOOL.defaultBlockState(), old(35, 0));
        assertEquals(Blocks.RED_WOOL.defaultBlockState(), old(35, 14));
        assertEquals(Blocks.OAK_PLANKS.defaultBlockState(), old(5, 0));
        assertEquals(Blocks.SPRUCE_PLANKS.defaultBlockState(), old(5, 1));
        assertEquals(Blocks.OAK_FENCE.defaultBlockState(), old(85, 0));
        assertEquals(chat.toString(), 0, chat.size());
    }

    @Test
    public void oldBlocksKeepUpWithTheRenamesSince() throws IOException {
        assertEquals(Blocks.MELON.defaultBlockState(), old(103, 0));
        assertEquals(Blocks.SHORT_GRASS.defaultBlockState(), old(31, 1));
        assertEquals(Blocks.SMOOTH_STONE_SLAB, old(44, 0).getBlock());
    }

    @Test
    public void oldBlocksKeepTheirDirection() throws IOException {
        assertEquals(Blocks.SPRUCE_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y), old(17, 1));
        assertEquals(Blocks.SPRUCE_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X), old(17, 1 | 4));
        assertEquals(Blocks.SPRUCE_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Z), old(17, 1 | 8));
        assertEquals(stairs(Direction.EAST, Half.BOTTOM, StairsShape.STRAIGHT), old(134, 0));
        assertEquals(stairs(Direction.SOUTH, Half.TOP, StairsShape.STRAIGHT), old(134, 2 | 4));
        assertEquals(Blocks.COBBLESTONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM), old(44, 3));
        assertEquals(Blocks.COBBLESTONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP), old(44, 3 | 8));
        assertEquals(Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.NORTH), old(50, 4));
    }

    private static BlockState stairs(Direction facing, Half half, StairsShape shape) {
        return Blocks.SPRUCE_STAIRS.defaultBlockState()
                .setValue(StairBlock.FACING, facing)
                .setValue(StairBlock.HALF, half)
                .setValue(StairBlock.SHAPE, shape);
    }

    @Test
    public void everyOldIdIsStillABlock() throws IOException {
        // a skull and a banner have their kind in a block entity, and the last two never were anything
        Set<Integer> mayBeLost = new TreeSet<>(Arrays.asList(144, 176, 177, 253, 254));
        int[] ids = new int[256];
        for (int id = 0; id < 256; id++) {
            ids[id] = id << 4;
        }
        IStaticSchematic all = read(DefaultSchematicFormats.MCEDIT, old(256, 1, 1, ids));
        Set<Integer> lost = new TreeSet<>();
        for (int id = 1; id < 256; id++) {
            if (!all.inSchematic(id, 0, 0, null) || all.getDirect(id, 0, 0).getBlock() == Blocks.AIR) {
                lost.add(id);
            }
        }
        lost.removeAll(mayBeLost);
        assertEquals(new TreeSet<Integer>(), lost);
    }

    @Test
    public void whatFollowsFromTheBlocksNextToItIsWorkedOut() throws IOException {
        // a stair facing east with one facing north behind it
        IStaticSchematic corner = read(DefaultSchematicFormats.MCEDIT, old(2, 1, 1, 134 << 4, 134 << 4 | 3));
        assertEquals(stairs(Direction.EAST, Half.BOTTOM, StairsShape.OUTER_LEFT), corner.getDirect(0, 0, 0));
        assertEquals(stairs(Direction.NORTH, Half.BOTTOM, StairsShape.STRAIGHT), corner.getDirect(1, 0, 0));
        // and in front of it
        corner = read(DefaultSchematicFormats.MCEDIT, old(2, 1, 1, 134 << 4 | 2, 134 << 4));
        assertEquals(stairs(Direction.SOUTH, Half.BOTTOM, StairsShape.STRAIGHT), corner.getDirect(0, 0, 0));
        assertEquals(stairs(Direction.EAST, Half.BOTTOM, StairsShape.INNER_RIGHT), corner.getDirect(1, 0, 0));

        // the lower half has the direction, the upper half has the side of the hinge
        IStaticSchematic door = read(DefaultSchematicFormats.MCEDIT, old(1, 2, 1, 64 << 4 | 2, 64 << 4 | 8 | 1));
        for (int y = 0; y < 2; y++) {
            assertEquals(Blocks.OAK_DOOR, door.getDirect(0, y, 0).getBlock());
            assertEquals(y == 0 ? DoubleBlockHalf.LOWER : DoubleBlockHalf.UPPER, door.getDirect(0, y, 0).getValue(DoorBlock.HALF));
            assertEquals(Direction.WEST, door.getDirect(0, y, 0).getValue(DoorBlock.FACING));
            assertEquals(DoorHingeSide.RIGHT, door.getDirect(0, y, 0).getValue(DoorBlock.HINGE));
        }

        IStaticSchematic fern = read(DefaultSchematicFormats.MCEDIT, old(1, 2, 1, 175 << 4 | 3, 175 << 4 | 8));
        assertEquals(Blocks.LARGE_FERN.defaultBlockState().setValue(DoublePlantBlock.HALF, DoubleBlockHalf.LOWER), fern.getDirect(0, 0, 0));
        assertEquals(Blocks.LARGE_FERN.defaultBlockState().setValue(DoublePlantBlock.HALF, DoubleBlockHalf.UPPER), fern.getDirect(0, 1, 0));

        IStaticSchematic snow = read(DefaultSchematicFormats.MCEDIT, old(1, 3, 1, 2 << 4, 2 << 4, 78 << 4));
        assertEquals(Blocks.GRASS_BLOCK.defaultBlockState().setValue(SnowyDirtBlock.SNOWY, false), snow.getDirect(0, 0, 0));
        assertEquals(Blocks.GRASS_BLOCK.defaultBlockState().setValue(SnowyDirtBlock.SNOWY, true), snow.getDirect(0, 1, 0));
    }

    // 1 wide and long, stone with something unknown on either side
    private void leavesTheUnknownAlone(IStaticSchematic schematic, String... names) {
        assertFalse(schematic.inSchematic(0, 0, 0, Blocks.DIRT.defaultBlockState()));
        assertTrue(schematic.inSchematic(0, 1, 0, Blocks.DIRT.defaultBlockState()));
        assertEquals(Blocks.STONE, schematic.getDirect(0, 1, 0).getBlock());
        assertFalse(schematic.inSchematic(0, 2, 0, Blocks.DIRT.defaultBlockState()));
        for (String name : names) {
            assertTrue(name + " in " + chat, chat.stream().anyMatch(line -> line.contains(name)));
        }
        assertFalse(new MapArtSchematic(schematic).inSchematic(0, 2, 0, null));
    }

    @Test
    public void unknownBlocksAreSaidAndLeftAlone() throws IOException {
        CompoundTag file = old(1, 3, 1, 253 << 4, 1 << 4, 44 << 4);
        file.putByteArray("AddBlocks", new byte[]{0, 0x10}); // the last one is block 300 of some mod, and no slab
        leavesTheUnknownAlone(read(DefaultSchematicFormats.MCEDIT, file), "253", "300");

        chat.clear();
        CompoundTag palette = new CompoundTag();
        palette.putInt("minecraft:stone", 0);
        palette.putInt("minecraft:no_such_block[facing=north]", 1);
        file = size(1, 3, 1);
        file.putInt("Version", 2);
        file.put("Palette", palette);
        file.putByteArray("BlockData", new byte[]{1, 0, 1});
        leavesTheUnknownAlone(read(DefaultSchematicFormats.SPONGE, file), "2x minecraft:no_such_block");
    }

    @Test
    public void onlyTheMostCommonUnknownBlocksAreNamed() throws IOException {
        CompoundTag palette = new CompoundTag();
        for (int i = 0; i < 100; i++) {
            palette.putInt("some_mod:block_" + i, i);
        }
        CompoundTag file = size(102, 1, 1);
        file.putInt("Version", 2);
        file.put("Palette", palette);
        byte[] data = new byte[102];
        for (int i = 0; i < 100; i++) {
            data[i] = (byte) i;
        }
        data[100] = 99;
        data[101] = 99;
        file.putByteArray("BlockData", data);
        read(DefaultSchematicFormats.SPONGE, file);
        assertEquals(1, chat.size());
        String line = chat.get(0);
        assertTrue(line, line.contains("3x some_mod:block_99, 1x "));
        assertEquals(line, 11, line.split("some_mod:").length);
        assertTrue(line, line.endsWith(" and 90 more kinds"));
    }

    @Test
    public void whatHasAnotherNameByNowIsStillFound() throws IOException {
        BlockState chain = Blocks.IRON_CHAIN.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);
        int before = 4189; // 1.21.4
        CompoundTag palette = new CompoundTag();
        palette.putInt("minecraft:chain[axis=x,waterlogged=false]", 0);
        CompoundTag file = size(1, 1, 1);
        file.putInt("Version", 2);
        file.putInt("DataVersion", before);
        file.put("Palette", palette);
        file.putByteArray("BlockData", new byte[]{0});
        assertEquals(chain, read(DefaultSchematicFormats.SPONGE, file).getDirect(0, 0, 0));

        CompoundTag zero = new CompoundTag();
        CompoundTag one = new CompoundTag();
        for (String axis : new String[]{"x", "y", "z"}) {
            zero.putInt(axis, 0);
            one.putInt(axis, 1);
        }
        CompoundTag properties = new CompoundTag();
        properties.putString("axis", "x");
        CompoundTag state = new CompoundTag();
        state.putString("Name", "minecraft:chain");
        state.put("Properties", properties);
        ListTag states = new ListTag();
        states.add(state);
        CompoundTag region = new CompoundTag();
        region.put("Position", zero);
        region.put("Size", one);
        region.put("BlockStatePalette", states);
        region.putLongArray("BlockStates", new long[]{0});
        CompoundTag regions = new CompoundTag();
        regions.put("all", region);
        file = new CompoundTag();
        file.putInt("Version", 7);
        file.putInt("MinecraftDataVersion", before);
        file.put("Regions", regions);
        assertEquals(chain, read(DefaultSchematicFormats.LITEMATICA, file).getDirect(0, 0, 0));
        assertEquals(chat.toString(), 0, chat.size());
    }

    @Test
    public void spongeVersion3IsRead() throws IOException {
        CompoundTag palette = new CompoundTag();
        palette.putInt("minecraft:air", 0);
        palette.putInt("minecraft:spruce_log[axis=x]", 1);
        palette.putInt("minecraft:red_wool", 200); // which takes two bytes
        CompoundTag blocks = new CompoundTag();
        blocks.put("Palette", palette);
        blocks.putByteArray("Data", new byte[]{0, 1, (byte) 0xC8, 1});
        CompoundTag schematic = size(3, 1, 1);
        schematic.putInt("Version", 3);
        schematic.put("Blocks", blocks);
        CompoundTag file = new CompoundTag();
        file.put("Schematic", schematic);

        IStaticSchematic read = read(DefaultSchematicFormats.SPONGE, file);
        assertEquals(3, read.widthX());
        assertEquals(Blocks.AIR.defaultBlockState(), read.getDirect(0, 0, 0));
        assertEquals(Blocks.SPRUCE_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X), read.getDirect(1, 0, 0));
        assertEquals(Blocks.RED_WOOL.defaultBlockState(), read.getDirect(2, 0, 0));
        assertEquals(chat.toString(), 0, chat.size());
    }

    @Test
    public void whyAFileIsRefusedIsSaidInChat() throws IOException {
        BuilderProcess builder = new BuilderProcess(TestBaritone.with(TestBaritone.context((proxy, method, args) -> {
            throw new UnsupportedOperationException(method.getName());
        })));
        CompoundTag tooNew = new CompoundTag();
        tooNew.putInt("Version", 99);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        NbtIo.writeCompressed(tooNew, out);
        File file = folder.newFile("house.schem");
        Files.write(file.toPath(), out.toByteArray());
        assertFalse(builder.build("house", file, new Vec3i(0, 64, 0)));
        assertTrue(chat.toString(), chat.stream().anyMatch(line -> line.contains("house.schem") && line.contains("99")));

        file = folder.newFile("empty.schem");
        assertNotNull(file);
        chat.clear();
        assertFalse(builder.build("empty", file, new Vec3i(0, 64, 0)));
        assertTrue(chat.toString(), chat.stream().anyMatch(line -> line.contains("empty.schem")));
    }
}
