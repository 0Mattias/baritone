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

import baritone.api.utils.IPlayerContext;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.VehicleEntity;

import java.util.HashSet;
import java.util.Set;

/**
 * What a scout tells about the things it passes that move or hang on a wall: boats, tame animals, frames and the like. Each once.
 * Other players it tells about anyway, and names that somebody has given to an animal are nobody's business.
 */
final class SwarmMet {

    private static final int PER_LINE = 100;

    private final Set<Integer> known = new HashSet<>();

    void forget() {
        this.known.clear();
    }

    /**
     * @return a line for the planner, or {@code null} when there is nothing new
     */
    String look(final IPlayerContext ctx, final String bot) {
        final JsonArray all = new JsonArray();
        for (final Entity entity : (Iterable<Entity>) ctx.entitiesStream()::iterator) {
            final String what = what(entity);
            if (what == null || all.size() >= PER_LINE || !this.known.add(entity.getId())) {
                continue;
            }
            final JsonObject one = new JsonObject();
            one.addProperty("id", entity.getId());
            one.addProperty("what", what);
            final JsonArray at = new JsonArray();
            at.add(entity.getBlockX());
            at.add(entity.getBlockY());
            at.add(entity.getBlockZ());
            one.add("at", at);
            all.add(one);
        }
        if (all.isEmpty()) {
            return null;
        }
        final JsonObject line = new JsonObject();
        line.addProperty("k", "met");
        line.addProperty("bot", bot);
        line.addProperty("t", ctx.world().getGameTime());
        line.addProperty("dim", ctx.world().dimension().identifier().toString());
        line.add("of", all);
        return line.toString();
    }

    private static String what(final Entity entity) {
        if (entity instanceof Player) {
            return null;
        }
        final String kind = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getPath();
        if (entity instanceof TamableAnimal && ((TamableAnimal) entity).isTame() || entity instanceof AbstractHorse && ((AbstractHorse) entity).isTamed()) {
            return "tame " + kind;
        }
        if (entity.hasCustomName()) {
            return "named " + kind;
        }
        return entity instanceof VehicleEntity || entity instanceof ArmorStand || entity instanceof HangingEntity || entity instanceof EndCrystal || entity instanceof Villager ? kind : null;
    }
}
