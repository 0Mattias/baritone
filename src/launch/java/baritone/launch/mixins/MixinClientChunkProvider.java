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

package baritone.launch.mixins;

import baritone.utils.LoadedChunks;
import baritone.utils.accessor.IChunkArray;
import baritone.utils.accessor.IClientChunkProvider;
import baritone.utils.accessor.ILoadedChunks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import java.lang.reflect.Field;
import java.util.Arrays;
import net.minecraft.client.multiplayer.ClientChunkCache;

@Mixin(ClientChunkCache.class)
public class MixinClientChunkProvider implements IClientChunkProvider {

    @Unique
    private static Field baritone$referenceArray;

    @Override
    public ILoadedChunks createThreadSafeCopy() {
        return new LoadedChunks(extractReferenceArray());
    }

    @Override
    public IChunkArray extractReferenceArray() {
        if (baritone$referenceArray == null) {
            for (Field f : ClientChunkCache.class.getDeclaredFields()) {
                if (IChunkArray.class.isAssignableFrom(f.getType())) {
                    baritone$referenceArray = f;
                    break;
                }
            }
        }
        if (baritone$referenceArray == null) {
            throw new RuntimeException(Arrays.toString(ClientChunkCache.class.getDeclaredFields()));
        }
        try {
            return (IChunkArray) baritone$referenceArray.get(this);
        } catch (IllegalAccessException e) {
            throw new RuntimeException(e);
        }
    }
}
