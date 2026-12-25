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

package baritone.command.defaults;

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.Settings;
import baritone.api.command.exception.CommandException;
import baritone.api.command.exception.CommandInvalidStateException;
import baritone.api.event.events.WorldEvent;
import baritone.api.event.events.type.EventState;
import baritone.api.schematic.ISchematic;
import baritone.api.utils.BetterBlockPos;
import baritone.command.argument.ArgConsumer;
import baritone.command.argument.CommandArguments;
import baritone.process.BuilderProcess;
import baritone.utils.schematic.StaticSchematic;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

/**
 * The settings that turn, mirror and move schematics are for schematics. What is selected stays where it is.
 */
public class SelInPlaceTest {

    private static final int X = 100;
    private static final int Y = 64;
    private static final int Z = -200;

    private Settings settings;
    private Consumer<Component> logger;
    private Baritone baritone;
    private BuilderProcess builder;
    private SelCommand sel;

    @Before
    public void setUp() {
        settings = TestSettings.get();
        // chat goes through Minecraft.execute, which does it right away on the thread of the game
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", Thread.currentThread());
        logger = settings.logger.value;
        settings.logger.value = message -> {};
        baritone = TestBaritone.with(TestBaritone.context((proxy, method, args) -> {
            if (method.getName().equals("viewerPos")) {
                return new BetterBlockPos(X, Y, Z);
            }
            throw new UnsupportedOperationException(method.getName());
        }));
        builder = baritone.getBuilderProcess();
        sel = new SelCommand(baritone);
    }

    @After
    public void restore() {
        turn(Rotation.NONE, Mirror.NONE, 0);
        settings.logger.value = logger;
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", null);
    }

    private void turn(Rotation rotation, Mirror mirror, int orientation) {
        settings.buildSchematicRotation.value = rotation;
        settings.buildSchematicMirror.value = mirror;
        settings.schematicOrientationX.value = (orientation & 1) != 0;
        settings.schematicOrientationY.value = (orientation & 2) != 0;
        settings.schematicOrientationZ.value = (orientation & 4) != 0;
    }

    private interface Command {

        void run() throws CommandException;
    }

    private Command sel(String args) {
        return () -> sel.execute("sel", new ArgConsumer(null, CommandArguments.from(args)));
    }

    // every place that the builder cares about after that command, and what it wants there
    private Map<BetterBlockPos, Block> wanted(Command command) throws CommandException {
        command.run();
        ISchematic schematic = (ISchematic) TestBaritone.get(BuilderProcess.class, builder, "schematic");
        Vec3i origin = (Vec3i) TestBaritone.get(BuilderProcess.class, builder, "origin");
        Map<BetterBlockPos, Block> wanted = new HashMap<>();
        for (int x = X - 20; x <= X + 20; x++) {
            for (int y = Y - 10; y <= Y + 10; y++) {
                for (int z = Z - 20; z <= Z + 20; z++) {
                    if (schematic.inSchematic(x - origin.getX(), y - origin.getY(), z - origin.getZ(), null)) {
                        wanted.put(new BetterBlockPos(x, y, z), schematic.desiredState(x - origin.getX(), y - origin.getY(), z - origin.getZ(), null, Collections.emptyList()).getBlock());
                    }
                }
            }
        }
        return wanted;
    }

    private void staysWhereItIs(int blocks, Command command) throws CommandException {
        Map<BetterBlockPos, Block> expected = wanted(command);
        assertEquals(blocks, expected.size());
        for (Rotation rotation : Rotation.values()) {
            for (Mirror mirror : Mirror.values()) {
                for (int orientation = 0; orientation < 8; orientation++) {
                    turn(rotation, mirror, orientation);
                    assertEquals(rotation + " " + mirror + " " + orientation, expected, wanted(command));
                }
            }
        }
    }

    @Test
    public void aSelectionStaysWhereItIs() throws CommandException {
        baritone.getSelectionManager().addSelection(new BetterBlockPos(X, Y, Z), new BetterBlockPos(X + 4, Y + 1, Z + 2));
        baritone.getSelectionManager().addSelection(new BetterBlockPos(X + 6, Y + 2, Z + 1), new BetterBlockPos(X + 6, Y + 2, Z + 1));
        // only air, because for anything else it would look up what that drops, which takes a game
        staysWhereItIs(5 * 2 * 3 + 1, sel("cleararea"));
        staysWhereItIs(5 * 2 * 3 + 1, sel("set air"));
        staysWhereItIs(5 * 2 * 3 + 1, sel("replace cave_air air"));
        staysWhereItIs((5 * 3 - 3) * 2 + 1, sel("walls air"));
    }

    @Test
    public void aTunnelStaysWhereItIs() throws CommandException {
        staysWhereItIs(3 * 2 * 9, () -> builder.clearArea(new BlockPos(X + 1, Y, Z), new BlockPos(X - 1, Y + 1, Z - 8)));
    }

    @Test
    public void bothCornersAreInTheSameWorld() throws CommandException {
        sel("pos1").run();
        baritone.getGameEventHandler().onWorldEvent(new WorldEvent(null, EventState.PRE));
        assertThrows(CommandInvalidStateException.class, () -> sel("pos2").run());
        assertEquals(0, baritone.getSelectionManager().getSelections().length);
    }

    @Test
    public void aCopyIsTurned() throws CommandException {
        BlockState[][][] row = new BlockState[3][1][1];
        row[0][0][0] = Blocks.GOLD_BLOCK.defaultBlockState();
        row[1][0][0] = row[2][0][0] = Blocks.GLASS.defaultBlockState();
        TestBaritone.set(SelCommand.class, sel, "clipboard", new StaticSchematic(row));
        TestBaritone.set(SelCommand.class, sel, "clipboardOffset", new Vec3i(0, 0, 0));

        Map<BetterBlockPos, Block> expected = new HashMap<>();
        expected.put(new BetterBlockPos(X, Y, Z), Blocks.GOLD_BLOCK);
        expected.put(new BetterBlockPos(X, Y, Z + 1), Blocks.GLASS);
        expected.put(new BetterBlockPos(X, Y, Z + 2), Blocks.GLASS);
        turn(Rotation.CLOCKWISE_90, Mirror.NONE, 0);
        assertEquals(expected, wanted(sel("paste")));

        expected.clear();
        expected.put(new BetterBlockPos(X - 2, Y, Z), Blocks.GOLD_BLOCK);
        expected.put(new BetterBlockPos(X - 1, Y, Z), Blocks.GLASS);
        expected.put(new BetterBlockPos(X, Y, Z), Blocks.GLASS);
        turn(Rotation.NONE, Mirror.NONE, 1);
        assertEquals(expected, wanted(sel("paste")));
    }
}
