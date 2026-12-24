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
import baritone.api.command.argument.IArgConsumer;
import baritone.api.command.exception.CommandException;
import net.minecraft.world.entity.Entity;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.function.Predicate;

import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

/**
 * #follow with a name that nobody here has follows nobody new.
 */
public class FollowTypoTest {

    // "player" and one name
    private static IArgConsumer nobody() {
        boolean[] read = {false};
        return (IArgConsumer) Proxy.newProxyInstance(FollowTypoTest.class.getClassLoader(), new Class[]{IArgConsumer.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "requireMin":
                    return null;
                case "hasExactlyOne":
                    return false;
                case "getEnum":
                    for (Object constant : ((Class<?>) args[0]).getEnumConstants()) {
                        if (constant.toString().equals("PLAYER")) {
                            return constant;
                        }
                    }
                    throw new AssertionError("no PLAYER in " + args[0]);
                case "hasAny":
                    return !read[0];
                case "getDatatypeFor":
                    read[0] = true;
                    return null; // there is no player with that name
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
    }

    @Test
    public void aTypoKeepsTheTarget() {
        Baritone baritone = TestBaritone.with(TestBaritone.context((proxy, method, args) -> {
            throw new UnsupportedOperationException(method.getName());
        }));
        Predicate<Entity> bob = entity -> true;
        baritone.getFollowProcess().follow(bob);
        try {
            new FollowCommand(baritone).execute("follow", nobody());
            fail("followed nobody");
        } catch (CommandException expected) {
            assertSame("stopped following Bob", bob, baritone.getFollowProcess().currentFilter());
        }
    }
}
