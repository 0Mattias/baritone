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

package baritone.utils.schematic.format.defaults;

import com.mojang.serialization.Dynamic;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.datafix.fixes.References;

/**
 * A file has the names that its blocks had when it was saved, and some have another one by now. A chain is an iron chain
 * since 1.21.9.
 */
final class PaletteUpgrade {

    private PaletteUpgrade() {}

    /**
     * @param state       the way the game saves a block state, with its Name and Properties
     * @param dataVersion of the game that saved it, or 0 if the file doesn't say. then it's left as it is
     */
    static CompoundTag upgrade(CompoundTag state, int dataVersion) {
        int now = SharedConstants.getCurrentVersion().dataVersion().version();
        if (dataVersion <= 0 || dataVersion >= now) {
            return state;
        }
        Dynamic<Tag> upgraded = DataFixers.getDataFixer().update(References.BLOCK_STATE, new Dynamic<Tag>(NbtOps.INSTANCE, state), dataVersion, now);
        return (CompoundTag) upgraded.getValue();
    }
}
