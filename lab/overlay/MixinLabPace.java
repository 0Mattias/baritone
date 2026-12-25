package baritone.launch.mixins;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The game slows down with its server, but it never goes faster than 20 ticks a second. On a server that does 40 the bot would be
 * half as fast as everything around it
 */
@Mixin(Minecraft.class)
public class MixinLabPace {

    @Shadow public ClientLevel level;

    @Inject(method = "getTickTargetMillis", at = @At("HEAD"), cancellable = true)
    private void labKeepsUp(final float usual, final CallbackInfoReturnable<Float> ci) {
        if (this.level != null && this.level.tickRateManager().runsNormally()) {
            ci.setReturnValue(this.level.tickRateManager().millisecondsPerTick());
        }
    }
}
