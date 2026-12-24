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
        BUILD
    }

    // more than there are bots. each is looked at for every block that a path thinks about
    private static final int MAX_OFF = 64;
    // a part is a few hundred blocks. this is where counting it would take seconds
    private static final long MAX_VOLUME = 1 << 20;

    public final Kind kind;
    /**
     * Names the piece of work. An order with the same one means go on with it
     */
    public final String job;
    /**
     * For {@link Kind#GO}, and how near is enough
     */
    public final int[] to;
    public final int near;
    /**
     * For {@link Kind#BUILD}: a name in the schematics folder, and where the lowest corner of the plan is
     */
    public final String file;
    public final int[] corner;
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

    private SwarmTask(final Kind kind, final String job, final int[] to, final int near, final String file, final int[] corner, final SwarmBox area, final String sum, final List<SwarmBox> off, final String problem) {
        this.kind = kind;
        this.job = job;
        this.to = to;
        this.near = near;
        this.file = file;
        this.corner = corner;
        this.area = area;
        this.sum = sum;
        this.off = off;
        this.problem = problem;
    }

    public static SwarmTask halt(final String job) {
        return new SwarmTask(Kind.HALT, job, null, 0, null, null, null, null, Collections.emptyList(), null);
    }

    public static SwarmTask go(final String job, final int[] to, final int near) {
        return new SwarmTask(Kind.GO, job, to, near, null, null, null, null, Collections.emptyList(), null);
    }

    public static SwarmTask build(final String job, final String file, final int[] corner, final SwarmBox area, final String sum, final List<SwarmBox> off) {
        return new SwarmTask(Kind.BUILD, job, null, 0, file, corner, area, sum, Collections.unmodifiableList(off),
                !isPlainName(file) ? "the plan's name has to be a file in the schematics folder" : area.volume() > MAX_VOLUME ? "that part is too large" : null);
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
            default:
                return null;
        }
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
