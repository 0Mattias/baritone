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

package baritone.pathing.calc;

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.TestWorld;
import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.movement.MovementStatus;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.input.Input;
import baritone.behavior.Behavior;
import baritone.behavior.PathingBehavior;
import baritone.pathing.movement.CalculationContext;
import baritone.pathing.movement.MadeUpWorld;
import baritone.pathing.movement.Movement;
import baritone.pathing.movement.MovementState;
import baritone.utils.ToolSet;
import baritone.utils.pathing.Favoring;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

/**
 * Right against a pane the search begins in the block beside the one that his feet are in. The first step has to know that
 */
public class BesidePaneStepTest {

    static {
        TestSettings.get();
    }

    private static final BlockState PANE = Blocks.GLASS_PANE.defaultBlockState().setValue(IronBarsBlock.EAST, true).setValue(IronBarsBlock.WEST, true);

    static final class Fast extends ToolSet {

        Fast() {
            super(null);
        }

        @Override
        public double getStrVsBlock(final BlockState state) {
            return 1 / 20D;
        }
    }

    // What the first step of the way to there does in its first tick, right against the pane, on its north side
    private static MovementStatus firstStep(final Goal goal) {
        final TestWorld game = new TestWorld();
        final MadeUpWorld known = new MadeUpWorld();
        for (int x = -40; x < 50; x++) {
            for (int z = -40; z < 50; z++) {
                for (int y = 50; y <= 60; y++) {
                    known.with(x, y, z, Blocks.STONE.defaultBlockState());
                    if (x >= 0 && x < 16 && z >= 0 && z < 16) {
                        game.set(x, y, z, Blocks.STONE.defaultBlockState());
                    }
                }
            }
        }
        for (int y = 61; y <= 62; y++) {
            known.with(5, y, 5, PANE);
            game.set(5, y, 5, PANE);
        }
        game.standAt(5.5, 61, 5.1);
        TestBaritone.set(Entity.class, game.player(), "onGround", true);
        TestBaritone.set(Entity.class, game.player(), "blockPosition", new BlockPos(5, 61, 5));
        final Baritone baritone = TestBaritone.with(game);
        baritone.bsi = known;
        final PathingBehavior pathing = baritone.getPathingBehavior();
        TestBaritone.set(Behavior.class, pathing, "ctx", game);
        final boolean potions = Baritone.settings().considerPotionEffects.value;
        Baritone.settings().considerPotionEffects.value = false;
        final CalculationContext context;
        try {
            context = new CalculationContext(baritone, true, null, null, known, new Fast(), true, false, true, 0, 0) {};
        } finally {
            Baritone.settings().considerPotionEffects.value = potions;
        }
        BetterBlockPos start = pathing.pathStart();
        try { // as PathingBehavior.onTick does, before the mend it begins where his feet are
            start = (BetterBlockPos) FirstSteps.class.getMethod("beside", baritone.api.utils.IPlayerContext.class, BetterBlockPos.class).invoke(null, game, start);
        } catch (final ReflectiveOperationException before) {
            // begins at pathStart
        }
        final AStarPathFinder finder = new AStarPathFinder(game.playerFeet(), start.x, start.y, start.z, goal, new Favoring((IPath) null, context), context);
        finder.setBlockedAtStart(FirstSteps.blocked(game, start));
        final IPath path = finder.calculate(5000, 5000).getPath().orElseThrow();
        final Movement first = (Movement) path.movements().get(0);
        final MovementState state = first.updateState(new MovementState().setStatus(MovementStatus.WAITING));
        System.out.println("RES: " + goal + " from " + start + " feet " + game.playerFeet() + ": " + first.getClass().getSimpleName() + " " + first.getSrc() + "->" + first.getDest() + " " + state.getStatus() + " " + state.getInputStates());
        return state.getStatus();
    }

    /** He gives up the path in its first tick, looks for the same one again, and so on for ever */
    @Test
    public void setsOutAcross() {
        assertNotEquals(MovementStatus.UNREACHABLE, firstStep(new GoalBlock(1, 61, 0)));
        assertNotEquals(MovementStatus.UNREACHABLE, firstStep(new GoalBlock(9, 61, 0)));
    }

    @Test
    public void setsOutDown() {
        assertNotEquals(MovementStatus.UNREACHABLE, firstStep(new GoalBlock(5, 55, 4)));
    }

    @Test
    public void setsOutStraight() {
        assertNotEquals(MovementStatus.UNREACHABLE, firstStep(new GoalBlock(5, 61, 0)));
        assertNotEquals(MovementStatus.UNREACHABLE, firstStep(new GoalBlock(5, 61, 4)));
        assertNotEquals(MovementStatus.UNREACHABLE, firstStep(new GoalBlock(0, 61, 4)));
        assertNotEquals(MovementStatus.UNREACHABLE, firstStep(new GoalBlock(5, 61, 9)));
    }
}
