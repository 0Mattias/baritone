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
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.utils.BaritoneProcessHelper;
import java.util.Set;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * A bot of a swarm that works on foot eats in between when it has something with it. Four of them built a keep in a normal
 * world, and after six minutes one was down to ten health and didn't heal any more: every jump down costs a little, and
 * nobody had told it to eat.
 */
public final class MealProcess extends BaritoneProcessHelper {

    private static final PathingCommand STAY = new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
    private static final PathingCommand GO_ON = new PathingCommand(null, PathingCommandType.DEFER);

    private static final int HUNGRY = 14; // nothing of a loaf is wasted from here on
    private static final int HEALS = 18; // with less than that nobody gets any health back
    private static final float HURT = 6;
    private static final int MEAL_TICKS = 100; // a lot longer than any takes
    private static final int ANSWER_TICKS = 10;
    private static final int AGAIN_TICKS = 600; // when it didn't work, like on a server that doesn't let anybody eat

    /**
     * What makes ill or carries off, and what is worth more than a meal
     */
    private static final Set<Item> NOT_THOSE = Set.of(Items.ROTTEN_FLESH, Items.SPIDER_EYE, Items.POISONOUS_POTATO, Items.PUFFERFISH, Items.CHICKEN, Items.CHORUS_FRUIT,
            Items.SUSPICIOUS_STEW, Items.GOLDEN_APPLE, Items.ENCHANTED_GOLDEN_APPLE);

    private boolean holdsKey;
    private int since; // ticks
    private long ateAt = -1;
    private int waits;

    public MealProcess(final Baritone baritone) {
        super(baritone);
    }

    @Override
    public boolean isActive() {
        if (ctx.player() == null || ctx.world() == null) {
            this.holdsKey = false;
            return false;
        }
        return this.holdsKey || this.wants();
    }

    private boolean wants() {
        final LocalPlayer player = ctx.player();
        return baritone.getSwarmProcess() != null && baritone.getSwarmProcess().isWorkingOnFoot() && player.containerMenu == player.inventoryMenu && !player.getAbilities().instabuild
                && !this.isTooSoon() && isHungry(player.getFoodData().getFoodLevel(), player.getHealth(), player.getMaxHealth())
                && baritone.getInventoryBehavior().throwaway(false, MealProcess::isMeal);
    }

    private boolean isTooSoon() {
        final long now = ctx.world().getGameTime();
        return this.ateAt >= 0 && now >= this.ateAt && now < this.ateAt + this.waits;
    }

    private void waits(final int ticks) {
        this.ateAt = ctx.world().getGameTime();
        this.waits = ticks;
    }

    static boolean isHungry(final int food, final float health, final float most) {
        return food <= HUNGRY || food < HEALS && health <= most - HURT;
    }

    static boolean isMeal(final ItemStack stack) {
        return !stack.isEmpty() && stack.has(DataComponents.FOOD) && !NOT_THOSE.contains(stack.getItem());
    }

    @Override
    public PathingCommand onTick(final boolean calcFailed, final boolean isSafeToCancel) {
        final LocalPlayer player = ctx.player();
        if (this.holdsKey) {
            if (player.isUsingItem() && ++this.since <= MEAL_TICKS) {
                ctx.minecraft().options.keyUse.setDown(true); // the game stops as soon as nobody holds that down
                return STAY;
            }
            this.letGo();
            this.waits(this.since > MEAL_TICKS ? AGAIN_TICKS : ANSWER_TICKS); // how much it has had comes from the server
            return GO_ON;
        }
        if (!isSafeToCancel || !player.onGround() || !this.wants()) {
            return GO_ON;
        }
        if (!baritone.getInventoryBehavior().throwaway(true, MealProcess::isMeal) || !isMeal(player.getMainHandItem())) {
            return STAY; // on its way to the hotbar
        }
        final FoodProperties food = player.getMainHandItem().get(DataComponents.FOOD);
        if (food == null || !player.canEat(food.canAlwaysEat())) {
            return GO_ON;
        }
        ctx.playerController().processRightClick(player, ctx.world(), InteractionHand.MAIN_HAND);
        if (!player.isUsingItem()) {
            this.waits(AGAIN_TICKS);
            return GO_ON;
        }
        this.holdsKey = true;
        this.since = 0;
        ctx.minecraft().options.keyUse.setDown(true);
        return STAY;
    }

    private void letGo() {
        if (this.holdsKey) {
            this.holdsKey = false;
            ctx.minecraft().options.keyUse.setDown(false);
        }
    }

    @Override
    public void onLostControl() {
        if (ctx.player() == null) {
            this.holdsKey = false;
        }
        this.letGo();
    }

    @Override
    public boolean isTemporary() {
        return true;
    }

    @Override
    public double priority() {
        return 5.05; // over whatever it's doing, and below what moves things in the bag
    }

    @Override
    public String displayName0() {
        return "Eating";
    }
}
