package dev.lowcore.mixin;

import dev.lowcore.core.ClientState;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Zoom FOV control via Camera#calculateFov on MC 26.x. */
@Mixin(Camera.class)
public class CameraMixin {
    @Inject(method = "calculateFov(F)F", at = @At("RETURN"), cancellable = true, require = 0)
    private void lowcore$zoom(float partialTick, CallbackInfoReturnable<Float> info) {
        float factor = ClientState.currentZoomFactor;
        if (factor > 1.01f) {
            info.setReturnValue(info.getReturnValue() / factor);
        }
    }
}
