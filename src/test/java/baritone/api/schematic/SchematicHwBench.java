package baritone.api.schematic;

import baritone.HwBoot;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

// Benchmark, never part of a pull request: a full pass of desiredState over a 64x64x64 schematic, wrapped the way
// BuilderProcess wraps it (mirror, then rotate), with an empty and a 30 state placeable list.
public class SchematicHwBench {

    @Test
    public void bench() {
        HwBoot.settings();
        List<BlockState> palette = new ArrayList<>();
        for (Block b : new Block[]{Blocks.STONE, Blocks.OAK_PLANKS, Blocks.OAK_STAIRS, Blocks.OAK_LOG, Blocks.GLASS, Blocks.OAK_DOOR, Blocks.TORCH, Blocks.WALL_TORCH, Blocks.COBBLESTONE_WALL, Blocks.OAK_FENCE, Blocks.LADDER, Blocks.CHEST}) {
            palette.addAll(b.getStateDefinition().getPossibleStates());
        }
        final BlockState air = Blocks.AIR.defaultBlockState();
        final BlockState[] cells = new BlockState[64 * 64 * 64];
        Random r = new Random(1);
        for (int i = 0; i < cells.length; i++) {
            cells[i] = r.nextInt(3) == 0 ? air : palette.get(r.nextInt(palette.size()));
        }
        ISchematic inner = new ISchematic() {
            public BlockState desiredState(int x, int y, int z, BlockState current, List<BlockState> approxPlaceable) {
                return cells[(y * 64 + z) * 64 + x];
            }

            public int widthX() {
                return 64;
            }

            public int heightY() {
                return 64;
            }

            public int lengthZ() {
                return 64;
            }
        };
        ISchematic s = new RotatedSchematic(new MirroredSchematic(inner, Mirror.FRONT_BACK), Rotation.CLOCKWISE_90);
        List<BlockState> inv = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            inv.add(palette.get((i * 37) % palette.size()));
        }
        for (String kind : new String[]{"empty", "inv30"}) {
            double[] ms = new double[9];
            long sink = 0;
            for (int k = -5; k < ms.length; k++) {
                List<BlockState> placeable = kind.equals("empty") ? new ArrayList<>() : new ArrayList<>(inv); // the builder builds a fresh list each tick
                long t = System.nanoTime();
                sink = 0;
                for (int y = 0; y < 64; y++) {
                    for (int z = 0; z < 64; z++) {
                        for (int x = 0; x < 64; x++) {
                            BlockState b = s.desiredState(x, y, z, air, placeable);
                            sink = sink * 31 + Block.getId(b);
                        }
                    }
                }
                if (k >= 0) {
                    ms[k] = (System.nanoTime() - t) / 1e6;
                }
            }
            HwBoot.out("schematic.pass_" + kind, HwBoot.median(ms), "ms");
            HwBoot.note("schematic.hash_" + kind, Long.toHexString(sink));
        }
    }
}
