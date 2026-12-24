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

package baritone.process;

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.event.events.WorldEvent;
import baritone.api.event.events.type.EventState;
import baritone.api.utils.IPlayerContext;
import baritone.process.elytra.NetherPathfinderContext;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Method;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;

/**
 * The elytra pathfinder's terrain is that of one world, and has to go when the player goes to another one.
 */
public class ElytraProcessTest {

    private boolean useCache;
    private ClientLevel current;

    @Before
    public void noCache() {
        useCache = TestSettings.get().elytraUseCache.value;
        TestSettings.get().elytraUseCache.value = false; // there is no directory for a world here
    }

    @After
    public void restore() {
        TestSettings.get().elytraUseCache.value = useCache;
    }

    // a world with nothing in it, that only knows which dimension it is
    private static ClientLevel world(ResourceKey<Level> dimension, ResourceKey<DimensionType> type) {
        HolderLookup.Provider registries = VanillaRegistries.createLookup();
        ClientLevel level = TestBaritone.allocate(ClientLevel.class);
        TestBaritone.set(Level.class, level, "dimension", dimension);
        TestBaritone.set(Level.class, level, "dimensionTypeRegistration", registries.lookupOrThrow(Registries.DIMENSION_TYPE).getOrThrow(type));
        return level;
    }

    private static NetherPathfinderContext terrain(ElytraProcess process) throws Exception {
        Method get = ElytraProcess.class.getDeclaredMethod("getNpfContext");
        get.setAccessible(true);
        return (NetherPathfinderContext) get.invoke(process);
    }

    private static int lowest(NetherPathfinderContext terrain) {
        return (int) TestBaritone.get(NetherPathfinderContext.class, terrain, "minY");
    }

    @Test
    public void theTerrainIsLeftBehindInAnotherDimension() throws Exception {
        ClientLevel overworld = world(Level.OVERWORLD, BuiltinDimensionTypes.OVERWORLD);
        ClientLevel nether = world(Level.NETHER, BuiltinDimensionTypes.NETHER);
        IPlayerContext ctx = TestBaritone.context((proxy, method, args) -> {
            if (method.getName().equals("world")) {
                return current;
            }
            throw new UnsupportedOperationException(method.getName());
        });
        Baritone baritone = TestBaritone.with(ctx);
        ElytraProcess process = (ElytraProcess) ElytraProcess.create(baritone);

        current = overworld;
        NetherPathfinderContext before = terrain(process);
        assertEquals(-64, lowest(before));
        assertSame("kept as long as we stay", before, terrain(process));

        // through a portal
        process.onWorldEvent(new WorldEvent(nether, EventState.PRE));
        current = nether;
        process.onWorldEvent(new WorldEvent(nether, EventState.POST));

        NetherPathfinderContext after = terrain(process);
        assertNotSame("still has the terrain of the overworld", before, after);
        assertEquals("the bottom of the nether", 0, lowest(after));
        process.onLostControl();
    }
}
