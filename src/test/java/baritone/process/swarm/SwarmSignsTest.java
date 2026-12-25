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
package baritone.process.swarm;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.Strategy;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SwarmSignsTest {

    private static final int GROUND = 40;
    private final LevelChunkSection[] sections = new LevelChunkSection[6];

    @BeforeClass
    public static void setup() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Before
    public void land() {
        for (int i = 0; i < this.sections.length; i++) {
            this.sections[i] = new LevelChunkSection(new PalettedContainer<>(Blocks.AIR.defaultBlockState(), Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY)), null);
        }
        this.fill(0, 0, 0, 15, GROUND - 1, 15, Blocks.STONE.defaultBlockState());
        this.fill(0, GROUND, 0, 15, GROUND, 15, Blocks.GRASS_BLOCK.defaultBlockState());
    }

    private void fill(final int x1, final int y1, final int z1, final int x2, final int y2, final int z2, final BlockState state) {
        for (int y = y1; y <= y2; y++) {
            for (int z = z1; z <= z2; z++) {
                for (int x = x1; x <= x2; x++) {
                    this.sections[y >> 4].setBlockState(x, y & 15, z, state, false);
                }
            }
        }
    }

    private JsonObject read(final boolean deep) {
        return SwarmSigns.read(this.sections, 3, -2, -64, false, deep);
    }

    @Test
    public void landWhereNobodyWasSaysNothing() {
        this.fill(3, GROUND + 1, 3, 3, GROUND + 5, 3, Blocks.OAK_LOG.defaultBlockState());
        this.fill(1, GROUND + 5, 1, 5, GROUND + 7, 5, Blocks.OAK_LEAVES.defaultBlockState());
        final JsonObject json = this.read(true);
        assertFalse(json.toString(), json.has("has"));
        assertEquals("[3,-2]", json.get("at").toString());
    }

    @Test
    public void aHouseIsCountedWithWhatIsInIt() {
        this.fill(2, GROUND + 1, 2, 8, GROUND + 4, 8, Blocks.OAK_PLANKS.defaultBlockState());
        this.fill(3, GROUND + 1, 3, 7, GROUND + 3, 7, Blocks.AIR.defaultBlockState());
        this.fill(4, GROUND + 1, 4, 4, GROUND + 1, 4, Blocks.CHEST.defaultBlockState());
        final JsonObject has = this.read(false).getAsJsonObject("has");
        assertEquals("[1,0,4,-23,4,4,-23,4]", has.get("chest").toString());
        final JsonArray planks = has.getAsJsonArray("oak_planks");
        assertEquals(7 * 7 * 4 - 5 * 5 * 3, planks.get(0).getAsInt());
        assertEquals(7 * 7, planks.get(1).getAsInt());
    }

    @Test
    public void whatIsBuriedIsOnlyToldWhenAskedFor() {
        this.fill(6, GROUND - 5, 6, 6, GROUND - 5, 6, Blocks.CHEST.defaultBlockState());
        assertFalse(this.read(false).has("has"));
        assertTrue(this.read(true).getAsJsonObject("has").has("chest"));
        // somebody has dug down to it
        this.fill(6, GROUND - 4, 6, 6, GROUND, 6, Blocks.AIR.defaultBlockState());
        assertTrue(this.read(false).getAsJsonObject("has").has("chest"));
    }

    @Test
    public void aPillarStandsOut() {
        this.fill(7, GROUND + 1, 7, 7, GROUND + 9, 7, Blocks.DIRT.defaultBlockState());
        assertTrue(this.read(false).getAsJsonObject("has").has("+tower dirt"));
    }
}
