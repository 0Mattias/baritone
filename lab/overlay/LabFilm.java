package baritone.launch.lab;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Makes a film of a run that was written down: the game hears the server's words again bit by bit, the player stands where it stood, and the
 * camera goes where the list of shots says. One picture after the other, however long each takes.
 */
public final class LabFilm {

    public static final String DIR = System.getProperty("lab.film");
    private static final int FPS = Integer.getInteger("lab.fps", 30);
    private static LabFilm film;

    /** When, for how long in the film, how fast, and how the camera looks at it */
    private record Shot(double from, double seconds, double speed, String rig, double yaw, double turn, double high, double far, double farTo, boolean through, boolean light) {}

    private record Pose_(double t, Vec3 at, float yaw, float pitch, boolean ground, boolean sneaks, int slot, int swings) {}

    private final Minecraft mc = Minecraft.getInstance();
    private final List<Shot> shots = new ArrayList<>();
    private final List<Pose_> poses = new ArrayList<>();
    private Socket link;
    private BufferedReader in;
    private PrintWriter out;
    private PrintWriter log;
    private double tick = 50;
    private double sent;
    private int shot = -1;
    private int frame;
    private int warm;
    private int pose;
    private double time;
    private float partial;
    private boolean running;
    private int number;
    private Vec3 eye = Vec3.ZERO;
    private Vec3 center;
    private double heading = Double.NaN;
    private double reach = 4;
    public float yaw;
    public float pitch;

    public static LabFilm get() {
        if (DIR != null && film == null) {
            film = new LabFilm();
        }
        return film;
    }

    /** @return how many ticks the game is to run before the next picture, or -1 to go by its own clock */
    public int next() {
        try {
            if (this.link == null) {
                if (this.mc.level == null || this.mc.player == null || this.mc.screen != null) {
                    return -1;
                }
                this.open();
            }
            return this.advance();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private void open() throws IOException {
        final Path dir = new File(DIR).toPath();
        for (final String line : Files.readAllLines(dir.resolve("poses.tsv"))) {
            final String[] f = line.split("\t");
            if (!f[0].equals("t")) {
                this.poses.add(new Pose_(Double.parseDouble(f[0]), new Vec3(Double.parseDouble(f[1]), Double.parseDouble(f[2]), Double.parseDouble(f[3])),
                        Float.parseFloat(f[4]), Float.parseFloat(f[5]), f[6].equals("1"), f[7].equals("1"), Integer.parseInt(f[9]), Integer.parseInt(f[10])));
            }
        }
        for (final String line : Files.readAllLines(dir.resolve("shots.tsv"))) {
            final String[] f = line.trim().split("\\s+");
            if (f.length >= 10 && !f[0].startsWith("#")) {
                final double[] n = new double[f.length];
                for (int i = 0; i < f.length; i++) {
                    n[i] = i == 3 || i == 9 ? 0 : Double.parseDouble(f[i]);
                }
                this.shots.add(new Shot(n[0], n[1], n[2], f[3], n[4], n[5], n[6], n[7], n[8], f[9].contains("x"), f[9].contains("n")));
            }
        }
        this.log = new PrintWriter(Files.newBufferedWriter(dir.resolve("frames.tsv")), true);
        this.link = new Socket("127.0.0.1", Integer.getInteger("lab.say", 25567));
        this.link.setTcpNoDelay(true);
        this.in = new BufferedReader(new InputStreamReader(this.link.getInputStream()));
        this.out = new PrintWriter(this.link.getOutputStream(), true);
        this.tick = Double.parseDouble(System.getProperty("lab.tick", "50"));
        this.mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        this.mc.options.hideGui = true;
        this.sent = this.poses.get(0).t;
    }

    /** The game's next ticks come after it has heard all until then */
    private void hear(final double until) throws IOException {
        this.out.println("to " + (long) until);
        final String said = this.in.readLine();
        final int bytes = said == null ? 0 : Integer.parseInt(said.split(" ")[2]);
        this.sent = until;
        if (bytes > 0) {
            try {
                Thread.sleep(Math.min(200, 6 + bytes / 20000));
            } catch (InterruptedException ignored) {}
        }
    }

    private int advance() throws IOException {
        this.running = false;
        if (this.shot < 0 || this.frame >= this.shots.get(this.shot).seconds * FPS) {
            this.shot++;
            this.frame = 0;
            this.warm = 0;
            this.center = null;
            this.heading = Double.NaN;
            if (this.shot >= this.shots.size()) {
                this.log.close();
                System.out.println("LAB FILM IS DONE");
                System.out.flush();
                Runtime.getRuntime().halt(0);
            }
            this.time = this.shots.get(this.shot).from;
            if (this.sent > this.time + 100) {
                throw new IllegalStateException("shots have to be in order: " + this.shot);
            }
        }
        final Shot s = this.shots.get(this.shot);
        if (this.sent < this.time - 1500) {
            // up to there as fast as it goes, and nobody sees it
            this.hear(Math.min(this.time - 1000, this.sent + 1000));
            this.partial = 1;
            return 1;
        }
        if (this.sent < this.time) {
            this.hear(this.sent + this.tick);
            this.partial = 1;
            return 1;
        }
        if (this.warm < 60) {
            // everything around it has to be drawn once before the first picture
            this.warm++;
            this.partial = 0;
            this.aim(s, 0);
            return 0;
        }
        this.time = s.from + this.frame * 1000.0 / FPS * s.speed;
        int ticks = 0;
        while (this.sent < this.time && ticks < 10) {
            this.hear(this.sent + this.tick);
            ticks++;
        }
        this.partial = (float) Mth.clamp(1 - (this.sent - this.time) / this.tick, 0, 1);
        this.running = true;
        return ticks;
    }

    public float partial() {
        return this.partial;
    }

    private Pose_ pose(final double t) {
        while (this.pose + 1 < this.poses.size() && this.poses.get(this.pose + 1).t <= t) {
            this.pose++;
        }
        while (this.pose > 0 && this.poses.get(this.pose).t > t) {
            this.pose--;
        }
        return this.poses.get(this.pose);
    }

    /** At the end of each of the player's ticks: it is where it was then, whatever the game makes of it */
    public void place(final LocalPlayer me) {
        final int before = this.pose;
        final Pose_ p = this.pose(this.sent);
        int swings = 0;
        for (int i = Math.max(before + 1, this.pose - 5); i <= this.pose; i++) {
            swings += this.poses.get(i).swings;
        }
        final Vec3 was = this.was == null || this.was.distanceTo(p.at) > 8 ? p.at : this.was;
        if (this.mc.screen != null) {
            me.clientSideCloseContainer(); // the player closed it itself, and the server never says so
            this.mc.setScreen(null);
        }
        final Shot s = this.shots.get(Math.min(Math.max(this.shot, 0), this.shots.size() - 1));
        this.mc.smartCull = !s.through;
        if (s.light) {
            me.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 1000, 0, true, false, false));
        } else {
            me.removeEffect(MobEffects.NIGHT_VISION);
        }
        me.setPos(p.at);
        me.xo = me.xOld = was.x;
        me.yo = me.yOld = was.y;
        me.zo = me.zOld = was.z;
        this.was = p.at;
        me.setDeltaMovement(Vec3.ZERO);
        me.setOnGround(p.ground);
        me.setYRot(p.yaw);
        me.setXRot(p.pitch);
        me.yHeadRotO = me.yHeadRot;
        me.yHeadRot = p.yaw;
        me.getInventory().selected = p.slot;
        me.setPose(p.sneaks ? Pose.CROUCHING : Pose.STANDING);
        me.calculateEntityAnimation(false);
        if (swings > 0) {
            me.swing(InteractionHand.MAIN_HAND, false);
        }
    }

    private Vec3 was;

    /** Where the camera is for this picture, called when the game sets it up */
    public Vec3 camera() {
        final Shot s = this.shots.get(Math.min(Math.max(this.shot, 0), this.shots.size() - 1));
        this.aim(s, this.frame / Math.max(1, s.seconds * FPS));
        return this.eye;
    }

    private Vec3 smooth(final double t, final double around) {
        // the middle of where it is a little before and after, so that the camera glides over each step
        Vec3 sum = Vec3.ZERO;
        double n = 0;
        final Vec3 here = this.at(t);
        for (int i = -12; i <= 12; i++) {
            final Vec3 p = this.at(t + i * around / 12);
            if (p.distanceTo(here) < 24) {
                final double w = 1.05 - Math.abs(i) / 12.0;
                sum = sum.add(p.scale(w));
                n += w;
            }
        }
        return sum.scale(1 / n);
    }

    private Vec3 at(final double t) {
        final Pose_ a = this.pose(t);
        final Pose_ b = this.poses.get(Math.min(this.poses.size() - 1, this.pose + 1));
        if (b.t <= a.t || a.at.distanceTo(b.at) > 8) {
            return a.at;
        }
        return a.at.lerp(b.at, Mth.clamp((t - a.t) / (b.t - a.t), 0, 1));
    }

    private void aim(final Shot s, final double done) {
        final int keep = this.pose;
        final Vec3 mid = this.smooth(this.time, 350).add(0, 1.2, 0);
        final Vec3 ahead = this.smooth(this.time + 900, 500).subtract(this.smooth(this.time - 500, 500));
        final double flat = ahead.horizontalDistance();
        if (flat > 0.8 || Double.isNaN(this.heading)) {
            final double to = flat < 0.05 ? 0 : Math.toDegrees(Math.atan2(-ahead.x, ahead.z));
            this.heading = Double.isNaN(this.heading) ? to : this.heading + Mth.wrapDegrees(to - this.heading) * 0.05;
        }
        final double base = s.rig.equals("fixed") ? 0 : this.heading;
        if (this.center == null) {
            this.aside = s.through || s.rig.equals("fixed") ? 0 : this.sight(s, base);
        }
        final double at = Math.toRadians(base + this.aside + s.yaw + s.turn * done);
        final double ease = done * done * (3 - 2 * done);
        final double far = s.far + (s.farTo - s.far) * ease;
        if (!s.through) {
            // with something in between it looks over it instead of coming close
            double best = -1;
            double over = 0;
            for (double k = 0; k <= 60 && s.high + k < 85; k += 12) {
                final double open = this.free(mid, way(at, Math.toRadians(s.high + k)), far) / far - k * 0.002;
                if (open > best + 0.05) {
                    best = open;
                    over = k;
                }
            }
            this.over = this.center == null ? over : this.over + (over - this.over) * 0.07;
        } else {
            this.over = 0;
        }
        final double up = Math.toRadians(s.high + this.over);
        final Vec3 way = way(at, up);
        final Vec3 focus = mid.add(ahead.x * 0.12, 0, ahead.z * 0.12);
        final double free = Math.max(0.6, s.through ? far : this.free(mid, way, far));
        this.reach = this.center == null ? free : Math.min(free, this.reach + (free - this.reach) * 0.06);
        this.center = mid;
        this.eye = mid.add(way.scale(this.reach));
        final Vec3 look = focus.subtract(this.eye);
        this.yaw = (float) Math.toDegrees(Math.atan2(-look.x, look.z));
        this.pitch = (float) -Math.toDegrees(Math.atan2(look.y, look.horizontalDistance()));
        this.pose = keep;
    }

    /** How far the camera can go that way before there is something in between */
    private double free(final Vec3 mid, final Vec3 way, final double far) {
        if (this.mc.level == null || this.mc.player == null) {
            return far; // on its way to another dimension
        }
        double free = far;
        for (int i = 0; i < 9; i++) {
            // the whole little window of the camera has to fit through, not only its middle
            final Vec3 off = new Vec3((i % 3 - 1) * 0.15, (i / 3 - 1) * 0.15, 0);
            final BlockHitResult hit = this.mc.level.clip(new ClipContext(mid.add(off), mid.add(off).add(way.scale(far)), ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, this.mc.player));
            if (hit.getType() != HitResult.Type.MISS) {
                free = Math.min(free, hit.getLocation().distanceTo(mid.add(off)) - 0.25);
            }
        }
        return free;
    }

    private double aside;
    private double over;

    private static Vec3 way(final double at, final double up) {
        return new Vec3(Math.sin(at) * Math.cos(up), Math.sin(up), -Math.cos(at) * Math.cos(up));
    }

    /** The side from which nothing stands in front of it for the whole shot, as near as can be to the one that was asked for */
    private double sight(final Shot s, final double base) {
        double best = -1e9;
        double side = 0;
        for (int k = 0; k < 24; k++) {
            final double off = (k % 2 == 0 ? 1 : -1) * ((k + 1) / 2) * 15.0;
            double sum = 0;
            double least = 1e9;
            for (int j = 0; j <= 5; j++) {
                final double done = j / 5.0;
                final double far = s.far + (s.farTo - s.far) * done * done * (3 - 2 * done);
                final double at = Math.toRadians(base + off + s.yaw + s.turn * done);
                final double up = Math.toRadians(s.high);
                final Vec3 mid = this.smooth(this.time + done * s.seconds * s.speed * 1000, 350).add(0, 1.2, 0);
                final double free = Math.min(1, this.free(mid, way(at, up), far) / far);
                sum += free / 6;
                least = Math.min(least, free);
            }
            final double score = sum + least - Math.abs(off) * 0.001;
            if (score > best) {
                best = score;
                side = off;
            }
        }
        return side;
    }

    /** After a picture has been drawn */
    public void drawn() {
        if (!this.running) {
            return;
        }
        final LocalPlayer me = this.mc.player;
        this.log.printf("%d\t%d\t%.0f\t%.1f\t%.1f\t%.1f\t%.1f\t%d%n", this.number, this.shot, this.time, me.getX(), me.getY(), me.getZ(), me.getHealth(), me.getFoodData().getFoodLevel());
        try (NativeImage image = Screenshot.takeScreenshot(this.mc.getMainRenderTarget())) {
            image.writeToFile(new File(DIR, String.format("f%06d.png", this.number)));
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        this.number++;
        this.frame++;
    }
}
