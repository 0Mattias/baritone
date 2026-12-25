package labtool;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * The flight lab's hands in one game: types into the chat, holds keys, and writes down where the player is on every tick. A mod of its own beside
 * Baritone's jar, so the jar that is tested is the one that Gradle made. It listens on this computer only (-Dlab.port), one line in, one line out.
 */
public final class Lab {

    private static PrintWriter rec;
    private static volatile boolean render = Boolean.getBoolean("lab.render");
    private static boolean started;
    private static long ticks;
    private static String dim = "";
    private static long lastNanos;

    private Lab() {}

    /** How many milliseconds a tick takes, 0 for what the game wants */
    public static volatile float fast;

    /** All that the process with that name in Baritone's own words knows, and where its paths stand */
    private static String inside(String getter) throws Exception {
        Object provider = Class.forName("baritone.api.BaritoneAPI").getMethod("getProvider").invoke(null);
        Object baritone = Class.forName("baritone.api.IBaritoneProvider").getMethod("getPrimaryBaritone").invoke(provider);
        StringBuilder said = new StringBuilder();
        for (Object of : new Object[]{baritone.getClass().getMethod(getter).invoke(baritone), baritone.getClass().getMethod("getPathingBehavior").invoke(baritone), baritone.getClass().getMethod("getInputOverrideHandler").invoke(baritone), baritone.getClass().getMethod("getLookBehavior").invoke(baritone)}) {
            for (Class<?> c = of.getClass(); c != Object.class; c = c.getSuperclass()) {
                for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                    if (!java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                        f.setAccessible(true);
                        String v = String.valueOf(f.get(of)).replace('\n', ' ');
                        said.append(c.getSimpleName()).append('.').append(f.getName()).append(" = ").append(v, 0, Math.min(3000, v.length())).append(" | ");
                    }
                }
            }
        }
        Minecraft mc = Minecraft.getInstance();
        for (Entity e : mc.level.entitiesForRendering()) {
            said.append(e).append(" at ").append(e.position()).append(" ground ").append(e.onGround()).append(" | ");
        }
        Thread.getAllStackTraces().forEach((thread, stack) -> {
            if (thread.getName().startsWith("Baritone")) {
                said.append("thread ").append(thread.getName()).append(' ').append(thread.getState()).append(' ').append(java.util.Arrays.stream(stack).limit(14).map(StackTraceElement::toString).collect(java.util.stream.Collectors.joining(" < "))).append(" | ");
            }
        });
        return said.toString().replace('\r', ' ');
    }

    public static boolean skipRender() {
        Minecraft mc = Minecraft.getInstance();
        // the loading screen only goes away once the ground around the player has been drawn
        return !render && mc.level != null && mc.player != null && !(mc.screen instanceof ReceivingLevelScreen);
    }

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (!started) {
            started = true;
            start();
        }
        ticks++;
        if (rec == null) {
            return;
        }
        LocalPlayer p = mc.player;
        long now = System.nanoTime();
        long gap = (now - lastNanos) / 1000;
        lastNanos = now;
        if (p == null || mc.level == null) {
            return;
        }
        synchronized (rec) {
            String d = mc.level.dimension().location().toString();
            if (!d.equals(dim)) {
                dim = d;
                rec.println("D " + ticks + " " + d);
            }
            rec.println(row(mc, p, gap));
            if (ticks % 20 == 0) {
                rec.flush();
            }
        }
    }

    /** T tick time gap x y z vx vy vz yaw pitch health food air flags rockets wing burning */
    private static String row(Minecraft mc, LocalPlayer p, long gap) {
        Vec3 v = p.getDeltaMovement();
        StringBuilder f = new StringBuilder();
        if (p.onGround()) f.append('g');
        if (p.isFallFlying()) f.append('f');
        if (p.isInWater()) f.append('w');
        if (p.isInLava()) f.append('l');
        if (p.isShiftKeyDown()) f.append('s');
        if (p.isOnFire()) f.append('b');
        if (p.horizontalCollision) f.append('c');
        if (p.isDeadOrDying()) f.append('d');
        if (mc.screen != null) f.append('o');
        if (f.isEmpty()) f.append('-');
        int rockets = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (s.is(Items.FIREWORK_ROCKET)) rockets += s.getCount();
        }
        ItemStack chest = p.getItemBySlot(EquipmentSlot.CHEST);
        int wing = chest.is(Items.ELYTRA) ? chest.getMaxDamage() - chest.getDamageValue() : -1;
        int burning = 0;
        for (Entity e : mc.level.getEntities(p, p.getBoundingBox().inflate(4), e -> e instanceof FireworkRocketEntity)) {
            burning++;
        }
        return String.format(Locale.ROOT, "T %d %d %d %.4f %.4f %.4f %.4f %.4f %.4f %.2f %.2f %.1f %d %d %s %d %d %d", ticks, mc.level.getGameTime(), gap, p.getX(), p.getY(), p.getZ(), v.x, v.y, v.z,
                p.getYRot(), p.getXRot(), p.getHealth(), p.getFoodData().getFoodLevel(), p.getAirSupply(), f, rockets, wing, burning);
    }

    private static void event(String s) {
        PrintWriter r = rec;
        if (r != null) {
            synchronized (r) {
                r.println(s);
            }
        }
    }

    private static void start() {
        try {
            String to = System.getProperty("lab.rec");
            if (to != null) {
                rec = new PrintWriter(new BufferedWriter(new OutputStreamWriter(Files.newOutputStream(Paths.get(to)), StandardCharsets.UTF_8), 1 << 16));
            }
            AbstractAppender a = new AbstractAppender("lab", null, null, true, Property.EMPTY_ARRAY) {
                @Override
                public void append(LogEvent e) {
                    String m = e.getMessage().getFormattedMessage();
                    if (m.contains("[CHAT]")) {
                        event("C " + ticks + " " + m.substring(m.indexOf("[CHAT]") + 6).trim().replace('\n', ' '));
                    }
                }
            };
            a.start();
            ((Logger) LogManager.getRootLogger()).addAppender(a);
            ServerSocket s = new ServerSocket(Integer.getInteger("lab.port", 4800), 4, InetAddress.getLoopbackAddress());
            Thread t = new Thread(() -> {
                while (true) {
                    try {
                        Socket c = s.accept();
                        Thread one = new Thread(() -> serve(c), "Lab link");
                        one.setDaemon(true);
                        one.start();
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                }
            }, "Lab");
            t.setDaemon(true);
            t.start();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void serve(Socket c) {
        try (c; BufferedReader in = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
             PrintWriter out = new PrintWriter(new OutputStreamWriter(c.getOutputStream(), StandardCharsets.UTF_8), true)) {
            for (String line; (line = in.readLine()) != null; ) {
                String l = line;
                CompletableFuture<String> f = new CompletableFuture<>();
                Minecraft.getInstance().execute(() -> {
                    try {
                        f.complete(run(l));
                    } catch (Throwable t) {
                        f.complete("error " + t);
                    }
                });
                String said;
                try {
                    said = f.get(60, TimeUnit.SECONDS);
                } catch (Exception e) {
                    said = "error " + e;
                }
                out.println(said.replace('\n', ' '));
            }
        } catch (Exception ignored) {
        }
    }

    private static KeyMapping key(String name) {
        for (KeyMapping k : Minecraft.getInstance().options.keyMappings) {
            if (k.getName().equals("key." + name)) {
                return k;
            }
        }
        throw new IllegalArgumentException("no key " + name);
    }

    private static String run(String line) throws Exception {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        String[] w = line.split(" ", 2);
        String rest = w.length > 1 ? w[1] : "";
        String[] a = rest.split(" ");
        switch (w[0]) {
            case "chat":
                event("S " + ticks + " " + rest);
                if (rest.startsWith("/")) {
                    p.connection.sendCommand(rest.substring(1));
                } else {
                    p.connection.sendChat(rest);
                }
                return "ok";
            case "mark":
                event("M " + ticks + " " + rest);
                return "ok " + ticks;
            case "state":
                return p == null || mc.level == null ? "none" : row(mc, p, 0) + " " + mc.level.dimension().location();
            case "down":
                key(rest).setDown(true);
                return "ok";
            case "up":
                key(rest).setDown(false);
                return "ok";
            case "click":
                KeyMapping.click(InputConstants.getKey(key(rest).saveString()));
                return "ok";
            case "look":
                p.setYRot(Float.parseFloat(a[0]));
                p.setXRot(Float.parseFloat(a[1]));
                return "ok";
            case "slot":
                p.getInventory().selected = Integer.parseInt(a[0]);
                return "ok";
            case "screen":
                return mc.screen == null ? "none" : mc.screen instanceof AbstractContainerScreen ? "container" : mc.screen instanceof DeathScreen ? "death"
                        : mc.screen instanceof TitleScreen ? "title" : mc.screen instanceof ConnectScreen ? "connecting" : mc.screen instanceof ReceivingLevelScreen ? "loading"
                        : "other " + mc.screen.getClass().getName() + " " + mc.screen.getTitle().getString();
            case "open":
                mc.setScreen(new ChatScreen(""));
                return "ok";
            case "type":
                // one letter, as a hand would type it
                mc.screen.charTyped(rest.isEmpty() ? ' ' : rest.charAt(0), 0);
                return "ok";
            case "press":
                mc.screen.keyPressed(Integer.parseInt(rest), 0, 0);
                return "ok";
            case "close":
                if (p != null && mc.screen instanceof AbstractContainerScreen) {
                    p.closeContainer();
                } else {
                    mc.setScreen(null);
                }
                return "ok";
            case "join":
                if (mc.level != null) {
                    return "error still in a world";
                }
                ConnectScreen.startConnecting(new TitleScreen(), mc, ServerAddress.parseString(rest), new ServerData("lab", rest, ServerData.Type.OTHER), false, null);
                return "ok";
            case "leave":
                if (mc.level != null) {
                    mc.level.disconnect();
                    mc.disconnect();
                    mc.setScreen(new TitleScreen());
                }
                return "ok";
            case "render":
                render = rest.equals("on");
                return "ok";
            case "shot":
                Screenshot.grab(mc.gameDirectory, rest, mc.getMainRenderTarget(), m -> {});
                return "ok";
            case "dump": {
                try (PrintWriter out = new PrintWriter(new OutputStreamWriter(Files.newOutputStream(new File(a[6]).toPath()), StandardCharsets.UTF_8))) {
                    int n = 0;
                    String last = null;
                    for (int y = Integer.parseInt(a[1]); y <= Integer.parseInt(a[4]); y++) {
                        for (int z = Integer.parseInt(a[2]); z <= Integer.parseInt(a[5]); z++) {
                            for (int x = Integer.parseInt(a[0]); x <= Integer.parseInt(a[3]); x++) {
                                BlockPos at = new BlockPos(x, y, z);
                                String b = mc.level.isLoaded(at) ? mc.level.getBlockState(at).toString().replace("Block{minecraft:", "").replace("}", "") : "?";
                                if (b.equals(last)) {
                                    n++;
                                } else {
                                    if (last != null) out.println(n + " " + last);
                                    last = b;
                                    n = 1;
                                }
                            }
                        }
                    }
                    out.println(n + " " + last);
                }
                return "ok";
            }
            case "fast":
                fast = Float.parseFloat(rest);
                return "ok";
            case "inside":
                return inside(rest);
            case "quit":
                mc.stop();
                return "ok";
            default:
                return "error unknown " + w[0];
        }
    }
}
