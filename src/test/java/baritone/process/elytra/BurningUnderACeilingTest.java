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
import baritone.api.event.events.PacketEvent;
import baritone.api.event.events.type.EventState;
import baritone.api.utils.Rotation;
import baritone.api.utils.RotationUtils;
import baritone.behavior.LookBehavior;
import baritone.process.ElytraProcess;
import baritone.process.elytra.pathfinder.Chunk;
import it.unimi.dsi.fastutil.objects.Object2DoubleArrayMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockChangedAckPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * A firework that takes the flight up against a ceiling, with a wall on one side and room on the other. The firework
 * comes a few ticks after it was used, as on any server that isn't on the same computer.
 */
public class BurningUnderACeilingTest {

    private static final int GROUND = 40;
    private static final int CEILING = 80;
    private static final int WALL = 12; // from here on to the east

    private ElytraTestGame game;
    private NetherPathfinderContext terrain;
    private ElytraBehavior flight;

    @Before
    public void setUp() throws Exception {
        game = new ElytraTestGame(Level.NETHER, BuiltinDimensionTypes.NETHER);
        final ElytraProcess process = (ElytraProcess) ElytraProcess.create(game.baritone);
        terrain = new NetherPathfinderContext(1, null, game.world());
        flight = new ElytraBehavior(game.baritone, process, terrain, new BlockPos(-40, 60, 8), false);
        TestBaritone.set(ElytraBehavior.class, flight, "timeLastCacheCull", System.currentTimeMillis()); // while it culls, it misses ticks
        for (int x = -4; x < 3; x++) {
            for (int z = -2; z < 3; z++) {
                final Chunk chunk = ElytraTestGame.ground(GROUND);
                for (int i = 0; i < 16 * 16 * 80; i++) {
                    final int y = GROUND + (i >> 8);
                    if (x * 16 + (i & 15) >= WALL || y >= CEILING) {
                        chunk.setBlock(i & 15, y, i >> 4 & 15, true);
                    }
                }
                terrain.context.insertChunk(x, z, chunk);
            }
        }
        TestBaritone.set(Entity.class, game.player, "fluidHeight", new Object2DoubleArrayMap<>()); // not in lava
        final OptionInstance<?> sensitivity = TestBaritone.allocate(OptionInstance.class);
        TestBaritone.set(OptionInstance.class, sensitivity, "value", 0.5);
        final Options options = TestBaritone.allocate(Options.class);
        TestBaritone.set(Options.class, options, "sensitivity", sensitivity);
        TestBaritone.set(Minecraft.class, game.minecraft(), "options", options);
        TestBaritone.set(Class.forName(LookBehavior.class.getName() + "$AbstractAimProcessor"), ((LookBehavior) game.baritone.getLookBehavior()).getAimProcessor(), "ctx", game);
    }

    @After
    public void tearDown() {
        flight.destroy();
        terrain.destroy();
        game.close();
    }

    private void put(final Vec3 pos, final Vec3 motion) {
        game.standAt(pos);
        TestBaritone.set(Entity.class, game.player, "deltaMovement", motion);
        TestBaritone.set(Entity.class, game.player, "bb", new AABB(pos.x - 0.3, pos.y, pos.z - 0.3, pos.x + 0.3, pos.y + 0.6, pos.z + 0.3));
    }

    private Rotation escape() throws Exception {
        final Class<?> type = Class.forName(ElytraBehavior.class.getName() + "$SolverContext");
        final Constructor<?> constructor = type.getDeclaredConstructor(ElytraBehavior.class, boolean.class);
        constructor.setAccessible(true);
        final Method solve = ElytraBehavior.class.getDeclaredMethod("solveEscape", type);
        solve.setAccessible(true);
        assertTrue(terrain.tryAcquireReadLock());
        try {
            final Object solution = solve.invoke(flight, constructor.newInstance(flight, false));
            if (solution == null) {
                return null;
            }
            final Field field = solution.getClass().getField("rotation");
            field.setAccessible(true);
            return (Rotation) field.get(solution);
        } finally {
            terrain.releaseReadLock();
        }
    }

    /**
     * Every way up there ended at the ceiling right away, so all were as good, or none at all. It held on to where it was
     * looking and was pushed along the ceiling into the wall for as long as the firework burnt
     */
    @Test
    public void turnsAwayFromTheWall() throws Exception {
        game.lightFirework();
        game.firework.tickCount = 2;
        TestBaritone.set(ElytraBehavior.class, flight, "minimumBoostTicks", 20);
        put(new Vec3(0, 60, 8), Vec3.ZERO);
        game.await(flight.pathManager.pathToDestination());
        for (final double below : new double[]{0, 0.5, 1.5}) {
            for (final double away : new double[]{1, 3, 5}) {
                for (final Vec3 up : new Vec3[]{new Vec3(0.03, 1.2, 0.02), new Vec3(0.6, 0.15, 0.6), new Vec3(1, 0.15, 0)}) {
                    if (up.x > away / 3) {
                        continue; // too late
                    }
                    Vec3 pos = new Vec3(WALL - 0.3 - away, CEILING - 0.6 - below, 8.5);
                    Vec3 motion = up;
                    Rotation rotation = null;
                    for (int tick = 0; tick < 18; tick++) {
                        put(pos, motion);
                        game.firework.tickCount = 2 + tick;
                        final Rotation next = escape();
                        rotation = next == null ? rotation : next;
                        assertNotNull("no way " + below + " below it, " + away + " from the wall, " + up, rotation);
                        final Vec3 look = RotationUtils.calcLookDirectionFromRotation(rotation);
                        motion = ElytraBehavior.step(motion, look, rotation.getPitch());
                        assertTrue("into the wall " + below + " below it, " + away + " away, " + up + " in tick " + tick, pos.x + 0.3 + motion.x <= WALL);
                        pos = pos.add(motion);
                        if (pos.y + 0.6 > CEILING) {
                            pos = new Vec3(pos.x, CEILING - 0.6, pos.z);
                            motion = new Vec3(motion.x, 0, motion.z);
                        }
                        motion = ElytraBehavior.boost(motion, look);
                    }
                }
            }
        }
    }

    /**
     * Too close to the wall at too much speed, every direction hits it in the next tick. It went on looking into the wall
     * then, and the firework pushed it in again on every tick
     */
    @Test
    public void leavesTheWallItIsPushedAgainst() throws Exception {
        game.lightFirework();
        TestBaritone.set(ElytraBehavior.class, flight, "minimumBoostTicks", 20);
        put(new Vec3(0, 60, 8), Vec3.ZERO);
        game.await(flight.pathManager.pathToDestination());
        for (final double away : new double[]{0, 0.05, 0.3}) {
            Vec3 pos = new Vec3(WALL - 0.3 - away, 60, 8.5);
            Vec3 motion = new Vec3(0.85, -0.05, 0.14);
            int hits = 0;
            for (int tick = 0; tick < 12; tick++) {
                put(pos, motion);
                game.firework.tickCount = 2 + tick;
                final Rotation rotation = escape();
                assertNotNull("no way " + away + " from the wall in tick " + tick, rotation);
                final Vec3 look = RotationUtils.calcLookDirectionFromRotation(rotation);
                motion = ElytraBehavior.step(motion, look, rotation.getPitch());
                if (pos.x + 0.3 + motion.x > WALL) {
                    hits++;
                    pos = new Vec3(WALL - 0.3, pos.y + motion.y, pos.z + motion.z);
                    motion = new Vec3(0, motion.y, motion.z);
                } else {
                    pos = pos.add(motion);
                }
                motion = ElytraBehavior.boost(motion, look);
            }
            assertEquals(away + " from the wall", 1, hits);
            assertTrue("still there", pos.distanceTo(new Vec3(WALL - 0.3 - away, 60, 8.5)) > 5);
        }
    }

    /**
     * The server pushes its copy of the player from the tick on in which a firework was used, and the game only gets to
     * know a few ticks later. Whoever turned away in between was flown into the wall by a firework nobody had seen yet
     */
    @Test
    public void turnsAwayInTimeForAFireworkThatOnlyTheServerHas() throws Exception {
        put(new Vec3(0, 60, 8), Vec3.ZERO);
        game.await(flight.pathManager.pathToDestination());
        TestBaritone.set(ElytraBehavior.class, flight, "unansweredFireworkTicks", 40);
        final Vec3 pushed = new Vec3(1.5, 0.3, 0.2);
        for (double away = 0.4; away < 1.5; away += 0.1) {
            final Vec3 pos = new Vec3(WALL - 0.3 - away, 60, 8.5);
            final Vec3 motion = new Vec3(0, 1.2, 0.2);
            put(pos, motion);
            TestBaritone.set(ElytraBehavior.class, flight, "pushedMotion", pushed);
            final Rotation rotation = escape();
            assertNotNull(rotation);
            final Vec3 look = RotationUtils.calcLookDirectionFromRotation(rotation);
            final Vec3 next = pos.add(ElytraBehavior.step(motion, look, rotation.getPitch()));
            final Vec3 copy = ElytraBehavior.step(ElytraBehavior.boost(pushed, look), look, rotation.getPitch());
            assertTrue("the server's copy hits the wall " + away + " away, looking " + rotation, next.x + 0.3 + copy.x <= WALL);
        }
    }

    /**
     * When nothing but a firework helps any more it was looked at for three ticks, of which one was with the speed of it. In
     * a narrow shaft that lit one with the wall right ahead
     */
    @Test
    public void lightsNoFireworkIntoTheWallBesideIt() throws Exception {
        put(new Vec3(0, 60, 8), Vec3.ZERO);
        game.await(flight.pathManager.pathToDestination());
        final Class<?> type = Class.forName(ElytraBehavior.class.getName() + "$SolverContext");
        final Constructor<?> constructor = type.getDeclaredConstructor(ElytraBehavior.class, boolean.class);
        constructor.setAccessible(true);
        final Method solve = ElytraBehavior.class.getDeclaredMethod("solvePitch", type, Vec3.class, int.class, int.class, int.class, boolean.class, boolean.class);
        solve.setAccessible(true);
        int lit = 0;
        for (double away = 0.5; away < 6; away += 0.25) {
            for (double above = 0.5; above < 2; above += 0.1) {
                final Vec3 pos = new Vec3(WALL - 0.3 - away, GROUND + above, 8.5);
                final Vec3 motion = new Vec3(0.05, -0.45, 0);
                put(pos, motion);
                final Vec3 goal = new Vec3(WALL - 0.5, GROUND + 4, 8.5);
                assertTrue(terrain.tryAcquireReadLock());
                final Object solved;
                try {
                    solved = solve.invoke(flight, constructor.newInstance(flight, false), goal, 2, -1, 0, false, false);
                } finally {
                    terrain.releaseReadLock();
                }
                if (solved == null || !(Boolean) field(solved, "forceUseFirework")) {
                    continue;
                }
                lit++;
                final Rotation rotation = new Rotation(-90, (Float) field(solved, "pitch"));
                assertFalse("lit " + away + " from the wall, looking " + rotation, ElytraBehavior.fireworkHitsWall(game.player.getBoundingBox(), motion, motion, rotation, 0, (x, y, z) -> x < WALL));
            }
        }
        assertTrue("it lights some", lit > 0);
    }

    private static Object field(final Object object, final String name) throws Exception {
        final Field field = object.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(object);
    }

    private int minimumBoostTicks() {
        return (Integer) TestBaritone.get(ElytraBehavior.class, flight, "minimumBoostTicks");
    }

    /**
     * It was forgotten in the tick after the firework was used, when that hadn't come yet. Then nobody knew how long it
     * burns, and every tick was planned as if it were the last one
     */
    @Test
    public void knowsHowLongAFireworkBurnsThatComesLate() {
        TestBaritone.set(ElytraBehavior.class, flight, "minimumBoostTicks", 20);
        TestBaritone.set(ElytraBehavior.class, flight, "unansweredFireworkTicks", 40);
        for (int tick = 0; tick < 5; tick++) {
            flight.onTick();
        }
        assertEquals(20, minimumBoostTicks());
        game.lightFirework();
        flight.onTick();
        assertEquals(20, minimumBoostTicks());
        game.firework = null;
        flight.onTick();
        assertEquals("burnt out", 0, minimumBoostTicks());
    }

    @Test
    public void forgetsAFireworkThatNeverComes() {
        TestBaritone.set(ElytraBehavior.class, flight, "minimumBoostTicks", 20);
        TestBaritone.set(ElytraBehavior.class, flight, "unansweredFireworkTicks", 40);
        flight.onReceivePacket(new PacketEvent(null, EventState.PRE, new ClientboundBlockChangedAckPacket(1)));
        flight.onTick();
        assertEquals(0, minimumBoostTicks());
    }
}
