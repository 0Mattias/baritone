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
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalComposite;
import baritone.api.pathing.goals.GoalNear;
import baritone.api.pathing.goals.GoalXZ;
import baritone.api.process.IFollowProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.BetterBlockPos;
import baritone.utils.BaritoneProcessHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Follow an entity
 *
 * @author leijurv
 */
public final class FollowProcess extends BaritoneProcessHelper implements IFollowProcess {

    private Predicate<Entity> filter;
    private List<Entity> cache;
    private boolean into; // walk straight into the target, regardless of settings
    private final DroppedItems drops = new DroppedItems(); // for the same case, where the targets are items
    // where they lay when the first search since the last failed one can have started, by entity id. null before that
    private Map<Integer, BlockPos> lookedFor;

    public FollowProcess(Baritone baritone) {
        super(baritone);
    }

    @Override
    public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
        scanWorld();
        if (into) {
            if (calcFailed) {
                // behind bars or across lava. one after the other, as the search may only not have got to the others
                cache.stream().filter(this::wasLookedFor).min(Comparator.comparingDouble(entity -> entity.distanceToSqr(ctx.player()))).ifPresent(closest -> {
                    logDirect("No way to " + ((ItemEntity) closest).getItem().getHoverName().getString() + ", leaving it there");
                    drops.giveUp(closest.getId());
                    cache.remove(closest);
                });
                lookedFor = null;
            }
            checkItemsWeStandOn();
            if (cache.isEmpty()) {
                return null; // that was the last one. isActive leaves out what we gave up, and sees what drops later
            }
            if (lookedFor == null) {
                lookedFor = cache.stream().collect(Collectors.toMap(Entity::getId, this::whereItLies, (a, b) -> a));
            }
        }
        Goal goal = new GoalComposite(cache.stream().map(this::towards).toArray(Goal[]::new));
        return new PathingCommand(goal, PathingCommandType.REVALIDATE_GOAL_AND_PATH);
    }

    /**
     * A search takes up to two seconds to fail. What fell down since it started, or was still in the air then, can well
     * be reached. The next search tells
     */
    private boolean wasLookedFor(Entity entity) {
        return lookedFor != null && whereItLies(entity).equals(lookedFor.get(entity.getId()));
    }

    private BlockPos whereItLies(Entity entity) {
        return DroppedItems.whereItLies(ctx.world(), entity.position());
    }

    /**
     * Standing on it is where the way to an item ends. When it stays there, there's no use in waiting for it
     */
    private void checkItemsWeStandOn() {
        for (Entity entity : new ArrayList<>(cache)) {
            ItemStack stack = ((ItemEntity) entity).getItem();
            if (drops.standsOnFull(entity.getId(), whereItLies(entity), ctx.playerFeet(), ctx.player().getInventory(), stack)) {
                logDirect("No room in the inventory for " + stack.getHoverName().getString() + ", waiting here until there is");
            }
            if (drops.givenUp(entity.getId())) {
                logDirect("I can't pick up " + stack.getHoverName().getString() + ", leaving it there");
                cache.remove(entity);
            }
        }
    }

    private Goal towards(Entity following) {
        BlockPos pos;
        if (Baritone.settings().followOffsetDistance.value == 0 || into) {
            // an item gets walked to where it can be picked up, not dug out from what it lies on
            pos = into ? whereItLies(following) : following.blockPosition();
        } else {
            GoalXZ g = GoalXZ.fromDirection(following.position(), Baritone.settings().followOffsetDirection.value, Baritone.settings().followOffsetDistance.value);
            pos = new BetterBlockPos(g.getX(), following.position().y, g.getZ());
        }
        if (into) {
            return new GoalBlock(pos);
        }
        return new GoalNear(pos, Baritone.settings().followRadius.value);
    }


    private boolean followable(Entity entity) {
        if (entity == null) {
            return false;
        }
        if (!entity.isAlive()) {
            return false;
        }
        if (entity.equals(ctx.player())) {
            return false;
        }
        if (into && drops.givenUp(entity.getId())) {
            return false;
        }
        int maxDist = Baritone.settings().followTargetMaxDistance.value;
        if (maxDist != 0 && entity.distanceToSqr(ctx.player()) > (double) maxDist * maxDist) {
            return false;
        }
        // this used to also check that the entity is in ctx.entitiesStream(), which it is, because that's where
        // scanWorld got it from. for every entity, twice a tick. 2000 mobs in a farm = 8 million equals a tick
        return true;
    }

    private void scanWorld() {
        cache = ctx.entitiesStream()
                .filter(this::followable)
                .filter(this.filter)
                .distinct()
                .collect(Collectors.toList());
    }

    @Override
    public boolean isActive() {
        if (filter == null) {
            return false;
        }
        scanWorld();
        return !cache.isEmpty();
    }

    @Override
    public void onLostControl() {
        filter = null;
        cache = null;
    }

    @Override
    public String displayName0() {
        return "Following " + cache.stream().map(FollowProcess::describe).collect(Collectors.toList());
    }

    /**
     * What to call an entity in chat. The game's own description of one ends in where it is
     */
    public static String describe(Entity entity) {
        return Baritone.settings().censorCoordinates.value ? entity.getName().getString() : entity.toString();
    }

    @Override
    public void follow(Predicate<Entity> filter) {
        baritone.getPathingControlManager().orderGiven(this);
        this.filter = filter;
        this.into = false;
    }

    @Override
    public void pickup(Predicate<ItemStack> filter) {
        baritone.getPathingControlManager().orderGiven(this);
        this.filter = e -> e instanceof ItemEntity && filter.test(((ItemEntity) e).getItem());
        this.into = true;
        this.drops.clear();
        this.lookedFor = null;
    }

    @Override
    public List<Entity> following() {
        return cache;
    }

    @Override
    public Predicate<Entity> currentFilter() {
        return filter;
    }
}
