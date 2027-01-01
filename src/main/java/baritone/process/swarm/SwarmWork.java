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
import com.google.gson.JsonObject;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * What one bot of a swarm works on while it's on foot: takes the planner's pieces of work, one after the other, and says how
 * it goes. Like {@link SwarmBot} it sees the game only through an interface.
 * <p>
 * The planner gives a piece of work to somebody else once this says that it has let go of it. So it only ever says that when
 * nothing of it goes on any more: no path, no key held down, no block half dug.
 */
public final class SwarmWork {

    /**
     * The game, as far as work on foot needs it
     */
    public interface Ground {

        /**
         * On its feet and alive, so that it can walk and click
         */
        boolean canWork();

        /**
         * Whether it's dead, and waits for a word to come back
         */
        boolean isDead();

        /**
         * Starts on it
         *
         * @return why it can't, or {@code null}
         */
        String begin(SwarmTask task);

        /**
         * A newer order for the same work, where only what others do may be different
         */
        void update(SwarmTask task);

        /**
         * How it goes, once a tick. Not asked for a halt
         */
        Progress look(SwarmTask task);

        /**
         * Drops the work. What isn't safe to break off, like a jump, may go on for a moment
         */
        void drop();

        /**
         * Whether nothing of what was dropped goes on any more
         */
        boolean quiet();

        /**
         * Breaks off the rest as well, safe or not
         */
        void force();

        /**
         * What it carries, by Minecraft name without {@code minecraft:}
         */
        Map<String, Integer> bag();

        /**
         * Empty slots
         */
        int room();

        /**
         * How often its best fishing rod can still be used, 0 without one
         */
        int rod();

        /**
         * Asks what is there now, for {@link #answer}
         *
         * @return why it will never know, or {@code null}
         */
        String ask(long id, JsonObject what);

        /**
         * The next answer that is ready, as {@code seen} has it without the bot and the time, or {@code null}. Another line
         * that it has to say has a {@code k} already
         */
        JsonObject answer();
    }

    /**
     * How a piece of work goes, as far as one look at the world tells
     */
    public static final class Progress {
        /**
         * There is nothing left to do
         */
        public boolean done;
        /**
         * For building and farming: all of it could be seen, so that what is left is the truth
         */
        public boolean counted;
        /**
         * What is still to be placed, and how many blocks have to go
         */
        public Map<String, Integer> need = Collections.emptyMap();
        public int extra;
        /**
         * Cells that aren't right. Not the sum of the two above: a door is one thing in two of them
         */
        public int left;
        /**
         * Whether all of it is up and it takes down what they have climbed on, and how much of that still stands. Without what it
         * puts there itself to get to it
         */
        public boolean tidies;
        public int climbedOn;
        /**
         * For farming: something lies there that has no room in its bag. For a chest: it has no room for all of it
         */
        public boolean full;
        /**
         * For fishing: it has no rod that lasts. For other things that it needs: it carries none
         */
        public boolean out;
        /**
         * It did what it was told, and nothing came of it
         */
        public boolean nothing;
        /**
         * It gets on, though nothing of that can be counted
         */
        public boolean busy;
        /**
         * How far it is to where the work is
         */
        public double away;
        /**
         * It doesn't have what it's told to build, and why not
         */
        public String problem;
        /**
         * There is no way there, or none that it may take
         */
        public boolean noWay;
        /**
         * Baritone says that it can't do any more of it
         */
        public boolean gaveUp;
        /**
         * Somebody who stands where a block has to go that it could place from here, and where that is
         */
        public String inTheWay;
        public int[] inTheWayAt;
    }

    public static final String OUT = "out";
    public static final String FULL = "full";
    public static final String NO_WAY = "noway";
    public static final String BLOCKED = "blocked";
    public static final String PLAN = "plan";
    public static final String NOTHING = "nothing";

    private static final int REPORT_TICKS = 10;
    // the planner waits this much longer than an order is good before it gives the work to somebody else. what isn't safe to
    // break off is broken off before that
    private static final int FORCE_TICKS = 35;
    // what is carried and what is placed change on the same tick, but only as far as the client knows
    private static final int OUT_TICKS = 10;
    // the client shows a block that the server then takes back, because somebody stood there for instance
    private static final int DONE_TICKS = 10;
    private static final int BLOCKED_TICKS = 60;
    private static final int STUCK_TICKS = 600;
    // those steps may be in the tip of a tower, and it has to build its way up there first. half a minute was over just when it
    // stood in front of the wall, and a minute when there were only a few left, all over the build. somebody else waited as long
    // again, and then started from the ground too
    private static final int STUCK_TIDYING_TICKS = 4 * STUCK_TICKS;
    // further away than this it is still coming
    private static final double NEAR = 8;
    // a game that stood still hears much at once. more than this is of no use to anybody
    private static final int MAX_LOOKS = 32;

    private enum Phase {
        NOTHING,
        WORKING,
        /**
         * Letting go of it, to be nothing afterwards, or something to say, or something else
         */
        DROPPING,
        /**
         * Done with it or stuck, and nothing goes on any more
         */
        OVER
    }

    private final Ground ground;
    private final Consumer<JsonObject> out;
    private final Deque<JsonObject> looks = new ArrayDeque<>();
    private Phase phase = Phase.NOTHING;
    private SwarmTask task;
    private long until;
    private SwarmTask next;
    private long nextUntil;
    // what to say once it has let go. null for nothing, and then it has no work afterwards
    private JsonObject outcome;
    private JsonObject how = is("going");
    private long droppedAt;
    private Progress progress = new Progress();
    private int best;
    private int fewest;
    private int fewestClimbedOn;
    private int before;
    private double nearest;
    private long bestAt;
    private long outSince;
    private long doneSince;
    private String saidJob;
    private JsonObject saidHow;
    private long saidAt = Long.MIN_VALUE;

    /**
     * @param out where lines go. They still need {@code bot} and {@code t}
     */
    public SwarmWork(final Ground ground, final Consumer<JsonObject> out) {
        this.ground = ground;
        this.out = out;
    }

    /**
     * Whether it is on something, or not rid of it yet
     */
    public boolean busy() {
        return this.phase == Phase.WORKING || this.phase == Phase.DROPPING;
    }

    /**
     * The name of the work that it is on, or that is over, or {@code null}
     */
    String job() {
        return this.task == null ? null : this.task.job;
    }

    /**
     * How that work ended, as {@code how} in what this says, or {@code null} while it hasn't
     */
    JsonObject end() {
        return this.phase == Phase.OVER ? this.how : null;
    }

    /**
     * Whether there is something to do on foot, now or as soon as the bot is down
     */
    public boolean wanted() {
        return this.next != null || this.busy();
    }

    /**
     * An order for work on foot
     */
    public void hear(final SwarmTask order, final long until) {
        final boolean leaving = this.phase == Phase.DROPPING && this.outcome == null;
        if (this.task != null && !leaving && this.task.goesOnWith(order)) {
            this.next = null;
            this.until = until;
            this.task = order;
            if (this.phase == Phase.WORKING) {
                this.ground.update(order);
            }
            return;
        }
        this.next = order;
        this.nextUntil = until;
        this.leave();
    }

    /**
     * An order for something else, or none will come any more: drops all of it
     */
    public void drop() {
        this.next = null;
        this.leave();
    }

    /**
     * Another planner may be there, who counts from the start again, and may call something else by the same name
     */
    public void connected() {
        this.drop();
        this.looks.clear();
        this.saidJob = null;
        this.saidHow = null;
        this.saidAt = Long.MIN_VALUE;
    }

    public void ask(final JsonObject look) {
        if (this.looks.size() < MAX_LOOKS) {
            this.looks.add(look);
        }
    }

    private void leave() {
        if (this.phase == Phase.WORKING) {
            this.letGo(null);
        } else if (this.phase == Phase.DROPPING) {
            this.outcome = null;
        } else {
            this.phase = Phase.NOTHING;
            this.task = null;
        }
    }

    private void letGo(final JsonObject outcome) {
        this.phase = Phase.DROPPING;
        this.outcome = outcome;
        this.droppedAt = Long.MIN_VALUE;
        this.ground.drop();
    }

    /**
     * Once a tick, after all lines were heard
     *
     * @param free   nothing in the air to be done, so that it may work on foot
     * @param newest the number of the newest order of any kind
     * @param now    by the server's clock, like what the planner says and hears
     * @param time   by the bot's own, which goes on when the server sets its clock back
     * @return why it can't do what it was told, once for each piece of work, or {@code null}
     */
    public String tick(final boolean free, final long newest, final long now, final long time) {
        String problem = null;
        if (this.phase == Phase.WORKING && (now > this.until || !this.canDo(this.task))) {
            this.letGo(null); // the planner is gone, or this is. either way somebody else may be given it
        } else if (this.phase == Phase.OVER && now > this.until) {
            this.phase = Phase.NOTHING;
            this.task = null;
        }
        if (this.phase == Phase.WORKING) {
            this.progress = this.ground.look(this.task);
            problem = this.progress.problem;
            final JsonObject outcome = this.judge(this.progress, time);
            if (outcome != null) {
                this.letGo(outcome);
            }
        }
        if (this.phase == Phase.DROPPING) {
            if (this.droppedAt == Long.MIN_VALUE) {
                this.droppedAt = time;
            } else if (time - this.droppedAt >= FORCE_TICKS) {
                this.ground.force();
            }
            if (this.ground.quiet()) {
                if (this.outcome == null) {
                    this.phase = Phase.NOTHING;
                    this.task = null;
                } else {
                    this.phase = Phase.OVER;
                    this.how = this.outcome;
                }
            }
        }
        if (this.next != null && now > this.nextUntil) {
            this.next = null;
        }
        // in the air or on the way up it waits, for as long as the planner still wants it
        if (this.phase == Phase.NOTHING && this.next != null && free && this.canDo(this.next)) {
            problem = this.begin(time);
        }
        while (!this.looks.isEmpty()) {
            final JsonObject look = this.looks.poll();
            String why;
            try {
                why = this.ground.ask(look.get("id").getAsLong(), look.getAsJsonObject("what"));
            } catch (final RuntimeException e) {
                why = "can't read that";
            }
            if (why != null) {
                this.out.accept(this.nothing(look.get("id").getAsLong(), why));
            }
        }
        for (JsonObject seen = this.ground.answer(); seen != null; seen = this.ground.answer()) {
            if (!seen.has("k")) {
                seen.addProperty("k", "seen");
            }
            this.out.accept(seen);
        }
        this.report(newest, now);
        return problem;
    }

    private boolean canDo(final SwarmTask task) {
        return task.kind == SwarmTask.Kind.RESPAWN || this.ground.canWork();
    }

    /**
     * The answer to a look that this bot will never have another one for
     */
    public static JsonObject nothing(final long id, final String why) {
        final JsonObject what = new JsonObject();
        what.addProperty("of", "nothing");
        what.addProperty("why", why);
        final JsonObject seen = new JsonObject();
        seen.addProperty("k", "seen");
        seen.addProperty("id", id);
        seen.add("what", what);
        return seen;
    }

    private String begin(final long now) {
        this.task = this.next;
        this.until = this.nextUntil;
        this.next = null;
        this.progress = new Progress();
        this.best = Integer.MAX_VALUE;
        this.fewest = Integer.MAX_VALUE;
        this.fewestClimbedOn = Integer.MAX_VALUE;
        this.before = Integer.MAX_VALUE;
        this.nearest = Double.MAX_VALUE;
        this.bestAt = now;
        this.outSince = Long.MIN_VALUE;
        this.doneSince = Long.MIN_VALUE;
        this.how = is("going");
        if (this.task.kind == SwarmTask.Kind.HALT) {
            this.phase = Phase.OVER; // whatever there was has ended by now
            this.how = is("done");
            return null;
        }
        if (this.task.kind == SwarmTask.Kind.RESPAWN && !this.ground.isDead()) {
            this.phase = Phase.OVER; // it's back already
            this.how = is("done");
            return null;
        }
        final String problem = this.task.problem != null ? this.task.problem : this.ground.begin(this.task);
        if (problem != null) {
            this.phase = Phase.OVER;
            this.how = stuck(this.task.problem != null || this.task.kind != SwarmTask.Kind.BUILD ? NO_WAY : PLAN);
            return problem;
        }
        this.phase = Phase.WORKING;
        return null;
    }

    /**
     * Whether it's over, and how
     */
    private JsonObject judge(final Progress p, final long now) {
        if (p.done) {
            if (this.doneSince == Long.MIN_VALUE) {
                this.doneSince = now;
            }
            return this.task.kind.isSure() || now - this.doneSince >= DONE_TICKS ? is("done") : null;
        }
        this.doneSince = Long.MIN_VALUE;
        if (p.problem != null) {
            return stuck(PLAN);
        }
        // it gets on when less is left, and on the way there when it gets nearer
        if (p.counted && p.left < this.best) {
            this.best = p.left;
            this.bestAt = now;
        }
        // what it puts under its feet counts as left to do, and is taken away again. the plan gets on meanwhile
        final int needed = p.need.values().stream().mapToInt(Integer::intValue).sum();
        if (p.counted && needed < this.fewest) {
            this.fewest = needed;
            this.best = p.left;
            this.bestAt = now;
        }
        if (p.counted && p.tidies && p.climbedOn < this.fewestClimbedOn) {
            this.fewestClimbedOn = p.climbedOn;
            this.bestAt = now;
        }
        // more of a field gets ripe while it's there, so there's no telling how little will be left
        if (this.task.kind != SwarmTask.Kind.BUILD && p.counted) {
            if (p.left < this.before) {
                this.bestAt = now;
            }
            this.before = p.left;
        }
        if (p.away > NEAR && p.away < this.nearest - 1) {
            this.nearest = p.away;
            this.bestAt = now;
        }
        if (p.noWay) {
            return stuck(NO_WAY);
        }
        if (p.full) {
            return stuck(FULL);
        }
        if (p.out) {
            return stuck(OUT);
        }
        if (p.nothing) {
            return stuck(NOTHING);
        }
        if (this.task.kind.isPatient() && p.away == 0 || p.busy) {
            this.bestAt = now; // it's there, and waits for a bite for instance
        }
        if (this.task.kind == SwarmTask.Kind.BUILD && p.counted) {
            final boolean none = p.extra == 0 && p.need.keySet().stream().noneMatch(this.ground.bag()::containsKey);
            if (!none) {
                this.outSince = Long.MIN_VALUE;
            } else if (this.outSince == Long.MIN_VALUE) {
                this.outSince = now;
            }
            if (none && now - this.outSince >= OUT_TICKS) {
                return stuck(OUT);
            }
            if (p.gaveUp && !none) {
                return stuck(NO_WAY);
            }
            if (p.inTheWay != null && now - this.bestAt >= BLOCKED_TICKS) {
                final JsonObject how = stuck(BLOCKED);
                how.addProperty("who", p.inTheWay);
                final JsonArray at = new JsonArray();
                for (final int v : p.inTheWayAt) {
                    at.add(v);
                }
                how.add("at", at);
                return how;
            }
        }
        return now - this.bestAt >= (p.tidies || !this.task.steps.isEmpty() ? STUCK_TIDYING_TICKS : STUCK_TICKS) ? stuck(NO_WAY) : null;
    }

    private void report(final long newest, final long now) {
        final String job = this.task == null ? "" : this.task.job;
        final JsonObject how = this.task == null || this.phase != Phase.OVER ? is("going") : this.how;
        if (Math.floorMod(now, REPORT_TICKS) != 0 && job.equals(this.saidJob) && Objects.equals(how, this.saidHow) || now == this.saidAt) {
            return;
        }
        this.saidJob = job;
        this.saidHow = how;
        this.saidAt = now;
        final JsonObject work = new JsonObject();
        work.addProperty("k", "work");
        work.addProperty("n", newest);
        work.addProperty("job", job);
        work.add("how", how);
        if (this.task != null && this.task.kind == SwarmTask.Kind.BUILD && this.progress.counted) {
            work.add("need", goods(this.progress.need));
            work.addProperty("extra", this.progress.extra);
        }
        work.add("bag", goods(this.ground.bag()));
        work.addProperty("room", this.ground.room());
        if (this.ground.rod() > 0) {
            work.addProperty("rod", this.ground.rod());
        }
        this.out.accept(work);
    }

    /**
     * What it is on, in a few words, or {@code null}
     */
    public String doing() {
        if (this.phase == Phase.DROPPING) {
            return "letting go of its work";
        }
        if (this.phase != Phase.WORKING) {
            return null;
        }
        switch (this.task.kind) {
            case GO:
                return "walking";
            case FARM:
                return "farming";
            case TAKE:
            case PUT:
                return "at a chest";
            case FISH:
                return "fishing";
            case MINE:
                return "digging";
            case CRAFT:
                return "crafting";
            case SMELT:
                return "at a furnace";
            case WEAR:
                return "getting dressed";
            case TOSS:
                return "throwing things away";
            case EAT:
                return "eating";
            case THROW:
            case USE:
                return "using something";
            case SLEEP:
                return "sleeping";
            case HIT:
                return "fighting";
            case RESPAWN:
                return "coming back";
            case STEP:
                return "going into a portal";
            case OUT:
                return "getting out of lava";
            case SHUT:
                return "closing itself in";
            default:
                return "building";
        }
    }

    private static JsonObject is(final String word) {
        final JsonObject how = new JsonObject();
        how.addProperty("is", word);
        return how;
    }

    private static JsonObject stuck(final String why) {
        final JsonObject how = is("stuck");
        how.addProperty("why", why);
        return how;
    }

    public static JsonObject goods(final Map<String, Integer> goods) {
        final JsonObject json = new JsonObject();
        goods.forEach(json::addProperty);
        return json;
    }
}
