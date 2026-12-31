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

package baritone.process.elytra;

import baritone.TestBaritone;
import baritone.behavior.LookBehavior;
import baritone.process.ElytraProcess;
import baritone.process.elytra.pathfinder.Chunk;
import it.unimi.dsi.fastutil.objects.Object2DoubleArrayMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * The flights that are simulated to choose a rotation have to fly with the ticks of firework that they're asked to, also
 * while none is burning: that's how the flight finds out that it needs one.
 */
public class SimulatedFireworkTest {

    private static final int GROUND = 64; // the lowest block of air
    private static final int WALL = 31; // rock from here on to the east
    private static final Vec3 START = new Vec3(8.5, GROUND + 20, 8.5);
    private static final Vec3 SPEED = new Vec3(0.6, 0, 0);

    private ElytraTestGame game;
    private NetherPathfinderContext terrain;
    private ElytraBehavior flight;

    @Before
    public void setUp() throws Exception {
        game = new ElytraTestGame(Level.NETHER, BuiltinDimensionTypes.NETHER);
        final ElytraProcess process = (ElytraProcess) ElytraProcess.create(game.baritone);
        process.state = ElytraProcess.State.START_FLYING;
        terrain = new NetherPathfinderContext(1, null, game.world());
        flight = new ElytraBehavior(game.baritone, process, terrain, new BlockPos(100, 80, 8), false);
        for (int x = -2; x < 4; x++) {
            for (int z = -2; z < 3; z++) {
                final Chunk chunk = ElytraTestGame.ground(GROUND);
                for (int i = 0; i < 16 * 16 * 60; i++) {
                    if (x * 16 + (i & 15) >= WALL) {
                        chunk.setBlock(i & 15, GROUND + (i >> 8), i >> 4 & 15, true);
                    }
                }
                terrain.context.insertChunk(x, z, chunk);
            }
        }
        game.standAt(START);
        TestBaritone.set(Entity.class, game.player, "deltaMovement", SPEED);
        TestBaritone.set(Entity.class, game.player, "bb", new AABB(START.x - 0.3, START.y, START.z - 0.3, START.x + 0.3, START.y + 0.6, START.z + 0.3));
        TestBaritone.set(Entity.class, game.player, "fluidHeight", new Object2DoubleArrayMap<>()); // not in lava
        // how far the player turns for a move of the mouse
        final OptionInstance<?> sensitivity = TestBaritone.allocate(OptionInstance.class);
        TestBaritone.set(OptionInstance.class, sensitivity, "value", 0.5);
        final Options options = TestBaritone.allocate(Options.class);
        TestBaritone.set(Options.class, options, "sensitivity", sensitivity);
        TestBaritone.set(Minecraft.class, game.minecraft(), "options", options);
        TestBaritone.set(Class.forName(LookBehavior.class.getName() + "$AbstractAimProcessor"), ((LookBehavior) game.baritone.getLookBehavior()).getAimProcessor(), "ctx", game);
        game.await(flight.pathManager.pathToDestination());
    }

    @After
    public void tearDown() {
        flight.destroy();
        terrain.destroy();
        game.close();
    }

    private Object call(final String name, final Object... args) throws Exception {
        for (final Method method : ElytraBehavior.class.getDeclaredMethods()) {
            if (method.getName().equals(name) && method.getParameterCount() == args.length) {
                method.setAccessible(true);
                assertTrue(terrain.tryAcquireReadLock());
                try {
                    return method.invoke(flight, args);
                } finally {
                    terrain.releaseReadLock();
                }
            }
        }
        throw new AssertionError("no " + name);
    }

    private Object context() throws Exception {
        final Class<?> type = Class.forName(ElytraBehavior.class.getName() + "$SolverContext");
        final Constructor<?> constructor = type.getDeclaredConstructor(ElytraBehavior.class, boolean.class);
        constructor.setAccessible(true);
        return constructor.newInstance(flight, false);
    }

    /** How far to the east a simulated flight gets in 12 ticks */
    @SuppressWarnings("unchecked")
    private double flown(final int ticksBoosted, final int ticksBoostDelay) throws Exception {
        final List<Vec3> steps = (List<Vec3>) call("simulate", context(), new Vec3(100, 0, 0), 0F, 12, ticksBoosted, ticksBoostDelay, false);
        assertEquals(13, steps.size());
        return steps.get(12).x;
    }

    @Test
    public void aSimulatedFlightUsesTheFireworkItIsAskedTo() throws Exception {
        final double glide = flown(0, 0);
        assertTrue("a glide gets " + glide, glide > 5 && glide < 8);
        final double boosted = flown(10, 1);
        assertTrue("with a firework " + boosted, boosted > glide + 5);
        final double shorter = flown(4, 1);
        assertTrue("with a shorter one " + shorter, shorter > glide + 1 && shorter < boosted);
    }

    @Test
    public void whatComesAfterIsFlownWithTheFireworkToo() throws Exception {
        final Vec3 dest = START.add(60, 0, 0); // straight at the wall
        final int near = flight.pathManager.getNear();
        final int glide = (int) call("followTicks", context(), near, dest, 0F, 0, false, List.of(), null);
        final int boosted = (int) call("followTicks", context(), near, dest, 0F, 20, false, List.of(), null);
        assertTrue("with a firework it's at the wall sooner: " + boosted + " and " + glide, boosted < glide);
    }
}
