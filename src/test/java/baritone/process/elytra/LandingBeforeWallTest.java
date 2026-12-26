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

import static org.junit.Assert.assertTrue;

/**
 * A landing spot with a wall four blocks behind it, and a ceiling close above. The flight reaches it at the speed of
 * a firework that still burns. Being at the spot at that speed isn't arriving: it goes on into the wall.
 */
public class LandingBeforeWallTest {

    private static final int GROUND = 40;
    private static final BlockPos SPOT = new BlockPos(20, 80, 8);
    private static final int WALL = SPOT.getX() + 5;
    private static final int CEILING = SPOT.getY() + 6;

    private ElytraTestGame game;
    private NetherPathfinderContext terrain;
    private ElytraBehavior flight;

    @Before
    public void setUp() throws Exception {
        game = new ElytraTestGame(Level.NETHER, BuiltinDimensionTypes.NETHER);
        final ElytraProcess process = (ElytraProcess) ElytraProcess.create(game.baritone);
        process.state = ElytraProcess.State.LANDING;
        terrain = new NetherPathfinderContext(1, null, game.world());
        flight = new ElytraBehavior(game.baritone, process, terrain, SPOT, false);
        flight.landingMode = true;
        for (int x = -3; x < 4; x++) {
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

    private Object solve() throws Exception {
        final Class<?> type = Class.forName(ElytraBehavior.class.getName() + "$SolverContext");
        final Constructor<?> constructor = type.getDeclaredConstructor(ElytraBehavior.class, boolean.class);
        constructor.setAccessible(true);
        final Method solve = ElytraBehavior.class.getDeclaredMethod("solveAngles", type);
        solve.setAccessible(true);
        assertTrue(terrain.tryAcquireReadLock());
        try {
            return solve.invoke(flight, constructor.newInstance(flight, false));
        } finally {
            terrain.releaseReadLock();
        }
    }

    /** How fast it is when it meets the wall, 0 if it never does */
    private double fly(Vec3 pos, Vec3 motion, int burnt, final int burnsFor) throws Exception {
        if (burnt < burnsFor) {
            game.lightFirework();
            game.firework.tickCount = burnt;
            TestBaritone.set(ElytraBehavior.class, flight, "minimumBoostTicks", 20);
        }
        put(pos, motion);
        game.await(flight.pathManager.pathToDestination());
        Rotation rotation = RotationUtils.calcRotationFromVec3d(Vec3.ZERO, motion, new Rotation(0, 0)); // held while there's no solution
        for (int tick = 0; tick < 100 && pos.y > GROUND + 1; tick++) {
            put(pos, motion);
            flight.pathManager.updatePlayerNear();
            final Object solution = solve();
            if (solution != null) {
                final Field field = solution.getClass().getField("rotation");
                field.setAccessible(true);
                rotation = (Rotation) field.get(solution);
            }
            final Vec3 look = RotationUtils.calcLookDirectionFromRotation(rotation);
            motion = ElytraBehavior.step(motion, look, rotation.getPitch());
            if (pos.x + 0.3 + motion.x > WALL) {
                return motion.x;
            }
            pos = pos.add(motion);
            if (pos.y + 0.6 > CEILING) {
                pos = new Vec3(pos.x, CEILING - 0.6, pos.z);
                motion = new Vec3(motion.x, 0, motion.z);
            }
            if (game.firework != null) {
                motion = ElytraBehavior.boost(motion, look);
                if (++game.firework.tickCount >= burnsFor) {
                    game.firework = null;
                }
            }
        }
        return 0;
    }

    /** How many of the flights hit the wall hard enough to get hurt, with more or less of a firework left */
    private int hurt(final Vec3 from, final Vec3 motion) throws Exception {
        int hurt = 0;
        for (int burnt = 5; burnt <= 25; burnt += 10) {
            if (fly(Vec3.atCenterOf(SPOT).add(from), motion, burnt, 30) > 0.3) {
                hurt++;
            }
        }
        return hurt;
    }

    @Test
    public void doesNotFlyUpIntoTheWallBehind() throws Exception {
        int hurt = 0;
        for (int x = 4; x <= 7; x++) {
            for (int y = 4; y <= 8; y += 2) {
                hurt += hurt(new Vec3(-x, -y, 0), new Vec3(1.19, 1.2, 0));
            }
        }
        assertTrue(hurt + " of 36 were hurt", hurt <= 3); // it was 11 or 12. on a busy computer the next segment comes a tick later, and one more is
    }

    @Test
    public void doesNotFlyIntoItOnTheLevelOrFromAbove() throws Exception {
        int hurt = 0;
        for (final double fall : new double[]{0, 0.3, 0.6, 0.9}) {
            hurt += hurt(new Vec3(-6, fall * 6, 0), new Vec3(1.3, -fall, 0));
        }
        assertTrue(hurt + " of 12 were hurt", hurt <= 1); // it was 6. see above
    }
}
