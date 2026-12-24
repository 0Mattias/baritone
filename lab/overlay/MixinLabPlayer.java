package baritone.launch.mixins;

import baritone.launch.lab.LabFilm;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LocalPlayer.class)
public class MixinLabPlayer {

    @Inject(method = "tick", at = @At("TAIL"))
    private void labPlace(final CallbackInfo ci) {
        final LabFilm film = LabFilm.get();
        if (film != null && Minecraft.getInstance().options.getCameraType() == CameraType.THIRD_PERSON_BACK) {
            film.place((LocalPlayer) (Object) this);
        }
    }
}
