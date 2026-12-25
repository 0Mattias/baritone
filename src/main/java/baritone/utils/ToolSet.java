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

package baritone.utils;

import baritone.Baritone;
import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.process.MineProcess;
import it.unimi.dsi.fastutil.objects.Object2DoubleOpenHashMap;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.Tool;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.item.enchantment.effects.EnchantmentAttributeEffect;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.function.ToDoubleFunction;

/**
 * A cached list of the best tools on the hotbar for any block
 *
 * @author Avery, Brady, leijurv
 */
public class ToolSet {

    /**
     * A cache mapping a {@link Block} to how long it will take to break
     * with this toolset, given the optimum tool is used.
     */
    private final Object2DoubleOpenHashMap<Block> breakStrengthCache;

    /**
     * My buddy leijurv owned me so we have this to not create a new lambda instance.
     */
    private final ToDoubleFunction<Block> backendCalculation;

    private final LocalPlayer player;

    public ToolSet(LocalPlayer player) {
        breakStrengthCache = new Object2DoubleOpenHashMap<>();
        this.player = player;

        if (Baritone.settings().considerPotionEffects.value) {
            double amplifier = potionAmplifier();
            backendCalculation = b -> amplifier * this.getBestDestructionTime(b);
        } else {
            backendCalculation = this::getBestDestructionTime;
        }
    }

    /**
     * Using the best tool on the hotbar, how fast we can mine this block
     *
     * @param state the blockstate to be mined
     * @return the speed of how fast we'll mine it. 1/(time in ticks)
     */
    public double getStrVsBlock(BlockState state) {
        return breakStrengthCache.computeIfAbsent(state.getBlock(), backendCalculation);
    }

    /**
     * Evaluate the material cost of a possible tool.
     * If all else is equal, we want to prefer the tool with the lowest material cost.
     * i.e. we want to prefer a wooden pickaxe over a stone pickaxe, if all else is equal.
     * And something that doesn't wear out at all over any of them.
     * @param itemStack a possibly empty ItemStack
     * @return how long it lasts, which goes up with the material, or -1 if it doesn't wear out
     */
    static int getMaterialCost(ItemStack itemStack) {
        // not the *_TOOL_MATERIALS item tags: those are what a tool is made and repaired with, planks and diamonds. no
        // tool is in them, so every one of them used to tie, and the first one on the hotbar won
        return itemStack.isDamageableItem() ? itemStack.getMaxDamage() : -1;
    }

    /**
     * The same, with every weapon after everything else. A sword, a trident and a mace wear out twice as fast from a block
     * as what is made for it, and it's what the player fights with
     */
    private static long getCost(ItemStack itemStack, Block b) {
        int cost = getMaterialCost(itemStack);
        Tool tool = itemStack.get(DataComponents.TOOL);
        if (cost < 0 || tool == null || tool.damagePerBlock() <= 1) {
            return cost;
        }
        // a sword breaks these at once, but not because it's any faster at them, so calculateSpeedVsBlock doesn't know
        if ((b == Blocks.BAMBOO || b == Blocks.BAMBOO_SAPLING) && itemStack.is(ItemTags.SWORDS)) {
            return cost;
        }
        return cost + (long) Integer.MAX_VALUE;
    }

    /**
     * Whether it is so worn out that itemSaver keeps it
     */
    public static boolean isSaved(ItemStack stack) {
        return Baritone.settings().itemSaver.value && stack.getDamageValue() + Baritone.settings().itemSaverThreshold.value >= stack.getMaxDamage() && stack.getMaxDamage() > 1;
    }

    /**
     * In creative, a sword, a trident and a mace don't break anything, however long we click
     */
    private static boolean isForFighting(ItemStack stack) {
        Tool tool = stack.get(DataComponents.TOOL);
        return tool != null && !tool.canDestroyBlocksInCreative();
    }

    public boolean hasSilkTouch(ItemStack stack) {
        ItemEnchantments enchantments = stack.getEnchantments();
        for (Holder<Enchantment> enchant : enchantments.keySet()) {
            // silk touch enchantment is still special cased as affecting block drops
            // not possible to add custom attribute via datapack
            if (enchant.is(Enchantments.SILK_TOUCH) && enchantments.getLevel(enchant) > 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * Calculate which tool on the hotbar is best for mining, depending on an override setting,
     * related to auto tool movement cost, it will either return current selected slot, or the best slot.
     *
     * @param b the blockstate to be mined
     * @return An int containing the index in the tools array that worked best
     */

    public int getBestSlot(Block b, boolean preferSilkTouch) {
        return getBestSlot(b, preferSilkTouch, false);
    }

    public int getBestSlot(Block b, boolean preferSilkTouch, boolean pathingCalculation) {
        return getBestSlot(b, preferSilkTouch, pathingCalculation, b.defaultBlockState().requiresCorrectToolForDrops() && isMined(b));
    }

    /**
     * Whether #mine is after this block. Then it's not only about getting it out of the way
     */
    private boolean isMined(Block b) {
        IBaritone baritone = BaritoneAPI.getProvider().getBaritoneForPlayer(player);
        return baritone != null && ((MineProcess) baritone.getMineProcess()).isMining(b);
    }

    /**
     * @param forDrops Whether a tool that the block drops something for goes before a faster one
     */
    int getBestSlot(Block b, boolean preferSilkTouch, boolean pathingCalculation, boolean forDrops) {

        /*
        If we actually want know what efficiency our held item has instead of the best one
        possible, this lets us make pathing depend on the actual tool to be used (if auto tool is disabled)
        */
        if (!Baritone.settings().autoTool.value && pathingCalculation) {
            return player.getInventory().getSelectedSlot();
        }

        int best = 0;
        double highestSpeed = Double.NEGATIVE_INFINITY;
        long lowestCost = Integer.MIN_VALUE;
        boolean bestSilkTouch = false;
        boolean bestDrops = false;
        BlockState blockState = b.defaultBlockState();
        for (int i = 0; i < 9; i++) {
            ItemStack itemStack = player.getInventory().getItem(i);
            if (!Baritone.settings().useSwordToMine.value && itemStack.is(ItemTags.SWORDS)) {
                continue;
            }

            if (itemStack.has(DataComponents.PIERCING_WEAPON)) {
                continue; // a spear breaks nothing
            }

            if (isSaved(itemStack)) {
                continue;
            }
            if (isForFighting(itemStack) && player.getAbilities().instabuild) {
                continue;
            }
            double speed = calculateSpeedVsBlock(itemStack, blockState);
            boolean silkTouch = hasSilkTouch(itemStack);
            boolean drops = !forDrops || itemStack.isCorrectToolForDrops(blockState);
            if (bestDrops && !drops) {
                continue;
            }
            if (speed > highestSpeed || (drops && !bestDrops)) {
                bestDrops = drops;
                highestSpeed = speed;
                best = i;
                lowestCost = getCost(itemStack, b);
                bestSilkTouch = silkTouch;
            } else if (speed == highestSpeed) {
                long cost = getCost(itemStack, b);
                // everything is as fast at a block that breaks at once, and those don't wear out a hoe or a pickaxe.
                // so there the first slot stays the best one, which may have fortune, or be the shears for short grass
                boolean breaksAtOnce = speed == Double.POSITIVE_INFINITY;
                if ((!breaksAtOnce && cost < lowestCost && (silkTouch || !bestSilkTouch)) ||
                        (preferSilkTouch && !bestSilkTouch && silkTouch)) {
                    highestSpeed = speed;
                    best = i;
                    lowestCost = cost;
                    bestSilkTouch = silkTouch;
                }
            }
        }
        return best;
    }

    /**
     * Calculate how effectively a block can be destroyed
     *
     * @param b the blockstate to be mined
     * @return A double containing the destruction ticks with the best tool
     */
    private double getBestDestructionTime(Block b) {
        ItemStack stack = player.getInventory().getItem(getBestSlot(b, false, true));
        return calculateSpeedVsBlock(stack, b.defaultBlockState()) * avoidanceMultiplier(b);
    }

    private double avoidanceMultiplier(Block b) {
        return Baritone.settings().blocksToAvoidBreaking.value.contains(b) ? Baritone.settings().avoidBreakingMultiplier.value : 1;
    }

    /**
     * Calculates how long would it take to mine the specified block given the best tool
     * in this toolset is used. A negative value is returned if the specified block is unbreakable.
     *
     * @param item  the item to mine it with
     * @param state the blockstate to be mined
     * @return how long it would take in ticks
     */
    public static double calculateSpeedVsBlock(ItemStack item, BlockState state) {
        float hardness;
        try {
            hardness = state.getDestroySpeed(null, null);
        } catch (NullPointerException npe) {
            // can't easily determine the hardness so treat it as unbreakable
            return -1;
        }
        if (hardness < 0) {
            return -1;
        }

        float speed = item.getDestroySpeed(state);
        if (speed > 1) {
            final ItemEnchantments itemEnchantments = item.getEnchantments();
            OUTER: for (Holder<Enchantment> enchant : itemEnchantments.keySet()) {
                List<EnchantmentAttributeEffect> effects = enchant.value().getEffects(EnchantmentEffectComponents.ATTRIBUTES);
                for (EnchantmentAttributeEffect e : effects) {
                    if (e.attribute().is(Attributes.MINING_EFFICIENCY.unwrapKey().get())) {
                        speed += e.amount().calculate(itemEnchantments.getLevel(enchant));
                        break OUTER;
                    }
                }
            }
        }

        speed /= hardness;
        if (!state.requiresCorrectToolForDrops() || (!item.isEmpty() && item.isCorrectToolForDrops(state))) {
            return speed / 30;
        } else {
            return speed / 100;
        }
    }

    /**
     * Calculates any modifier to breaking time based on status effects.
     *
     * @return a double to scale block breaking speed.
     */
    private double potionAmplifier() {
        double speed = 1;
        if (player.hasEffect(MobEffects.HASTE)) {
            speed *= 1 + (player.getEffect(MobEffects.HASTE).getAmplifier() + 1) * 0.2;
        }
        if (player.hasEffect(MobEffects.MINING_FATIGUE)) {
            switch (player.getEffect(MobEffects.MINING_FATIGUE).getAmplifier()) {
                case 0:
                    speed *= 0.3;
                    break;
                case 1:
                    speed *= 0.09;
                    break;
                case 2:
                    speed *= 0.0027; // you might think that 0.09*0.3 = 0.027 so that should be next, that would make too much sense. it's 0.0027.
                    break;
                default:
                    speed *= 0.00081;
                    break;
            }
        }
        return speed;
    }
}
