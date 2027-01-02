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
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

/**
 * At full speed with a firework burning, and for a moment the only point of the path that can be seen is the one that the
 * flight has just passed: the next ones are above the ceiling.
 */
public class TurnAroundTest {

    private static final int GROUND = 40;
    private static final int CEILING = 90;
    private static final Vec3 POS = new Vec3(3.5, 80, 5.5);
    private static final Vec3 MOTION = new Vec3(1.65, 0, 0);

    private ElytraTestGame game;
    private NetherPathfinderContext terrain;
    private ElytraBehavior flight;

    @Before
    public void setUp() throws Exception {
        game = new ElytraTestGame(Level.NETHER, BuiltinDimensionTypes.NETHER);
        final ElytraProcess process = (ElytraProcess) ElytraProcess.create(game.baritone);
        process.state = ElytraProcess.State.FLYING;
        terrain = new NetherPathfinderContext(1, null, game.world());
        flight = new ElytraBehavior(game.baritone, process, terrain, new BlockPos(-68, 92, 8), false);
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

    /** Where it looks next when the last solution went straight on, with a wall across the way at this x */
    private Rotation looks(final int wall) throws Exception {
        for (int x = -6; x < 6; x++) {
            for (int z = -3; z < 4; z++) {
                final Chunk chunk = ElytraTestGame.ground(GROUND);
                for (int i = 0; i < 16 * 16 * 80; i++) {
                    final int y = GROUND + (i >> 8);
                    if (x * 16 + (i & 15) >= wall || y >= CEILING) {
                        chunk.setBlock(i & 15, y, i >> 4 & 15, true);
                    }
                }
                terrain.context.insertChunk(x, z, chunk);
            }
        }
        game.standAt(POS);
        TestBaritone.set(Entity.class, game.player, "deltaMovement", MOTION);
        TestBaritone.set(Entity.class, game.player, "bb", new AABB(POS.x - 0.3, POS.y, POS.z - 0.3, POS.x + 0.3, POS.y + 0.6, POS.z + 0.3));
        game.lightFirework();
        game.firework.tickCount = 5;
        TestBaritone.set(ElytraBehavior.class, flight, "minimumBoostTicks", 20);
        flight.pathManager.setPath(new UnpackedSegment(Stream.of(new BetterBlockPos(0, 80, 8), new BetterBlockPos(-60, 92, 8), new BetterBlockPos(-64, 92, 8), new BetterBlockPos(-68, 92, 8)), true));
        flight.pathManager.updatePlayerNear();
        final List<Rotation> plan = Collections.nCopies(20, new Rotation(-90, 0));
        TestBaritone.set(ElytraBehavior.class, flight, "plan", plan);

        final Class<?> type = Class.forName(ElytraBehavior.class.getName() + "$SolverContext");
        final Constructor<?> constructor = type.getDeclaredConstructor(ElytraBehavior.class, boolean.class);
        constructor.setAccessible(true);
        final Method solve = ElytraBehavior.class.getDeclaredMethod("solveAngles", type);
        solve.setAccessible(true);
        final Object solution = solve.invoke(flight, constructor.newInstance(flight, false));
        assertNotNull(solution);
        final Field rotation = solution.getClass().getField("rotation");
        rotation.setAccessible(true);
        return (Rotation) rotation.get(solution);
    }

    @Test
    public void goesOnAsPlannedRatherThanTurnAroundAtFullSpeed() throws Exception {
        assertEquals(0, new Rotation(-90, 0).subtract(looks(80)).normalize().getYaw(), 15);
    }

    @Test
    public void turnsAroundWhenThePathReallyGoesBack() throws Exception {
        TestBaritone.set(ElytraBehavior.class, flight, "turnPutOff", 5);
        assertEquals(0, new Rotation(45, 0).subtract(looks(80)).normalize().getYaw(), 30);
    }

    @Test
    public void turnsAroundBeforeAWall() throws Exception {
        assertEquals(0, new Rotation(45, 0).subtract(looks(18)).normalize().getYaw(), 30);
    }
}
