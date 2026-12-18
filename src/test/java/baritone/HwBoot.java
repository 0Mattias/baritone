package baritone;

import baritone.api.Settings;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.server.Bootstrap;
import sun.misc.Unsafe;

import java.io.FileWriter;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;

// Benchmark support, never part of a pull request: the game's registries and Baritone's settings without a game,
// and where the results go.
public final class HwBoot {

    private static Settings settings;

    private HwBoot() {}

    public static synchronized Settings settings() {
        if (settings == null) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            try {
                Path game = Files.createTempDirectory("baritone-bench");
                Path settingsFile = Files.createDirectories(game.resolve("baritone")).resolve("settings.txt");
                Files.write(settingsFile, new byte[0]);
                Field theUnsafe = Unsafe.class.getDeclaredField("theUnsafe");
                theUnsafe.setAccessible(true);
                Minecraft mc = (Minecraft) ((Unsafe) theUnsafe.get(null)).allocateInstance(Minecraft.class);
                Field gameDirectory = Minecraft.class.getDeclaredField("gameDirectory");
                gameDirectory.setAccessible(true);
                gameDirectory.set(mc, game.toFile());
                Field instance = Minecraft.class.getDeclaredField("instance");
                instance.setAccessible(true);
                instance.set(null, mc);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            settings = Baritone.settings();
        }
        return settings;
    }

    public static synchronized void out(String name, double value, String unit) {
        String line = String.format(Locale.US, "HWBENCH %s %.4f %s", name, value, unit);
        System.out.println(line);
        String file = System.getenv("HWBENCH_OUT");
        if (file != null) {
            try (FileWriter w = new FileWriter(file, true)) {
                w.write(line + "\n");
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    public static void note(String name, String text) {
        String line = "HWNOTE " + name + " " + text;
        System.out.println(line);
        String file = System.getenv("HWBENCH_OUT");
        if (file != null) {
            try (FileWriter w = new FileWriter(file, true)) {
                w.write(line + "\n");
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    public static double median(double[] values) {
        double[] v = values.clone();
        Arrays.sort(v);
        return v[v.length / 2];
    }
}
