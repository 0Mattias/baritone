package baritone.bench;

import baritone.Baritone;
import baritone.api.BaritoneAPI;
import baritone.api.Settings;
import baritone.api.event.events.TickEvent;
import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalComposite;
import baritone.api.pathing.goals.GoalXZ;
import baritone.api.schematic.AbstractSchematic;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.BlockOptionalMetaLookup;
import baritone.api.utils.PathCalculationResult;
import baritone.cache.CachedChunk;
import baritone.cache.ChunkPacker;
import baritone.pathing.calc.AStarPathFinder;
import baritone.pathing.movement.CalculationContext;
import baritone.utils.pathing.Favoring;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.io.PrintStream;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Not part of Baritone. Runs jobs in a real game and measures what they cost. Started with -Dbaritone.bench=gen or run.
 */
public final class Bench {

    private static final com.sun.management.ThreadMXBean THREADS = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
    private static final int VIEW = System.getenv("BENCH_VIEW") == null ? 8 : Integer.parseInt(System.getenv("BENCH_VIEW")) - 4;
    private static final String MODE = System.getProperty("baritone.bench");
    private static final String WANTED = System.getProperty("baritone.bench.jobs", "fixed,walk,mine,build,farm,explore,elytra");
    private static final long SEED = 146008555100680L;
    private static final int PLATFORM = 150;

    public static volatile boolean skipRender;

    private static Thread gameThread;
    private static int depth;
    private static long spent;
    private static long spentBytes;
    private static long tickStart;

    private static PrintStream out;
    private static Baritone baritone;
    private static Iterator<Runnable> steps;
    private static int waitTicks;
    private static BooleanSupplier waitFor;
    private static int waitLimit;
    private static Job job;
    private static BlockPos spawn;

    private Bench() {}

    // ---------------------------------------------------------------- hooks

    private static final StringBuilder SLOW_AT = new StringBuilder();

    public static long begin() {
        if (Thread.currentThread() != gameThread) {
            return 0;
        }
        if (depth++ == 0) {
            if (job != null) {
                spentBytes -= THREADS.getThreadAllocatedBytes(gameThread.threadId());
            }
            return System.nanoTime();
        }
        return 0;
    }

    public static void end(long start) {
        if (Thread.currentThread() != gameThread) {
            return;
        }
        if (--depth == 0) {
            long took = System.nanoTime() - start;
            spent += took;
            if (job != null) {
                if (took > 5_000_000) {
                    java.time.Instant now = java.time.Instant.now();
                    SLOW_AT.append("SLOWAT ").append(job.name).append(' ').append(job.ticks).append(' ').append(took).append(' ').append(now.getEpochSecond()).append(String.format("%09d", now.getNano())).append('\n');
                }
                spentBytes += THREADS.getThreadAllocatedBytes(gameThread.threadId());
            }
        }
    }

    private static int searchedAt;
    private static final List<Integer> foundAfter = new ArrayList<>();
    private static final List<Long> FRAMES = new ArrayList<>();
    private static long frameBytes;

    public static long beginFrame() {
        if (job == null) {
            return 0;
        }
        frameBytes -= THREADS.getThreadAllocatedBytes(gameThread.threadId());
        cardNow = 0;
        return System.nanoTime();
    }

    private static long cardTime;
    private static long vertices;

    /** What the graphics card's driver takes. Without a card, as here, that's a program that draws, and has nothing to do with Baritone */
    public static void card(long took, int count) {
        cardTime += took;
        vertices += count;
        cardNow += took;
    }

    private static long cardNow;
    private static int leftOut;
    private static int wronglyLeftOut;

    /** Whether any of the lines of a goal that isn't drawn would have been in the picture, by the game's own matrices */
    public static void leftOut(com.mojang.blaze3d.vertex.PoseStack stack, double x, double y, double z) {
        leftOut++;
        if (!wants("drawcheck")) {
            return;
        }
        org.joml.Matrix4f all = new org.joml.Matrix4f(com.mojang.blaze3d.systems.RenderSystem.getProjectionMatrix()).mul(com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrix()).mul(stack.last().pose());
        for (int i = 0; i < 1000; i++) {
            org.joml.Vector4f at = all.transform(new org.joml.Vector4f((float) x + (i % 10) / 9F, (float) y + (i / 10 % 10) / 4.5F, (float) z + (i / 100) / 9F, 1));
            if (at.w > 0 && Math.abs(at.x) <= at.w && Math.abs(at.y) <= at.w && Math.abs(at.z) <= at.w) {
                wronglyLeftOut++;
                return;
            }
        }
    }

    public static void endFrame(long start) {
        if (start != 0 && job != null) {
            FRAMES.add(System.nanoTime() - start - cardNow);
            frameBytes += THREADS.getThreadAllocatedBytes(gameThread.threadId());
        }
    }

    public static void start(Baritone b) {
        if (MODE == null || gameThread != null) {
            return;
        }
        gameThread = Thread.currentThread();
        baritone = b;
        try {
            out = new PrintStream(Files.newOutputStream(Paths.get(System.getProperty("baritone.bench.out", "bench.txt"))), true);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        List<Runnable> all = MODE.equals("gen") ? gen() : run();
        steps = all.iterator();
    }

    /** From GameEventHandler.onTick, before Baritone does anything */
    public static void preTick(TickEvent event) {
        if (MODE == null) {
            return;
        }
        // what Baritone did since the last tick started belongs to that tick
        if (job != null) {
            job.tick(spent, spentBytes);
        }
        spent = 0;
        spentBytes = 0;
        tickStart = System.nanoTime();
        try {
            advance();
        } catch (Throwable t) {
            t.printStackTrace();
            say("FAILED " + t);
            quit(3);
        }
        if (job == null) {
            spentBytes = 0;
        }
    }

    /** From GameEventHandler.onPostTick */
    public static void postTick() {
        if (job != null) {
            job.wholeTicks.add(System.nanoTime() - tickStart);
        }
    }

    private static void advance() {
        if (job != null) {
            job.ticks++;
            if (job.ticks % 20 == 0) {
                job.sampleThreads();
            }
            if (job.ticks < job.maxTicks && !(job.ticks > 40 && job.done.getAsBoolean())) {
                return;
            }
            finishJob();
        }
        if (waitTicks > 0) {
            waitTicks--;
            return;
        }
        if (waitFor != null) {
            if (!waitFor.getAsBoolean()) {
                if (--waitLimit > 0) {
                    return;
                }
                say("WAITED TOO LONG");
            }
            waitFor = null;
        }
        if (!steps.hasNext()) {
            say("END");
            quit(0);
            return;
        }
        steps.next().run();
    }

    private static final List<String> SAID = Collections.synchronizedList(new ArrayList<>());

    private static void quit(int code) {
        out.print(SLOW_AT);
        out.close();
        System.out.println("BENCH QUIT " + code);
        // halt leaves the profile empty otherwise
        for (jdk.jfr.Recording recording : jdk.jfr.FlightRecorder.isAvailable() && System.getProperty("baritone.bench.jfr") != null ? jdk.jfr.FlightRecorder.getFlightRecorder().getRecordings() : List.<jdk.jfr.Recording>of()) {
            try {
                recording.dump(Paths.get(System.getProperty("baritone.bench.jfr")));
            } catch (java.io.IOException e) {
                e.printStackTrace();
            }
        }
        Runtime.getRuntime().halt(code);
    }

    private static void say(String line) {
        out.println(line);
        System.out.println("BENCH " + line);
    }

    // ---------------------------------------------------------------- one job

    private static final class Job {

        final String name;
        final int maxTicks;
        final BooleanSupplier done;
        final Supplier<String> result;
        int ticks;
        final List<Long> ours = new ArrayList<>();
        final List<Long> wholeTicks = new ArrayList<>();
        long bytes;
        final Map<Long, long[]> before = new HashMap<>();
        final Map<Long, long[]> latest = new HashMap<>();
        final Map<Long, String> names = new HashMap<>();
        long gcTime;
        long gcCount;
        long startedAt;

        Job(String name, int maxTicks, BooleanSupplier done, Supplier<String> result) {
            this.name = name;
            this.maxTicks = maxTicks;
            this.done = done;
            this.result = result;
        }

        void tick(long ns, long bytes) {
            if (ticks > 0) {
                ours.add(ns);
                this.bytes += bytes;
            }
        }

        void sampleThreads() {
            for (long id : THREADS.getAllThreadIds()) {
                long cpu = THREADS.getThreadCpuTime(id);
                long mem = THREADS.getThreadAllocatedBytes(id);
                if (cpu >= 0 && mem >= 0) {
                    latest.put(id, new long[]{cpu, mem});
                    if (!names.containsKey(id)) {
                        java.lang.management.ThreadInfo info = THREADS.getThreadInfo(id);
                        names.put(id, info == null ? "?" : info.getThreadName());
                    }
                }
            }
        }
    }

    private static void startJob(String name, int maxTicks, BooleanSupplier done, Supplier<String> result, Runnable start) {
        Job j = new Job(name, maxTicks, done, result);
        System.gc();
        j.sampleThreads();
        j.before.putAll(j.latest);
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            j.gcTime -= gc.getCollectionTime();
            j.gcCount -= gc.getCollectionCount();
        }
        FRAMES.clear();
        frameBytes = 0;
        cardTime = 0;
        vertices = 0;
        leftOut = 0;
        wronglyLeftOut = 0;
        skipRender = !name.startsWith("draw");
        long bytes = THREADS.getThreadAllocatedBytes(gameThread.threadId());
        j.startedAt = System.nanoTime();
        start.run();
        say(String.format(Locale.ROOT, "START %s ms=%.2f MB=%.2f", name, (System.nanoTime() - j.startedAt) / 1e6, (THREADS.getThreadAllocatedBytes(gameThread.threadId()) - bytes) / 1e6));
        spent = 0;
        spentBytes = 0;
        job = j;
        // begin() has already run for this tick, so its bytes would be missing their other half
        if (depth > 0) {
            spentBytes = -THREADS.getThreadAllocatedBytes(gameThread.threadId());
        }
    }

    private static void finishJob() {
        Job j = job;
        job = null;
        skipRender = false;
        j.sampleThreads();
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            j.gcTime += gc.getCollectionTime();
            j.gcCount += gc.getCollectionCount();
        }
        String result = j.result.get();
        long baritoneCpu = 0;
        long baritoneMem = 0;
        long poolCpu = 0;
        long poolMem = 0;
        long serverCpu = 0;
        long forkCpu = 0;
        for (Map.Entry<Long, long[]> e : j.latest.entrySet()) {
            long[] was = j.before.getOrDefault(e.getKey(), new long[2]);
            long cpu = e.getValue()[0] - was[0];
            long mem = e.getValue()[1] - was[1];
            String n = j.names.get(e.getKey());
            if (n.startsWith("Baritone-")) {
                baritoneCpu += cpu;
                baritoneMem += mem;
            } else if (n.startsWith("pool-")) {
                poolCpu += cpu;
                poolMem += mem;
            } else if (n.startsWith("Server thread")) {
                serverCpu += cpu;
            } else if (n.startsWith("ForkJoinPool")) {
                forkCpu += cpu;
            }
        }
        long[] ours = j.ours.stream().mapToLong(Long::longValue).toArray();
        long[] whole = j.wholeTicks.stream().mapToLong(Long::longValue).toArray();
        say(String.format(Locale.ROOT, "JOB %s ticks=%d seconds=%.1f main_ms=%.2f main_us_per_tick=%.2f p50_us=%.1f p99_us=%.1f max_us=%.1f top5_us=%s main_MB=%.2f main_KB_per_tick=%.2f bg_cpu_ms=%.1f bg_MB=%.2f pool_cpu_ms=%.1f pool_MB=%.2f server_ms=%.0f fork_ms=%.1f gc_ms=%d gcs=%d whole_p50_us=%.1f whole_p99_us=%.1f whole_max_us=%.1f result=%s",
                j.name, j.ticks, (System.nanoTime() - j.startedAt) / 1e9, sum(ours) / 1e6, sum(ours) / 1e3 / Math.max(1, ours.length),
                at(ours, 0.5) / 1e3, at(ours, 0.99) / 1e3, at(ours, 1) / 1e3, top(ours), j.bytes / 1e6, j.bytes / 1e3 / Math.max(1, ours.length),
                baritoneCpu / 1e6, baritoneMem / 1e6, poolCpu / 1e6, poolMem / 1e6, serverCpu / 1e6, forkCpu / 1e6, j.gcTime, j.gcCount,
                at(whole, 0.5) / 1e3, at(whole, 0.99) / 1e3, at(whole, 1) / 1e3, result));
        if (!FRAMES.isEmpty()) {
            long[] frames = FRAMES.stream().mapToLong(Long::longValue).toArray();
            say("LEFTOUT " + j.name + " " + leftOut + " wrongly " + wronglyLeftOut);
            say(String.format(Locale.ROOT, "FIXED %s-frame n=%d frame_us=%.1f frame_p50=%.1f frame_p99=%.1f frame_max=%.1f frame_KB=%.1f card_us=%.1f vertices=%.0f", j.name, frames.length, sum(frames) / 1e3 / frames.length, at(frames, 0.5) / 1e3, at(frames, 0.99) / 1e3, at(frames, 1) / 1e3, frameBytes / 1e3 / frames.length, cardTime / 1e3 / frames.length, (double) vertices / frames.length));
        }
        StringBuilder slow = new StringBuilder();
        for (int i = 0; i < ours.length; i++) {
            if (ours[i] > 5_000_000) {
                slow.append(' ').append(i).append(':').append(ours[i] / 1000);
            }
        }
        say("SLOW " + j.name + slow);
    }

    private static long sum(long[] a) {
        return Arrays.stream(a).sum();
    }

    private static double at(long[] a, double part) {
        if (a.length == 0) {
            return 0;
        }
        long[] s = a.clone();
        Arrays.sort(s);
        return s[(int) Math.min(s.length - 1, Math.floor(s.length * part))];
    }

    private static String top(long[] a) {
        long[] s = a.clone();
        Arrays.sort(s);
        StringBuilder b = new StringBuilder();
        for (int i = s.length - 1; i >= 0 && i > s.length - 6; i--) {
            b.append(b.length() == 0 ? "" : ",").append(s[i] / 1000);
        }
        return b.toString();
    }

    // ---------------------------------------------------------------- the world

    private static Minecraft mc() {
        return Minecraft.getInstance();
    }

    private static void command(String... commands) {
        MinecraftServer server = mc().getSingleplayerServer();
        server.submit(() -> {
            CommandSourceStack source = server.createCommandSourceStack().withPermission(4).withSuppressedOutput();
            for (String c : commands) {
                server.getCommands().performPrefixedCommand(source, c);
            }
        }).join();
    }

    private static ServerLevel overworld() {
        return mc().getSingleplayerServer().overworld();
    }

    private static void waitTicks(int ticks) {
        waitTicks = ticks;
    }

    private static boolean chunksHere(int radius) {
        if (mc().player == null || mc().level == null || mc().screen != null) {
            return false;
        }
        int cx = mc().player.blockPosition().getX() >> 4;
        int cz = mc().player.blockPosition().getZ() >> 4;
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                if (mc().level.getChunkSource().getChunk(cx + x, cz + z, ChunkStatus.FULL, false) == null) {
                    return false;
                }
            }
        }
        return true;
    }

    private static void waitForChunks(int radius) {
        waitFor = () -> chunksHere(radius);
        waitLimit = 1200 + 40 * (radius - 8) * (radius + 8);
    }

    private static List<Runnable> gen() {
        List<Runnable> s = new ArrayList<>();
        s.add(() -> {
            waitFor = () -> mc().screen instanceof TitleScreen;
            waitLimit = 2400;
        });
        s.add(() -> {
            GameRules rules = new GameRules(WorldDataConfiguration.DEFAULT.enabledFeatures());
            LevelSettings settings = new LevelSettings("bench", GameType.SURVIVAL, false, Difficulty.PEACEFUL, true, rules, WorldDataConfiguration.DEFAULT);
            mc().createWorldOpenFlows().createFreshLevel("bench", settings, new WorldOptions(SEED, true, false), WorldPresets::createNormalWorldDimensions, new TitleScreen());
        });
        s.add(() -> waitForChunks(6));
        s.add(() -> {
            command("gamerule doMobSpawning false", "gamerule doDaylightCycle false", "gamerule doWeatherCycle false", "gamerule randomTickSpeed 0",
                    "gamerule doFireTick false", "gamerule spawnRadius 0", "time set noon", "weather clear", "gamemode spectator @a");
            spawn = overworld().getSharedSpawnPos();
            say("SPAWN " + spawn);
        });
        for (int[] stop : tour()) {
            s.add(() -> command("tp @a " + (spawn.getX() + stop[0]) + " 150 " + (spawn.getZ() + stop[1])));
            s.add(() -> waitTicks(20));
            s.add(() -> waitForChunks(9));
        }
        s.add(() -> command("tp @a " + (spawn.getX() + 1000) + " 170 " + spawn.getZ()));
        s.add(() -> waitTicks(20));
        s.add(() -> waitForChunks(7));
        s.add(Bench::makeFields);
        for (int i = -2; i <= 12; i++) {
            int x = i * 100;
            s.add(() -> command("execute in minecraft:the_nether run tp @a " + x + " 70 0"));
            s.add(() -> waitTicks(40));
            s.add(() -> waitForChunks(9));
        }
        s.add(() -> {
            command("execute in minecraft:overworld run tp @a " + spawn.getX() + " 150 " + spawn.getZ());
            waitTicks(60);
        });
        s.add(() -> {
            MinecraftServer server = mc().getSingleplayerServer();
            boolean saved = server.submit(() -> server.saveEverything(true, true, true)).join();
            say("SAVED " + saved);
        });
        return s;
    }

    private static List<int[]> tour() {
        List<int[]> stops = new ArrayList<>();
        for (int i = 0; i <= 7; i++) {
            stops.add(new int[]{i * 100, i * 60});
        }
        for (int i = 1; i <= 4; i++) {
            stops.add(new int[]{-i * 120, 0});
            stops.add(new int[]{-i * 120, 200});
            stops.add(new int[]{-i * 120, -200});
        }
        return stops;
    }

    private static int fieldX() {
        return spawn.getX() + 1000;
    }

    private static final int BUILD = 64;

    private static BlockState wanted(int x, int y, int z) {
        String[] kinds = {"concrete", "wool", "terracotta"};
        String[] colors = {"white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray", "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black"};
        if (y > 0 && (x % 4 != 0 || z % 4 != 0)) {
            return Blocks.AIR.defaultBlockState();
        }
        int hash = (x * 31 + z * 17 + y * 7) & 0x7fffffff;
        Block block = BuiltInRegistries.BLOCK.getValue(ResourceLocation.withDefaultNamespace(colors[hash % 16] + "_" + kinds[(x / 8 + z / 8) % 3]));
        return block.defaultBlockState();
    }

    private static boolean missing(int x, int y, int z) {
        // only of the sixteen colors of wool, or they wouldn't fit into the inventory
        return (x / 8 + z / 8) % 3 == 1 && new Random(x * 341873128712L + z * 132897987541L + y * 42317861L).nextInt(100) < 25;
    }

    private static void makeFields() {
        ServerLevel level = overworld();
        MinecraftServer server = mc().getSingleplayerServer();
        server.submit(() -> {
            BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
            int x0 = fieldX();
            int z0 = spawn.getZ();
            BlockState stone = Blocks.STONE.defaultBlockState();
            for (int x = -10; x < BUILD + 10; x++) {
                for (int z = -10; z < BUILD + 10; z++) {
                    level.setBlock(p.set(x0 + x, PLATFORM - 1, z0 + z), stone, 2);
                    if (x >= 0 && x < BUILD && z >= 0 && z < BUILD) {
                        for (int y = 0; y < 5; y++) {
                            BlockState state = wanted(x, y, z);
                            if (!state.isAir() && !missing(x, y, z)) {
                                level.setBlock(p.set(x0 + x, PLATFORM + y, z0 + z), state, 2);
                            }
                        }
                    }
                }
            }
            // the farm, on the other side of spawn's row
            int fz = z0 - 100;
            Random random = new Random(5);
            BlockState farmland = Blocks.FARMLAND.defaultBlockState().setValue(net.minecraft.world.level.block.FarmBlock.MOISTURE, 7);
            for (int x = -4; x < 74; x++) {
                for (int z = -4; z < 74; z++) {
                    boolean field = x >= 0 && x < 70 && z >= 0 && z < 70;
                    level.setBlock(p.set(x0 + x, PLATFORM - 2, fz + z), stone, 2);
                    level.setBlock(p.set(x0 + x, PLATFORM - 1, fz + z), field ? farmland : stone, 2);
                    if (field) {
                        level.setBlock(p.set(x0 + x, PLATFORM, fz + z), Blocks.WHEAT.defaultBlockState().setValue(net.minecraft.world.level.block.CropBlock.AGE, random.nextInt(3) == 0 ? 7 : 3), 2);
                    }
                }
            }
        }).join();
        say("FIELDS");
    }

    // ---------------------------------------------------------------- the jobs

    private static void ready(List<Runnable> s, String... commands) {
        s.add(() -> {
            baritone.getPathingBehavior().cancelEverything();
            command("clear @a", "effect clear @a", "gamemode survival @a");
            command("give @a minecraft:netherite_pickaxe[unbreakable={}]", "give @a minecraft:netherite_shovel[unbreakable={}]", "give @a minecraft:netherite_axe[unbreakable={}]",
                    "give @a minecraft:cobblestone 128");
        });
        s.add(() -> {
            command(Arrays.stream(commands).map(c -> c.replace("SX", "" + spawn.getX()).replace("SZ", "" + spawn.getZ()).replace("FX", "" + fieldX())).toArray(String[]::new));
            waitTicks(30);
        });
        s.add(() -> waitForChunks(VIEW));
        s.add(() -> waitTicks(60));
    }

    private static boolean wants(String name) {
        return Arrays.asList(WANTED.split(",")).contains(name);
    }

    private static String where() {
        return mc().player.blockPosition().toShortString().replace(" ", "") + (mc().player.isDeadOrDying() ? ",DEAD" : "");
    }

    private static boolean idle() {
        return !baritone.getPathingBehavior().isPathing() && !baritone.getPathingControlManager().mostRecentInControl().filter(p -> p.isActive()).isPresent();
    }

    private static List<Runnable> run() {
        List<Runnable> s = new ArrayList<>();
        s.add(() -> {
            waitFor = () -> mc().screen instanceof TitleScreen;
            waitLimit = 2400;
        });
        s.add(() -> mc().createWorldOpenFlows().openWorld("bench", () -> {
            throw new IllegalStateException("could not open the world");
        }));
        if (wants("fixed") || wants("landing")) {
            // or grass, leaves and water are a little different in each run, and with them the paths
            s.add(() -> {
                waitFor = () -> mc().getSingleplayerServer() != null && mc().getSingleplayerServer().isReady() && !mc().getSingleplayerServer().getPlayerList().getPlayers().isEmpty();
                waitLimit = 2400;
            });
            s.add(() -> command("tick freeze", "gamerule randomTickSpeed 0"));
        }
        s.add(() -> waitForChunks(VIEW));
        s.add(() -> {
            spawn = overworld().getSharedSpawnPos();
            Settings settings = BaritoneAPI.getSettings();
            settings.allowInventory.value = true;
            settings.elytraTermsAccepted.value = true;
            settings.elytraAutoJump.value = true;
            settings.renderPath.value = false;
        });
        if (wants("fixed")) {
            // not as a spectator, who may not break anything. newer builds know that, and then look at a lot less
            ready(s, "tp @a SX 100 SZ", "gamemode creative @a", "tp @a SX 100 SZ");
            s.add(() -> waitForChunks(VIEW));
            s.add(Bench::fixed);
        }
        if (wants("proof")) {
            ready(s, "tp @a SX 100 SZ", "gamemode spectator @a", "tp @a SX 100 SZ");
            s.add(Bench::proof);
        }
        if (wants("idle")) {
            ready(s, "execute positioned SX 0 SZ positioned over motion_blocking_no_leaves run tp @a ~ ~ ~");
            s.add(() -> startJob("idle", 600, () -> false, Bench::where, () -> {}));
        }
        if (wants("landing")) {
            ready(s, "tp @a SX 200 SZ", "gamemode spectator @a", "tp @a SX 200 SZ");
            s.add(() -> landing("landing-over", true));
            ready(s, "execute in minecraft:the_nether run tp @a 0 70 0", "gamemode spectator @a", "execute in minecraft:the_nether run tp @a 0 70 0");
            s.add(() -> landing("landing-under", false));
        }
        if (wants("walk")) {
            ready(s, "execute positioned SX 0 SZ positioned over motion_blocking_no_leaves run tp @a ~ ~ ~");
            s.add(() -> {
                Goal goal = new GoalXZ(spawn.getX() + 700, spawn.getZ() + 420);
                startJob("walk", 2400, () -> goal.isInGoal(baritone.getPlayerContext().playerFeet()), Bench::where, () -> baritone.getCustomGoalProcess().setGoalAndPath(goal));
            });
        }
        if (wants("mine")) {
            ready(s, "fill SX 0 SZ ~4 3 ~4 air", "execute positioned SX 0 SZ run fill ~ ~ ~ ~4 ~3 ~4 air", "execute positioned SX 0 SZ run fill ~ ~-1 ~ ~4 ~-1 ~4 stone", "execute positioned SX 0 SZ run tp @a ~2 ~ ~2");
            s.add(() -> {
                baritone.getGameEventHandler().onPreTabComplete(new baritone.api.event.events.TabCompleteEvent("#mine")); // as if somebody types it
                waitTicks(60);
            });
            s.add(() -> startJob("mine", 1800, Bench::idle, () -> where() + ",items=" + mc().player.getInventory().items.stream().mapToInt(i -> i.getCount()).sum(),
                    () -> baritone.getMineProcess().mineByName(0, ORES)));
        }
        if (wants("build")) {
            String[] colors = {"white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray", "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black"};
            ready(s, "tp @a FX " + PLATFORM + " " + "SZ", "tp @a FX 156 SZ");
            s.add(() -> command(Arrays.stream(colors).map(c -> "give @a minecraft:" + c + "_wool 64").toArray(String[]::new)));
            s.add(() -> waitTicks(20));
            s.add(() -> startJob("build", 1800, Bench::idle, () -> where() + ",left=" + left(), () -> baritone.getBuilderProcess().build("bench", new Wanted(), new BlockPos(fieldX(), PLATFORM, spawn.getZ()))));
        }
        if (wants("farm")) {
            ready(s, "tp @a FX 160 SZ", "execute positioned FX " + PLATFORM + " SZ run tp @a ~5 ~1 ~-95");
            s.add(() -> startJob("farm", 1200, Bench::idle, () -> where() + ",ripe=" + ripe(), () -> baritone.getFarmProcess().farm(0)));
        }
        if (wants("draw") || wants("drawcheck")) {
            ready(s, "execute positioned SX 0 SZ positioned over motion_blocking_no_leaves run tp @a ~ ~ ~");
            s.add(() -> {
                BaritoneAPI.getSettings().renderPath.value = true;
                Goal goal = new GoalXZ(spawn.getX() + 700, spawn.getZ() + 420);
                startJob("draw-walk", 1200, () -> goal.isInGoal(baritone.getPlayerContext().playerFeet()), Bench::where, () -> baritone.getCustomGoalProcess().setGoalAndPath(goal));
            });
            ready(s, "execute positioned SX 0 SZ positioned over motion_blocking_no_leaves run tp @a ~ ~ ~");
            s.add(() -> startJob("draw-mine", 900, Bench::idle, Bench::where, () -> baritone.getMineProcess().mineByName(0, ORES)));
            String[] few = {"white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray", "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black"};
            ready(s, "tp @a FX " + PLATFORM + " " + "SZ", "tp @a FX 156 SZ");
            s.add(() -> command(Arrays.stream(few).map(c -> "give @a minecraft:" + c + "_wool 64").toArray(String[]::new)));
            s.add(() -> waitTicks(20));
            s.add(() -> startJob("draw-build", 900, Bench::idle, Bench::where, () -> baritone.getBuilderProcess().build("bench", new Wanted(), new BlockPos(fieldX(), PLATFORM, spawn.getZ()))));
            ready(s, "tp @a FX 160 SZ", "execute positioned FX " + PLATFORM + " SZ run tp @a ~5 ~1 ~-95");
            s.add(() -> startJob("draw-farm", 900, Bench::idle, Bench::where, () -> baritone.getFarmProcess().farm(0)));
            s.add(() -> BaritoneAPI.getSettings().renderPath.value = false);
        }
        if (wants("lands")) {
            ready(s, "execute in minecraft:the_nether run tp @a 0 70 0");
            s.add(() -> {
                java.util.function.Consumer<net.minecraft.network.chat.Component> was = BaritoneAPI.getSettings().logger.value;
                BaritoneAPI.getSettings().logger.value = c -> {
                    if (c.getString().contains("searching for safe landing spot")) {
                        searchedAt = job == null ? -1 : job.ticks;
                    }
                    if (c.getString().contains("Found potential landing spot") && job != null) {
                        foundAfter.add(job.ticks - searchedAt);
                    }
                    was.accept(c);
                };
            });
            for (int i = 0; i < 14; i++) {
                int from = i * 80;
                int to = i < 9 ? from + 260 : from - 260;
                int n = i;
                s.add(() -> {
                    baritone.getPathingBehavior().cancelEverything();
                    command("execute in minecraft:the_nether run tp @a " + from + " 70 0");
                    waitTicks(40);
                });
                s.add(() -> waitForChunks(VIEW));
                s.add(() -> {
                    command("item replace entity @a armor.chest with minecraft:elytra[unbreakable={}]", "item replace entity @a hotbar.3 with minecraft:firework_rocket 64", "effect give @a minecraft:fire_resistance infinite 0 true", "effect give @a minecraft:instant_health 1 10");
                    BlockPos floor = netherFloor(from, 0);
                    command("execute in minecraft:the_nether run tp @a " + floor.getX() + ".5 " + floor.getY() + " " + floor.getZ() + ".5");
                    foundAfter.clear();
                    waitTicks(60);
                });
                s.add(() -> startJob("lands-" + n, 1200, Bench::idle, () -> where() + ",search=" + foundAfter, () -> baritone.getElytraProcess().pathTo(new GoalXZ(to, 0))));
            }
        }
        for (int r = 0; r < Integer.getInteger("baritone.bench.rounds", 0); r++) {
            farmRound(s, r);
        }
        if (wants("explore")) {
            ready(s, "execute positioned SX 0 SZ positioned over motion_blocking_no_leaves run tp @a ~ ~ ~");
            s.add(() -> startJob("explore", 1200, () -> false, Bench::where, () -> baritone.getExploreProcess().explore(spawn.getX(), spawn.getZ())));
        }
        if (wants("elytra")) {
            ready(s, "execute in minecraft:the_nether run tp @a 0 70 0");
            s.add(() -> {
                command("item replace entity @a armor.chest with minecraft:elytra[unbreakable={}]", "item replace entity @a hotbar.3 with minecraft:firework_rocket 64", "give @a minecraft:firework_rocket 256",
                        "effect give @a minecraft:fire_resistance infinite 0 true");
                BlockPos floor = netherFloor(0, 0);
                say("NETHER START " + floor);
                command("execute in minecraft:the_nether run tp @a " + floor.getX() + ".5 " + floor.getY() + " " + floor.getZ() + ".5");
                waitTicks(100);
            });
            s.add(() -> startJob("elytra-out", 2000, Bench::idle, Bench::where, () -> baritone.getElytraProcess().pathTo(new GoalXZ(900, 0))));
            s.add(() -> {
                baritone.getPathingBehavior().cancelEverything();
                waitTicks(100);
            });
            s.add(() -> startJob("elytra-back", 2000, Bench::idle, Bench::where, () -> baritone.getElytraProcess().pathTo(new GoalXZ(0, 0))));
        }
        return s;
    }

    // a field of nine by nine with water in the middle, all of it ripe. how many ticks until none of it is, from another place each time
    private static void farmRound(List<Runnable> s, int round) {
        boolean look = Integer.getInteger("baritone.bench.rounds", 0) > 60; // for the ones that never end
        int range = round % 3 == 2 ? 14 : 8;
        Random random = new Random(1000 + round);
        int side = round % 4;
        double along = random.nextInt(9) + 0.5;
        double out = -1.5 - random.nextInt(2);
        double px = side == 0 ? along : side == 1 ? along : side == 2 ? out : 9 - out;
        double pz = side == 0 ? out : side == 1 ? 9 - out : along;
        int y = PLATFORM + 40;
        s.add(() -> {
            baritone.getPathingBehavior().cancelEverything();
            waitTicks(20); // or the last crop is back in the same tick in which it was broken, as if the server hadn't allowed it
        });
        if (round == 0 && look) {
            s.add(() -> {
                java.util.function.Consumer<net.minecraft.network.chat.Component> before = BaritoneAPI.getSettings().logger.value;
                BaritoneAPI.getSettings().logger.value = c -> {
                    before.accept(c);
                    SAID.add((job == null ? -1 : job.ticks) + " " + where() + " " + c.getString());
                };
            });
        }
        if (round == 0) {
            s.add(() -> command("gamemode spectator @a", "tp @a " + (fieldX() + 24) + " " + (y + 3) + " " + (spawn.getZ() + 24)));
            s.add(() -> waitTicks(40));
            s.add(() -> waitForChunks(3));
        }
        s.add(() -> {
            baritone.getPathingBehavior().cancelEverything();
            String f = " " + y + " ";
            int x0 = fieldX() + 20;
            int z0 = spawn.getZ() + 20;
            command("clear @a", "kill @e[type=item]", "gamemode survival @a",
                    "fill " + (x0 - 12) + " " + (y - 2) + " " + (z0 - 12) + " " + (x0 + 20) + " " + (y - 1) + " " + (z0 + 20) + " stone",
                    "fill " + (x0 - 12) + f + (z0 - 12) + " " + (x0 + 20) + " " + (y + 2) + " " + (z0 + 20) + " air",
                    "fill " + x0 + " " + (y - 1) + " " + z0 + " " + (x0 + 8) + " " + (y - 1) + " " + (z0 + 8) + " farmland[moisture=7]",
                    "setblock " + (x0 + 4) + " " + (y - 1) + " " + (z0 + 4) + " water",
                    "fill " + x0 + f + z0 + " " + (x0 + 8) + f + (z0 + 8) + " wheat[age=7]",
                    "setblock " + (x0 + 4) + f + (z0 + 4) + " air",
                    "tp @a " + (x0 + px) + f + (z0 + pz) + " " + random.nextInt(360) + " 20", "give @a wheat_seeds 64", "effect give @a instant_health 1 10");
            waitTicks(round == 0 ? 200 : 50);
        });
        s.add(() -> {
            BlockPos center = baritone.getPlayerContext().playerFeet();
            BooleanSupplier none = () -> {
                for (int x = 0; x < 9; x++) {
                    for (int z = 0; z < 9; z++) {
                        BlockPos p = new BlockPos(fieldX() + 20 + x, y, spawn.getZ() + 20 + z);
                        BlockState state = mc().level.getBlockState(p);
                        if (p.distSqr(center) <= range * range && state.getBlock() == Blocks.WHEAT && state.getValue(net.minecraft.world.level.block.CropBlock.AGE) == 7) {
                            return false;
                        }
                    }
                }
                return true;
            };
            SAID.clear();
            boolean[] was = {false};
            BlockPos[] last = {null};
            BooleanSupplier watched = () -> {
                boolean active = baritone.getFarmProcess().isActive();
                if (look && active != was[0]) {
                    SAID.add((job == null ? -1 : job.ticks) + " farm active " + active + " at " + where() + " goal " + baritone.getPathingBehavior().getGoal());
                }
                was[0] = active;
                BlockPos feet = baritone.getPlayerContext().playerFeet();
                if (look && !feet.equals(last[0])) {
                    last[0] = feet;
                    SAID.add((job == null ? -1 : job.ticks) + " at " + feet.toShortString());
                }
                boolean over = none.getAsBoolean();
                if (look && !over && job != null && job.ticks == 890) {
                    say("STALL round" + range + "-" + round + " at " + mc().player.position() + " ground " + mc().player.onGround() + " active " + active + " in control " + baritone.getPathingControlManager().mostRecentInControl().map(q -> q.displayName()).orElse("nobody")
                            + " path " + baritone.getPathingBehavior().getCurrent() + " searching " + baritone.getPathingBehavior().getInProgress() + " goal " + baritone.getPathingBehavior().getGoal());
                    SAID.forEach(l -> say("STALL   " + l.replace("\n", " ")));
                    mc().level.entitiesForRendering().forEach(e -> say("STALL   there is " + e + " " + e.position() + (e instanceof net.minecraft.world.entity.item.ItemEntity ? " " + ((net.minecraft.world.entity.item.ItemEntity) e).getItem() + " ground " + e.onGround() + " age " + e.tickCount : "")));
                    quit(0);
                }
                return over;
            };
            startJob("round" + range + "-" + round, look ? 900 : 1500, watched, () -> where() + ",ripe=" + java.util.stream.IntStream.range(0, 81).mapToObj(i -> new BlockPos(fieldX() + 20 + i % 9, y, spawn.getZ() + 20 + i / 9))
                    .filter(p -> p.distSqr(center) <= range * range && mc().level.getBlockState(p).getBlock() == Blocks.WHEAT && mc().level.getBlockState(p).getValue(net.minecraft.world.level.block.CropBlock.AGE) == 7).map(p -> p.toShortString().replace(" ", "")).collect(java.util.stream.Collectors.joining(";")), () -> baritone.getFarmProcess().farm(range));
        });
    }

    private static final String[] ORES = {"coal_ore", "iron_ore", "gold_ore", "diamond_ore", "redstone_ore", "lapis_ore", "emerald_ore", "copper_ore",
            "deepslate_coal_ore", "deepslate_iron_ore", "deepslate_gold_ore", "deepslate_diamond_ore", "deepslate_redstone_ore", "deepslate_lapis_ore", "deepslate_emerald_ore", "deepslate_copper_ore"};

    /** The biggest room near x z that the player can stand in */
    private static BlockPos netherFloor(int x0, int z0) {
        BlockPos best = null;
        int most = 0;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int x = x0 - 60; x <= x0 + 60; x += 3) {
            for (int z = z0 - 60; z <= z0 + 60; z += 3) {
                int open = 0;
                for (int y = 120; y > 5; y--) {
                    BlockState state = mc().level.getBlockState(p.set(x, y, z));
                    if (state.isAir()) {
                        open++;
                    } else {
                        if (open > most && y > 34 && state.isCollisionShapeFullBlock(mc().level, p) && state.getBlock() != Blocks.MAGMA_BLOCK) {
                            most = open;
                            best = new BlockPos(x, y + 1, z);
                        }
                        open = 0;
                    }
                }
            }
        }
        return best == null ? new BlockPos(x0, 70, z0) : best;
    }

    private static final class Wanted extends AbstractSchematic {

        private final BlockState[] states = new BlockState[BUILD * BUILD * 5];

        Wanted() {
            super(BUILD, 5, BUILD);
            for (int y = 0; y < 5; y++) {
                for (int z = 0; z < BUILD; z++) {
                    for (int x = 0; x < BUILD; x++) {
                        states[(y * BUILD + z) * BUILD + x] = wanted(x, y, z);
                    }
                }
            }
        }

        @Override
        public BlockState desiredState(int x, int y, int z, BlockState current, List<BlockState> approxPlaceable) {
            return states[(y * BUILD + z) * BUILD + x];
        }
    }

    private static int left() {
        int left = 0;
        for (int y = 0; y < 5; y++) {
            for (int z = 0; z < BUILD; z++) {
                for (int x = 0; x < BUILD; x++) {
                    if (mc().level.getBlockState(new BlockPos(fieldX() + x, PLATFORM + y, spawn.getZ() + z)).getBlock() != wanted(x, y, z).getBlock()) {
                        left++;
                    }
                }
            }
        }
        return left;
    }

    private static int ripe() {
        int ripe = 0;
        for (int x = 0; x < 70; x++) {
            for (int z = 0; z < 70; z++) {
                BlockState state = mc().level.getBlockState(new BlockPos(fieldX() + x, PLATFORM, spawn.getZ() - 100 + z));
                if (state.getBlock() == Blocks.WHEAT && state.getValue(net.minecraft.world.level.block.CropBlock.AGE) == 7) {
                    ripe++;
                }
            }
        }
        return ripe;
    }

    // ---------------------------------------------------------------- the same work every time

    private static void fixed() {
        System.gc();
        Level world = mc().level;
        List<LevelChunk> chunks = new ArrayList<>();
        int cx = mc().player.blockPosition().getX() >> 4;
        int cz = mc().player.blockPosition().getZ() >> 4;
        for (int x = -8; x <= 8; x++) {
            for (int z = -8; z <= 8; z++) {
                chunks.add(world.getChunk(cx + x, cz + z));
            }
        }
        searches(chunks, cx, cz);
        packing(chunks, world.dimensionType());
        scanning();
    }

    private interface Work {
        long run(int i);
    }

    private static void time(String name, int rounds, int perRound, Work work) {
        long[] best = new long[perRound];
        Arrays.fill(best, Long.MAX_VALUE);
        long[] totals = new long[rounds];
        long bytes = 0;
        long hash = 0;
        for (int r = 0; r < rounds; r++) {
            hash = 0;
            long mem = THREADS.getThreadAllocatedBytes(gameThread.threadId());
            for (int i = 0; i < perRound; i++) {
                long t = System.nanoTime();
                long h = work.run(i);
                t = System.nanoTime() - t;
                hash = hash * 1000003 + h;
                best[i] = Math.min(best[i], t);
                totals[r] += t;
            }
            bytes = THREADS.getThreadAllocatedBytes(gameThread.threadId()) - mem;
        }
        long first = totals[0];
        long[] sorted = totals.clone();
        Arrays.sort(sorted);
        say(String.format(Locale.ROOT, "FIXED %s first_ms=%.2f median_ms=%.2f best_ms=%.2f sum_of_best_ms=%.2f MB=%.3f hash=%016x", name, first / 1e6, sorted[rounds / 2] / 1e6, sorted[0] / 1e6, sum(best) / 1e6, bytes / 1e6, hash));
    }

    private static void searches(List<LevelChunk> chunks, int cx, int cz) {
        Random random = new Random(7);
        List<BlockPos> surface = new ArrayList<>();
        List<BlockPos> caves = new ArrayList<>();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        while (surface.size() < 120) {
            int x = (cx << 4) + random.nextInt(230) - 115;
            int z = (cz << 4) + random.nextInt(230) - 115;
            int y = mc().level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            surface.add(new BlockPos(x, y, z));
        }
        for (int tries = 0; tries < 2_000_000 && caves.size() < 60; tries++) {
            int x = (cx << 4) + random.nextInt(200) - 100;
            int z = (cz << 4) + random.nextInt(200) - 100;
            int y = random.nextInt(100) - 55;
            if (mc().level.getBlockState(p.set(x, y, z)).isAir() && mc().level.getBlockState(p.set(x, y + 1, z)).isAir() && mc().level.getBlockState(p.set(x, y - 1, z)).isCollisionShapeFullBlock(mc().level, p)) {
                caves.add(new BlockPos(x, y, z));
            }
        }
        List<BlockPos> ores = BaritoneAPI.getProvider().getWorldScanner().scanChunkRadius(baritone.getPlayerContext(), new BlockOptionalMetaLookup(ORES), 64, -1, 4);
        List<BlockPos> nearOres = new ArrayList<>(caves);
        nearOres.sort(Comparator.comparingDouble(c -> ores.stream().mapToDouble(c::distSqr).min().orElse(0)));
        Goal oreGoal = new GoalComposite(ores.stream().map(GoalBlock::new).toArray(Goal[]::new));
        long[] nodes = new long[1];
        int[] paths = new int[1];
        int[] last = new int[1];
        StringBuilder each = new StringBuilder();
        class Search {
            long run(BlockPos from, Goal goal) {
                CalculationContext context = new CalculationContext(baritone, true);
                AStarPathFinder finder = new AStarPathFinder(new BetterBlockPos(from), from.getX(), from.getY(), from.getZ(), goal, new Favoring(null, context), context);
                PathCalculationResult result = finder.calculate(4000, 4000);
                last[0] = finder.numNodesConsidered;
                Optional<IPath> path = result.getPath();
                long h = result.getType().ordinal();
                if (path.isPresent()) {
                    for (BetterBlockPos pos : path.get().positions()) {
                        h = h * 31 + pos.x * 73856093L ^ pos.y * 19349663L ^ pos.z * 83492791L;
                    }
                    nodes[0] += path.get().getNumNodesConsidered();
                    h = h * 31 + path.get().getNumNodesConsidered();
                    paths[0]++;
                }
                if (each.length() < 40000) {
                    each.append(' ').append(Long.toHexString(h & 0xffffff));
                }
                return h;
            }
        }
        Search search = new Search();
        class Named {
            void time(String name, int rounds, int count, Work work) {
                // a search that runs into the time limit depends on the clock, so those are left out from here on
                List<Integer> kept = new ArrayList<>();
                for (int i = 0; i < count; i++) {
                    work.run(i);
                    if (last[0] < 300_000) {
                        kept.add(i);
                    }
                }
                say("KEPT " + name + " " + kept.size() + " of " + count + " without " + java.util.stream.IntStream.range(0, count).filter(i -> !kept.contains(i)).boxed().toList());
                Bench.time(name, rounds, kept.size(), i -> {
                    if (i == 0) {
                        nodes[0] = 0;
                        paths[0] = 0;
                        each.setLength(0);
                    }
                    return work.run(kept.get(i));
                });
                say("NODES " + name + " nodes=" + nodes[0] + " paths=" + paths[0]);
                say("EACH " + name + each);
            }
        }
        Named named = new Named();
        named.time("search-surface", 6, 40, i -> search.run(surface.get(i), new GoalBlock(surface.get(i + 40))));
        named.time("search-short", 6, 40, i -> {
            BlockPos a = surface.get(i + 80);
            int y = mc().level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, a.getX() + 11, a.getZ() + 7);
            return search.run(a, new GoalBlock(a.getX() + 11, y, a.getZ() + 7));
        });
        named.time("search-caves", 6, 30, i -> search.run(caves.get(i), new GoalBlock(caves.get(i + 30))));
        named.time("search-ores", 6, 30, i -> search.run(nearOres.get(i), oreGoal));
        time("context", 15, 50, i -> new CalculationContext(baritone, true).minY);
    }

    // ---------------------------------------------------------------- old against new

    /** Hills and caves of made-up blocks, a few of them any state that the game has */
    private static final class MadeUp extends baritone.utils.BlockStateInterface {

        static final int SIZE = 96;
        static final int BOTTOM = 40;
        static final int HEIGHT = 56;
        private final BlockState[] states = new BlockState[SIZE * SIZE * HEIGHT];
        private final int[] top = new int[SIZE * SIZE];

        MadeUp(long seed) {
            super(new baritone.utils.pathing.BetterWorldBorder(mc().level.getWorldBorder()), -64, 384);
            Random r = new Random(seed);
            BlockState air = Blocks.AIR.defaultBlockState();
            Block[] ground = {Blocks.STONE, Blocks.DIRT, Blocks.GRASS_BLOCK, Blocks.SAND, Blocks.GRAVEL, Blocks.NETHERRACK, Blocks.OAK_LOG, Blocks.OBSIDIAN, Blocks.SOUL_SAND, Blocks.MAGMA_BLOCK, Blocks.ICE, Blocks.BEDROCK, Blocks.FARMLAND, Blocks.MUD};
            Block[] odd = {Blocks.WATER, Blocks.LAVA, Blocks.LADDER, Blocks.VINE, Blocks.OAK_DOOR, Blocks.OAK_FENCE, Blocks.OAK_FENCE_GATE, Blocks.STONE_SLAB, Blocks.OAK_STAIRS, Blocks.OAK_LEAVES, Blocks.COBWEB, Blocks.TALL_GRASS, Blocks.SNOW, Blocks.WHITE_CARPET, Blocks.SCAFFOLDING, Blocks.OAK_TRAPDOOR, Blocks.CHEST, Blocks.CACTUS, Blocks.LILY_PAD, Blocks.TRIPWIRE, Blocks.CANDLE, Blocks.POWDER_SNOW, Blocks.HONEY_BLOCK, Blocks.GLASS};
            int kinds = 1 + r.nextInt(6);
            int cell = 6 + r.nextInt(12);
            double steep = r.nextDouble() * 16;
            double oddness = r.nextInt(3) == 0 ? 0 : r.nextDouble() * 0.08;
            double wildness = r.nextInt(3) == 0 ? 0 : r.nextDouble() * 0.05;
            double holes = r.nextDouble() * 0.5;
            double water = BOTTOM + r.nextDouble() * 24;
            double[][] heights = new double[SIZE / cell + 2][SIZE / cell + 2];
            double[][][] caves = new double[SIZE / cell + 2][HEIGHT / 6 + 2][SIZE / cell + 2];
            for (double[] row : heights) {
                Arrays.setAll(row, i -> BOTTOM + 16 + r.nextDouble() * steep);
            }
            for (double[][] a : caves) {
                for (double[] b : a) {
                    Arrays.setAll(b, i -> r.nextDouble());
                }
            }
            int all = Block.BLOCK_STATE_REGISTRY.size();
            for (int x = 0; x < SIZE; x++) {
                for (int z = 0; z < SIZE; z++) {
                    double fx = (double) (x % cell) / cell;
                    double fz = (double) (z % cell) / cell;
                    int gx = x / cell;
                    int gz = z / cell;
                    double h = (heights[gx][gz] * (1 - fx) + heights[gx + 1][gz] * fx) * (1 - fz) + (heights[gx][gz + 1] * (1 - fx) + heights[gx + 1][gz + 1] * fx) * fz;
                    for (int y = BOTTOM; y < BOTTOM + HEIGHT; y++) {
                        BlockState state = y < h ? ground[Math.floorMod(gx * 7 + gz * 3 + (y >> 3), kinds) * 5 % ground.length].defaultBlockState() : y < water ? Blocks.WATER.defaultBlockState() : air;
                        int gy = (y - BOTTOM) / 6;
                        double cave = (caves[gx][gy][gz] * (1 - fx) + caves[gx + 1][gy][gz] * fx) * (1 - fz) + (caves[gx][gy + 1][gz + 1] * (1 - fx) + caves[gx + 1][gy][gz + 1] * fx) * fz;
                        if (y < h && cave < holes * 0.8) {
                            state = air;
                        }
                        double dice = r.nextDouble();
                        if (dice < oddness) {
                            List<BlockState> of = odd[r.nextInt(odd.length)].getStateDefinition().getPossibleStates();
                            state = of.get(r.nextInt(of.size()));
                        } else if (dice < oddness + wildness) {
                            state = Block.BLOCK_STATE_REGISTRY.byId(r.nextInt(all));
                        }
                        states[(x * SIZE + z) * HEIGHT + y - BOTTOM] = state;
                        if (!state.isAir()) {
                            top[x * SIZE + z] = y;
                        }
                    }
                }
            }
        }

        BetterBlockPos stand(Random r, boolean inside) {
            for (int i = 0; i < 2000; i++) {
                int x = 4 + r.nextInt(SIZE - 8);
                int z = 4 + r.nextInt(SIZE - 8);
                int y = inside ? BOTTOM + 2 + r.nextInt(HEIGHT - 8) : top[x * SIZE + z] + 1;
                if (get0(x, y, z).isAir() && get0(x, y + 1, z).isAir() && !get0(x, y - 1, z).isAir()) {
                    return new BetterBlockPos(x, y, z);
                }
            }
            return new BetterBlockPos(SIZE / 2, BOTTOM + HEIGHT, SIZE / 2);
        }

        @Override
        protected BlockState getUncached(int x, int y, int z) {
            y -= 64 + BOTTOM;
            if (x < 0 || z < 0 || x >= SIZE || z >= SIZE || y >= HEIGHT) {
                return Blocks.AIR.defaultBlockState();
            }
            return y < 0 ? Blocks.BEDROCK.defaultBlockState() : states[(x * SIZE + z) * HEIGHT + y];
        }

        @Override
        public boolean isLoaded(int x, int z) {
            return x >= 0 && z >= 0 && x < SIZE && z < SIZE;
        }

        @Override
        public boolean worldContainsLoadedChunk(int x, int z) {
            return isLoaded(x, z);
        }
    }

    private static Goal someGoal(MadeUp world, Random r) {
        BetterBlockPos to = world.stand(r, r.nextBoolean());
        switch (r.nextInt(7)) {
            case 0:
                return new GoalXZ(to.x, to.z);
            case 1:
                return new baritone.api.pathing.goals.GoalGetToBlock(to);
            case 2:
                return new baritone.api.pathing.goals.GoalNear(to, r.nextInt(4));
            case 3:
                return new baritone.api.pathing.goals.GoalYLevel(to.y);
            case 4: {
                Goal[] goals = new Goal[1 + r.nextInt(150)];
                for (int i = 0; i < goals.length; i++) {
                    BlockPos at = new BlockPos(r.nextInt(MadeUp.SIZE), MadeUp.BOTTOM + r.nextInt(MadeUp.HEIGHT), r.nextInt(MadeUp.SIZE));
                    switch (r.nextInt(8)) {
                        case 0: goals[i] = new baritone.process.BuilderProcess.GoalBreak(at); break;
                        case 1: goals[i] = new baritone.process.BuilderProcess.GoalPlace(at); break;
                        case 2: goals[i] = new baritone.process.BuilderProcess.GoalAdjacent(at, at.relative(net.minecraft.core.Direction.from3DDataValue(r.nextInt(6))), r.nextBoolean()); break;
                        case 3: goals[i] = new baritone.api.pathing.goals.GoalGetToBlock(at); break;
                        case 4: goals[i] = new baritone.api.pathing.goals.GoalTwoBlocks(at); break;
                        default: goals[i] = new GoalBlock(at); break;
                    }
                }
                Goal one = new GoalComposite(goals);
                return r.nextBoolean() ? one : new baritone.process.BuilderProcess.JankyGoalComposite(one, new GoalComposite(goals[0]));
            }
            default:
                return new GoalBlock(to);
        }
    }

    /** Prints a line for each made-up world, the same for two builds that find the same paths after looking at the same nodes */
    private static void proof() {
        int worlds = Integer.getInteger("baritone.bench.worlds", 1500);
        long until = System.nanoTime() + 60_000_000_000L * Integer.getInteger("baritone.bench.minutes", 12);
        int found = 0;
        int slow = 0;
        long nodes = 0;
        long steps = 0;
        int done = 0;
        StringBuilder line = new StringBuilder();
        for (int w = 0; w < worlds && System.nanoTime() < until; w++) {
            Random r = new Random(w * 7919L + 13);
            MadeUp world = new MadeUp(w);
            for (int k = 0; k < 4; k++) {
                BetterBlockPos from = world.stand(r, r.nextBoolean());
                Goal goal = someGoal(world, r);
                boolean blocks = r.nextInt(4) != 0;
                CalculationContext context = new CalculationContext(baritone, true, mc().level, null, world, new baritone.utils.ToolSet(mc().player), blocks, r.nextInt(3) == 0, r.nextInt(5) != 0, r.nextInt(4) == 0 ? 2 : 0, r.nextInt(3) * 0.5f) {};
                AStarPathFinder finder = new AStarPathFinder(from, from.x, from.y, from.z, goal, new Favoring(null, context), context);
                PathCalculationResult result = finder.calculate(8000, 8000);
                long h = result.getType().ordinal() + 1;
                Optional<IPath> path = result.getPath();
                if (path.isPresent()) {
                    found++;
                    steps += path.get().length();
                    for (BetterBlockPos pos : path.get().positions()) {
                        h = h * 1000003 + pos.x * 73856093L + pos.y * 19349663L + pos.z * 83492791L;
                    }
                    for (baritone.api.pathing.movement.IMovement m : path.get().movements()) {
                        h = h * 31 + Double.hashCode(m.getCost());
                    }
                }
                h = h * 31 + finder.numNodesConsidered;
                h = h * 31 + finder.numMovementsConsidered;
                nodes += finder.numNodesConsidered;
                slow += finder.numNodesConsidered > 200000 ? 1 : 0;
                line.append(' ').append(Long.toHexString(h & 0xffffffffL));
            }
            done++;
            if (done % 25 == 0) {
                say("PROOF " + (done - 25) + line);
                line.setLength(0);
            }
        }
        say("PROOF SUM worlds=" + done + " searches=" + done * 4 + " found=" + found + " steps=" + steps + " nodes=" + nodes + " slow=" + slow);
    }

    // ---------------------------------------------------------------- landing spots

    /** Every spot that the search for one finds from some places in the air, one after the other. Only our fork has this search */
    private static void landing(String name, boolean over) {
        try {
            Class<?> type = Class.forName("baritone.process.ElytraProcess$LandingSearchState");
            java.lang.reflect.Constructor<?> make = type.getDeclaredConstructors()[0];
            make.setAccessible(true);
            java.lang.reflect.Method advance = type.getDeclaredMethod("advance");
            advance.setAccessible(true);
            java.lang.reflect.Field exhausted = type.getDeclaredField("exhausted");
            exhausted.setAccessible(true);
            java.lang.reflect.Field bad = baritone.process.ElytraProcess.class.getDeclaredField("badLandingSpots");
            bad.setAccessible(true);
            Object refused = bad.get(baritone.getElytraProcess());
            java.lang.reflect.Method refuse = refused.getClass().getMethod("refuse", BetterBlockPos.class, long.class);
            java.lang.reflect.Method clear = refused.getClass().getMethod("clear");
            Random r = new Random(11);
            List<BetterBlockPos> from = new ArrayList<>();
            BlockPos here = mc().player.blockPosition();
            for (int tries = 0; tries < 1_000_000 && from.size() < 24; tries++) {
                int x = here.getX() + r.nextInt(160) - 80;
                int z = here.getZ() + r.nextInt(160) - 80;
                int y = over ? 170 : 35 + r.nextInt(80);
                boolean air = true;
                for (BlockPos p : BlockPos.betweenClosed(x - 4, y - 4, z - 4, x + 4, y + 4, z + 4)) {
                    if (!mc().level.getBlockState(p).isAir()) {
                        air = false;
                        break;
                    }
                }
                if (air) {
                    from.add(new BetterBlockPos(x, y, z));
                }
            }
            int[] found = new int[1];
            time(name, 7, from.size(), i -> {
                try {
                    BetterBlockPos o = from.get(i);
                    BetterBlockPos goal = i % 2 == 0 ? o : new BetterBlockPos(here.getX() + (i * 37) % 120 - 60, 64, here.getZ() + (i * 53) % 120 - 60);
                    clear.invoke(refused);
                    Object search = make.newInstance(baritone.getElytraProcess(), o, o, o, goal, over, i % 2 == 0);
                    long h = 0;
                    int n = 0;
                    while (!exhausted.getBoolean(search) && n < 60) {
                        BetterBlockPos spot = (BetterBlockPos) advance.invoke(search);
                        if (spot != null) {
                            h = h * 1000003 + spot.x * 73856093L + spot.y * 19349663L + spot.z * 83492791L;
                            refuse.invoke(refused, spot, 0L);
                            n++;
                        }
                    }
                    found[0] = i == 0 ? n : found[0] + n;
                    return h * 31 + n;
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            });
            clear.invoke(refused);
            say("LANDING " + name + " from=" + from.size() + " found=" + found[0]);
        } catch (ReflectiveOperationException e) {
            say("LANDING none here " + e);
        }
    }

    private static void packing(List<LevelChunk> chunks, DimensionType dimension) {
        CachedChunk[] packed = new CachedChunk[chunks.size()];
        time("pack", 15, chunks.size(), i -> {
            packed[i] = ChunkPacker.pack(chunks.get(i));
            return packed[i].size;
        });
        long hash = 0;
        for (CachedChunk c : packed) {
            for (int y = 0; y < dimension.height(); y++) {
                for (int i = 0; i < 256; i++) {
                    BlockState state = c.getBlock(i & 15, y, i >> 4, dimension);
                    hash = hash * 31 + (state == null ? 7 : Block.getId(state));
                }
            }
            for (BlockState state : c.getOverview()) {
                hash = hash * 31 + Block.getId(state);
            }
            hash = hash * 31 + new TreeMap<>(c.getRelativeBlocks()).toString().hashCode();
        }
        say(String.format("PACKED hash=%016x", hash));
        baritone.api.cache.ICachedWorld cache = baritone.getWorldProvider().getCurrentWorld().getCachedWorld();
        time("save", 5, 1, i -> {
            for (LevelChunk c : chunks) {
                cache.queueForPacking(c);
            }
            try {
                Thread.sleep(1500);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            long t = System.nanoTime();
            cache.save();
            say(String.format(Locale.ROOT, "SAVE ms=%.2f", (System.nanoTime() - t) / 1e6));
            return 0;
        });
        time("load", 7, 1, i -> {
            cache.reloadAllFromDisk();
            return 0;
        });
    }

    private static void scanning() {
        BlockOptionalMetaLookup lookup = new BlockOptionalMetaLookup(ORES);
        time("scan-ores", 15, 1, i -> hash(BaritoneAPI.getProvider().getWorldScanner().scanChunkRadius(baritone.getPlayerContext(), lookup, 64, 10, 32)));
        time("scan-all-ores", 7, 1, i -> hash(BaritoneAPI.getProvider().getWorldScanner().scanChunkRadius(baritone.getPlayerContext(), lookup, 1000000, -1, 10)));
    }

    private static long hash(List<BlockPos> found) {
        long h = found.size();
        for (BlockPos pos : found) {
            h += pos.asLong() * 0x9E3779B97F4A7C15L; // whatever their order
        }
        return h;
    }
}
