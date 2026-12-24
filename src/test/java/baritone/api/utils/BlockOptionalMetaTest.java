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

package baritone.api.utils;

import baritone.TestSettings;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.Blocks;
import org.junit.Test;

import static org.junit.Assert.assertTrue;

/**
 * What blocks drop is loaded by whoever asks first, and everybody else waits for that, the game's thread too.
 */
public class BlockOptionalMetaTest {

    @Test
    public void loadingNeedsNothingOfTheGameThread() {
        TestSettings.get();
        // this game has no thread and nowhere to put work for one, so handing it some of the loading fails
        RegistryAccess registries = BlockOptionalMeta.ServerLevelStub.fastCreate().registryAccess();
        assertTrue(registries.lookupOrThrow(Registries.LOOT_TABLE).containsKey(Blocks.DIAMOND_ORE.getLootTable().get()));
    }
}
