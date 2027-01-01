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

package baritone.pathing.movement;

import baritone.TestBaritone;
import net.minecraft.SharedConstants;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BedsExplodeTest {

    @BeforeClass
    public static void setup() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static Level world(ResourceKey<Level> dimension, ResourceKey<DimensionType> type) {
        ClientLevel level = TestBaritone.allocate(ClientLevel.class);
        TestBaritone.set(Level.class, level, "dimension", dimension);
        TestBaritone.set(Level.class, level, "dimensionTypeRegistration", VanillaRegistries.createLookup().lookupOrThrow(Registries.DIMENSION_TYPE).getOrThrow(type));
        return level;
    }

    @Test
    public void testWithoutTheRuleFromTheServer() {
        assertFalse(MovementHelper.bedsExplode(world(Level.OVERWORLD, BuiltinDimensionTypes.OVERWORLD)));
        assertTrue(MovementHelper.bedsExplode(world(Level.NETHER, BuiltinDimensionTypes.NETHER)));
        assertTrue(MovementHelper.bedsExplode(world(Level.END, BuiltinDimensionTypes.END)));
    }

    /**
     * A server can have a second nether, and that one has another name
     */
    @Test
    public void testAnotherNether() {
        ResourceKey<Level> another = ResourceKey.create(Registries.DIMENSION, Identifier.parse("minecraft:mining_nether"));
        assertTrue(MovementHelper.bedsExplode(world(another, BuiltinDimensionTypes.NETHER)));
        assertFalse(MovementHelper.bedsExplode(world(another, BuiltinDimensionTypes.OVERWORLD)));
    }
}
