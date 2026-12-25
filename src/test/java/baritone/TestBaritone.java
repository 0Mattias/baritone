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

package baritone;

import baritone.api.utils.IPlayerContext;
import baritone.api.utils.IPlayerController;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerEquipment;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.Tool;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * A Baritone for a player who isn't in a game, to make a single process or behavior with.
 */
public final class TestBaritone {

    private TestBaritone() {}

    /**
     * A new Baritone, not the one that {@link Baritone#settings()} makes. What is made with it from here on uses the
     * given context. Its own processes and behaviors are older than that and still have the one of the real game
     */
    public static Baritone with(IPlayerContext ctx) {
        TestSettings.get();
        Baritone baritone = new Baritone(Minecraft.getInstance());
        set(Baritone.class, baritone, "playerContext", ctx);
        return baritone;
    }

    /**
     * A context that answers with what the handler says, for any method. The handler throws for what it doesn't expect
     */
    public static IPlayerContext context(InvocationHandler handler) {
        return (IPlayerContext) Proxy.newProxyInstance(TestBaritone.class.getClassLoader(), new Class[]{IPlayerContext.class}, handler);
    }

    /**
     * What a {@link baritone.pathing.movement.CalculationContext} wants to know of the game mode, and the usual reach
     */
    public static IPlayerController controller(GameType mode) {
        return (IPlayerController) Proxy.newProxyInstance(TestBaritone.class.getClassLoader(), new Class[]{IPlayerController.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "getGameType":
                    return mode;
                case "getBlockReachDistance":
                    return 4.5;
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
    }

    /**
     * Something that these drop what they should for. The tags that say so for the real ones come with a world
     */
    public static ItemStack toolFor(Item item, Block... blocks) {
        ItemStack stack = new ItemStack(item);
        List<Holder<Block>> holders = Stream.of(blocks).<Holder<Block>>map(Block::builtInRegistryHolder).collect(Collectors.toList());
        stack.set(DataComponents.TOOL, new Tool(List.of(new Tool.Rule(HolderSet.direct(holders), Optional.of(6F), Optional.of(true))), 1, 1, true));
        return stack;
    }

    /**
     * One of the game's objects without running its constructor, which would want a game. Every field is still empty
     */
    public static <T> T allocate(Class<T> type) {
        try {
            Field theUnsafe = Unsafe.class.getDeclaredField("theUnsafe");
            theUnsafe.setAccessible(true);
            return type.cast(((Unsafe) theUnsafe.get(null)).allocateInstance(type));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("could not make a " + type, e);
        }
    }

    /**
     * What the constructor of an allocated player would have made to keep items in, all of it empty
     */
    public static void giveInventory(Player player) {
        player.setId(1000); // without one it can't be compared with anybody
        set(Entity.class, player, "type", EntityTypes.PLAYER); // the game looks up there what fits into a slot
        PlayerEquipment equipment = new PlayerEquipment(player); // which has the main hand in the inventory
        set(LivingEntity.class, player, "equipment", equipment);
        set(Player.class, player, "inventory", new Inventory(player, equipment));
    }

    public static void set(Class<?> declaring, Object object, String field, Object value) {
        try {
            Field f = declaring.getDeclaredField(field);
            f.setAccessible(true);
            f.set(object, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("could not set " + field, e);
        }
    }

    public static Object get(Class<?> declaring, Object object, String field) {
        try {
            Field f = declaring.getDeclaredField(field);
            f.setAccessible(true);
            return f.get(object);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("could not get " + field, e);
        }
    }
}
