package labtool;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.phys.Vec3;

import java.io.File;
import java.io.PrintWriter;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * What the lab's mod needs on Minecraft newer than 1.21.4 only, see NEWER in mod.py. Things that changed their shape between versions are looked up by
 * what they take, not by name: up to 1.21.11 the names in a running game aren't those of the source.
 */
final class Fit {

    static boolean leaving;
    static boolean asked; // whether the game has asked before it draws
    private static int held = -1;
    private static Vec3 place;
    private static Vec3 speed; // after the tick before
    private static int burned;
    private static int steady;
    private static boolean flew;
    private static Method step;
    private static Method boost;
    private static Method look;
    private static Constructor<?> rotation;

    private Fit() {}

    /** H tick slot: another slot of the hotbar is in the hand. E tick rockets steady far: how far the player is from where Baritone's own sums put it */
    static void tick(PrintWriter rec, long ticks, Minecraft mc, LocalPlayer p) {
        if (ticks % 1200 == 0 && !asked) {
            System.out.println("LAB: drawing can't be switched off on this version, so everything is slow. See MixinLabRender");
        }
        int slot = p.getInventory().getSelectedSlot();
        if (slot != held) {
            held = slot;
            rec.println("H " + ticks + " " + slot);
        }
        boolean flies = p.isFallFlying() && !p.onGround() && !p.horizontalCollision && !p.verticalCollision;
        Vec3 at = p.position();
        int burning = 0;
        for (Entity e : mc.level.getEntities(p, p.getBoundingBox().inflate(4), e -> e instanceof FireworkRocketEntity)) {
            burning++;
        }
        steady = flies && flew && burning == burned ? steady + 1 : 0;
        if (flies) {
            try {
                if (step == null) {
                    Class<?> elytra = Class.forName("baritone.process.elytra.ElytraBehavior");
                    Class<?> r = Class.forName("baritone.api.utils.Rotation");
                    rotation = r.getConstructor(float.class, float.class);
                    look = Class.forName("baritone.api.utils.RotationUtils").getMethod("calcLookDirectionFromRotation", r);
                    boost = elytra.getDeclaredMethod("boost", Vec3.class, Vec3.class);
                    boost.setAccessible(true);
                    step = elytra.getDeclaredMethod("step", Vec3.class, Vec3.class, float.class);
                    step.setAccessible(true);
                }
                Vec3 to = (Vec3) look.invoke(null, rotation.newInstance(p.getYRot(), p.getXRot()));
                Vec3 next = speed == null ? null : (Vec3) step.invoke(null, speed, to, p.getXRot());
                if (steady > 0) {
                    rec.println(String.format(Locale.ROOT, "E %d %d %d %.7f", ticks, burning, steady, place.add(next).distanceTo(at)));
                }
                // every other tick starts from the speed that Baritone's sums give, not from the real one, so that the rocket's push is in them too
                speed = steady % 2 == 0 ? p.getDeltaMovement() : burning > 0 ? (Vec3) boost.invoke(null, next, to) : next;
            } catch (ReflectiveOperationException e) {
                rec.println("E none " + e);
            }
        } else {
            speed = null;
        }
        place = at;
        burned = burning;
        flew = flies;
    }

    /** One of the game's little records about a key: the key or letter first, and nothing else pressed */
    static <T> T event(Class<T> type, int key) throws ReflectiveOperationException {
        Constructor<?> c = type.getConstructors()[0];
        Object[] with = new Object[c.getParameterCount()];
        java.util.Arrays.fill(with, 0);
        with[0] = key;
        return type.cast(c.newInstance(with));
    }

    static Screen chat() throws ReflectiveOperationException {
        for (Constructor<?> c : ChatScreen.class.getConstructors()) {
            Class<?>[] t = c.getParameterTypes();
            if (t.length > 0 && t[0] == String.class) {
                Object[] with = new Object[t.length];
                java.util.Arrays.fill(with, false);
                with[0] = "";
                return (Screen) c.newInstance(with);
            }
        }
        throw new NoSuchMethodException("a chat screen");
    }

    static void shot(Minecraft mc, String name) throws ReflectiveOperationException {
        for (Method m : Screenshot.class.getDeclaredMethods()) {
            Class<?>[] t = m.getParameterTypes();
            if (Modifier.isStatic(m.getModifiers()) && t.length >= 4 && t[0] == File.class && t[1] == String.class && t[t.length - 1] == Consumer.class) {
                Object[] with = new Object[t.length];
                java.util.Arrays.fill(with, 1); // by how much to shrink it
                with[0] = mc.gameDirectory;
                with[1] = name;
                with[2] = target(mc, t[2]);
                with[t.length - 1] = (Consumer<Object>) o -> {};
                m.setAccessible(true);
                m.invoke(null, with);
                return;
            }
        }
        throw new NoSuchMethodException("a way to take a screenshot");
    }

    /** What the game draws into: the game hands it out itself, or one of its parts does */
    private static Object target(Minecraft mc, Class<?> type) throws ReflectiveOperationException {
        Object found = from(mc, type);
        for (Field f : Minecraft.class.getFields()) {
            if (found == null && !Modifier.isStatic(f.getModifiers()) && f.get(mc) != null) {
                found = from(f.get(mc), type);
            }
        }
        if (found == null) {
            throw new NoSuchMethodException("a " + type);
        }
        return found;
    }

    private static Object from(Object o, Class<?> type) throws ReflectiveOperationException {
        Object found = null;
        for (Method m : o.getClass().getMethods()) {
            if (m.getParameterCount() == 0 && m.getReturnType() == type && !Modifier.isStatic(m.getModifiers())) {
                Object t = m.invoke(o);
                if (t != null && (found == null || m.getName().toLowerCase(Locale.ROOT).contains("main"))) {
                    found = t;
                }
            }
        }
        return found;
    }
}
