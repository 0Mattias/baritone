package labtool.mixins;

import labtool.Lab;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** What a timer mod does: a tick of this game takes less than 50 ms. Nothing else changes */
@Mixin(Minecraft.class)
public class MixinLabTimer {

    @Inject(method = "getTickTargetMillis", at = @At("RETURN"), cancellable = true)
    private void labTimer(float ms, CallbackInfoReturnable<Float> cir) {
        if (Lab.timer() != 1) {
            cir.setReturnValue(cir.getReturnValueF() / Lab.timer());
        }
    }
}
