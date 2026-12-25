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

package baritone.process.swarm;

import baritone.utils.accessor.IPalettedContainer;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.Palette;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * What a scout tells about each chunk that its game loads: a tiny map, and everything in it that isn't plain nature. What that
 * means is up to the planner, which sees more than one chunk. This only counts. See {@link baritone.api.Settings#swarmScout}.
 * <p>
 * It reads chunks that the server has sent anyway, once each, on a thread of its own.
 */
public final class SwarmSigns {

    // one line holds this many chunks at most, and less when there is much to say
    private static final int CHUNKS_PER_LINE = 16;
    private static final int MAX_LINE = 40000;
    // a scout at full speed gets about 50 chunks a second. this many are what a game has loaded at most
    private static final int MAX_WAITING = 4096;
    private static final long FULL_REST_MS = 50;
    // reads this many, and then lets others have the processor for a moment
    private static final int BATCH = 8;
    private static final long REST_MS = 5;
    // a column that stands out of the land or goes down into it by this much, all by itself
    private static final int ALONE = 4;
    // the Nether's roof is everywhere the same. the map shows what is below it
    private static final int UNDER_ROOF = 120;
    // columns to each side whose ground counts
    private static final int CLOSE = 6;
    private static final int CELLS = 4;
    private static final int NOTHING = -1;

    /**
     * What the world is made of where nobody has been and where nothing was built. Found by counting, see {@code swarm/scouts}
     */
    private static final Set<Block> PLAIN = plain();
    private static final Set<Block> TREES = BuiltInRegistries.BLOCK.stream().filter(block -> name(block).matches(".*_(leaves|log|stem)")).collect(Collectors.toSet());

    private final Executor executor;
    private final boolean deep;
    private final Queue<long[]> waiting = new ArrayDeque<>();
    private Level world;
    private boolean running;
    private volatile boolean stopped;

    /**
     * @param deep whether to tell also of what is buried, where nobody could see it
     */
    public SwarmSigns(final Executor executor, final boolean deep) {
        this.executor = executor;
        this.deep = deep;
    }

    private static Set<Block> plain() {
        final Set<String> names = new HashSet<>(Arrays.asList(SwarmPlain.NAMES.trim().split("\\s+")));
        return BuiltInRegistries.BLOCK.stream().filter(block -> names.contains(name(block))).collect(Collectors.toCollection(HashSet::new));
    }

    private static String name(final Block block) {
        return BuiltInRegistries.BLOCK.getKey(block).toString().replaceFirst("^minecraft:", "");
    }

    /**
     * A chunk has come in. Costs the game's thread nothing
     */
    public void loaded(final int x, final int z, final Level world, final String bot, final Consumer<String> send, final BooleanSupplier room) {
        synchronized (this.waiting) {
            if (this.world != world) {
                this.waiting.clear();
                this.world = world;
            }
            if (this.waiting.size() >= MAX_WAITING) {
                this.waiting.poll(); // the oldest is most likely gone. the planner sees that it's missing
            }
            this.waiting.add(new long[]{x, z});
            if (this.running || this.stopped) {
                return;
            }
            this.running = true;
        }
        this.executor.execute(() -> this.work(bot, send, room));
    }

    public void stop() {
        this.stopped = true;
        synchronized (this.waiting) {
            this.waiting.clear();
        }
    }

    private void work(final String bot, final Consumer<String> send, final BooleanSupplier room) {
        try {
            while (true) {
                JsonArray chunks = new JsonArray();
                int length = 0;
                Level from = null;
                for (int i = 0; i < CHUNKS_PER_LINE && length < MAX_LINE; i++) {
                    final long[] at;
                    synchronized (this.waiting) {
                        at = this.stopped || from != null && from != this.world ? null : this.waiting.poll();
                        from = from == null ? this.world : from;
                    }
                    if (at == null) {
                        break;
                    }
                    final LevelChunk chunk = SwarmLand.chunk(from, (int) at[0], (int) at[1]);
                    if (chunk != null) {
                        final JsonObject read = this.read(chunk, from);
                        if (read != null) {
                            chunks.add(read);
                            length += read.toString().length();
                        }
                    }
                    if (i % BATCH == BATCH - 1) {
                        Thread.sleep(REST_MS);
                    }
                }
                while (!room.getAsBoolean() && !this.stopped) {
                    Thread.sleep(FULL_REST_MS);
                }
                if (this.stopped) {
                    return;
                }
                if (!chunks.isEmpty()) {
                    final JsonObject line = new JsonObject();
                    line.addProperty("k", "spied");
                    line.addProperty("bot", bot);
                    line.addProperty("t", from.getGameTime());
                    line.addProperty("dim", from.dimension().identifier().toString());
                    line.add("of", chunks);
                    send.accept(line.toString());
                }
                synchronized (this.waiting) {
                    if (this.waiting.isEmpty()) {
                        this.running = false;
                        return;
                    }
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            synchronized (this.waiting) {
                this.running = false;
            }
        }
    }

    private JsonObject read(final LevelChunk chunk, final Level world) {
        for (int i = 0; i < 2; i++) {
            try {
                return read(chunk.getSections(), chunk.getPos().x(), chunk.getPos().z(), chunk.getMinY(), world.dimensionType().hasCeiling(), this.deep);
            } catch (RuntimeException e) {
                // the game's thread was in the middle of changing it. once more
            }
        }
        return null;
    }

    /**
     * How often there is something in one section or in some above each other, and the box around all of it
     */
    private static final class Count {

        private int count;
        // how many of them have nothing but air above
        private int open;
        private final int[] low = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
        private final int[] high = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};

        void add(final int x, final int y, final int z, final boolean open) {
            this.count++;
            this.open += open ? 1 : 0;
            final int[] at = {x, y, z};
            for (int i = 0; i < 3; i++) {
                this.low[i] = Math.min(this.low[i], at[i]);
                this.high[i] = Math.max(this.high[i], at[i]);
            }
        }

        void add(final Count other) {
            this.count += other.count;
            this.open += other.open;
            for (int i = 0; i < 3; i++) {
                this.low[i] = Math.min(this.low[i], other.low[i]);
                this.high[i] = Math.max(this.high[i], other.high[i]);
            }
        }

        void write(final JsonArray json) {
            json.add(this.count);
            json.add(this.open);
            for (int i = 0; i < 3; i++) {
                json.add(this.low[i]);
            }
            for (int i = 0; i < 3; i++) {
                json.add(this.high[i]);
            }
        }
    }

    private static Count count(final Map<String, Count[]> signs, final String name, final int section, final int sections) {
        final Count[] counts = signs.computeIfAbsent(name, n -> new Count[sections]);
        if (counts[section] == null) {
            counts[section] = new Count();
        }
        return counts[section];
    }

    /**
     * What is in sections right above each other belongs together. A house and the mine below it don't
     */
    private static JsonArray toJson(final Count[] counts) {
        final JsonArray json = new JsonArray();
        Count together = null;
        for (final Count count : counts) {
            if (count != null && together != null) {
                together.add(count);
            } else if (count != null) {
                together = count;
            } else if (together != null) {
                together.write(json);
                together = null;
            }
        }
        if (together != null) {
            together.write(json);
        }
        return json;
    }

    /**
     * @param bottom the height of the lowest block
     * @param roof   whether there is rock overhead everywhere
     * @param deep   whether to look below the ground too
     */
    static JsonObject read(final LevelChunkSection[] sections, final int x, final int z, final int bottom, final boolean roof, final boolean deep) {
        final Map<String, Count[]> signs = new TreeMap<>();
        final Map<BlockState, String> names = new IdentityHashMap<>();
        final int[] tops = tops(sections, roof ? Math.min(UNDER_ROOF - bottom, sections.length << 4) : sections.length << 4, roof);
        final int[] ground = deep ? null : ground(sections, tops);
        for (int s = 0; s < sections.length; s++) {
            if (sections[s] == null || sections[s].hasOnlyAir() || !sections[s].getStates().maybeHas(state -> !PLAIN.contains(state.getBlock()))) {
                continue;
            }
            for (int i = 0; i < 4096; i++) {
                final BlockState state = sections[s].getStates().get(i & 15, i >> 8, i >> 4 & 15);
                if (state.isAir() || PLAIN.contains(state.getBlock())) {
                    continue;
                }
                final int y = s << 4 | i >> 8;
                if (ground != null && y < ground[i & 255]) {
                    continue; // buried
                }
                count(signs, names.computeIfAbsent(state, SwarmSigns::name), s, sections.length).add(i & 15, y + bottom, i >> 4 & 15, y >= tops[i & 255]);
            }
        }
        shapes(sections, tops, bottom, signs);
        final JsonObject json = new JsonObject();
        final JsonArray at = new JsonArray();
        at.add(x);
        at.add(z);
        json.add("at", at);
        json.addProperty("top", map(sections, tops));
        final int[] age = age(sections);
        if (age[0] + age[1] > 0) {
            final JsonArray ages = new JsonArray();
            ages.add(age[0]);
            ages.add(age[1]);
            json.add("age", ages);
        }
        if (!signs.isEmpty()) {
            final JsonObject found = new JsonObject();
            signs.forEach((name, counts) -> found.add(name, toJson(counts)));
            json.add("has", found);
        }
        return json;
    }

    /**
     * Some blocks mean another thing in another state: a door that is open, a plant that somebody has sown. Only what tells
     * people from nature is kept
     */
    private static String name(final BlockState state) {
        return name(state.getBlock());
    }

    /**
     * The highest block of each column that isn't air, counted from the bottom, {@link #NOTHING} for none. Under a roof the first
     * one below the highest open space
     */
    private static int[] tops(final LevelChunkSection[] sections, final int from, final boolean roof) {
        final int[] tops = new int[256];
        Arrays.fill(tops, NOTHING);
        for (int i = 0; i < 256; i++) {
            boolean inside = roof;
            for (int y = from - 1; y >= 0; y--) {
                final LevelChunkSection section = sections[y >> 4];
                if (section == null || section.hasOnlyAir()) {
                    y = y >> 4 << 4;
                    inside = false;
                    continue;
                }
                final boolean air = section.getStates().get(i & 15, y & 15, i >> 4).isAir();
                if (inside) {
                    inside = !air;
                } else if (!air) {
                    tops[i] = y;
                    break;
                }
            }
        }
        return tops;
    }

    /**
     * For each column how low somebody who comes past might see: down to the lowest ground close by, so into a house, a ditch or a
     * hole, but not into the rock. Trees and water aren't ground
     */
    private static int[] ground(final LevelChunkSection[] sections, final int[] tops) {
        final int[] solid = tops.clone();
        for (int i = 0; i < 256; i++) {
            int y = tops[i];
            while (y >= 0) {
                final BlockState state = sections[y >> 4].getStates().get(i & 15, y & 15, i >> 4);
                if (!state.isAir() && !state.canBeReplaced() && !TREES.contains(state.getBlock()) && state.getFluidState().isEmpty()) {
                    break;
                }
                y--;
            }
            solid[i] = y;
        }
        final int[] ground = new int[256];
        for (int i = 0; i < 256; i++) {
            int lowest = Integer.MAX_VALUE;
            for (int z = Math.max(0, (i >> 4) - CLOSE); z <= Math.min(15, (i >> 4) + CLOSE); z++) {
                for (int x = Math.max(0, (i & 15) - CLOSE); x <= Math.min(15, (i & 15) + CLOSE); x++) {
                    lowest = Math.min(lowest, solid[z << 4 | x]);
                }
            }
            ground[i] = lowest;
        }
        return ground;
    }

    /**
     * For each 4 by 4 columns the color that a map would have, and half the height
     */
    private static String map(final LevelChunkSection[] sections, final int[] tops) {
        final byte[] map = new byte[CELLS * CELLS * 2];
        for (int i = 0; i < CELLS * CELLS; i++) {
            final int x = i % CELLS * 4 + 2;
            final int z = i / CELLS * 4 + 2;
            final int top = tops[z << 4 | x];
            if (top == NOTHING) {
                continue;
            }
            int y = top;
            int color = 0;
            while (y >= 0 && color == 0 && y > top - 16) { // glass and flowers have none
                final LevelChunkSection section = sections[y >> 4];
                color = section == null ? 0 : section.getStates().get(x, y & 15, z).getMapColor(null, null).id;
                y--;
            }
            map[i * 2] = (byte) color;
            map[i * 2 + 1] = (byte) Math.min(255, top + 1 >> 1);
        }
        return Base64.getEncoder().encodeToString(map);
    }

    /**
     * Towers and shafts of one block, which hardly ever happen by themselves
     */
    private static void shapes(final LevelChunkSection[] sections, final int[] tops, final int bottom, final Map<String, Count[]> signs) {
        for (int z = 1; z < 15; z++) {
            for (int x = 1; x < 15; x++) {
                final int top = tops[z << 4 | x];
                if (top == NOTHING) {
                    continue;
                }
                int highest = NOTHING;
                int lowest = Integer.MAX_VALUE;
                for (int i = 0; i < 9; i++) {
                    if (i != 4) {
                        final int beside = tops[z + i / 3 - 1 << 4 | x + i % 3 - 1];
                        highest = Math.max(highest, beside);
                        lowest = Math.min(lowest, beside);
                    }
                }
                final boolean tower = top - highest >= ALONE;
                if (!tower && lowest - top < ALONE) {
                    continue;
                }
                final BlockState state = sections[top >> 4].getStates().get(x, top & 15, z);
                if (state.isSolidRender()) {
                    count(signs, (tower ? "+tower " : "+shaft ") + name(state), top >> 4, sections.length).add(x, top + bottom, z, true);
                }
            }
        }
    }

    /**
     * A chunk that the server has read from its disk lists the blocks of each section in the order in which they come. One that
     * it has just made lists them as it put them there, air first. So this tells whether somebody has been here before
     *
     * @return how many sections are as if from the disk, and how many as if just made
     */
    private static int[] age(final LevelChunkSection[] sections) {
        final int[] age = new int[2];
        for (final LevelChunkSection section : sections) {
            if (section == null || !((Object) section.getStates() instanceof IPalettedContainer)) {
                continue;
            }
            @SuppressWarnings("unchecked") final Palette<BlockState> palette = ((IPalettedContainer<BlockState>) (Object) section.getStates()).getPalette();
            final int size = palette.getSize();
            if (size < 2 || size > 256) {
                continue; // nothing to tell, or all blocks that there are
            }
            int next = 0;
            boolean inOrder = true;
            final Set<BlockState> had = new HashSet<>();
            for (int i = 0; i < 4096 && inOrder && next < size; i++) {
                final BlockState state = section.getStates().get(i & 15, i >> 8, i >> 4 & 15);
                if (had.add(state)) {
                    inOrder = palette.valueFor(next++) == state;
                }
            }
            age[inOrder && next == size ? 0 : 1]++;
        }
        return age;
    }
}
