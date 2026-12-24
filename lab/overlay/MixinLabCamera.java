package baritone.launch.mixins;

import baritone.launch.lab.LabFilm;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
public abstract class MixinLabCamera {

    @Shadow protected abstract void setRotation(float yaw, float pitch);
    @Shadow protected abstract void setPosition(Vec3 at);

    @Inject(method = "setup", at = @At("TAIL"))
    private void labCamera(final BlockGetter level, final Entity entity, final boolean detached, final boolean back, final float partial, final CallbackInfo ci) {
        final LabFilm film = LabFilm.get();
        if (film != null && detached) {
            final Vec3 at = film.camera();
            this.setRotation(film.yaw, film.pitch);
            this.setPosition(at);
        }
    }
}
