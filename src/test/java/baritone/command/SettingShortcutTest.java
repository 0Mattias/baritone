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

package baritone.command;

import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.Settings;
import baritone.api.utils.SettingsUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Collections;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * A setting's name works as a command. USAGE.md says that "acceptableThrowawayItems reset" resets it.
 */
public class SettingShortcutTest {

    private Settings settings;
    private Consumer<Component> logger;
    private ExampleBaritoneControl control;

    @Before
    public void setUp() {
        settings = TestSettings.get();
        // chat goes through Minecraft.execute, which does it right away on the thread of the game
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", Thread.currentThread());
        logger = settings.logger.value;
        settings.logger.value = message -> {};
        control = new ExampleBaritoneControl(TestBaritone.with(TestBaritone.context((proxy, method, args) -> {
            throw new UnsupportedOperationException(method.getName());
        })));
    }

    @After
    public void restore() throws IOException {
        SettingsUtil.modifiedSettings(settings).forEach(Settings.Setting::reset);
        Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("baritone").resolve(SettingsUtil.SETTINGS_DEFAULT_NAME), new byte[0]);
        settings.logger.value = logger;
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", null);
    }

    private void isReset(Settings.Setting<?> setting) {
        assertTrue(control.runCommand(setting.getName() + " reset"));
        assertEquals(setting.getName(), setting.defaultValue, setting.value);
    }

    @Test
    public void resetResets() {
        settings.acceptableThrowawayItems.value = Collections.emptyList();
        isReset(settings.acceptableThrowawayItems);
        settings.maxFallHeightNoWater.value = 20;
        isReset(settings.maxFallHeightNoWater);
        settings.allowParkour.value = true;
        isReset(settings.allowParkour);
        // that's a text, and "reset" would be one too. nothing starting with # would be a command then
        settings.prefix.value = "!";
        isReset(settings.prefix);
    }

    @Test
    public void anythingElseIsStillAValue() {
        assertTrue(control.runCommand("prefix !"));
        assertEquals("!", settings.prefix.value);
        assertTrue(control.runCommand("maxfallheightnowater 7"));
        assertEquals(7, (int) settings.maxFallHeightNoWater.value);
        assertTrue(control.runCommand("allowparkour"));
        assertTrue(settings.allowParkour.value);
    }
}
