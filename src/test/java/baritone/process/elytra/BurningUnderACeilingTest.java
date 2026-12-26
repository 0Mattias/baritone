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
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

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
