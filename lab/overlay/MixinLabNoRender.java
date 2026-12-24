package baritone.launch.mixins;

import baritone.launch.lab.LabFilm;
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
        if (Minecraft.getInstance().level != null && LabFilm.DIR == null) {
            ci.cancel();
        }
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void labDrawn(CallbackInfo ci) {
        if (LabFilm.DIR != null && LabFilm.get() != null) {
            LabFilm.get().drawn();
        }
    }
}
