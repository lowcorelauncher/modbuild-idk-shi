package dev.lowcore.mixin;

import dev.lowcore.core.ClientState;
import dev.lowcore.core.Module;
import dev.lowcore.core.ModuleManager;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.util.math.MatrixStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 1.21.11 getFov returns float; adds smooth Zoom, No Hurt Cam, and View Bobbing control. */
@Mixin(GameRenderer.class)
public class GameRendererMixin {
    @Inject(method = "getFov(Lnet/minecraft/client/render/Camera;FZ)F",
            at = @At("RETURN"), cancellable = true)
    private void lowcore$zoom(Camera camera, float tickDelta, boolean changingFov,
                              CallbackInfoReturnable<Float> info) {
        float factor = ClientState.currentZoomFactor;
        if (factor > 1.01f) {
            info.setReturnValue(info.getReturnValue() / factor);
        }
    }

    @Inject(method = "tiltViewWhenHurt(Lnet/minecraft/client/util/math/MatrixStack;F)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$noHurtCam(MatrixStack matrices, float tickDelta, CallbackInfo ci) {
        Module hurt = ModuleManager.get("no_hurt_cam");
        if (hurt != null && hurt.enabled && hurt.number("intensity") <= 0.5) {
            ci.cancel();
        }
    }

    @Inject(method = "bobView(Lnet/minecraft/client/util/math/MatrixStack;F)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void lowcore$viewBobbing(MatrixStack matrices, float tickDelta, CallbackInfo ci) {
        Module bob = ModuleManager.get("view_bobbing_mod");
        if (bob != null && bob.enabled && bob.number("intensity") <= 0.5) {
            ci.cancel();
        }
    }
}
