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

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.chunk.EmptyLevelChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/**
 * Tells the planner what the land looks like, for the pictures that it draws. See {@link baritone.api.Settings#swarmLand}.
 * It reads chunks that the game has loaded anyway, on a thread of its own and only the ones that it's asked for, and says
 * only what daylight reaches: a tenth of the blocks isn't worth a mention, and the rest is rock that nobody sees.
 */
public final class SwarmLand {

    static final int UNSEEN = 0;
    static final int AIR = 1;

    private static final int DAYLIGHT = 15;
    private static final int[][] SIDES = {{-1, 0}, {1, 0}, {0, -1}, {0, 1}};
    // whoever asks for more than that at once gets the first ones
    private static final int MAX_WAITING = 256;
    // it rests for this many times as long as it worked. nobody is in a hurry for a picture
    private static final int REST = 4;
    private static final long MIN_REST_MS = 2;
    private static final long FULL_REST_MS = 50;
    // a line may have 65536 characters, and there's more in it than the blocks
    private static final int MAX_DATA = 60000;

    private final Executor executor;
    private final Queue<Ask> waiting = new ArrayDeque<>();
    private boolean running;
    private volatile boolean stopped;

    public SwarmLand(final Executor executor) {
        this.executor = executor;
    }

    private static final class Ask {

        // it may be in another one by the time its turn comes
        Level world;
        long id;
        int x;
        int z;
        boolean sky;
        int[] deep;
        String sum;
    }

    /**
     * Takes a line if it's a question about the land. Costs the game's thread no more than reading that line.
     *
     * @param room whether another line can go out now
     * @return false if it's something else
     */
    public boolean hear(final String line, final String bot, final Level world, final Consumer<String> send, final BooleanSupplier room) {
        if (!line.contains("\"scan\"")) {
            return false;
        }
        final List<Ask> asks;
        try {
            final JsonObject scan = JsonParser.parseString(line).getAsJsonObject();
            if (!"scan".equals(scan.get("k").getAsString())) {
                return false;
            }
            asks = bot.equals(scan.get("bot").getAsString()) ? read(scan, world) : new ArrayList<>();
        } catch (RuntimeException e) { // gson throws a different one for everything that can be wrong
            return false;
        }
        synchronized (this.waiting) {
            for (final Ask ask : asks) {
                if (this.waiting.size() < MAX_WAITING) {
                    this.waiting.add(ask);
                }
            }
            if (this.running || this.waiting.isEmpty()) {
                return true;
            }
            this.running = true;
        }
        this.executor.execute(() -> this.work(bot, send, room));
        return true;
    }

    /**
     * Forgets what it was asked. For when the connection or the world is gone
     */
    public void stop() {
        this.stopped = true;
        synchronized (this.waiting) {
            this.waiting.clear();
        }
    }

    private static List<Ask> read(final JsonObject scan, final Level world) {
        final List<Ask> asks = new ArrayList<>();
        for (final JsonElement place : scan.getAsJsonArray("at")) {
            final JsonArray at = place.getAsJsonArray();
            final Ask ask = new Ask();
            ask.world = world;
            ask.id = scan.get("id").getAsLong();
            ask.x = at.get(0).getAsInt();
            ask.z = at.get(1).getAsInt();
            ask.sum = at.size() > 2 ? at.get(2).getAsString() : "";
            ask.sky = !scan.has("sky") || scan.get("sky").getAsBoolean();
            if (scan.has("deep")) {
                final JsonArray deep = scan.getAsJsonArray("deep");
                ask.deep = new int[]{deep.get(0).getAsInt(), deep.get(1).getAsInt()};
            }
            asks.add(ask);
        }
        return asks;
    }

    private void work(final String bot, final Consumer<String> send, final BooleanSupplier room) {
        try {
            while (true) {
                final Ask ask;
                synchronized (this.waiting) {
                    ask = this.stopped ? null : this.waiting.poll();
                    if (ask == null) {
                        this.running = false;
                        return;
                    }
                }
                while (!room.getAsBoolean() && !this.stopped) {
                    Thread.sleep(FULL_REST_MS);
                }
                final long start = System.nanoTime();
                String answer;
                try {
                    answer = answer(bot, ask);
                } catch (RuntimeException e) {
                    // the game's thread may be in the middle of changing that chunk. whoever wants it asks again
                    answer = gone(bot, ask);
                }
                if (!this.stopped) {
                    send.accept(answer);
                }
                Thread.sleep(Math.max(MIN_REST_MS, REST * (System.nanoTime() - start) / 1_000_000L));
            }
        } catch (InterruptedException e) {
            synchronized (this.waiting) {
                this.running = false;
            }
            Thread.currentThread().interrupt();
        }
    }

    private static LevelChunk chunk(final Level world, final int x, final int z) {
        final Object chunk = world.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false);
        return chunk instanceof LevelChunk && !(chunk instanceof EmptyLevelChunk) ? (LevelChunk) chunk : null;
    }

    private static JsonObject line(final String bot, final Ask ask) {
        final JsonObject line = new JsonObject();
        line.addProperty("k", "ground");
        line.addProperty("bot", bot);
        line.addProperty("t", ask.world.getGameTime());
        line.addProperty("id", ask.id);
        line.addProperty("dim", ask.world.dimension().identifier().toString());
        final JsonArray at = new JsonArray();
        at.add(ask.x);
        at.add(ask.z);
        line.add("at", at);
        return line;
    }

    private static String gone(final String bot, final Ask ask) {
        final JsonObject line = line(bot, ask);
        line.addProperty("gone", true);
        return line.toString();
    }

    private static String answer(final String bot, final Ask ask) {
        final LevelChunk chunk = chunk(ask.world, ask.x, ask.z);
        if (chunk == null) {
            return gone(bot, ask);
        }
        final LevelChunkSection[][] beside = new LevelChunkSection[SIDES.length][];
        boolean alone = false;
        for (int i = 0; i < SIDES.length; i++) {
            final LevelChunk next = chunk(ask.world, ask.x + SIDES[i][0], ask.z + SIDES[i][1]);
            beside[i] = next == null ? null : next.getSections();
            alone |= next == null;
        }
        final int bottom = chunk.getMinY();
        final int[] deep = ask.deep == null ? null : new int[]{ask.deep[0] - bottom, ask.deep[1] - bottom};
        final Cut cut = cut(chunk.getSections(), beside, ask.sky, deep);
        final JsonObject line = line(bot, ask);
        if (alone) {
            line.addProperty("edge", true); // it can say more once its neighbors are there
        }
        final byte[] packed = deflate(cut.runs);
        final String data = Base64.getEncoder().encodeToString(packed);
        if (data.length() > MAX_DATA) {
            line.addProperty("gone", true); // more than a line holds. half as deep will do
            line.addProperty("much", true);
            return line.toString();
        }
        final CRC32 crc = new CRC32();
        cut.names.forEach(name -> crc.update(name.getBytes(StandardCharsets.UTF_8)));
        crc.update(cut.low);
        crc.update(cut.runs);
        final String sum = String.format("%08x", crc.getValue());
        line.addProperty("sum", sum);
        if (sum.equals(ask.sum)) {
            return line.toString(); // as it was
        }
        line.addProperty("low", (cut.low << 4) + bottom);
        line.addProperty("high", (cut.high << 4) + bottom);
        line.addProperty("open", ask.sky);
        final JsonArray names = new JsonArray();
        cut.names.forEach(names::add);
        line.add("names", names);
        line.addProperty("data", data);
        final Map<String, Integer> biomes = new HashMap<>();
        final JsonArray kinds = new JsonArray();
        final StringBuilder where = new StringBuilder();
        for (int i = 0; i < 16; i++) {
            final Holder<Biome> biome = chunk.getNoiseBiome((ask.x << 2) + (i & 3), (cut.tops[(i >> 2) * 64 + 32 + (i & 3) * 4 + 2] + bottom) >> 2, (ask.z << 2) + (i >> 2));
            final String name = biome.unwrapKey().map(key -> key.identifier().getPath()).orElse("");
            Integer index = biomes.get(name);
            if (index == null) {
                index = biomes.size();
                biomes.put(name, index);
                kinds.add(name);
            }
            where.append(Character.forDigit(index, 16));
        }
        line.add("biomes", kinds);
        line.addProperty("where", where.toString());
        return line.toString();
    }

    private static byte[] deflate(final byte[] data) {
        final Deflater deflater = new Deflater(6);
        deflater.setInput(data);
        deflater.finish();
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final byte[] part = new byte[4096];
        while (!deflater.finished()) {
            out.write(part, 0, deflater.deflate(part));
        }
        deflater.end();
        return out.toByteArray();
    }

    /**
     * What there is to see of a chunk
     */
    static final class Cut {

        /**
         * The first and the last section with anything in it, counted from the bottom of the world, the last one not included
         */
        int low;
        int high;
        /**
         * The blocks that the numbers from 2 on mean
         */
        final List<String> names = new ArrayList<>();
        /**
         * Pairs of how many and which number, column after column, each from below. x changes slowest, then z
         */
        byte[] runs;
        /**
         * For each column (z, then x) the highest block that is seen
         */
        final int[] tops = new int[256];
    }

    /**
     * A chunk's blocks, one section at a time and only when somebody looks
     */
    private static final class Column {

        private static final BlockState[] EMPTY = new BlockState[0];
        private final LevelChunkSection[] sections;
        private final BlockState[][] states;
        private final boolean onlyEdge;
        final int top;

        /**
         * @param onlyEdge for one of which only a few blocks are needed
         */
        Column(final LevelChunkSection[] sections, final boolean onlyEdge) {
            this.sections = sections;
            this.onlyEdge = onlyEdge;
            this.states = new BlockState[sections.length][];
            int top = sections.length;
            while (top > 0 && this.isEmpty(top - 1)) {
                top--;
            }
            this.top = top << 4;
        }

        private boolean isEmpty(final int section) {
            return this.sections[section] == null || this.sections[section].hasOnlyAir();
        }

        /**
         * {@code null} is air
         */
        BlockState at(final int x, final int y, final int z) {
            if (y >= this.top) {
                return null;
            }
            if (this.onlyEdge) {
                final BlockState state = this.isEmpty(y >> 4) ? null : this.sections[y >> 4].getStates().get(x, y & 15, z);
                return state == null || state.isAir() ? null : state;
            }
            BlockState[] states = this.states[y >> 4];
            if (states == null) {
                if (this.isEmpty(y >> 4)) {
                    states = EMPTY;
                } else {
                    states = new BlockState[4096];
                    for (int i = 0; i < 4096; i++) {
                        final BlockState state = this.sections[y >> 4].getStates().get(i & 15, i >> 8, i >> 4 & 15);
                        states[i] = state.isAir() ? null : state;
                    }
                }
                this.states[y >> 4] = states;
            }
            return states.length == 0 ? null : states[(y & 15) << 8 | z << 4 | x];
        }
    }

    /**
     * Nothing behind it can be seen
     */
    private static boolean hides(final BlockState state) {
        return state != null && state.isSolidRender();
    }

    /**
     * What is left of the daylight below or behind this. More would only show the bottom of the sea
     */
    private static int through(final int light, final BlockState state) {
        return state != null && (!state.getFluidState().isEmpty() || state.getBlock() instanceof LeavesBlock) ? light - 1 : light;
    }

    /**
     * @param beside the chunks in the west, east, north and south, {@code null} for one that isn't there
     * @param sky    whether to show what daylight gets to
     * @param deep   show everything that isn't inside of rock from here to there as well, counted from the bottom of the
     *               world. {@code null} for nowhere
     */
    static Cut cut(final LevelChunkSection[] sections, final LevelChunkSection[][] beside, final boolean sky, final int[] deep) {
        final Column here = new Column(sections, false);
        final int top = here.top;
        final byte[] light = new byte[top << 8];
        final byte[][] outside = new byte[SIDES.length][top << 4];
        final int from = deep == null ? 0 : Math.max(0, deep[0]);
        final int to = deep == null ? 0 : Math.min(top, deep[1] + 1);
        final IntQueue queue = new IntQueue();
        if (sky) {
            for (int i = 0; i < 256; i++) {
                int left = DAYLIGHT;
                for (int y = top - 1; y >= 0 && left > 0; y--) {
                    final BlockState state = here.at(i & 15, y, i >> 4);
                    if (hides(state)) {
                        break;
                    }
                    light[y << 8 | i] = (byte) left;
                    queue.add(y << 8 | i);
                    left = through(left, state);
                }
            }
        }
        for (int side = 0; side < SIDES.length; side++) {
            if (beside[side] == null) {
                continue;
            }
            final Column next = new Column(beside[side], true);
            for (int i = 0; i < 16; i++) {
                final int x = SIDES[side][0] == 0 ? i : SIDES[side][0] < 0 ? 15 : 0;
                final int z = SIDES[side][1] == 0 ? i : SIDES[side][1] < 0 ? 15 : 0;
                int left = sky ? DAYLIGHT : 0;
                for (int y = Math.max(top, next.top) - 1; y >= 0 && left > 0; y--) {
                    final BlockState state = next.at(x, y, z);
                    if (hides(state)) {
                        break;
                    }
                    if (y < top) {
                        outside[side][y << 4 | i] = (byte) left;
                        spread(here, light, queue, x ^ (SIDES[side][0] == 0 ? 0 : 15), y, z ^ (SIDES[side][1] == 0 ? 0 : 15), left - 1);
                    }
                    left = through(left, state);
                }
                for (int y = from; y < to; y++) {
                    if (outside[side][y << 4 | i] == 0 && !hides(next.at(x, y, z))) {
                        outside[side][y << 4 | i] = 1;
                    }
                }
            }
        }
        while (!queue.isEmpty()) {
            final int at = queue.poll();
            final int x = at & 15;
            final int z = at >> 4 & 15;
            final int y = at >> 8;
            final int left = through(light[at], here.at(x, y, z)) - 1;
            if (left <= 0) {
                continue;
            }
            for (final int[] side : SIDES) {
                spread(here, light, queue, x + side[0], y, z + side[1], left);
            }
            spread(here, light, queue, x, y - 1, z, left);
            spread(here, light, queue, x, y + 1, z, left);
        }
        for (int y = from; y < to; y++) {
            for (int i = 0; i < 256; i++) {
                if (light[y << 8 | i] == 0 && !hides(here.at(i & 15, y, i >> 4))) {
                    light[y << 8 | i] = 1;
                }
            }
        }
        return pack(here, light, outside, sky);
    }

    private static void spread(final Column here, final byte[] light, final IntQueue queue, final int x, final int y, final int z, final int left) {
        if (left <= 0 || x < 0 || x > 15 || z < 0 || z > 15 || y < 0 || y >= here.top) {
            return;
        }
        final int at = y << 8 | z << 4 | x;
        if (light[at] < left && !hides(here.at(x, y, z))) {
            light[at] = (byte) left;
            queue.add(at);
        }
    }

    private static Cut pack(final Column here, final byte[] light, final byte[][] outside, final boolean sky) {
        final Cut cut = new Cut();
        final int top = here.top;
        final int[] seen = new int[top << 8];
        final Map<BlockState, Integer> numbers = new IdentityHashMap<>();
        final Map<String, Integer> byName = new HashMap<>();
        int lowest = Integer.MAX_VALUE;
        int highest = -1;
        for (int at = 0; at < seen.length; at++) {
            final int x = at & 15;
            final int z = at >> 4 & 15;
            final int y = at >> 8;
            final BlockState state = here.at(x, y, z);
            final boolean lit = light[at] > 0;
            if (state == null) {
                seen[at] = lit ? AIR : UNSEEN;
                continue;
            }
            if (!lit && !(y > 0 && light[at - 256] > 0) && !(y + 1 < top ? light[at + 256] > 0 : sky)
                    && !(x > 0 ? light[at - 1] > 0 : outside[0][y << 4 | z] > 0) && !(x < 15 ? light[at + 1] > 0 : outside[1][y << 4 | z] > 0)
                    && !(z > 0 ? light[at - 16] > 0 : outside[2][y << 4 | x] > 0) && !(z < 15 ? light[at + 16] > 0 : outside[3][y << 4 | x] > 0)) {
                continue;
            }
            Integer number = numbers.get(state);
            if (number == null) {
                final String name = name(state);
                number = byName.get(name);
                if (number == null) {
                    number = cut.names.size() + 2;
                    byName.put(name, number);
                    cut.names.add(name);
                }
                numbers.put(state, number);
            }
            seen[at] = number;
            cut.tops[z << 4 | x] = y;
            lowest = Math.min(lowest, y);
            highest = Math.max(highest, y);
        }
        cut.low = highest < 0 ? 0 : lowest >> 4;
        cut.high = highest < 0 ? 0 : (highest >> 4) + 1;
        final ByteArrayOutputStream runs = new ByteArrayOutputStream();
        int number = -1;
        int length = 0;
        for (int i = 0; i < 256; i++) {
            for (int y = cut.low << 4; y < cut.high << 4; y++) {
                final int now = seen[y << 8 | (i & 15) << 4 | i >> 4];
                if (now == number) {
                    length++;
                    continue;
                }
                write(runs, length, number);
                number = now;
                length = 1;
            }
        }
        write(runs, length, number);
        cut.runs = runs.toByteArray();
        return cut;
    }

    private static void write(final ByteArrayOutputStream runs, final int length, final int number) {
        if (length > 0) {
            write(runs, length);
            write(runs, number);
        }
    }

    private static void write(final ByteArrayOutputStream runs, final int number) {
        int left = number;
        while (left > 127) {
            runs.write(left & 127 | 128);
            left >>>= 7;
        }
        runs.write(left);
    }

    /**
     * Like {@code spruce_log[axis=y]}, without what doesn't change its looks
     */
    static String name(final BlockState state) {
        final Block block = state.getBlock();
        final StringBuilder name = new StringBuilder(BuiltInRegistries.BLOCK.getKey(block).toString().replaceFirst("^minecraft:", ""));
        char before = '[';
        for (final Property<?> property : state.getProperties()) {
            final String value = value(state, property);
            final String key = property.getName();
            if (key.equals("distance") || key.equals("persistent") || key.equals("waterlogged") && value.equals("false")) {
                continue;
            }
            name.append(before).append(key).append('=').append(value);
            before = ',';
        }
        return before == ',' ? name.append(']').toString() : name.toString();
    }

    private static <T extends Comparable<T>> String value(final BlockState state, final Property<T> property) {
        return property.getName(state.getValue(property));
    }

    private static final class IntQueue {

        private int[] items = new int[1 << 14];
        private int head;
        private int size;

        boolean isEmpty() {
            return this.size == 0;
        }

        void add(final int item) {
            if (this.size == this.items.length) {
                final int[] more = Arrays.copyOf(this.items, this.size * 2);
                // what came round to the front goes behind the rest
                System.arraycopy(this.items, 0, more, this.size, this.head);
                this.items = more;
            }
            this.items[(this.head + this.size++) & (this.items.length - 1)] = item;
        }

        int poll() {
            final int item = this.items[this.head];
            this.head = (this.head + 1) & (this.items.length - 1);
            this.size--;
            return item;
        }
    }
}
