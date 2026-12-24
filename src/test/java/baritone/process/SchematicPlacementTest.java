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

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.Settings;
import baritone.api.schematic.ISchematic;
import baritone.api.utils.BetterBlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Where in the world the blocks of a schematic file end up, with the settings that turn, move and cut it.
 */
public class SchematicPlacementTest {

    private static final int X = 100;
    private static final int Y = 64;
    private static final int Z = -200;

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private Settings settings;
    private Baritone baritone;
    private BuilderProcess builder;
    private File file;

    @Before
    public void setUp() throws IOException {
        settings = TestSettings.get();
        baritone = TestBaritone.with(TestBaritone.context((proxy, method, args) -> {
            throw new UnsupportedOperationException(method.getName());
        }));
        builder = new BuilderProcess(baritone);

        // 5 wide, 2 high and 3 long, of glass, with gold at the lowest corner
        CompoundTag palette = new CompoundTag();
        palette.putInt("minecraft:gold_block", 0);
        palette.putInt("minecraft:glass", 1);
        byte[] blocks = new byte[5 * 2 * 3];
        for (int i = 1; i < blocks.length; i++) {
            blocks[i] = 1;
        }
        CompoundTag schematic = new CompoundTag();
        schematic.putInt("Version", 2);
        schematic.putShort("Width", (short) 5);
        schematic.putShort("Height", (short) 2);
        schematic.putShort("Length", (short) 3);
        schematic.put("Palette", palette);
        schematic.putByteArray("BlockData", blocks);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        NbtIo.writeCompressed(schematic, out);
        file = folder.newFile("test.schem");
        Files.write(file.toPath(), out.toByteArray());
    }

    @After
    public void restore() {
        settings.buildOnlySelection.reset();
        settings.buildInLayers.reset();
        settings.layerHeight.reset();
        settings.buildSchematicRotation.reset();
        settings.buildSchematicMirror.reset();
        settings.schematicOrientationX.reset();
        settings.schematicOrientationY.reset();
        settings.schematicOrientationZ.reset();
    }

    // every place that the builder cares about, and what it wants there
    private Map<BetterBlockPos, Block> build() {
        assertTrue(builder.build("test", file, new Vec3i(X, Y, Z)));
        ISchematic schematic = (ISchematic) TestBaritone.get(BuilderProcess.class, builder, "schematic");
        Vec3i origin = (Vec3i) TestBaritone.get(BuilderProcess.class, builder, "origin");
        Map<BetterBlockPos, Block> wanted = new HashMap<>();
        for (int x = X - 20; x <= X + 20; x++) {
            for (int y = Y - 10; y <= Y + 10; y++) {
                for (int z = Z - 20; z <= Z + 20; z++) {
                    if (schematic.inSchematic(x - origin.getX(), y - origin.getY(), z - origin.getZ(), null)) {
                        wanted.put(new BetterBlockPos(x, y, z), schematic.desiredState(x - origin.getX(), y - origin.getY(), z - origin.getZ(), null, Collections.emptyList()).getBlock());
                    }
                }
            }
        }
        return wanted;
    }

    // the lowest and the highest corner
    private static String box(Map<BetterBlockPos, Block> blocks) {
        int[] min = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
        int[] max = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (BetterBlockPos pos : blocks.keySet()) {
            int[] p = {pos.x - X, pos.y - Y, pos.z - Z};
            for (int i = 0; i < 3; i++) {
                min[i] = Math.min(min[i], p[i]);
                max[i] = Math.max(max[i], p[i]);
            }
        }
        return String.format("%s,%s,%s to %s,%s,%s", min[0], min[1], min[2], max[0], max[1], max[2]);
    }

    @Test
    public void theHighestCoordinateIsTheOrigin() {
        assertEquals("0,0,0 to 4,1,2", box(build()));
        settings.schematicOrientationX.value = true;
        assertEquals("-4,0,0 to 0,1,2", box(build()));
        settings.schematicOrientationX.value = false;
        settings.schematicOrientationY.value = true;
        assertEquals("0,-1,0 to 4,0,2", box(build()));
        settings.schematicOrientationY.value = false;
        settings.schematicOrientationZ.value = true;
        assertEquals("0,0,-2 to 4,1,0", box(build()));
        settings.schematicOrientationX.value = true;
        settings.buildSchematicRotation.value = Rotation.CLOCKWISE_90;
        assertEquals("it's 3 wide and 5 long now", "-2,0,-4 to 0,1,0", box(build()));
    }

    @Test
    public void onlyTheSelectionIsBuiltHoweverItIsTurned() {
        for (Rotation rotation : Rotation.values()) {
            for (Mirror mirror : Mirror.values()) {
                for (int orientation = 0; orientation < 8; orientation++) {
                    settings.buildSchematicRotation.value = rotation;
                    settings.buildSchematicMirror.value = mirror;
                    settings.schematicOrientationX.value = (orientation & 1) != 0;
                    settings.schematicOrientationY.value = (orientation & 2) != 0;
                    settings.schematicOrientationZ.value = (orientation & 4) != 0;
                    settings.buildOnlySelection.value = false;
                    baritone.getSelectionManager().removeAllSelections();
                    Map<BetterBlockPos, Block> expected = build();
                    assertEquals(5 * 2 * 3, expected.size());

                    // the lower layer around the gold, and one block somewhere else
                    BetterBlockPos gold = expected.keySet().stream().filter(pos -> expected.get(pos) == Blocks.GOLD_BLOCK).findFirst().get();
                    BetterBlockPos other = expected.keySet().stream().filter(pos -> Math.abs(pos.x - gold.x) + Math.abs(pos.z - gold.z) == 6 && pos.y != gold.y).findFirst().get();
                    settings.buildOnlySelection.value = true;
                    baritone.getSelectionManager().addSelection(new BetterBlockPos(gold.x - 1, gold.y, gold.z - 1), new BetterBlockPos(gold.x + 1, gold.y, gold.z + 1));
                    baritone.getSelectionManager().addSelection(other, other);
                    expected.keySet().removeIf(pos -> !pos.equals(other) && (Math.abs(pos.x - gold.x) > 1 || pos.y != gold.y || Math.abs(pos.z - gold.z) > 1));
                    assertEquals(5, expected.size());
                    assertEquals(rotation + " " + mirror + " " + orientation, expected, build());
                }
            }
        }
    }

    @Test
    public void layersStopWhereTheSelectionDoes() {
        settings.buildOnlySelection.value = true;
        settings.buildInLayers.value = true;
        settings.schematicOrientationY.value = true; // so it's from y 63 to 64
        baritone.getSelectionManager().addSelection(new BetterBlockPos(X, Y - 1, Z), new BetterBlockPos(X, Y - 1, Z));
        build();
        assertEquals("the lower one of two", 1, builder.stopAtHeight);
        settings.layerHeight.value = 0;
        build();
        assertEquals(1, builder.stopAtHeight);
    }
}
