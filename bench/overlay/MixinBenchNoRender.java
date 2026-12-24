package baritone.launch.mixins;

import baritone.bench.Bench;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public class MixinBenchNoRender {

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void benchSkip(CallbackInfo ci) {
        if (Bench.skipRender) {
            ci.cancel();
        }
    }
}
