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
import baritone.api.command.datatypes.BlockById;
import baritone.api.command.datatypes.ItemById;
import baritone.api.command.exception.CommandException;
import baritone.api.utils.SettingsUtil;
import baritone.command.argument.ArgConsumer;
import baritone.command.argument.CommandArguments;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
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

    /**
     * A chain is an iron chain since 1.21.9
     */
    @Test
    public void whatHasAnotherNameNowIsStillRead() throws Exception {
        gameStartsWith(StandardCharsets.UTF_8, "blocksToDisallowBreaking chain,chest", "acceptableThrowawayItems minecraft:dirt,minecraft:chain");
        assertEquals(Arrays.asList(Blocks.IRON_CHAIN, Blocks.CHEST), settings.blocksToDisallowBreaking.value);
        assertEquals(Arrays.asList(Items.DIRT, Items.IRON_CHAIN), settings.acceptableThrowawayItems.value);
        assertEquals("nothing to complain about", new ArrayList<>(), chat);
        settings.blocksToDisallowBreaking.reset();
        settings.acceptableThrowawayItems.reset();
    }

    @Test
    public void whatHasAnotherNameNowIsStillFoundByIt() throws Exception {
        assertEquals(Blocks.IRON_CHAIN, new ArgConsumer(null, CommandArguments.from("chain")).getDatatypeFor(BlockById.INSTANCE));
        assertEquals(Items.IRON_CHAIN, new ArgConsumer(null, CommandArguments.from("minecraft:chain")).getDatatypeFor(ItemById.INSTANCE));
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
    public void aNoteBehindTrueOrFalseDoesNotMatter() throws Exception {
        for (String off : new String[]{"false # not in my base", "false // not in my base", "false#true", "FALSE;", "\"false\"", "= false", "n", "disabled", "off."}) {
            gameStartsWith(StandardCharsets.UTF_8, "allowBreak " + off);
            assertFalse(off, settings.allowBreak.value);
            settings.allowBreak.reset();
        }
        for (String on : new String[]{"true # for the maze", "true;", "'true'", "= true // not false"}) {
            gameStartsWith(StandardCharsets.UTF_8, "allowParkour " + on);
            assertTrue(on, settings.allowParkour.value);
            settings.allowParkour.reset();
        }
        assertEquals("nothing to complain about", new ArrayList<>(), chat);
    }

    @Test
    public void whatIsNotAYesIsOff() throws Exception {
        // only what differs from the default is saved. so whoever writes a line for one that is on wants it off
        List<Settings.Setting<?>> switches = settings.allSettings.stream().filter(s -> s.getValueClass() == Boolean.class && !s.isJavaOnly()).collect(Collectors.toList());
        for (String no : new String[]{"flase", "never", "turned off", "false, or is it", "?"}) {
            gameStartsWith(StandardCharsets.UTF_8, switches.stream().map(s -> s.getName() + " " + no).toArray(String[]::new));
            for (Settings.Setting<?> setting : switches) {
                assertEquals(setting.getName() + " " + no, false, setting.value);
            }
            SettingsUtil.modifiedSettings(settings).forEach(Settings.Setting::reset);
        }
        // and nothing gets turned on by anything but true
        for (String yes : new String[]{"yes", "on", "1", "treu", "true or false"}) {
            gameStartsWith(StandardCharsets.UTF_8, switches.stream().map(s -> s.getName() + " " + yes).toArray(String[]::new));
            assertEquals(yes, new ArrayList<>(), SettingsUtil.modifiedSettings(settings));
        }
    }

    @Test
    public void whatItWasTakenForIsSaidAndTheLineIsKept() throws Exception {
        gameStartsWith(StandardCharsets.UTF_8, "allowBreak flase", "allowPlace yes");
        assertEquals(2, chat.size());
        assertTrue(chat.get(0), chat.get(0).contains("allowBreak flase") && chat.get(0).endsWith("allowBreak is off"));
        assertTrue(chat.get(1), chat.get(1).contains("allowPlace yes") && chat.get(1).endsWith("allowPlace is on"));
        set("allowParkour", "true");
        assertEquals(lines("allowbreak flase", "allowplace yes", "allowparkour true"), saved());
        assertFalse(settings.allowBreak.value);
        // a program that changes it doesn't go through #set
        settings.allowBreak.value = true;
        settings.allowPlace.value = false;
        set("save");
        assertEquals(lines("allowplace false", "allowparkour true"), saved());
        gameStartsWith(StandardCharsets.UTF_8, "allowBreak flase");
        assertFalse(settings.allowBreak.value);
        set("reset", "allowBreak");
        assertTrue(settings.allowBreak.value);
        assertEquals(lines("allowplace false", "allowparkour true"), saved());
    }

    @Test
    public void aLineWithoutAValueIsKept() throws Exception {
        gameStartsWith(StandardCharsets.UTF_8, "allowBreak", "foo=bar");
        set("allowParkour", "true");
        assertEquals(lines("allowbreak", "foo=bar", "allowparkour true"), saved());
        set("allowBreak", "true");
        assertEquals(lines("foo=bar", "allowparkour true"), saved());
    }

    // what is in the file, in order
    private void assertSaved(String... lines) throws IOException {
        assertEquals(Arrays.asList(lines), Files.readAllLines(file));
    }

    @Test
    public void theFileStaysAsThePlayerWroteIt() throws Exception {
        String[] mine = {
                "# mine", "", "// not in my base", "allowBreak false # really", "  # with", "\t# indents", "allowPlace flase", "allowPlace never",
                "blocksToAvoid create:shaft", "blocksToAvoid create:belt", "allowParkour true", "allowSprint true", "", "# that's it"
        };
        gameStartsWith(StandardCharsets.UTF_8, mine);
        for (int i = 0; i < 3; i++) {
            set("save");
            assertSaved(mine);
            set("load");
        }
        set("allowInventory", "true");
        String[] more = Arrays.copyOf(mine, mine.length + 2);
        more[mine.length] = ""; // or it would look like the last comment is about it
        more[mine.length + 1] = "allowInventory true";
        assertSaved(more);
        set("reset", "allowInventory");
        set("allowInventory", "true");
        assertSaved(more);
    }

    @Test
    public void aCommentStaysWithItsLine() throws Exception {
        gameStartsWith(StandardCharsets.UTF_8, "# mine", "", "# not in my base", "allowBreak flase", "allowPlace false", "# jump", "allowParkour true");
        set("allowBreak", "true");
        set("reset", "allowPlace");
        assertSaved("# mine", "", "# not in my base", "allowBreak true", "# jump", "allowParkour true");
        set("allowBreak", "false");
        set("reset", "allowParkour");
        assertSaved("# mine", "", "# not in my base", "allowBreak false", "# jump", "allowParkour false");
        set("reset", "all");
        assertSaved();
    }

    @Test
    public void onlyTheLineThatCountsIsChanged() throws Exception {
        gameStartsWith(StandardCharsets.UTF_8, "# at home", "allowBreak false", "allowBreak nope", "# elsewhere", "allowBreak true", "# gone", "settingOfAnotherVersion 7", "settingOfAnotherVersion 8", "allowPlace false");
        assertTrue(settings.allowBreak.value);
        set("allowBreak", "false");
        set("reset", "settingOfAnotherVersion");
        assertSaved("# elsewhere", "allowBreak false", "allowPlace false");
        set("load");
        assertFalse(settings.allowBreak.value);
    }

    @Test
    public void itDoesNotHaveToBeASpace() throws Exception {
        String[] ways = {"%s=%s", "%s = %s", "%s: %s", "%s : %s", "%s\t%s", "%s:%s", "  %s %s", "%s =%s"};
        for (String way : ways) {
            gameStartsWith(StandardCharsets.UTF_8, String.format(way, "allowBreak", "false"), String.format(way, "allowParkour", "true"), String.format(way, "maxFallHeightNoWater", "7"));
            assertFalse(way, settings.allowBreak.value);
            assertTrue(way, settings.allowParkour.value);
            assertEquals(way, (Integer) 7, settings.maxFallHeightNoWater.value);
            assertEquals(way, new ArrayList<>(), chat);
            SettingsUtil.modifiedSettings(settings).forEach(Settings.Setting::reset);
        }
        // that is a prefix, not a way to write one
        gameStartsWith(StandardCharsets.UTF_8, "prefix =", "==", ":", "allowBreak=", "allowPlace=false");
        assertEquals("=", settings.prefix.value);
        assertFalse("the rest is still read", settings.allowPlace.value);
        set("allowParkour", "true");
        assertSaved("prefix =", "==", ":", "allowBreak=", "allowPlace=false", "allowParkour true");
    }

    /**
     * The comment keeps the line, also when there is nothing on the list anymore
     */
    @Test
    public void anEmptyListIsReadAgain() throws Exception {
        gameStartsWith(StandardCharsets.UTF_8, "# no digging, but for these", "allowBreakAnyway dirt", "acceptableThrowawayItems dirt");
        set("reset", "allowBreakAnyway");
        String saved = String.join("\n", Files.readAllLines(file));
        chat.clear();
        gameStartsWith(StandardCharsets.UTF_8, saved);
        assertEquals(new ArrayList<>(), chat);
        assertEquals(new ArrayList<>(), settings.allowBreakAnyway.value);
        gameStartsWith(StandardCharsets.UTF_8, "acceptableThrowawayItems", "buildSubstitutes ", "swarmPlanner =", "allowBreak");
        assertEquals("only the last one has to say something", 1, chat.size());
        assertEquals(new ArrayList<>(), settings.acceptableThrowawayItems.value);
        assertTrue(settings.buildSubstitutes.value.isEmpty());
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
