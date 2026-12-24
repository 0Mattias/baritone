package labtool.mixins;

import labtool.Lab;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public class MixinLabRender {

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void labSkip(CallbackInfo ci) {
        if (Lab.skipRender()) {
            ci.cancel();
        }
    }
}
