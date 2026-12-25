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

package baritone.api.command.datatypes;

import org.junit.Test;

import java.io.File;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Completing a file name happens while it's typed, and nobody catches anything there.
 */
public class RelativeFileTest {

    @Test
    public void aNameThatIsNoPathIsLeftOut() {
        // which letters can't be spelled depends on the machine, but this one is no path anywhere
        assertFalse(RelativeFile.hasPath(new File("house\0.litematic")));
        assertTrue(RelativeFile.hasPath(new File("house.litematic")));
    }
}
