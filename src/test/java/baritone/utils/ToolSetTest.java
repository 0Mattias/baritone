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

import baritone.TestBaritone;
import baritone.TestSettings;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.Tool;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Method;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Between tools that are as fast as each other at a block, such as a sword and a pickaxe at dirt, the one that costs
 * the least gets used. And anything that isn't worn out by it, such as an empty hand, before all of them. Weapons wear
 * out twice as fast from it, so they come last.
 * <p>
 * Except at blocks that break at once. Nothing is worn out by those, and the first one on the hotbar gets used.
 */
public class ToolSetTest {

    private boolean considerPotionEffects;

    @Before
    public void setUp() {
        considerPotionEffects = TestSettings.get().considerPotionEffects.value;
        TestSettings.get().considerPotionEffects.value = false; // the player here can't have any
    }

    @After
    public void restore() {
        TestSettings.get().considerPotionEffects.value = considerPotionEffects;
    }

    private static int cost(Item item) {
        return ToolSet.getMaterialCost(new ItemStack(item));
    }

    @Test
    public void betterMaterialsCostMore() {
        Item[][] kinds = {
                {Items.WOODEN_PICKAXE, Items.STONE_PICKAXE, Items.IRON_PICKAXE, Items.DIAMOND_PICKAXE, Items.NETHERITE_PICKAXE},
                {Items.WOODEN_SWORD, Items.STONE_SWORD, Items.IRON_SWORD, Items.DIAMOND_SWORD, Items.NETHERITE_SWORD}
        };
        for (Item[] kind : kinds) {
            for (int i = 1; i < kind.length; i++) {
                assertTrue(kind[i - 1] + " and " + kind[i], cost(kind[i - 1]) < cost(kind[i]));
            }
        }
    }

    @Test
    public void whatDoesNotWearOutComesFirst() {
        int hand = ToolSet.getMaterialCost(ItemStack.EMPTY);
        assertTrue(hand < cost(Items.WOODEN_PICKAXE));
        assertTrue(hand < cost(Items.GOLDEN_SHOVEL));
        assertTrue(hand < cost(Items.DIAMOND_SWORD));
        assertTrue(cost(Items.COBBLESTONE) < cost(Items.WOODEN_PICKAXE));
    }

    @Test
    public void whatNobodyWantsBrokenIsAvoided() {
        List<Block> avoided = TestSettings.get().blocksToAvoidBreaking.defaultValue;
        for (Block block : new Block[]{Blocks.CHEST, Blocks.SPAWNER, Blocks.TURTLE_EGG, Blocks.DAYLIGHT_DETECTOR}) {
            assertTrue(block.toString(), avoided.contains(block));
        }
        for (Block block : BuiltInRegistries.BLOCK) {
            assertEquals(block.toString(), block instanceof ShulkerBoxBlock, avoided.contains(block) && block.toString().contains("shulker_box"));
        }
    }

    // below y 0 deepslate and tuff are all that it digs up, and with nothing to place it can't bridge or climb
    @Test
    public void whatIsDugUpFarDownCanBeUsedUp() {
        List<Item> throwaway = TestSettings.get().acceptableThrowawayItems.defaultValue;
        assertTrue(throwaway.contains(Items.COBBLED_DEEPSLATE) && throwaway.contains(Items.TUFF));
        assertTrue("what's used first stays first", throwaway.indexOf(Items.COBBLESTONE) < throwaway.indexOf(Items.COBBLED_DEEPSLATE));
    }

    // the slot that the block is broken with, the first one is 0
    private static int slotFor(Block block, Item... hotbar) {
        return slotFor(false, block, hotbar);
    }

    private static int slotFor(boolean creative, Block block, Item... hotbar) {
        LocalPlayer player = TestBaritone.allocate(LocalPlayer.class);
        TestBaritone.giveInventory(player);
        Abilities abilities = new Abilities();
        abilities.instabuild = creative;
        TestBaritone.set(Player.class, player, "abilities", abilities);
        for (int i = 0; i < hotbar.length; i++) {
            ItemStack stack = new ItemStack(hotbar[i]);
            Tool tool = stack.get(DataComponents.TOOL);
            if (tool != null) {
                // what it is fast at comes from the tags of a world. so all of them are as fast, but wear out like they do
                stack.set(DataComponents.TOOL, new Tool(List.of(), 1, tool.damagePerBlock(), tool.canDestroyBlocksInCreative()));
            }
            player.getInventory().setItem(i, stack);
        }
        return new ToolSet(player).getBestSlot(block, false);
    }

    @Test
    public void theFirstSlotBreaksWhatBreaksAtOnce() {
        // that is where to put a hoe with fortune, or the shears that short grass doesn't drop anything without
        for (Block block : new Block[]{Blocks.CARROTS, Blocks.WHEAT, Blocks.NETHER_WART, Blocks.SHORT_GRASS}) {
            assertEquals(block.toString(), 0, slotFor(block, Items.NETHERITE_HOE, Items.CARROT, Items.BREAD));
            assertEquals(block.toString(), 0, slotFor(block, Items.SHEARS, Items.WOODEN_HOE));
            assertEquals(block.toString(), 0, slotFor(block, Items.CARROT, Items.NETHERITE_HOE));
        }
    }

    @Test
    public void atOtherBlocksTheOneThatCostsTheLeastDoes() {
        assertEquals(1, slotFor(Blocks.DIRT, Items.DIAMOND_SWORD, Items.COBBLESTONE));
        assertEquals("an empty hand", 2, slotFor(Blocks.DIRT, Items.DIAMOND_SWORD, Items.WOODEN_PICKAXE));
        assertEquals(1, slotFor(Blocks.DIRT, Items.DIAMOND_SWORD, Items.WOODEN_PICKAXE, Items.IRON_PICKAXE, Items.STONE_PICKAXE,
                Items.IRON_PICKAXE, Items.IRON_PICKAXE, Items.IRON_PICKAXE, Items.IRON_PICKAXE, Items.IRON_PICKAXE));
    }

    @Test
    public void weaponsAreForWhenThereIsNothingElse() {
        assertEquals("a diamond pickaxe over an iron sword", 0, slotFor(Blocks.DIRT, Items.DIAMOND_PICKAXE, Items.IRON_SWORD, Items.DIAMOND_AXE,
                Items.DIAMOND_PICKAXE, Items.DIAMOND_AXE, Items.DIAMOND_PICKAXE, Items.DIAMOND_AXE, Items.DIAMOND_PICKAXE, Items.DIAMOND_AXE));
        assertEquals("they last as long", 1, slotFor(Blocks.DIRT, Items.DIAMOND_SWORD, Items.DIAMOND_PICKAXE, Items.DIAMOND_AXE,
                Items.DIAMOND_PICKAXE, Items.DIAMOND_AXE, Items.DIAMOND_PICKAXE, Items.DIAMOND_AXE, Items.DIAMOND_PICKAXE, Items.DIAMOND_AXE));
        assertEquals("a trident and a mace are weapons too", 2, slotFor(Blocks.DIRT, Items.TRIDENT, Items.MACE, Items.NETHERITE_PICKAXE,
                Items.TRIDENT, Items.TRIDENT, Items.TRIDENT, Items.TRIDENT, Items.TRIDENT, Items.TRIDENT));
        assertEquals("the cheapest sword", 1, slotFor(Blocks.DIRT, Items.DIAMOND_SWORD, Items.IRON_SWORD, Items.DIAMOND_SWORD,
                Items.DIAMOND_SWORD, Items.DIAMOND_SWORD, Items.DIAMOND_SWORD, Items.DIAMOND_SWORD, Items.DIAMOND_SWORD, Items.DIAMOND_SWORD));
    }

    @Test
    public void aSpearBreaksNothing() {
        assertEquals("at once", 1, slotFor(Blocks.WHEAT, Items.IRON_SPEAR, Items.CARROT));
        assertEquals(1, slotFor(Blocks.DIRT, Items.IRON_SPEAR, Items.DIAMOND_PICKAXE, Items.IRON_SPEAR, Items.IRON_SPEAR,
                Items.IRON_SPEAR, Items.IRON_SPEAR, Items.IRON_SPEAR, Items.IRON_SPEAR, Items.IRON_SPEAR));
    }

    // a world's data pack says which items are swords
    private static void tag(Item item, List<TagKey<Item>> tags) throws ReflectiveOperationException {
        Method bind = Holder.Reference.class.getDeclaredMethod("bindTags", Collection.class);
        bind.setAccessible(true);
        bind.invoke(item.builtInRegistryHolder(), tags);
    }

    @After
    public void untag() throws ReflectiveOperationException {
        tag(Items.IRON_SWORD, List.of());
    }

    @Test
    public void aSwordStillCutsBamboo() throws ReflectiveOperationException {
        tag(Items.IRON_SWORD, List.of(ItemTags.SWORDS));
        for (Block block : new Block[]{Blocks.BAMBOO, Blocks.BAMBOO_SAPLING}) {
            assertEquals(block.toString(), 1, slotFor(block, Items.DIAMOND_PICKAXE, Items.IRON_SWORD, Items.DIAMOND_SHOVEL,
                    Items.DIAMOND_PICKAXE, Items.DIAMOND_PICKAXE, Items.DIAMOND_PICKAXE, Items.DIAMOND_PICKAXE, Items.DIAMOND_PICKAXE, Items.DIAMOND_PICKAXE));
        }
    }

    @Test
    public void weaponsBreakNothingInCreative() {
        for (Block block : new Block[]{Blocks.SHORT_GRASS, Blocks.BAMBOO, Blocks.DIRT}) {
            assertEquals(block.toString(), 3, slotFor(true, block, Items.DIAMOND_SWORD, Items.TRIDENT, Items.MACE, Items.DIAMOND_PICKAXE,
                    Items.WOODEN_SWORD, Items.WOODEN_SWORD, Items.WOODEN_SWORD, Items.WOODEN_SWORD, Items.WOODEN_SWORD));
            assertEquals(block.toString(), 1, slotFor(true, block, Items.DIAMOND_SWORD, Items.COBBLESTONE));
        }
        assertEquals("only there", 0, slotFor(Blocks.SHORT_GRASS, Items.DIAMOND_SWORD, Items.COBBLESTONE));
    }

    // a tool that is this fast at diamond ore, and gets something out of it or not
    private static ItemStack pickaxe(Item item, float speed, boolean drops) {
        ItemStack stack = new ItemStack(item);
        HolderSet<Block> ore = HolderSet.direct(Blocks.DIAMOND_ORE.builtInRegistryHolder());
        stack.set(DataComponents.TOOL, new Tool(List.of(new Tool.Rule(ore, Optional.of(speed), Optional.of(drops))), 1, 1, true));
        return stack;
    }

    private static int slotForDiamondOre(boolean forDrops, ItemStack... hotbar) {
        LocalPlayer player = TestBaritone.allocate(LocalPlayer.class);
        TestBaritone.giveInventory(player);
        for (int i = 0; i < hotbar.length; i++) {
            player.getInventory().setItem(i, hotbar[i]);
        }
        return new ToolSet(player).getBestSlot(Blocks.DIAMOND_ORE, false, false, forDrops);
    }

    @Test
    public void minedOresAreNotDestroyedByAFasterTool() {
        // with Efficiency IV
        ItemStack stone = pickaxe(Items.STONE_PICKAXE, 21, false);
        ItemStack iron = pickaxe(Items.IRON_PICKAXE, 6, true);
        ItemStack diamond = pickaxe(Items.DIAMOND_PICKAXE, 8, true);
        assertEquals("not what it's for, only in the way", 1, slotForDiamondOre(false, iron, stone));
        assertEquals(0, slotForDiamondOre(true, iron, stone));
        assertEquals(1, slotForDiamondOre(true, stone, iron));
        assertEquals("the fastest of the right ones", 2, slotForDiamondOre(true, iron, stone, diamond));
        assertEquals("the fastest, if none is right", 1, slotForDiamondOre(true, ItemStack.EMPTY, stone));
    }

    @Test
    public void onlyASwordIsMeantForBamboo() {
        assertEquals(1, slotFor(Blocks.BAMBOO, Items.TRIDENT, Items.DIAMOND_AXE, Items.MACE,
                Items.TRIDENT, Items.TRIDENT, Items.TRIDENT, Items.TRIDENT, Items.TRIDENT, Items.TRIDENT));
    }
}
