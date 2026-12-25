package labtool.mixins;

import labtool.Lab;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public class MixinLabTick {

    @Inject(method = "tick", at = @At("HEAD"))
    private void labBegin(CallbackInfo ci) {
        Lab.begin();
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void labTick(CallbackInfo ci) {
        Lab.tick();
    }
}
