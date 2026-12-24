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

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.Settings;
import baritone.api.command.exception.CommandException;
import baritone.command.argument.ArgConsumer;
import baritone.command.argument.CommandArguments;
import baritone.process.ExploreProcess;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;

import static org.junit.Assert.assertNotNull;

/**
 * #explorefilter takes a file from the folder that it suggests files from, which is the game's.
 */
public class ExploreFilterCommandTest {

    @Test
    public void readsTheFileInTheGameFolder() throws IOException, CommandException {
        Settings settings = TestSettings.get();
        Minecraft mc = Minecraft.getInstance();
        Baritone baritone = TestBaritone.with(TestBaritone.context((proxy, method, args) -> {
            if (method.getName().equals("minecraft")) {
                return mc;
            }
            throw new UnsupportedOperationException(method.getName());
        }));
        Path filter = mc.gameDirectory.toPath().resolve("filter.json");
        Consumer<Component> logger = settings.logger.value;
        // chat goes through Minecraft.execute, which does it right away on the thread of the game
        TestBaritone.set(Minecraft.class, mc, "gameThread", Thread.currentThread());
        settings.logger.value = message -> {};
        try {
            Files.write(filter, "[{\"x\":1,\"z\":2}]".getBytes(StandardCharsets.UTF_8));
            new ExploreFilterCommand(baritone).execute("explorefilter", new ArgConsumer(null, CommandArguments.from("filter.json")));
            assertNotNull(TestBaritone.get(ExploreProcess.class, baritone.getExploreProcess(), "filter"));
        } finally {
            Files.delete(filter);
            settings.logger.value = logger;
            TestBaritone.set(Minecraft.class, mc, "gameThread", null);
        }
    }
}
