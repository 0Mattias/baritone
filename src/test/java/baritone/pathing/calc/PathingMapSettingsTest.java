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

package baritone.pathing.calc;

import baritone.TestSettings;
import baritone.api.Settings;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.utils.BetterBlockPos;
import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.assertNotNull;

/**
 * Whatever is in the settings for the table of a search, there has to be one. It's made on the thread of the game.
 */
public class PathingMapSettingsTest {

    private final Settings settings = TestSettings.get();

    @After
    public void restore() {
        settings.pathingMapDefaultSize.reset();
        settings.pathingMapLoadFactor.reset();
    }

    private void search() {
        BetterBlockPos start = new BetterBlockPos(0, 64, 0);
        assertNotNull(new AStarPathFinder(start, 0, 64, 0, new GoalBlock(9, 64, 0), null, null));
    }

    @Test
    public void anyLoadFactor() {
        for (float loadFactor : new float[]{0.5f, 1, 2, 0, -1, Float.NaN}) {
            settings.pathingMapLoadFactor.value = loadFactor;
            search();
        }
    }

    @Test
    public void anySize() {
        for (int size : new int[]{1, 0, -1}) {
            settings.pathingMapDefaultSize.value = size;
            search();
        }
    }
}
