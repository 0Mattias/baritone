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
import baritone.api.utils.BetterBlockPos;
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
import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertTrue;

/**
 * A corridor with a bend in it. In the bend the flight can lose sight of the way on, and the only point left to aim at is
 * right before the wall. The way that it found a tick before is still there.
 */
public class LastPlanTest {

    private static final int FLOOR = 60;
    private static final int CEILING = 76;
    private static final int WALL = 70; // where the corridor along x ends. it goes on along z
    private static final int WIDTH = 16;

    private ElytraTestGame game;
    private NetherPathfinderContext terrain;
    private ElytraBehavior flight;

    private static boolean isRock(final int x, final int y, final int z) {
        return y < FLOOR || y >= CEILING || x >= WALL || z < 0 || z >= WIDTH && x < WALL - WIDTH;
    }

    @Before
    public void setUp() throws Exception {
        game = new ElytraTestGame(Level.NETHER, BuiltinDimensionTypes.NETHER);
        final ElytraProcess process = (ElytraProcess) ElytraProcess.create(game.baritone);
        process.state = ElytraProcess.State.FLYING;
        terrain = new NetherPathfinderContext(1, null, game.world());
        flight = new ElytraBehavior(game.baritone, process, terrain, new BlockPos(WALL - 8, 68, 120), false);
        for (int x = -2; x < 6; x++) {
            for (int z = -2; z < 9; z++) {
                final Chunk chunk = new Chunk();
                for (int i = 0; i < 16 * 16 * 128; i++) {
                    chunk.setBlock(i & 15, i >> 8, i >> 4 & 15, isRock(x * 16 + (i & 15), i >> 8, z * 16 + (i >> 4 & 15)));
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

    private void setPath(final BetterBlockPos... path) {
        flight.pathManager.setLastPath(Arrays.asList(path));
    }

    /** How fast it is when it meets a wall, 0 if it never does */
    private double fly(final double speed, final int blindFrom) throws Exception {
        TestBaritone.set(ElytraBehavior.class, flight, "plan", Collections.emptyList());
        Vec3 pos = new Vec3(20, 68, 8);
        Vec3 motion = new Vec3(speed, -0.1, 0);
        Rotation rotation = new Rotation(-90, 0);
        setPath(new BetterBlockPos(20, 68, 8), new BetterBlockPos(40, 68, 8), new BetterBlockPos(WALL - 8, 68, 8), new BetterBlockPos(WALL - 8, 68, 24), new BetterBlockPos(WALL - 8, 68, 60), new BetterBlockPos(WALL - 8, 68, 110));
        boolean blind = false;
        for (int tick = 0; tick < 45; tick++) {
            put(pos, motion);
            if (!blind && pos.x > blindFrom) {
                blind = true;
                setPath(new BetterBlockPos(WALL - 2, 68, 8), new BetterBlockPos(WALL - 8, 68, 60), new BetterBlockPos(WALL - 8, 68, 110));
            }
            flight.pathManager.updatePlayerNear();
            final Object solution = solve();
            if (solution != null) {
                final Field field = solution.getClass().getField("rotation");
                field.setAccessible(true);
                rotation = (Rotation) field.get(solution);
                final Field plan = solution.getClass().getField("plan");
                plan.setAccessible(true);
                TestBaritone.set(ElytraBehavior.class, flight, "plan", plan.get(solution));
            }
            motion = ElytraBehavior.step(motion, RotationUtils.calcLookDirectionFromRotation(rotation), rotation.getPitch());
            final Vec3 next = pos.add(motion);
            for (int side = 0; side < 4; side++) {
                if (isRock((int) Math.floor(next.x + (side & 1) * 0.6 - 0.3), 68, (int) Math.floor(next.z + (side >> 1) * 0.6 - 0.3))) {
                    return Math.hypot(motion.x, motion.z);
                }
            }
            pos = next;
            if (pos.y < FLOOR || pos.y + 0.6 > CEILING) {
                pos = new Vec3(pos.x, pos.y < FLOOR ? FLOOR : CEILING - 0.6, pos.z);
                motion = new Vec3(motion.x, 0, motion.z);
            }
        }
        return 0;
    }

    @Test
    public void keepsToTheWayThatItFound() throws Exception {
        int hurt = 0;
        final StringBuilder said = new StringBuilder();
        for (double speed = 1.4; speed < 2; speed += 0.2) {
            for (int from = 42; from <= 58; from += 4) {
                final double hit = fly(speed, from);
                said.append(String.format(" %.1f/%d:%.1f", speed, from, hit));
                if (hit > 0.3) {
                    hurt++;
                }
            }
        }
        assertTrue(hurt + " of 15 were hurt" + said, hurt == 0);
    }
}
