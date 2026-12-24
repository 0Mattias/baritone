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

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.CRC32;

/**
 * A piece of work on foot from the planner. LINK.md has the words.
 */
public final class SwarmTask {

    public enum Kind {
        /**
         * Stop working, and stand there
         */
        HALT,
        /**
         * Walk somewhere
         */
        GO,
        /**
         * Make one part of a building as the plan says
         */
        BUILD,
        /**
         * Harvest what is ripe in an area and plant what is bare
         */
        FARM,
        /**
         * Take some things out of a chest
         */
        TAKE,
        /**
         * Put everything into a chest but some things
         */
        PUT,
        /**
         * Fish from one place
         */
        FISH
    }

    // more than there are bots. each is looked at for every block that a path thinks about
    private static final int MAX_OFF = 64;
    // a part is a few hundred blocks. this is where counting it would take seconds
    private static final long MAX_VOLUME = 1 << 20;
    // a plot is about a hundred, and all of it is looked at every tick
    private static final long MAX_FIELD = 1 << 12;

    public final Kind kind;
    /**
     * Names the piece of work. An order with the same one means go on with it
     */
    public final String job;
    /**
     * For {@link Kind#GO}, and how near is enough. For {@link Kind#TAKE} and {@link Kind#PUT} where the chest is, and for
     * {@link Kind#FISH} where to stand
     */
    public final int[] to;
    public final int near;
    /**
     * For {@link Kind#BUILD}: a name in the schematics folder, and where the lowest corner of the plan is
     */
    public final String file;
    public final int[] corner;
    /**
     * For {@link Kind#BUILD} and {@link Kind#FARM}
     */
    public final SwarmBox area;
    /**
     * What the planner's own copy of that file adds up to, see {@link #sum}, or {@code null} if it doesn't say
     */
    public final String sum;
    /**
     * Parts that others are at work on
     */
    public final List<SwarmBox> off;
    /**
     * Why it can't be done whatever the world looks like, or {@code null}
     */
    public final String problem;
    /**
     * For {@link Kind#FARM}: the only thing to plant, by Minecraft name without {@code minecraft:}, or {@code null} for
     * whatever there is
     */
    public final String seeds;
    /**
     * For {@link Kind#TAKE} what to take, and for {@link Kind#PUT} what to keep, by the same names
     */
    public final Map<String, Integer> goods;
    /**
     * For {@link Kind#FISH}
     */
    public final int[] water;

    private SwarmTask(final Kind kind, final String job, final Fields fields) {
        this.kind = kind;
        this.job = job;
        this.to = fields.to;
        this.near = fields.near;
        this.file = fields.file;
        this.corner = fields.corner;
        this.area = fields.area;
        this.sum = fields.sum;
        this.off = fields.off;
        this.problem = fields.problem;
        this.seeds = fields.seeds;
        this.goods = fields.goods;
        this.water = fields.water;
    }

    /**
     * What only some kinds of work have
     */
    private static final class Fields {
        private int[] to;
        private int near;
        private String file;
        private int[] corner;
        private SwarmBox area;
        private String sum;
        private List<SwarmBox> off = Collections.emptyList();
        private String problem;
        private String seeds;
        private Map<String, Integer> goods = Collections.emptyMap();
        private int[] water;
    }

    public static SwarmTask halt(final String job) {
        return new SwarmTask(Kind.HALT, job, new Fields());
    }

    public static SwarmTask go(final String job, final int[] to, final int near) {
        final Fields fields = new Fields();
        fields.to = to;
        fields.near = near;
        return new SwarmTask(Kind.GO, job, fields);
    }

    public static SwarmTask build(final String job, final String file, final int[] corner, final SwarmBox area, final String sum, final List<SwarmBox> off) {
        final Fields fields = new Fields();
        fields.file = file;
        fields.corner = corner;
        fields.area = area;
        fields.sum = sum;
        fields.off = Collections.unmodifiableList(off);
        fields.problem = !isPlainName(file) ? "the plan's name has to be a file in the schematics folder" : area.volume() > MAX_VOLUME ? "that part is too large" : null;
        return new SwarmTask(Kind.BUILD, job, fields);
    }

    public static SwarmTask farm(final String job, final SwarmBox area, final String seeds) {
        final Fields fields = new Fields();
        fields.area = area;
        fields.seeds = seeds;
        fields.problem = area.volume() > MAX_FIELD ? "that field is too large" : null;
        return new SwarmTask(Kind.FARM, job, fields);
    }

    public static SwarmTask chest(final String job, final boolean put, final int[] chest, final Map<String, Integer> goods) {
        final Fields fields = new Fields();
        fields.to = chest;
        fields.goods = Collections.unmodifiableMap(goods);
        return new SwarmTask(put ? Kind.PUT : Kind.TAKE, job, fields);
    }

    public static SwarmTask fish(final String job, final int[] stand, final int[] water) {
        final Fields fields = new Fields();
        fields.to = stand;
        fields.water = water;
        return new SwarmTask(Kind.FISH, job, fields);
    }

    /**
     * Whether this is the same work, so that nothing has to begin again for it
     */
    public boolean goesOnWith(final SwarmTask other) {
        return this.kind == other.kind && this.job.equals(other.job);
    }

    /**
     * @return the work that an order is about, or {@code null} if it isn't about any on foot that this knows
     * @throws RuntimeException if a field is missing or isn't what it should be
     */
    public static SwarmTask read(final JsonObject order) {
        final JsonObject act = order.getAsJsonObject("act");
        final String job = order.has("job") && order.get("job").isJsonPrimitive() ? order.get("job").getAsString() : "";
        switch (act.get("do").getAsString()) {
            case "halt":
                return halt(job);
            case "go":
                return go(job, SwarmBox.readSpot(act.getAsJsonArray("to")), Math.max(0, Math.min(64, act.get("near").getAsInt())));
            case "build":
                final List<SwarmBox> off = new ArrayList<>();
                if (act.has("off")) {
                    for (final JsonElement box : act.getAsJsonArray("off")) {
                        off.add(SwarmBox.read(box.getAsJsonArray()));
                    }
                    if (off.size() > MAX_OFF) {
                        throw new IllegalArgumentException("too many parts of others");
                    }
                }
                return build(job, act.get("file").getAsString(), SwarmBox.readSpot(act.getAsJsonArray("corner")), SwarmBox.read(act.getAsJsonArray("area")), act.has("sum") ? act.get("sum").getAsString() : null, off);
            case "farm":
                return farm(job, SwarmBox.read(act.getAsJsonArray("area")), act.has("seeds") ? act.get("seeds").getAsString() : null);
            case "take":
                return chest(job, false, SwarmBox.readSpot(act.getAsJsonArray("chest")), goods(act.getAsJsonObject("goods")));
            case "put":
                return chest(job, true, SwarmBox.readSpot(act.getAsJsonArray("chest")), act.has("keep") ? goods(act.getAsJsonObject("keep")) : Collections.emptyMap());
            case "fish":
                return fish(job, SwarmBox.readSpot(act.getAsJsonArray("stand")), SwarmBox.readSpot(act.getAsJsonArray("water")));
            default:
                return null;
        }
    }

    private static Map<String, Integer> goods(final JsonObject json) {
        final Map<String, Integer> goods = new TreeMap<>();
        for (final Map.Entry<String, JsonElement> entry : json.entrySet()) {
            goods.put(entry.getKey(), Math.max(0, Math.min(100_000, entry.getValue().getAsInt())));
        }
        return goods;
    }

    /**
     * CRC-32 of a file, as 8 hex digits. Two bots with different plans under one name would undo each other's work
     */
    public static String sum(final byte[] file) {
        final CRC32 crc = new CRC32();
        crc.update(file);
        return String.format("%08x", crc.getValue());
    }

    /**
     * The planner is another program, maybe on another computer. It names files in one folder and nothing else
     */
    static boolean isPlainName(final String name) {
        if (name.isEmpty() || name.length() > 200 || name.startsWith(".")) {
            return false;
        }
        for (int i = 0; i < name.length(); i++) {
            final char c = name.charAt(i);
            if (c == '/' || c == '\\' || c == ':' || c < ' ') {
                return false;
            }
        }
        return true;
    }
}
