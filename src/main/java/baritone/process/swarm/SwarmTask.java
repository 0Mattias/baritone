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
        FISH,
        /**
         * Dig up certain blocks until it carries so many of what they drop
         */
        MINE,
        /**
         * Lay things out in a grid and take what they make
         */
        CRAFT,
        /**
         * Have a furnace make something, and wait for it there
         */
        SMELT,
        /**
         * Put on something that it carries
         */
        WEAR,
        /**
         * Throw things away
         */
        TOSS,
        EAT,
        /**
         * Use something in its hand, like throwing it
         */
        THROW,
        /**
         * Use something on a block, or the block itself
         */
        USE,
        /**
         * Lie down in a bed until morning
         */
        SLEEP,
        /**
         * Hit something that isn't a player until it's gone
         */
        HIT,
        /**
         * Come back after dying. The only work that the dead do
         */
        RESPAWN,
        /**
         * Into a portal that lies on the ground
         */
        STEP,
        /**
         * Put a block into every opening around it
         */
        SHUT,
        /**
         * Out of lava, to the nearest place where it can stand
         */
        OUT;

        /**
         * Whether it's over at once when it says so. The others count again, because the server may take something back
         */
        boolean isSure() {
            return this != BUILD && this != FARM;
        }

        /**
         * Whether what goes on is only heard of once it's over, so that a long time without any news means nothing
         */
        boolean isPatient() {
            return this == FISH || this == SLEEP;
        }
    }

    /**
     * Whoever says where to go may not know the ground, so this much higher or lower will do
     */
    public static final int HILL = 6;
    /**
     * Any height at all, for somebody who only knows the place on a map
     */
    public static final int ANY = 4096;
    private static final List<String> SIDES = List.of("up", "down", "north", "south", "west", "east");
    private static final List<String> PLACES = List.of("head", "chest", "legs", "feet", "offhand");

    // more than there are bots. each is looked at for every block that a path thinks about
    public static final int MAX_STEPS = 1000;
    private static final int MAX_OFF = 64;
    // a part is a few hundred blocks. this is where counting it would take seconds
    private static final long MAX_VOLUME = 1 << 20;
    // a plot is about a hundred, and all of it is looked at every tick
    private static final long MAX_FIELD = 1 << 12;
    // blocks to look for, or kinds of things to throw away
    private static final int MAX_NAMES = 64;
    // more than fits in a bag is of no use
    private static final int MAX_COUNT = 36 * 64;

    public final Kind kind;
    /**
     * Names the piece of work. An order with the same one means go on with it
     */
    public final String job;
    /**
     * For {@link Kind#GO}, and how near is enough. For {@link Kind#TAKE} and {@link Kind#PUT} where the chest is, for
     * {@link Kind#FISH} where to stand, and for the others the block that it's about, or {@code null} if there is none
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
     * Parts that others are at work on, and for {@link Kind#MINE} where the blocks have to stay
     */
    public final List<SwarmBox> off;
    /** Whether what it has climbed on stays for now */
    public final boolean leave;
    /** What others have climbed on, to be taken away like its own */
    public final List<int[]> steps;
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
     * For {@link Kind#TAKE} and {@link Kind#TOSS} how many of what, and for {@link Kind#PUT} what to keep, by the same names
     */
    public final Map<String, Integer> goods;
    /**
     * For {@link Kind#FISH}
     */
    public final int[] water;
    /**
     * What to make, wear, eat, throw, use or count, by the same names. {@code null} for using a block with whatever is in its
     * hand
     */
    public final String what;
    /**
     * How many it should carry in the end, for {@link Kind#MINE}, {@link Kind#CRAFT} and {@link Kind#SMELT}
     */
    public final int count;
    /**
     * For {@link Kind#CRAFT} what goes into each field of the grid, row by row, 4 or 9 of them, {@code ""} for nothing. For
     * {@link Kind#MINE} the blocks to dig up. A name that begins with {@code #} is a tag
     */
    public final List<String> names;
    /**
     * For {@link Kind#SMELT}
     */
    public final String from;
    public final String fuel;
    /**
     * For {@link Kind#USE} the side to click on, by one of the names that Minecraft has for them, and for {@link Kind#WEAR}
     * where to put it on. {@code null} for whatever fits
     */
    public final String side;
    /**
     * For {@link Kind#THROW}: yaw and pitch, or {@code null} for wherever it looks
     */
    public final float[] look;
    /**
     * For {@link Kind#HIT}: the number that the game has for it
     */
    public final int id;
    /**
     * For {@link Kind#HIT}: let it come, and look it in the eye until then
     */
    public final boolean stay;
    /**
     * For {@link Kind#GO}: how much higher or lower is still there
     */
    public final int high;
    /**
     * For {@link Kind#WEAR}: not content with one that is more worn out than another that it carries
     */
    public final boolean fresh;
    /**
     * For {@link Kind#GO}: nothing gets broken on the way but what it put there itself to stand on, and something to stand on
     * goes only where it has built last. With no way like that it says so
     */
    public final boolean gently;
    /**
     * For {@link Kind#GO}: anywhere outside of this will do, whichever side of it is nearest. Or {@code null}
     */
    public final SwarmBox out;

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
        this.leave = fields.leave;
        this.steps = fields.steps;
        this.problem = fields.problem;
        this.seeds = fields.seeds;
        this.goods = fields.goods;
        this.water = fields.water;
        this.what = fields.what;
        this.count = fields.count;
        this.names = Collections.unmodifiableList(fields.names);
        this.from = fields.from;
        this.fuel = fields.fuel;
        this.side = fields.side;
        this.look = fields.look;
        this.id = fields.id;
        this.high = fields.high;
        this.stay = fields.stay;
        this.fresh = fields.fresh;
        this.gently = fields.gently;
        this.out = fields.out;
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
        private boolean leave;
        private List<int[]> steps = Collections.emptyList();
        private String problem;
        private String seeds;
        private Map<String, Integer> goods = Collections.emptyMap();
        private int[] water;
        private String what;
        private int count;
        private List<String> names = Collections.emptyList();
        private String from;
        private String fuel;
        private String side;
        private float[] look;
        private int id;
        private int high = HILL;
        private boolean stay;
        private boolean fresh;
        private boolean gently;
        private SwarmBox out;
    }

    public static SwarmTask halt(final String job) {
        return new SwarmTask(Kind.HALT, job, new Fields());
    }

    public static SwarmTask go(final String job, final int[] to, final int near) {
        return go(job, to, near, HILL, false, null);
    }

    public static SwarmTask go(final String job, final int[] to, final int near, final int high, final boolean gently, final SwarmBox out) {
        final Fields fields = new Fields();
        fields.to = to;
        fields.near = near;
        fields.high = high;
        fields.gently = gently;
        fields.out = out;
        return new SwarmTask(Kind.GO, job, fields);
    }

    public static SwarmTask build(final String job, final String file, final int[] corner, final SwarmBox area, final String sum, final List<SwarmBox> off) {
        return build(job, file, corner, area, sum, off, false, List.of());
    }

    public static SwarmTask build(final String job, final String file, final int[] corner, final SwarmBox area, final String sum, final List<SwarmBox> off, final boolean leave, final List<int[]> steps) {
        final Fields fields = new Fields();
        fields.leave = leave;
        fields.steps = Collections.unmodifiableList(steps);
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
     * @param of the only thing to count, for blocks that don't always drop what is wanted. {@code null} for everything that
     *           they drop
     * @param off where such blocks have to stay, because they are somebody's bed, for instance
     */
    public static SwarmTask mine(final String job, final List<String> blocks, final int count, final String of, final List<SwarmBox> off) {
        final Fields fields = new Fields();
        fields.what = of;
        fields.names = blocks;
        fields.count = count;
        fields.off = Collections.unmodifiableList(off);
        fields.problem = blocks.isEmpty() || blocks.size() > MAX_NAMES || blocks.contains("") ? "nothing to look for, or too much" : problem(count);
        return new SwarmTask(Kind.MINE, job, fields);
    }

    /**
     * @param grid 4 fields for its own hands, or 9 for a table
     * @param table where that is, or {@code null}
     */
    public static SwarmTask craft(final String job, final String what, final int count, final List<String> grid, final int[] table) {
        final Fields fields = new Fields();
        fields.what = what;
        fields.count = count;
        fields.names = grid;
        fields.to = table;
        final int size = table == null ? 4 : 9;
        fields.problem = grid.size() != size ? "a grid has 4 fields, or 9 at a table" : grid.stream().allMatch(String::isEmpty) ? "nothing makes nothing" : problem(count);
        return new SwarmTask(Kind.CRAFT, job, fields);
    }

    public static SwarmTask smelt(final String job, final String what, final int count, final String from, final String fuel, final int[] furnace) {
        final Fields fields = new Fields();
        fields.what = what;
        fields.count = count;
        fields.from = from;
        fields.fuel = fuel;
        fields.to = furnace;
        fields.problem = problem(count);
        return new SwarmTask(Kind.SMELT, job, fields);
    }

    public static SwarmTask wear(final String job, final String what, final String place) {
        final Fields fields = new Fields();
        fields.what = what;
        fields.side = place;
        fields.problem = place != null && !PLACES.contains(place) ? "doesn't know where that is" : null;
        return new SwarmTask(Kind.WEAR, job, fields);
    }

    /**
     * The one that is the least worn out of all that it carries, also when it has another one on already
     */
    public static SwarmTask wearFresh(final String job, final String what, final String place) {
        final Fields fields = new Fields();
        fields.what = what;
        fields.side = place;
        fields.fresh = true;
        return new SwarmTask(Kind.WEAR, job, fields);
    }

    public static SwarmTask toss(final String job, final Map<String, Integer> goods) {
        final Fields fields = new Fields();
        fields.goods = Collections.unmodifiableMap(goods);
        fields.problem = goods.size() > MAX_NAMES ? "too much at once" : null;
        return new SwarmTask(Kind.TOSS, job, fields);
    }

    public static SwarmTask eat(final String job, final String what) {
        final Fields fields = new Fields();
        fields.what = what;
        return new SwarmTask(Kind.EAT, job, fields);
    }

    public static SwarmTask throwIt(final String job, final String what, final float[] look) {
        final Fields fields = new Fields();
        fields.what = what;
        fields.look = look;
        return new SwarmTask(Kind.THROW, job, fields);
    }

    /**
     * @param on {@code null} for a block that may stand anywhere near
     */
    public static SwarmTask use(final String job, final String what, final int[] on, final String side) {
        final Fields fields = new Fields();
        fields.what = what;
        fields.to = on;
        fields.side = side;
        fields.problem = side != null && !SIDES.contains(side) ? "no block has that side" : null;
        return new SwarmTask(Kind.USE, job, fields);
    }

    public static SwarmTask at(final Kind kind, final String job, final int[] place) {
        final Fields fields = new Fields();
        fields.to = place;
        return new SwarmTask(kind, job, fields);
    }

    /**
     * @param with what to have in its hand for it, or {@code null}
     */
    public static SwarmTask hit(final String job, final int id, final String with, final boolean stay) {
        final Fields fields = new Fields();
        fields.id = id;
        fields.stay = stay;
        fields.what = with;
        return new SwarmTask(Kind.HIT, job, fields);
    }

    /**
     * @param with the block to do it with
     */
    public static SwarmTask shut(final String job, final String with) {
        final Fields fields = new Fields();
        fields.what = with;
        return new SwarmTask(Kind.SHUT, job, fields);
    }

    private static String problem(final int count) {
        return count < 1 || count > MAX_COUNT ? "nobody can carry that many" : null;
    }

    /**
     * Whether this is the same work, so that nothing has to begin again for it
     */
    public boolean goesOnWith(final SwarmTask other) {
        return this.kind == other.kind && this.job.equals(other.job);
    }

    private static List<int[]> steps(final JsonObject act) {
        final List<int[]> steps = new ArrayList<>();
        if (act.has("steps")) {
            for (final JsonElement spot : act.getAsJsonArray("steps")) {
                steps.add(SwarmBox.readSpot(spot.getAsJsonArray()));
            }
            if (steps.size() > MAX_STEPS) {
                throw new IllegalArgumentException("too many steps");
            }
        }
        return steps;
    }

    private static List<SwarmBox> off(final JsonObject act) {
        final List<SwarmBox> off = new ArrayList<>();
        if (act.has("off")) {
            for (final JsonElement box : act.getAsJsonArray("off")) {
                off.add(SwarmBox.read(box.getAsJsonArray()));
            }
            if (off.size() > MAX_OFF) {
                throw new IllegalArgumentException("too many places to leave alone");
            }
        }
        return off;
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
                return go(job, SwarmBox.readSpot(act.getAsJsonArray("to")), Math.max(0, Math.min(64, act.get("near").getAsInt())), act.has("high") ? Math.max(0, Math.min(ANY, act.get("high").getAsInt())) : HILL,
                        act.has("gently") && act.get("gently").getAsBoolean(), act.has("out") ? SwarmBox.read(act.getAsJsonArray("out")) : null);
            case "build":
                return build(job, act.get("file").getAsString(), SwarmBox.readSpot(act.getAsJsonArray("corner")), SwarmBox.read(act.getAsJsonArray("area")), act.has("sum") ? act.get("sum").getAsString() : null, off(act),
                        act.has("leave") && act.get("leave").getAsBoolean(), steps(act));
            case "farm":
                return farm(job, SwarmBox.read(act.getAsJsonArray("area")), act.has("seeds") ? act.get("seeds").getAsString() : null);
            case "take":
                return chest(job, false, SwarmBox.readSpot(act.getAsJsonArray("chest")), goods(act.getAsJsonObject("goods")));
            case "put":
                return chest(job, true, SwarmBox.readSpot(act.getAsJsonArray("chest")), act.has("keep") ? goods(act.getAsJsonObject("keep")) : Collections.emptyMap());
            case "fish":
                return fish(job, SwarmBox.readSpot(act.getAsJsonArray("stand")), SwarmBox.readSpot(act.getAsJsonArray("water")));
            case "mine":
                return mine(job, names(act.getAsJsonArray("blocks")), act.get("n").getAsInt(), text(act, "of"), off(act));
            case "craft":
                return craft(job, act.get("make").getAsString(), act.get("n").getAsInt(), names(act.getAsJsonArray("grid")), act.has("at") ? SwarmBox.readSpot(act.getAsJsonArray("at")) : null);
            case "smelt":
                return smelt(job, act.get("make").getAsString(), act.get("n").getAsInt(), act.get("from").getAsString(), act.get("fuel").getAsString(), SwarmBox.readSpot(act.getAsJsonArray("at")));
            case "wear":
                return wear(job, act.get("what").getAsString(), text(act, "on"));
            case "drop":
                return toss(job, goods(act.getAsJsonObject("goods")));
            case "eat":
                return eat(job, act.get("what").getAsString());
            case "throw":
                return throwIt(job, act.get("what").getAsString(), act.has("look") ? look(act.getAsJsonArray("look")) : null);
            case "use":
                return use(job, text(act, "what"), act.has("on") || !act.has("what") ? SwarmBox.readSpot(act.getAsJsonArray("on")) : null, text(act, "side"));
            case "sleep":
                return at(Kind.SLEEP, job, SwarmBox.readSpot(act.getAsJsonArray("at")));
            case "hit":
                return hit(job, act.get("id").getAsInt(), text(act, "with"), act.has("stay") && act.get("stay").getAsBoolean());
            case "respawn":
                return at(Kind.RESPAWN, job, null);
            case "step":
                return at(Kind.STEP, job, SwarmBox.readSpot(act.getAsJsonArray("to")));
            case "out":
                return at(Kind.OUT, job, null);
            case "shut":
                return shut(job, act.get("what").getAsString());
            default:
                return null;
        }
    }

    private static String text(final JsonObject act, final String field) {
        return act.has(field) ? act.get(field).getAsString() : null;
    }

    private static List<String> names(final JsonArray json) {
        final List<String> names = new ArrayList<>();
        for (final JsonElement name : json) {
            names.add(name.getAsString());
        }
        return names;
    }

    private static float[] look(final JsonArray json) {
        final float yaw = json.get(0).getAsFloat();
        final float pitch = json.get(1).getAsFloat();
        if (!(Math.abs(yaw) <= 360 && Math.abs(pitch) <= 90)) {
            throw new IllegalArgumentException("nobody can look there");
        }
        return new float[]{yaw, pitch};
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
