package labtool.mixins;

import labtool.Lab;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The game keeps up with a server that ticks slower than usual, but not with one that ticks faster */
@Mixin(Minecraft.class)
public class MixinLabFast {

    @Inject(method = "getTickTargetMillis", at = @At("HEAD"), cancellable = true, require = 0)
    private void labFast(float usual, CallbackInfoReturnable<Float> ci) {
        if (Lab.fast > 0) {
            ci.setReturnValue(Lab.fast);
        }
    }
}
