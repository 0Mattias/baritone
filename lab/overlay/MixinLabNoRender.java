package baritone.launch.mixins;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Nobody looks at the picture on a machine without a screen */
@Mixin(GameRenderer.class)
public class MixinLabNoRender {

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void labSkip(CallbackInfo ci) {
        // the picture that shows while it loads also starts what comes after it
        if (Minecraft.getInstance().level != null && !Boolean.getBoolean("lab.draw")) {
            ci.cancel();
        }
    }
}
