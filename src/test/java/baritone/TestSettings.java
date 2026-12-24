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

package baritone;

import baritone.api.Settings;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.core.component.DataComponentInitializers;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * {@link Baritone#settings()} for tests, which have no game.
 * <p>
 * The settings are read from {@code baritone/settings.txt} in {@code Minecraft.getInstance().gameDirectory}, and making
 * them also makes a Baritone for that Minecraft. Their defaults name blocks and items, so the game's registries are
 * set up first, which needs the game's version. Beyond that, neither needs any more of the game than the directory.
 * So this makes a Minecraft without running its constructor and gives it a directory with an empty
 * {@code baritone/settings.txt} in it and nothing else, and every setting has its default. The file has to be there:
 * a missing one is reported in chat through {@code Minecraft.execute}, which a Minecraft made without its constructor
 * can't do.
 * <p>
 * All the tests of a run share the settings, so a test that changes one has to put it back.
 */
public final class TestSettings {

    private static Settings settings;

    private TestSettings() {}

    public static synchronized Settings get() {
        if (settings == null) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            // an item gets its components when a world loads the data packs. these are the game's own
            BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(VanillaRegistries.createLookup()).forEach(DataComponentInitializers.PendingComponents::apply);
            try {
                Path game = Files.createTempDirectory("baritone-test");
                Path settingsFile = Files.createDirectories(game.resolve("baritone")).resolve("settings.txt");
                Files.write(settingsFile, new byte[0]);
                // deleted in the opposite order
                game.toFile().deleteOnExit();
                settingsFile.getParent().toFile().deleteOnExit();
                settingsFile.toFile().deleteOnExit();

                Field theUnsafe = Unsafe.class.getDeclaredField("theUnsafe");
                theUnsafe.setAccessible(true);
                Minecraft mc = (Minecraft) ((Unsafe) theUnsafe.get(null)).allocateInstance(Minecraft.class);
                Field gameDirectory = Minecraft.class.getDeclaredField("gameDirectory");
                gameDirectory.setAccessible(true);
                gameDirectory.set(mc, game.toFile());
                TestBaritone.set(Minecraft.class, mc, "gui", TestBaritone.allocate(Gui.class)); // which has the screen, and none is open
                TestBaritone.set(Minecraft.class, mc, "gui", TestBaritone.allocate(Gui.class)); // which has the screen, and none is open
                Field instance = Minecraft.class.getDeclaredField("instance");
                instance.setAccessible(true);
                instance.set(null, mc);
            } catch (Exception e) {
                throw new IllegalStateException("could not make a game for the settings", e);
            }
            settings = Baritone.settings();
        }
        return settings;
    }
}
