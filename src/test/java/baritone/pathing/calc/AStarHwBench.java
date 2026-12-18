package baritone.pathing.calc;

import baritone.HwBoot;
import baritone.api.Settings;
import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalComposite;
import baritone.api.pathing.goals.GoalXZ;
import baritone.api.utils.BetterBlockPos;
import baritone.pathing.movement.CalculationContext;
import baritone.utils.BlockStateInterface;
import baritone.utils.ToolSet;
import baritone.utils.pathing.BetterWorldBorder;
import baritone.utils.pathing.Favoring;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import org.junit.Test;

import java.util.Optional;

// Benchmark, never part of a pull request. Baritone's own A* over made up overworld terrain, without the game:
// walking searches to one goal, and searches to the nearest of many goals as #mine makes them.
public class AStarHwBench {

    private static final int MIN_Y = -64;
    private static final int HEIGHT = 384;

    private static BlockState air, stone, dirt, grass, water, log, leaves, gravel, plant;

    private static int surface(int x, int z) {
        return 64 + (int) Math.round(6 * Math.sin(x / 13.0) + 5 * Math.cos(z / 17.0) + 3 * Math.sin((x + z) / 7.0));
    }

    private static long hash(int x, int y, int z) {
        long h = x * 0x9E3779B97F4A7C15L ^ y * 0xC2B2AE3D27D4EB4FL ^ z * 0x165667B19E3779F9L;
        h = (h ^ (h >>> 29)) * 0xBF58476D1CE4E5B9L;
        return h >>> 20;
    }

    private static final class World extends BlockStateInterface {

        World() {
            super(new BetterWorldBorder(new WorldBorder()), MIN_Y, HEIGHT);
        }

        @Override
        protected BlockState getUncached(int x, int y, int z) {
            return blockAt(x, y + minY, z);
        }

        static BlockState blockAt(int x, int y, int z) {
            int top = surface(x, z);
            if (y > top) {
                if (y <= 62) {
                    return water;
                }
                // a tree on some columns: four logs and a cap of leaves
                int tx = Math.floorDiv(x + 2, 5) * 5, tz = Math.floorDiv(z + 2, 5) * 5;
                if ((hash(tx, 777, tz) & 3) == 0 && surface(tx, tz) > 62) {
                    int base = surface(tx, tz);
                    if (x == tx && z == tz && y <= base + 4) {
                        return log;
                    }
                    if (y >= base + 4 && y <= base + 6 && Math.abs(x - tx) <= 2 && Math.abs(z - tz) <= 2) {
                        return leaves;
                    }
                }
                if (y == top + 1 && top > 62 && (hash(x, 778, z) & 7) == 0) {
                    return plant;
                }
                return air;
            }
            if (y == top) {
                return top > 62 ? grass : gravel;
            }
            if (y > top - 3) {
                return dirt;
            }
            return stone;
        }

        @Override
        public boolean isLoaded(int x, int z) {
            return true;
        }

        @Override
        public boolean worldContainsLoadedChunk(int blockX, int blockZ) {
            return true;
        }
    }

    @Test
    public void bench() {
        Settings settings = HwBoot.settings();
        air = Blocks.AIR.defaultBlockState();
        stone = Blocks.STONE.defaultBlockState();
        dirt = Blocks.DIRT.defaultBlockState();
        grass = Blocks.GRASS_BLOCK.defaultBlockState();
        water = Blocks.WATER.defaultBlockState();
        log = Blocks.OAK_LOG.defaultBlockState();
        leaves = Blocks.OAK_LEAVES.defaultBlockState();
        gravel = Blocks.GRAVEL.defaultBlockState();
        plant = Blocks.SHORT_GRASS.defaultBlockState();

        boolean potions = settings.considerPotionEffects.value;
        settings.considerPotionEffects.value = false;
        final ToolSet tools;
        try {
            tools = new ToolSet(null) {
                @Override
                public double getStrVsBlock(BlockState state) {
                    float hardness = state.getDestroySpeed(null, null);
                    return hardness < 0 ? 0 : 1 / (hardness * 30 + 1);
                }
            };
        } finally {
            settings.considerPotionEffects.value = potions;
        }

        // one goal each: 24 walks of 150 to 350 blocks to a column
        final int[][] routes = new int[24][];
        for (int i = 0; i < routes.length; i++) {
            int sx = (int) (hash(i, 1, 0) % 2000) - 1000, sz = (int) (hash(i, 2, 0) % 2000) - 1000;
            double angle = (hash(i, 3, 0) % 6283) / 1000.0;
            int dist = 150 + (int) (hash(i, 4, 0) % 200);
            routes[i] = new int[]{sx, sz, sx + (int) (Math.cos(angle) * dist), sz + (int) (Math.sin(angle) * dist)};
        }
        run("astar.walk", routes, tools, false);
        // the nearest of 64 goals, as #mine: 16 searches
        final int[][] mines = new int[16][];
        System.arraycopy(routes, 0, mines, 0, mines.length);
        run("astar.mine64", mines, tools, true);
    }

    private static void run(String name, int[][] routes, ToolSet tools, boolean many) {
        final double[] rate = new double[5];
        final double[] time = new double[5];
        long nodes = 0, hash = 0;
        int found = 0;
        for (int k = -2; k < rate.length; k++) {
            nodes = 0;
            hash = 0;
            found = 0;
            long spent = 0;
            for (int[] r : routes) {
                // a fresh world and context per search, as the game makes them
                CalculationContext context = new CalculationContext(null, true, null, null, new World(), tools, false, false, true, 0, 1.0f) {};
                int sy = surface(r[0], r[1]) + 1;
                Goal goal;
                if (many) {
                    Goal[] goals = new Goal[64];
                    for (int g = 0; g < goals.length; g++) {
                        int gx = r[2] + (int) (hash(g, 5, r[0]) % 96) - 48, gz = r[3] + (int) (hash(g, 6, r[0]) % 96) - 48;
                        goals[g] = new GoalBlock(gx, surface(gx, gz) - 2 - (int) (hash(g, 7, r[0]) % 12), gz);
                    }
                    goal = mineGoal(goals);
                } else {
                    goal = new GoalXZ(r[2], r[3]);
                }
                AStarPathFinder search = new AStarPathFinder(new BetterBlockPos(r[0], sy, r[1]), r[0], sy, r[1], goal, new Favoring(null, context), context);
                // calculate0 and not calculate, which reports to the chat of a game that isn't there
                call(context, "claimSearchCaches");
                long t = System.nanoTime();
                Optional<IPath> path = search.calculate0(60000L, 60000L);
                spent += System.nanoTime() - t;
                call(context, "releaseSearchCaches");
                nodes += search.numNodesConsidered;
                if (k == -2 && System.getenv("HWBENCH_DEBUG") != null) {
                    System.out.println("DEBUG " + name + " " + java.util.Arrays.toString(r) + " nodes=" + search.numNodesConsidered + " ms=" + (System.nanoTime() - t) / 1000000 + " found=" + (path.isPresent() && goal.isInGoal(path.get().getDest())));
                }
                if (path.isPresent()) {
                    if (goal.isInGoal(path.get().getDest())) {
                        found++;
                    }
                    for (BetterBlockPos p : path.get().positions()) {
                        hash = hash * 31 + p.hashCode();
                    }
                }
            }
            if (k >= 0) {
                rate[k] = nodes / (spent / 1e9) / 1000;
                time[k] = spent / 1e6 / routes.length;
            }
        }
        HwBoot.out(name + "_nodes_per_s", HwBoot.median(rate), "k nodes/s");
        HwBoot.out(name + "_per_search", HwBoot.median(time), "ms/search");
        HwBoot.note(name + "_result", nodes + " nodes, " + found + "/" + routes.length + " reached the goal, paths " + Long.toHexString(hash));
    }

    // the stack's searches take their tables from the context and give them back, upstream's have nothing to take
    private static void call(CalculationContext context, String name) {
        try {
            CalculationContext.class.getMethod(name).invoke(context);
        } catch (NoSuchMethodException e) {
            // upstream
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    // what MineProcess makes of its goals in this tree
    private static Goal mineGoal(Goal[] goals) {
        try {
            Class<?> ores = Class.forName("baritone.process.MineProcess$GoalOres");
            java.lang.reflect.Method of = ores.getDeclaredMethod("of", Goal[].class);
            of.setAccessible(true);
            return (Goal) of.invoke(null, (Object) goals);
        } catch (ClassNotFoundException e) {
            return new GoalComposite(goals);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
