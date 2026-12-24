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

package baritone.command.argparser;

import baritone.api.command.argparser.IArgParser;
import baritone.api.command.argument.ICommandArgument;
import baritone.command.argument.CommandArguments;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * What an addon registers goes before what we have, as the registry says.
 */
public class ArgParserManagerTest {

    private static int parse(String argument) throws Exception {
        return ArgParserManager.INSTANCE.parseStateless(Integer.class, CommandArguments.from(argument).get(0));
    }

    @Test
    public void theNewestParserIsUsed() throws Exception {
        IArgParser<Integer> thousands = new IArgParser.Stateless<Integer>() {
            @Override
            public Class<Integer> getTarget() {
                return Integer.class;
            }

            @Override
            public Integer parseArg(ICommandArgument arg) {
                String value = arg.getValue();
                return value.endsWith("k") ? 1000 * Integer.parseInt(value.substring(0, value.length() - 1)) : Integer.parseInt(value);
            }
        };
        ArgParserManager.INSTANCE.getRegistry().register(thousands);
        try {
            assertEquals(3000, parse("3k"));
        } finally {
            ArgParserManager.INSTANCE.getRegistry().unregister(thousands);
        }
        assertEquals(3, parse("3"));
    }
}
