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

package baritone.utils.pathing;

import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.Settings;
import baritone.api.cache.ICachedWorld;
import baritone.api.cache.IWorldData;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.IPlayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.monster.cubemob.Slime;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.npc.villager.Villager;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;

/**
 * With avoidance on, paths keep away from monsters and from their spawners, and from nothing else.
 */
public class AvoidanceTest {

    private static final BlockPos SPAWNER = new BlockPos(30, 20, 40);

    private Settings settings;

    @Before
    public void setUp() {
        settings = TestSettings.get();
        settings.avoidance.value = true;
    }

    @After
    public void tearDown() {
        settings.avoidance.reset();
    }

    private static Entity at(Class<? extends Entity> type, int x) {
        Entity entity = TestBaritone.allocate(type);
        TestBaritone.set(Entity.class, entity, "blockPosition", new BlockPos(x, 64, 0));
        return entity;
    }

    /**
     * What the paths avoid with these around, and a spawner remembered under this name
     */
    private static List<Avoidance> avoided(String cachedAs, Entity... entities) {
        ICachedWorld cache = (ICachedWorld) Proxy.newProxyInstance(AvoidanceTest.class.getClassLoader(), new Class[]{ICachedWorld.class}, (proxy, method, args) -> {
            assertEquals("getLocationsOf", method.getName());
            return new ArrayList<>(args[0].equals(cachedAs) ? Arrays.asList(SPAWNER) : Arrays.<BlockPos>asList());
        });
        IWorldData worldData = (IWorldData) Proxy.newProxyInstance(AvoidanceTest.class.getClassLoader(), new Class[]{IWorldData.class}, (proxy, method, args) -> {
            assertEquals("getCachedWorld", method.getName());
            return cache;
        });
        IPlayerContext ctx = TestBaritone.context((proxy, method, args) -> switch (method.getName()) {
            case "worldData" -> worldData;
            case "playerFeet" -> new BetterBlockPos(0, 64, 0);
            case "entitiesStream" -> Stream.of(entities);
            default -> throw new UnsupportedOperationException(method.getName());
        });
        return Avoidance.create(ctx);
    }

    @Test
    public void monstersOnly() {
        List<Avoidance> avoided = avoided("nothing", at(Cow.class, 0), at(Zombie.class, 100), at(Villager.class, 200), at(Slime.class, 300));
        assertEquals(2, avoided.size());
        assertEquals(settings.mobAvoidanceCoefficient.value, avoided.get(0).coefficient(100, 64, 0), 0);
        assertEquals(settings.mobAvoidanceCoefficient.value, avoided.get(1).coefficient(300, 64, 0), 0);
        assertEquals(1, avoided.get(0).coefficient(0, 64, 0), 0);
    }

    @Test
    public void spawnersAreFoundByTheNameTheyAreCachedUnder() {
        List<Avoidance> avoided = avoided("spawner");
        assertEquals(1, avoided.size());
        assertEquals(settings.mobSpawnerAvoidanceCoefficient.value, avoided.get(0).coefficient(SPAWNER.getX(), SPAWNER.getY(), SPAWNER.getZ()), 0);
    }
}
