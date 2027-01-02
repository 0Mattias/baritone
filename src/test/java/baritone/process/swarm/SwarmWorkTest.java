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

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.world.phys.Vec3;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Work on foot, with a made-up game that does what a test says.
 */
public class SwarmWorkTest {

    private static final String HALT = "{\"do\":\"halt\"}";
    private static final String GO = "{\"do\":\"go\",\"to\":[10,64,10],\"near\":2}";

    private static final class Game implements SwarmWork.Ground {
        final List<String> log = new ArrayList<>();
        SwarmTask on;
        SwarmTask updated;
        SwarmWork.Progress progress = new SwarmWork.Progress();
        final Map<String, Integer> bag = new HashMap<>();
        String refusal;
        JsonObject answer;
        boolean canWork = true;
        boolean dead;
        /**
         * Ticks until what was dropped is over
         */
        int jump;

        @Override
        public boolean canWork() {
            return this.canWork && !this.dead;
        }

        @Override
        public boolean isDead() {
            return this.dead;
        }

        @Override
        public String begin(final SwarmTask task) {
            assertNull("begins " + task.job + " while on " + (this.on == null ? null : this.on.job), this.on);
            assertEquals("still in the last one's jump", 0, Math.max(0, this.jump));
            this.log.add("begin " + task.job);
            if (this.refusal == null) {
                this.on = task;
            }
            return this.refusal;
        }

        @Override
        public void update(final SwarmTask task) {
            this.updated = task;
        }

        @Override
        public SwarmWork.Progress look(final SwarmTask task) {
            assertEquals(this.on.job, task.job);
            return this.progress;
        }

        @Override
        public void drop() {
            this.log.add("drop");
            this.on = null;
        }

        @Override
        public boolean quiet() {
            return --this.jump < 0;
        }

        @Override
        public void force() {
            this.log.add("force");
            this.jump = 0;
        }

        @Override
        public Map<String, Integer> bag() {
            return this.bag;
        }

        @Override
        public int room() {
            return 7;
        }

        @Override
        public int rod() {
            return this.bag.getOrDefault("fishing_rod", 0) * 64;
        }

        @Override
        public String ask(final long id, final JsonObject what) {
            this.log.add("look " + id);
            what.get("area").getAsJsonArray();
            return id == 6 ? "has no plan called that" : null;
        }

        @Override
        public JsonObject answer() {
            final JsonObject answer = this.answer;
            this.answer = null;
            return answer;
        }
    }

    private final Game game = new Game();
    private final SwarmBot bot = new SwarmBot("a", 1, false, this.game);
    private final SwarmSky sky = new SwarmSky(32, 120, new Vec3(0, 32, 0));
    private long now = 1000;
    private long n;
    private final List<JsonObject> said = new ArrayList<>();

    private static String build(final String off) {
        return "{\"do\":\"build\",\"file\":\"house.schem\",\"corner\":[0,64,0],\"area\":[[0,64,0],[4,68,4]],\"off\":[" + off + "]}";
    }

    private void order(final String job, final long goodFor, final String act) {
        assertTrue(act, this.bot.hear("{\"k\":\"order\",\"bot\":\"a\",\"n\":" + ++this.n + ",\"t\":" + this.now + ",\"until\":" + (this.now + goodFor) + ",\"job\":\"" + job + "\",\"act\":" + act + "}", this.now));
    }

    private void tick(final int ticks) {
        for (int i = 0; i < ticks; i++) {
            this.sky.move(this.bot.tick(this.sky, this.now));
            this.bot.lines().forEach(l -> this.said.add(JsonParser.parseString(l).getAsJsonObject()));
            this.now++;
        }
    }

    private List<JsonObject> said(final String kind) {
        return this.said.stream().filter(l -> l.get("k").getAsString().equals(kind)).collect(Collectors.toList());
    }

    private JsonObject work() {
        final List<JsonObject> work = this.said("work");
        return work.get(work.size() - 1);
    }

    private void assertHow(final String job, final String how) {
        assertEquals(job, this.work().get("job").getAsString());
        assertEquals(JsonParser.parseString(how), this.work().get("how"));
        assertEquals(this.n, this.work().get("n").getAsLong());
    }

    private static SwarmWork.Progress left(final int left, final int extra, final Map<String, Integer> need) {
        final SwarmWork.Progress progress = new SwarmWork.Progress();
        progress.counted = true;
        progress.left = left;
        progress.extra = extra;
        progress.need = need;
        progress.done = left == 0;
        return progress;
    }

    @Test
    public void aBotThatOnlyFliesSaysNothingNew() {
        final SwarmBot flies = new SwarmBot("a", 1);
        flies.connected();
        assertEquals("[\"fly\",\"meet\",\"glide\",\"land\",\"travel\"]", JsonParser.parseString(flies.lines().get(0)).getAsJsonObject().get("can").toString());
        for (int t = 0; t < 40; t++) {
            flies.tick(this.sky, t);
        }
        assertTrue(flies.lines().stream().noneMatch(l -> l.contains("\"k\":\"work\"")));
        assertTrue(flies.hear("{\"k\":\"order\",\"bot\":\"a\",\"n\":1,\"t\":0,\"until\":99,\"job\":\"x\",\"act\":" + build("") + "}", 40));
        flies.tick(this.sky, 41);
        assertTrue(flies.lines().stream().anyMatch(l -> l.contains("don't know how")));
    }

    @Test
    public void saysWhatItCarriesBeforeItsFirstOrder() {
        this.bot.connected();
        this.game.bag.put("dirt", 3);
        this.tick(20);
        assertTrue(this.said("hello").get(0).get("can").toString().contains("\"build\""));
        assertHow("", "{\"is\":\"going\"}");
        assertEquals("{\"dirt\":3}", this.work().get("bag").toString());
        assertEquals(7, this.work().get("room").getAsInt());
        assertTrue("one every ten ticks", this.said("work").size() <= 3);
    }

    @Test
    public void buildsItsPartAndSaysHowMuchIsLeft() {
        this.game.bag.put("oak_planks", 64);
        this.game.progress = left(31, 2, Map.of("oak_planks", 29));
        this.order("w1", 40, build("[[5,64,0],[9,68,4]]"));
        this.tick(11);
        assertHow("w1", "{\"is\":\"going\"}");
        assertEquals("{\"oak_planks\":29}", this.work().get("need").toString());
        assertEquals(2, this.work().get("extra").getAsInt());
        assertEquals(1, this.game.on.off.size());
        assertEquals("building", this.bot.doing());
        assertTrue(this.bot.working());
        assertFalse("flying is something else", this.bot.busy());
        // the same work in a newer order only changes what others do
        this.order("w1", 40, build(""));
        this.tick(1);
        assertEquals(0, this.game.updated.off.size());
        this.tick(10);
        this.game.progress = left(0, 0, Map.of());
        this.game.jump = 3;
        this.tick(9);
        this.game.progress = left(1, 0, Map.of("oak_planks", 1)); // the server says that the last one never was
        this.tick(2);
        this.game.progress = left(0, 0, Map.of());
        this.tick(13);
        assertHow("w1", "{\"is\":\"going\"}"); // not before the jump is over
        this.tick(1);
        assertHow("w1", "{\"is\":\"done\"}");
        assertEquals("{}", this.work().get("need").toString());
        assertEquals(List.of("begin w1", "drop"), this.game.log);
        this.order("w1", 40, build(""));
        this.tick(5);
        assertEquals("done is done", 2, this.game.log.size());
        this.order("w2", 40, build(""));
        this.tick(1);
        assertEquals("begin w2", this.game.log.get(2));
    }

    @Test
    public void saysThatItIsOnTheOldWorkUntilItHasLetGoOfIt() {
        this.game.progress = left(5, 1, Map.of());
        this.order("w1", 400, build(""));
        this.tick(5);
        this.game.jump = 10;
        this.order("w2", 400, GO);
        this.tick(1);
        final int before = this.said.size();
        this.tick(8);
        assertTrue(this.said.subList(before, this.said.size()).stream().filter(l -> l.has("job")).allMatch(l -> l.get("job").getAsString().equals("w1")));
        this.game.progress = new SwarmWork.Progress();
        this.tick(3);
        assertHow("w2", "{\"is\":\"going\"}");
        assertEquals(List.of("begin w1", "drop", "begin w2"), this.game.log);
    }

    @Test
    public void whatIsNeverSafeToBreakOffIsBrokenOffInTheEnd() {
        this.game.progress = left(5, 1, Map.of());
        this.order("w1", 400, build(""));
        this.tick(5);
        this.game.jump = 10_000;
        this.order("h", 400, HALT);
        this.tick(34);
        assertFalse(this.game.log.contains("force"));
        this.tick(2);
        assertTrue(this.game.log.contains("force"));
        assertHow("h", "{\"is\":\"done\"}");
    }

    @Test
    public void givesUpOnASlowServerToo() {
        // it can't keep up, and sets the clock back by 12 of every 20 ticks
        this.game.progress = left(9, 1, Map.of("glass", 9));
        this.game.bag.put("glass", 1);
        this.order("w1", 100_000, build(""));
        for (int i = 0; i < 29; i++) {
            this.tick(20);
            this.now -= 12;
        }
        assertHow("w1", "{\"is\":\"going\"}");
        this.tick(20);
        this.now -= 12;
        this.tick(20);
        assertHow("w1", "{\"is\":\"stuck\",\"why\":\"noway\"}");
        // and what it can't get rid of is over in the end
        this.game.progress = left(5, 1, Map.of());
        this.order("w2", 100_000, build(""));
        this.tick(5);
        this.game.jump = 10_000;
        this.order("h", 100_000, HALT);
        this.tick(30);
        this.now -= 12;
        this.tick(3);
        assertFalse(this.game.log.contains("force"));
        this.tick(4);
        assertTrue(this.game.log.contains("force"));
        assertHow("h", "{\"is\":\"done\"}");
    }

    @Test
    public void haltsWhenNobodyTellsItAnyMore() {
        this.game.progress = left(5, 1, Map.of());
        this.order("w1", 40, build(""));
        this.tick(41);
        assertTrue(this.bot.working());
        this.tick(1);
        assertFalse(this.bot.working());
        assertEquals(List.of("begin w1", "drop"), this.game.log);
        assertHow("", "{\"is\":\"going\"}");
        // the planner is back, and nobody else has got it meanwhile
        this.order("w1", 40, build(""));
        this.tick(1);
        assertEquals("begin w1", this.game.log.get(2));
    }

    @Test
    public void anOrderThatHasRunOutBeforeItCouldBeginIsForgotten() {
        this.game.canWork = false;
        this.order("w1", 40, build(""));
        this.tick(60);
        this.game.canWork = true;
        this.tick(5);
        assertEquals(List.of(), this.game.log);
    }

    @Test
    public void saysWhyItCantGoOn() {
        // none left of what it needs. that takes a moment, because what it has just placed may not show yet
        this.game.bag.put("dirt", 64);
        this.game.progress = left(9, 0, Map.of("glass", 9));
        this.order("w1", 10_000, build(""));
        this.tick(5);
        assertHow("w1", "{\"is\":\"going\"}");
        this.tick(10);
        assertHow("w1", "{\"is\":\"stuck\",\"why\":\"out\"}");
        assertNull(this.game.on);

        // it has some, and Baritone still can't
        this.game.bag.put("glass", 1);
        this.game.progress = left(9, 0, Map.of("glass", 9));
        this.game.progress.gaveUp = true;
        this.order("w2", 10_000, build(""));
        this.tick(3);
        assertHow("w2", "{\"is\":\"stuck\",\"why\":\"noway\"}");

        // nothing gets any better
        this.game.progress = left(9, 1, Map.of("glass", 9));
        this.order("w3", 10_000, build(""));
        this.tick(590);
        assertHow("w3", "{\"is\":\"going\"}");
        this.game.progress = left(8, 1, Map.of("glass", 8));
        this.tick(590);
        assertHow("w3", "{\"is\":\"going\"}");
        this.tick(20);
        assertHow("w3", "{\"is\":\"stuck\",\"why\":\"noway\"}");

        // somebody stands there
        this.game.progress = left(1, 0, Map.of("glass", 1));
        this.game.progress.inTheWay = "Bravo";
        this.game.progress.inTheWayAt = new int[]{1, 65, 2};
        this.order("w4", 10_000, build(""));
        this.tick(50);
        assertHow("w4", "{\"is\":\"going\"}");
        this.tick(20);
        assertHow("w4", "{\"is\":\"stuck\",\"why\":\"blocked\",\"who\":\"Bravo\",\"at\":[1,65,2]}");
        assertEquals("nothing of that is something it doesn't know", 0, this.said("cannot").size());
    }

    /**
     * For the last steps of a castle it takes more than half a minute to find out that there's no way to one of them from
     * outside. Each of four bots was stopped before that, and the next one began at the beginning
     */
    @Test
    public void hasMoreTimeToClearUp() {
        this.game.progress = left(1, 1, Map.of());
        this.order("w1", 100_000, build("").replaceFirst("}$", ",\"steps\":[[1,65,2]]}"));
        this.tick(2_300);
        assertHow("w1", "{\"is\":\"going\"}");
        this.tick(200);
        assertHow("w1", "{\"is\":\"stuck\",\"why\":\"noway\"}");
    }

    @Test
    public void aLongWayIsNoReasonToGiveUp() {
        this.game.bag.put("glass", 9);
        this.order("w1", 100_000, build(""));
        for (int away = 300; away > 0; away--) {
            this.game.progress = left(9, 0, Map.of("glass", 9));
            this.game.progress.away = away;
            this.tick(10);
        }
        assertHow("w1", "{\"is\":\"going\"}");
        this.tick(600);
        assertHow("w1", "{\"is\":\"stuck\",\"why\":\"noway\"}");
    }

    /**
     * Steps in the tip of a tower. It was up there and in front of the wall when its half minute was over, and the next one
     * started from the ground again
     */
    @Test
    public void getsUpToTheStepsItTakesDown() {
        this.order("w1", 100_000, build(""));
        this.game.progress = left(2, 2, Map.of());
        this.game.progress.tidies = true;
        this.game.progress.climbedOn = 2;
        this.tick(20);
        this.game.progress = left(9, 9, Map.of());
        this.game.progress.tidies = true;
        this.game.progress.climbedOn = 2;
        this.tick(2300);
        assertHow("w1", "{\"is\":\"going\"}");
        this.game.progress = left(9, 9, Map.of()); // one less, and one more of its own
        this.game.progress.tidies = true;
        this.game.progress.climbedOn = 1;
        this.tick(2300);
        assertHow("w1", "{\"is\":\"going\"}");
        this.tick(200);
        assertHow("w1", "{\"is\":\"stuck\",\"why\":\"noway\"}");
    }

    /**
     * What it stands on counts as left to do, so for a while that grows
     */
    @Test
    public void scaffoldingIsNoStepBack() {
        this.game.bag.put("glass", 9);
        this.order("w1", 100_000, build(""));
        for (int need = 9; need > 0; need--) {
            this.game.progress = left(need + 3 * (9 - need), 3 * (9 - need), Map.of("glass", need));
            this.tick(500);
        }
        this.game.bag.clear();
        for (int dirt = 24; dirt > 0; dirt--) {
            this.game.progress = left(dirt, dirt, Map.of());
            this.tick(500);
        }
        assertHow("w1", "{\"is\":\"going\"}");
        assertEquals(List.of("begin w1"), this.game.log);
    }

    @Test
    public void saysWhatIsWrongWithItsPlan() {
        this.game.progress = new SwarmWork.Progress();
        this.game.progress.problem = "has another house.schem than the planner";
        this.order("w1", 400, build(""));
        this.tick(30);
        assertHow("w1", "{\"is\":\"stuck\",\"why\":\"plan\"}");
        assertEquals(1, this.said("cannot").size());
        assertEquals("has another house.schem than the planner", this.said("cannot").get(0).get("why").getAsString());
    }

    @Test
    public void walks() {
        this.order("g", 40, GO);
        this.tick(1);
        assertEquals("walking", this.bot.doing());
        this.game.progress = new SwarmWork.Progress();
        this.game.progress.done = true;
        this.tick(1);
        assertHow("g", "{\"is\":\"done\"}");
        assertFalse("that is for building", this.work().has("need"));
        this.game.progress = new SwarmWork.Progress();
        this.game.progress.noWay = true;
        this.order("g2", 40, GO);
        this.tick(2);
        assertHow("g2", "{\"is\":\"stuck\",\"why\":\"noway\"}");
    }

    @Test
    public void whatItCantEvenStartIsStuckAndSaidOnce() {
        this.game.refusal = "has no plan called house.schem";
        this.order("w1", 40, build(""));
        this.tick(5);
        this.order("w1", 40, build(""));
        this.tick(10);
        assertHow("w1", "{\"is\":\"stuck\",\"why\":\"plan\"}");
        assertEquals(1, this.said("cannot").size());
        assertEquals("has no plan called house.schem", this.said("cannot").get(0).get("why").getAsString());
        assertEquals(List.of("begin w1"), this.game.log);
    }

    @Test
    public void takesFilesFromOneFolderOnly() {
        for (final String name : new String[]{"../house.schem", "/etc/passwd", "a\\\\b.schem", "C:house.schem", ".hidden", "", "a\\nb.schem"}) {
            this.game.log.clear();
            this.order("w" + this.n, 40, build("").replace("house.schem", name));
            this.tick(1);
            assertEquals(name, List.of(), this.game.log);
            assertEquals("{\"is\":\"stuck\",\"why\":\"noway\"}", this.work().get("how").toString());
        }
        assertTrue(SwarmTask.isPlainName("My house (2).schem"));
    }

    @Test
    public void flyingEndsWorkAndWorkWaitsForTheLanding() {
        this.game.progress = left(5, 1, Map.of());
        this.order("w1", 400, build(""));
        this.tick(5);
        this.order("1", 400, "{\"do\":\"fly\",\"at\":[0,80,0],\"vel\":[0,0,0],\"from\":0}");
        this.tick(60);
        assertEquals(List.of("begin w1", "drop"), this.game.log);
        assertTrue(this.sky.gliding);
        assertHow("", "{\"is\":\"going\"}");
        this.order("w2", 4000, build(""));
        this.tick(5);
        assertEquals("landing", this.bot.doing());
        for (int i = 0; i < 2000 && this.bot.busy(); i++) {
            assertEquals("not in the air", 2, this.game.log.size());
            this.tick(1);
        }
        this.tick(2);
        assertEquals("begin w2", this.game.log.get(2));
        // and a landing on foot is a halt
        this.order("1", 400, "{\"do\":\"land\"}");
        this.tick(2);
        assertEquals("drop", this.game.log.get(3));
        assertFalse(this.bot.working());
    }

    @Test
    public void anOrderFromTheFutureEndsTheOneBeforeToo() {
        this.game.progress = left(5, 1, Map.of());
        this.order("w1", 400, build(""));
        this.tick(5);
        this.order("w2", 400, "{\"do\":\"dance\"}");
        this.tick(2);
        assertEquals(List.of("begin w1", "drop"), this.game.log);
        assertEquals("don't know how", this.said("cannot").get(0).get("why").getAsString());
    }

    private static final String FARM = "{\"do\":\"farm\",\"area\":[[0,63,0],[6,64,6]],\"seeds\":\"carrot\"}";

    @Test
    public void farmsUntilNothingIsLeft() {
        this.game.progress = left(30, 0, Map.of());
        this.order("f1", 4000, FARM);
        this.tick(300);
        assertEquals("carrot", this.game.on.seeds);
        // it gets on, and more gets ripe
        for (int i = 0; i < 6; i++) {
            this.game.progress = left(29, 0, Map.of());
            this.tick(1);
            this.game.progress = left(31, 0, Map.of());
            this.tick(400);
            assertHow("f1", "{\"is\":\"going\"}");
        }
        assertFalse("that's about buildings", this.work().has("need"));
        this.game.progress = left(0, 0, Map.of());
        this.tick(5);
        assertHow("f1", "{\"is\":\"going\"}"); // what it has just cut is about to fall down
        this.tick(6);
        assertHow("f1", "{\"is\":\"done\"}");
    }

    @Test
    public void farmsNoLongerWhenItCant() {
        this.game.progress = left(30, 0, Map.of());
        this.order("f1", 4000, FARM);
        this.tick(5);
        this.game.progress.full = true;
        this.tick(2);
        assertHow("f1", "{\"is\":\"stuck\",\"why\":\"full\"}");
        this.game.progress = left(30, 0, Map.of());
        this.order("f2", 4000, FARM);
        this.tick(610);
        assertHow("f2", "{\"is\":\"stuck\",\"why\":\"noway\"}");
        this.order("f3", 4000, "{\"do\":\"farm\",\"area\":[[0,63,0],[99,64,99]]}");
        this.tick(2);
        assertHow("f3", "{\"is\":\"stuck\",\"why\":\"noway\"}");
    }

    @Test
    public void goesToAChest() {
        this.game.progress.away = 30;
        this.order("c1", 4000, "{\"do\":\"take\",\"chest\":[1,64,2],\"goods\":{\"glass\":3}}");
        this.tick(5);
        assertEquals(Map.of("glass", 3), this.game.on.goods);
        assertHow("c1", "{\"is\":\"going\"}");
        this.game.progress.done = true;
        final JsonObject chest = JsonParser.parseString("{\"k\":\"chest\",\"at\":[1,64,2],\"holds\":{},\"room\":27}").getAsJsonObject();
        this.game.answer = chest;
        this.tick(1);
        assertEquals("it says what's in there before it says that it's done", "chest", this.said.stream().map(l -> l.get("k").getAsString()).filter(k -> !k.equals("state")).reduce((a, b) -> b.equals("chest") || a.equals("chest") ? "chest" : b).get());
        assertEquals("a", this.said("chest").get(0).get("bot").getAsString());
        this.tick(2);
        assertHow("c1", "{\"is\":\"done\"}");
        this.game.progress = new SwarmWork.Progress();
        this.order("c2", 4000, "{\"do\":\"put\",\"chest\":[1,64,2]}");
        this.tick(5);
        assertEquals(SwarmTask.Kind.PUT, this.game.on.kind);
        assertEquals("puts in everything", Map.of(), this.game.on.goods);
        this.game.progress.full = true;
        this.tick(2);
        assertHow("c2", "{\"is\":\"stuck\",\"why\":\"full\"}");
    }

    @Test
    public void fishesForAsLongAsItsTold() {
        this.game.bag.put("fishing_rod", 1);
        this.game.progress.away = 0;
        this.order("p1", 9000, "{\"do\":\"fish\",\"stand\":[1,64,2],\"water\":[6,63,2]}");
        this.tick(3000);
        assertHow("p1", "{\"is\":\"going\"}");
        assertEquals(64, this.work().get("rod").getAsInt());
        this.game.progress.out = true;
        this.tick(2);
        assertHow("p1", "{\"is\":\"stuck\",\"why\":\"out\"}");
        this.game.progress = new SwarmWork.Progress();
        this.game.progress.away = 20;
        this.order("p2", 9000, "{\"do\":\"fish\",\"stand\":[1,64,2],\"water\":[6,63,2]}");
        this.tick(700);
        assertHow("p2", "{\"is\":\"stuck\",\"why\":\"noway\"}");
    }

    @Test
    public void anotherWorldAnotherPlannerAndItsPlayerEndIt() {
        this.game.progress = left(5, 1, Map.of());
        this.order("w1", 4000, build(""));
        this.tick(5);
        this.sky.place = new SwarmPlace("test", "minecraft:the_nether", false);
        this.tick(2);
        assertEquals(List.of("begin w1", "drop"), this.game.log);
        this.order("w2", 4000, build(""));
        this.tick(5);
        this.bot.connected();
        this.n = 0;
        this.tick(2);
        assertEquals(4, this.game.log.size());
        this.order("w2", 4000, build(""));
        this.tick(2);
        assertEquals("another planner may call something else that", "begin w2", this.game.log.get(4));
        this.bot.stop("stopped by its player", this.now);
        assertEquals("drop", this.game.log.get(5));
        // dead
        this.order("w3", 4000, build(""));
        this.tick(2);
        this.game.canWork = false;
        this.tick(2);
        assertEquals("drop", this.game.log.get(7));
        assertHow("", "{\"is\":\"going\"}");
    }

    private SwarmTask on(final String job, final String act) {
        this.order(job, 9000, act);
        this.game.progress = new SwarmWork.Progress();
        this.tick(2);
        assertHow(job, "{\"is\":\"going\"}");
        return this.game.on;
    }

    @Test
    public void readsEverySkill() {
        SwarmTask task = this.on("1", "{\"do\":\"mine\",\"blocks\":[\"iron_ore\",\"#logs\"],\"n\":12}");
        assertEquals(SwarmTask.Kind.MINE, task.kind);
        assertEquals(List.of("iron_ore", "#logs"), task.names);
        assertEquals(12, task.count);
        task = this.on("2", "{\"do\":\"craft\",\"make\":\"stick\",\"n\":8,\"grid\":[\"#planks\",\"\",\"#planks\",\"\"]}");
        assertEquals("stick", task.what);
        assertEquals(List.of("#planks", "", "#planks", ""), task.names);
        assertNull(task.to);
        task = this.on("3", "{\"do\":\"craft\",\"make\":\"furnace\",\"n\":1,\"at\":[4,64,5],\"grid\":[\"cobblestone\",\"cobblestone\",\"cobblestone\",\"cobblestone\",\"\",\"cobblestone\",\"cobblestone\",\"cobblestone\",\"cobblestone\"]}");
        assertEquals(5, task.to[2]);
        task = this.on("4", "{\"do\":\"smelt\",\"make\":\"iron_ingot\",\"n\":34,\"from\":\"raw_iron\",\"fuel\":\"coal\",\"at\":[4,64,5]}");
        assertEquals("raw_iron", task.from);
        assertEquals("coal", task.fuel);
        task = this.on("5", "{\"do\":\"wear\",\"what\":\"iron_helmet\"}");
        assertNull(task.side);
        assertEquals("offhand", this.on("6", "{\"do\":\"wear\",\"what\":\"shield\",\"on\":\"offhand\"}").side);
        assertEquals(Map.of("dirt", 64), this.on("7", "{\"do\":\"drop\",\"goods\":{\"dirt\":64}}").goods);
        assertEquals("bread", this.on("8", "{\"do\":\"eat\",\"what\":\"bread\"}").what);
        assertEquals(-30, this.on("9", "{\"do\":\"throw\",\"what\":\"ender_eye\",\"look\":[90,-30]}").look[1], 0);
        task = this.on("10", "{\"do\":\"use\",\"what\":\"flint_and_steel\",\"on\":[1,64,2],\"side\":\"up\"}");
        assertEquals("up", task.side);
        assertNull(this.on("11", "{\"do\":\"use\",\"on\":[1,64,2]}").what);
        assertEquals(SwarmTask.Kind.SLEEP, this.on("12", "{\"do\":\"sleep\",\"at\":[1,64,2]}").kind);
        assertEquals(77, this.on("13", "{\"do\":\"hit\",\"id\":77,\"with\":\"iron_sword\"}").id);
        assertEquals(SwarmTask.Kind.STEP, this.on("14", "{\"do\":\"step\",\"to\":[1,64,2]}").kind);
        assertEquals("cobblestone", this.on("17", "{\"do\":\"shut\",\"what\":\"cobblestone\"}").what);
        assertEquals(SwarmTask.Kind.OUT, this.on("21", "{\"do\":\"out\"}").kind);
        assertTrue(this.on("18", "{\"do\":\"hit\",\"id\":77,\"stay\":true}").stay);
        assertEquals(6, this.on("15", GO).high);
        assertEquals(0, this.on("16", "{\"do\":\"go\",\"to\":[10,64,10],\"near\":0,\"high\":0}").high);
        assertEquals("any height", 4096, this.on("19", "{\"do\":\"go\",\"to\":[10,64,10],\"near\":0,\"high\":9999}").high);
        assertEquals("flint", this.on("20", "{\"do\":\"mine\",\"blocks\":[\"gravel\"],\"n\":2,\"of\":\"flint\"}").what);
        assertEquals(0, this.said("cannot").size());
        this.bot.connected();
        this.tick(1);
        final String can = this.said("hello").get(0).get("can").toString();
        for (final String skill : new String[]{"mine", "craft", "smelt", "wear", "drop", "eat", "throw", "use", "sleep", "hit", "respawn", "step", "shut", "out", "me", "near"}) {
            assertTrue(skill, can.contains("\"" + skill + "\""));
        }
    }

    @Test
    public void refusesWhatNobodyCouldDo() {
        for (final String act : new String[]{
                "{\"do\":\"mine\",\"blocks\":[],\"n\":12}", "{\"do\":\"mine\",\"blocks\":[\"stone\"],\"n\":0}", "{\"do\":\"mine\",\"blocks\":[\"stone\"],\"n\":2305}",
                "{\"do\":\"craft\",\"make\":\"stick\",\"n\":8,\"grid\":[\"\",\"\",\"\",\"\"]}", "{\"do\":\"craft\",\"make\":\"stick\",\"n\":8,\"grid\":[\"a\",\"a\",\"a\"]}",
                "{\"do\":\"craft\",\"make\":\"stick\",\"n\":8,\"grid\":[\"a\",\"a\",\"a\",\"a\"],\"at\":[1,2,3]}",
                "{\"do\":\"wear\",\"what\":\"shield\",\"on\":\"nose\"}", "{\"do\":\"use\",\"on\":[1,64,2],\"side\":\"left\"}"}) {
            this.game.log.clear();
            this.order("w" + this.n, 40, act);
            this.tick(1);
            assertEquals(act, List.of(), this.game.log);
            assertHow("w" + (this.n - 1), "{\"is\":\"stuck\",\"why\":\"noway\"}");
        }
        assertFalse(this.bot.hear("{\"k\":\"order\",\"bot\":\"a\",\"n\":99,\"t\":0,\"until\":9999,\"job\":\"x\",\"act\":{\"do\":\"throw\",\"what\":\"egg\",\"look\":[0,91]}}", this.now));
    }

    @Test
    public void saysWhenNothingCameOfIt() {
        this.on("u", "{\"do\":\"use\",\"on\":[1,64,2]}");
        this.game.progress.nothing = true;
        this.tick(2);
        assertHow("u", "{\"is\":\"stuck\",\"why\":\"nothing\"}");
        this.on("e", "{\"do\":\"eat\",\"what\":\"bread\"}");
        this.game.progress.out = true;
        this.tick(2);
        assertHow("e", "{\"is\":\"stuck\",\"why\":\"out\"}");
    }

    @Test
    public void aFurnaceTakesItsTime() {
        this.on("s", "{\"do\":\"smelt\",\"make\":\"iron_ingot\",\"n\":9,\"from\":\"raw_iron\",\"fuel\":\"coal\",\"at\":[4,64,5]}");
        for (int left = 9; left > 0; left--) {
            this.game.progress = left(left, 0, Map.of());
            this.tick(500);
            assertHow("s", "{\"is\":\"going\"}");
        }
        this.tick(120);
        assertHow("s", "{\"is\":\"stuck\",\"why\":\"noway\"}");
        // digging through a mountain has nothing to show for a long time
        this.on("m", "{\"do\":\"mine\",\"blocks\":[\"diamond_ore\"],\"n\":3}");
        this.game.progress = left(3, 0, Map.of());
        this.game.progress.busy = true;
        this.tick(3000);
        assertHow("m", "{\"is\":\"going\"}");
        this.game.progress.busy = false;
        this.tick(610);
        assertHow("m", "{\"is\":\"stuck\",\"why\":\"noway\"}");
    }

    @Test
    public void onlyTheDeadComeBack() {
        this.order("r1", 400, "{\"do\":\"respawn\"}");
        this.tick(1);
        assertHow("r1", "{\"is\":\"done\"}");
        assertEquals("it was alive", List.of(), this.game.log);
        this.on("m", "{\"do\":\"mine\",\"blocks\":[\"stone\"],\"n\":3}");
        this.game.dead = true;
        this.tick(2);
        assertHow("", "{\"is\":\"going\"}");
        this.order("m2", 20, GO);
        this.tick(30);
        assertEquals("the dead don't walk", List.of("begin m", "drop"), this.game.log);
        this.order("r2", 400, "{\"do\":\"respawn\"}");
        this.tick(3);
        assertEquals("begin r2", this.game.log.get(2));
        assertHow("r2", "{\"is\":\"going\"}");
        this.game.dead = false;
        this.game.progress.done = true;
        this.tick(2);
        assertHow("r2", "{\"is\":\"done\"}");
    }

    @Test
    public void looksWhileItWorks() {
        this.game.progress = left(5, 1, Map.of());
        this.order("w1", 4000, build(""));
        this.tick(1);
        for (int id = 5; id < 8; id++) {
            assertTrue(this.bot.hear("{\"k\":\"look\",\"bot\":\"a\",\"id\":" + id + ",\"what\":{\"at\":\"build\"" + (id == 5 ? "" : ",\"area\":[]") + "}}", this.now));
        }
        assertTrue("for somebody else", this.bot.hear("{\"k\":\"look\",\"bot\":\"b\",\"id\":8,\"what\":{\"at\":\"build\"}}", this.now));
        assertFalse(this.bot.hear("{\"k\":\"look\",\"bot\":\"a\",\"id\":9}", this.now));
        this.tick(1);
        assertEquals(List.of("begin w1", "look 5", "look 6", "look 7"), this.game.log);
        assertEquals("{\"of\":\"nothing\",\"why\":\"can't read that\"}", this.said("seen").get(0).get("what").toString());
        assertEquals("{\"of\":\"nothing\",\"why\":\"has no plan called that\"}", this.said("seen").get(1).get("what").toString());
        assertEquals("the third takes a while", 2, this.said("seen").size());
    }

    @Test
    public void whatMakesNoSenseChangesNothing() {
        this.game.progress = left(5, 1, Map.of());
        this.order("w1", 4000, build(""));
        this.tick(1);
        for (final String act : new String[]{"{\"do\":\"go\",\"to\":[1.5,64,0],\"near\":2}", "{\"do\":\"go\",\"to\":[1e9,64,0],\"near\":2}", "{\"do\":\"go\",\"near\":2}",
                "{\"do\":\"build\",\"file\":\"a.schem\",\"corner\":[0,64,0],\"area\":[[0,64,0]]}", "{\"do\":\"build\",\"corner\":[0,64,0],\"area\":[[0,64,0],[1,1,1]]}"}) {
            assertFalse(act, this.bot.hear("{\"k\":\"order\",\"bot\":\"a\",\"n\":99,\"t\":0,\"until\":9999,\"job\":\"w9\",\"act\":" + act + "}", this.now));
        }
        this.tick(1);
        assertEquals(List.of("begin w1"), this.game.log);
    }

    /**
     * There it keeps its last order, to stay afloat or to sneak, and that mustn't keep it from anything
     */
    @Test
    public void worksOnFootFromTheSeaAndFromMagma() {
        for (final boolean sea : new boolean[]{true, false}) {
            for (final String before : new String[]{"{\"do\":\"land\"}", "{\"do\":\"fly\",\"at\":[0,90,0],\"vel\":[0,0,0],\"from\":0}"}) {
                final Game game = new Game();
                final SwarmBot other = new SwarmBot("a", 1, false, game);
                final SwarmSky where = new SwarmSky(32, 320, new Vec3(0, 90, 0));
                where.sea = sea ? 62.9 : where.sea;
                where.hot = (x, z) -> true;
                where.fireworks = 0;
                where.gliding = true;
                other.cutOff();
                long t = 0;
                for (; t < 4000; t++) {
                    where.move(other.tick(where, t));
                }
                assertTrue(other.busy());
                where.fireworks = 64;
                assertTrue(other.hear("{\"k\":\"order\",\"bot\":\"a\",\"n\":1,\"t\":" + t + ",\"until\":" + (t + 5) + ",\"job\":\"x\",\"act\":" + before + "}", t));
                assertTrue(other.hear("{\"k\":\"order\",\"bot\":\"a\",\"n\":2,\"t\":" + t + ",\"until\":" + (t + 900) + ",\"job\":\"y\",\"act\":" + build("") + "}", t));
                for (final long until = t + 200; t < until && !other.working(); t++) {
                    where.move(other.tick(where, t));
                }
                assertTrue("from the sea: " + sea + " after " + before, other.working());
            }
        }
    }
}
