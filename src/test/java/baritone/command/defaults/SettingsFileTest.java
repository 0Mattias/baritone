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

package baritone.command.defaults;

import baritone.TestSettings;
import baritone.api.BaritoneAPI;
import baritone.api.Settings;
import baritone.api.command.exception.CommandException;
import baritone.api.utils.SettingsUtil;
import baritone.command.argument.ArgConsumer;
import baritone.command.argument.CommandArguments;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Changing one setting saves all of them, and what is in settings.txt has to survive that.
 */
public class SettingsFileTest {

    private Settings settings;
    private Path directory;
    private Path file;
    private Consumer<Component> logger;
    private Field gameThread;
    private final List<String> chat = new ArrayList<>();

    @Before
    public void setUp() throws Exception {
        settings = TestSettings.get();
        directory = Minecraft.getInstance().gameDirectory.toPath().resolve("baritone");
        file = directory.resolve(SettingsUtil.SETTINGS_DEFAULT_NAME);
        // chat goes through Minecraft.execute, which does it right away on the thread of the game
        gameThread = Minecraft.class.getDeclaredField("gameThread");
        gameThread.setAccessible(true);
        gameThread.set(Minecraft.getInstance(), Thread.currentThread());
        logger = settings.logger.value;
        settings.logger.value = message -> chat.add(message.getString());
    }

    @After
    public void restore() throws Exception {
        SettingsUtil.modifiedSettings(settings).forEach(Settings.Setting::reset);
        Files.write(file, new byte[0]);
        SettingsUtil.readAndApply(settings, SettingsUtil.SETTINGS_DEFAULT_NAME);
        settings.logger.value = logger;
        gameThread.set(Minecraft.getInstance(), null);
    }

    private void gameStartsWith(Charset charset, String... lines) throws IOException {
        Files.write(file, (String.join("\n", lines) + "\n").getBytes(charset));
        SettingsUtil.readAndApply(settings, SettingsUtil.SETTINGS_DEFAULT_NAME);
    }

    private void set(String... args) throws CommandException {
        new SetCommand(BaritoneAPI.getProvider().getPrimaryBaritone()).execute("set", new ArgConsumer(null, CommandArguments.from(String.join(" ", args))));
    }

    private Set<String> saved() throws IOException {
        return Files.readAllLines(file).stream().map(String::toLowerCase).collect(Collectors.toCollection(HashSet::new));
    }

    private static Set<String> lines(String... lines) {
        return new HashSet<>(Arrays.asList(lines));
    }

    @Test
    public void aLineOfAModThatIsGoneIsKept() throws Exception {
        gameStartsWith(StandardCharsets.UTF_8, "blocksToAvoidBreaking chest,create:shaft", "settingOfAnotherVersion 7", "allowParkour true");
        set("allowBreak", "false");
        assertEquals(lines("blockstoavoidbreaking chest,create:shaft", "settingofanotherversion 7", "allowparkour true", "allowbreak false"), saved());
    }

    @Test
    public void itIsGoneOnceTheSettingIsSetOrReset() throws Exception {
        gameStartsWith(StandardCharsets.UTF_8, "blocksToAvoidBreaking chest,create:shaft", "blocksToAvoid create:shaft", "buildIgnoreBlocks create:shaft", "settingOfAnotherVersion 7", "another 8");
        set("reset", "blocksToAvoidBreaking");
        assertEquals(lines("blockstoavoid create:shaft", "buildignoreblocks create:shaft", "settingofanotherversion 7", "another 8"), saved());
        try {
            set("blocksToAvoid", "create:shaft");
            fail("there is no create:shaft");
        } catch (CommandException expected) {}
        set("buildIgnoreBlocks", "furnace");
        assertEquals(lines("blockstoavoid create:shaft", "buildignoreblocks furnace", "settingofanotherversion 7", "another 8"), saved().stream().map(l -> l.replace("minecraft:", "")).collect(Collectors.toSet()));
        set("reset", "settingOfAnotherVersion");
        assertFalse(saved().contains("settingofanotherversion 7"));
        set("reset", "all");
        assertEquals(lines(), saved());
    }

    @Test
    public void theRestOfTheFileIsReadWhateverItsEncoding() throws Exception {
        gameStartsWith(StandardCharsets.ISO_8859_1, "# Bl\u00f6cke", "allowParkour true");
        assertTrue(settings.allowParkour.value);
        settings.allowParkour.reset();
        gameStartsWith(StandardCharsets.UTF_8, "\uFEFFallowParkour true");
        assertTrue(settings.allowParkour.value);
    }

    @Test
    public void loadingAFileThatIsNotThereChangesNothing() throws Exception {
        gameStartsWith(StandardCharsets.UTF_8, "allowParkour true");
        try {
            set("load", "setings.txt");
            fail("there is no such file");
        } catch (CommandException expected) {}
        assertTrue(settings.allowParkour.value);
        set("load");
        assertTrue(settings.allowParkour.value);
    }

    @Test
    public void onlyTrueAndFalseAreTrueAndFalse() throws Exception {
        gameStartsWith(StandardCharsets.UTF_8, "allowBreak flase");
        assertTrue("a typo doesn't turn it off", settings.allowBreak.value);
        for (String typo : new String[]{"treu", "yes", "0"}) {
            try {
                set("allowBreak", typo);
                fail(typo + " is " + settings.allowBreak.value);
            } catch (CommandException expected) {}
        }
        set("allowBreak", "FALSE");
        assertFalse(settings.allowBreak.value);
        assertEquals(lines("allowbreak false"), saved());
    }

    @Test
    public void offInTheFileStaysOff() throws Exception {
        gameStartsWith(StandardCharsets.UTF_8, "allowBreak no", "allowPlace 0", "allowSprint off");
        assertFalse(settings.allowBreak.value);
        assertFalse(settings.allowPlace.value);
        assertFalse(settings.allowSprint.value);
    }

    @Test
    public void aLineWithoutAValueIsKept() throws Exception {
        gameStartsWith(StandardCharsets.UTF_8, "allowBreak", "foo=bar");
        set("allowParkour", "true");
        assertEquals(lines("allowbreak", "foo=bar", "allowparkour true"), saved());
        set("allowBreak", "true");
        assertEquals(lines("foo=bar", "allowparkour true"), saved());
    }

    @Test
    public void savingGoesThroughALinkAndLeavesNothingBehind() throws Exception {
        Path elsewhere = Files.createTempDirectory("baritone-shared").resolve("shared.txt");
        Files.write(elsewhere, "allowParkour true\n".getBytes(StandardCharsets.UTF_8));
        Files.deleteIfExists(file);
        Files.createSymbolicLink(file, elsewhere);
        try {
            SettingsUtil.readAndApply(settings, SettingsUtil.SETTINGS_DEFAULT_NAME);
            set("allowBreak", "false");
            assertTrue(Files.isSymbolicLink(file));
            assertEquals(Arrays.asList("allowBreak false", "allowParkour true"), Files.readAllLines(elsewhere).stream().sorted().collect(Collectors.toList()));
            try (Stream<Path> files = Files.list(elsewhere.getParent())) {
                assertEquals(1, files.count());
            }
        } finally {
            Files.delete(file);
        }
    }
}
