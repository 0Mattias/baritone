package baritone.process.swarm;

import com.google.gson.*;
import net.minecraft.world.phys.Vec3;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * The fork's own code for a bot on foot (SwarmBot, SwarmWork, SwarmTask), with a made-up Minecraft on the other end of stdin and stdout.
 * What it asks the game for goes out as a line and the answer comes back as one. Nothing in here decides anything.
 *
 * In, for each tick: B and how the player is, C if the connection has just opened, L and a planner's line, and T with the tick. Out:
 * questions to the game, &gt; and a line to the planner, and a dot when the tick is over.
 */
public final class Joint implements SwarmBot.Body, SwarmWork.Ground {

    private final BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8), 1 << 16);
    private final PrintStream out = new PrintStream(new FileOutputStream(FileDescriptor.out), false, StandardCharsets.UTF_8);
    private JsonObject me;
    private Map<String, Integer> bag;

    public static void main(String[] args) throws IOException {
        new Joint().run(args[0]);
    }

    private void run(String name) throws IOException {
        SwarmBot bot = new SwarmBot(name, 0, false, this);
        List<String> heard = new ArrayList<>();
        for (String line = in.readLine(); line != null; line = in.readLine()) {
            String rest = line.substring(1);
            switch (line.charAt(0)) {
                case 'B' -> { me = JsonParser.parseString(rest).getAsJsonObject(); bag = null; }
                case 'C', 'L' -> heard.add(line);
                case 'T' -> {
                    for (String l : heard) {
                        if (l.equals("C")) bot.connected();
                        else if (!bot.hear(l.substring(1), me.get("t").getAsLong())) out.println("!" + l.substring(1));
                    }
                    heard.clear();
                    bot.tick(this, me.get("t").getAsLong());
                    bot.lines().forEach(l -> out.println(">" + l));
                    out.println(".");
                    out.flush();
                }
                default -> throw new IOException(line);
            }
        }
    }

    private String ask(String what) {
        out.println(what);
        out.flush();
        try {
            String answer = in.readLine();
            if (answer == null) System.exit(0);
            return answer;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ---- the game, for work on foot

    /** Every field of a task as the bot has read it, and nothing that it hasn't. */
    private static JsonObject write(SwarmTask t) {
        Gson g = new Gson();
        JsonObject j = new JsonObject();
        j.addProperty("kind", t.kind.name());
        j.addProperty("near", t.near);
        j.addProperty("high", t.high);
        j.addProperty("count", t.count);
        j.addProperty("id", t.id);
        j.addProperty("stay", t.stay);
        j.add("names", g.toJsonTree(t.names));
        j.addProperty("off", t.off.size());
        j.add("goods", g.toJsonTree(t.goods));
        if (t.to != null) j.add("to", g.toJsonTree(t.to));
        if (t.corner != null) j.add("corner", g.toJsonTree(t.corner));
        if (t.what != null) j.addProperty("what", t.what);
        if (t.from != null) j.addProperty("from", t.from);
        if (t.fuel != null) j.addProperty("fuel", t.fuel);
        if (t.side != null) j.addProperty("side", t.side);
        if (t.file != null) j.addProperty("file", t.file);
        return j;
    }

    public boolean canWork() { return me.get("hp").getAsFloat() > 0; }
    public boolean isDead() { return me.get("hp").getAsFloat() <= 0; }
    public String begin(SwarmTask task) { String no = ask("begin" + write(task)); return no.isEmpty() ? null : no; }
    public void update(SwarmTask task) { ask("update" + write(task)); }

    public SwarmWork.Progress look(SwarmTask task) {
        JsonObject j = JsonParser.parseString(ask("look")).getAsJsonObject();
        SwarmWork.Progress p = new SwarmWork.Progress();
        String end = j.get("end").getAsString();
        p.done = end.equals("done");
        p.noWay = end.equals("noway");
        p.out = end.equals("out");
        p.full = end.equals("full");
        p.nothing = end.equals("nothing");
        p.busy = j.get("busy").getAsBoolean();
        p.away = j.get("away").getAsDouble();
        p.counted = j.has("left");
        if (p.counted) p.left = j.get("left").getAsInt();
        return p;
    }

    public void drop() { ask("drop"); }
    public boolean quiet() { return ask("quiet").equals("true"); }
    public void force() { ask("force"); }

    public Map<String, Integer> bag() {
        if (bag == null) {
            bag = new TreeMap<>();
            me.getAsJsonObject("bag").entrySet().forEach(e -> bag.put(e.getKey(), e.getValue().getAsInt()));
        }
        return bag;
    }

    public int room() { return me.get("room").getAsInt(); }
    public int rod() { return 0; }
    public String ask(long id, JsonObject what) { String no = ask("ask" + id + " " + what); return no.isEmpty() ? null : no; }
    public JsonObject answer() { String a = ask("answer"); return a.isEmpty() ? null : JsonParser.parseString(a).getAsJsonObject(); }

    // ---- and for one in the air, which it never is

    public Vec3 position() { JsonArray p = me.getAsJsonArray("p"); return new Vec3(p.get(0).getAsDouble(), p.get(1).getAsDouble(), p.get(2).getAsDouble()); }
    public Vec3 motion() { return Vec3.ZERO; }
    public float[] rotation() { return new float[]{0, 0}; }
    public float health() { return me.get("hp").getAsFloat(); }
    public boolean gliding() { return false; }
    public boolean onGround() { return true; }
    public boolean boosted() { return false; }
    public int fireworks() { return 0; }
    public int elytra() { return 0; }
    public List<SwarmBot.Other> others() { return List.of(); }
    public double dryGround(Vec3 from) { return Double.NaN; }
    public SwarmPlace place() { return new SwarmPlace("made-up", me.get("dim").getAsString(), me.get("dim").getAsString().endsWith("nether")); }
    public SwarmBot.Route route() { return SwarmBot.Route.NONE; }
    public String findRoute(Vec3 to) { return "never flies"; }
    public void landByRoute() { }
    public List<Vec3> routeAhead() { return List.of(); }
    public boolean touches(Vec3 feet, Vec3 way) { return false; }
    public boolean inDeepWater() { return false; }
    public boolean onMagma() { return false; }
    public boolean loaded(Vec3 at) { return false; }
    public boolean hurts(Vec3 feet) { return false; }
}
