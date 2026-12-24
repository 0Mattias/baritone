package baritone.launch.mixins;

import baritone.launch.lab.LabFilm;
import net.minecraft.client.DeltaTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(DeltaTracker.Timer.class)
public class MixinLabTimer {

    @Shadow private float deltaTicks;
    @Shadow private float deltaTickResidual;
    @Shadow private float realtimeDeltaTicks;

    @Inject(method = "advanceTime", at = @At("HEAD"), cancellable = true)
    private void labTime(final long now, final boolean advance, final CallbackInfoReturnable<Integer> ci) {
        final LabFilm film = LabFilm.get();
        final int ticks = film == null ? -1 : film.next();
        if (ticks >= 0) {
            this.deltaTicks = 1;
            this.realtimeDeltaTicks = 1;
            this.deltaTickResidual = film.partial();
            ci.setReturnValue(ticks);
        }
    }
}
