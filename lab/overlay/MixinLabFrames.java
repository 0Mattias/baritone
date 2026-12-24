package baritone.launch.mixins;

import baritone.launch.lab.LabFilm;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.concurrent.locks.LockSupport;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Without a screen the game waits half a second for its window between two rounds. It hears from the server and answers it only once
 * in each, so here it goes round every five milliseconds
 */
@Mixin(value = RenderSystem.class, remap = false)
public class MixinLabFrames {

    @Inject(method = "limitDisplayFPS", at = @At("HEAD"), cancellable = true, remap = false)
    private static void labGoesOn(final int limit, final CallbackInfo ci) {
        if (LabFilm.DIR == null) {
            LockSupport.parkNanos(5_000_000L);
        }
        ci.cancel();
    }
}
